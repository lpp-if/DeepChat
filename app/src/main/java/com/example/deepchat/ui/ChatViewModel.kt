package com.example.deepchat.ui

import android.app.Application
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.deepchat.BuildConfig
import com.example.deepchat.data.ChatEngine
import com.example.deepchat.data.ChatMessage
import com.example.deepchat.data.ChatRepository
import com.example.deepchat.data.ChatSession
import com.example.deepchat.data.LlamaEngine
import com.example.deepchat.data.Presets
import com.example.deepchat.data.ProviderConfig
import com.example.deepchat.data.Role
import com.example.deepchat.data.SettingsStore
import com.example.deepchat.data.SessionsStore
import com.example.deepchat.data.StreamEvent
import com.example.deepchat.data.ToolExecutor
import com.example.deepchat.data.ToolRegistry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import retrofit2.HttpException
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

/** 和 ChatRepository 用同一个标签，一条命令过滤全 App 日志 */
private const val TAG = "DeepChat"

/** Agent 循环安全阀：工具调用轮数上限，防小模型陷入"调工具-调工具"死循环 */
private const val MAX_TOOL_ROUNDS = 5

/**
 * 界面需要的全部状态：供应商档案、会话列表、当前会话消息、错误提示。
 * 界面只读这份状态、只发用户动作，逻辑全部留在 ViewModel——"单向数据流"。
 */
data class ChatUiState(
    val ready: Boolean = true,
    val providerLabel: String = "",
    val providers: List<ProviderConfig> = emptyList(),
    val selectedIndex: Int = 0,
    /** 会话栏显示的清单：当前会话排最前，其余按最近使用倒序 */
    val sessions: List<ChatSession> = emptyList(),
    val currentSessionId: Long = 0L,
    val messages: List<ChatMessage> = emptyList(),
    val isLoading: Boolean = false,
    val errorHint: String? = null,
)

class ChatViewModel(private val app: Application) : AndroidViewModel(app) {

    private val store = SettingsStore(app)
    private val sessionsStore = SessionsStore(app)

    // 占位值：真实档案在 init 里异步读（DataStore 读取是挂起函数，构造器里等不了）
    private var providers = Presets.all(BuildConfig.DEEPSEEK_API_KEY).toMutableList()
    private var selected = 0

    /** 供应商 → 引擎：云端走 Retrofit，手机内嵌走 llama.cpp。槽位换实现，其余零改动 */
    private fun buildEngine(cfg: ProviderConfig): ChatEngine =
        if (cfg.id == Presets.LOCAL_ONDEVICE.id) LlamaEngine(app) else ChatRepository(cfg)

    private var repo: ChatEngine = buildEngine(current())

    private fun current(): ProviderConfig =
        providers[selected.coerceIn(0, providers.size - 1)]

    private val _uiState = MutableStateFlow(
        ChatUiState(
            ready = repo.ready,
            providerLabel = current().label,
            providers = providers,
            selectedIndex = selected,
        )
    )
    val uiState: StateFlow<ChatUiState> = _uiState.asStateFlow()

    private var nextId = 1L
    private var nextSessionId = 1L

    /** 全部已落盘的会话（内存镜像）。当前会话如果还没发过消息，只存在于 UI 状态里 */
    private var sessions = mutableListOf<ChatSession>()
    private var currentSessionId = 0L

    /** 当前流式任务的工作句柄：停止按钮/切换会话的原理都是"取消这个 Job" */
    private var streamJob: kotlinx.coroutines.Job? = null

    fun stop() {
        streamJob?.cancel()
        streamJob = null
    }

    /** 新建会话：切到一张白纸。空会话不落盘——不发消息就换走，它自然消失 */
    fun newSession() {
        streamJob?.cancel()
        streamJob = null
        currentSessionId = nextSessionId++
        _uiState.update {
            it.copy(
                sessions = displaySessions(),
                currentSessionId = currentSessionId,
                messages = listOf(welcome()),
                isLoading = false,
                errorHint = null,
            )
        }
    }

    /** 切换会话：正在生成的任务取消，半截回复已随消息列表保存 */
    fun switchSession(id: Long) {
        if (id == currentSessionId) return
        val target = sessions.firstOrNull { it.id == id } ?: return
        streamJob?.cancel()
        streamJob = null
        currentSessionId = id
        _uiState.update {
            it.copy(
                sessions = displaySessions(),
                currentSessionId = id,
                messages = target.messages.ifEmpty { listOf(welcome()) },
                isLoading = false,
                errorHint = null,
            )
        }
    }

    /** 删除会话：删的是当前会话时，跳到最近使用的另一个；一个不剩就开新白纸 */
    fun deleteSession(id: Long) {
        val wasCurrent = id == currentSessionId
        sessions.removeAll { it.id == id }
        viewModelScope.launch { sessionsStore.save(sessions) }

        if (wasCurrent) {
            val latest = sessions.maxByOrNull { it.updatedAt }
            streamJob?.cancel()
            streamJob = null
            if (latest == null) {
                newSession()
            } else {
                currentSessionId = latest.id
                _uiState.update {
                    it.copy(
                        sessions = displaySessions(),
                        currentSessionId = latest.id,
                        messages = latest.messages.ifEmpty { listOf(welcome()) },
                        isLoading = false,
                        errorHint = null,
                    )
                }
            }
        } else {
            _uiState.update { it.copy(sessions = displaySessions()) }
        }
    }

    init {
        // 装货：设置（供应商+选中项）先读、会话后读——欢迎语依赖当前供应商，顺序不能反
        viewModelScope.launch {
            providers = store.load(BuildConfig.DEEPSEEK_API_KEY)
            selected = store.selectedIndex().coerceIn(0, providers.size - 1)
            repo = buildEngine(current())

            sessions = sessionsStore.loadOrMigrate().toMutableList()
            nextId = (sessions.flatMap { it.messages }.maxOfOrNull { it.id } ?: 0L) + 1
            nextSessionId = (sessions.maxOfOrNull { it.id } ?: 0L) + 1
            val current = sessions.maxByOrNull { it.updatedAt }
            currentSessionId = current?.id ?: nextSessionId++
            _uiState.update {
                it.copy(
                    ready = repo.ready,
                    providerLabel = current().label,
                    providers = providers.toList(),
                    selectedIndex = selected,
                    sessions = displaySessions(),
                    currentSessionId = currentSessionId,
                    messages = current?.messages?.ifEmpty { listOf(welcome()) }
                        ?: listOf(welcome()),
                )
            }
        }
        // 落盘：当前会话的消息一变就保存整个会话列表；collectLatest 让高频变更不排队写盘
        viewModelScope.launch {
            uiState.map { it.currentSessionId to it.messages }
                .distinctUntilChanged()
                .collectLatest { (sid, msgs) ->
                    val hasUser = msgs.any { it.role == Role.USER }
                    if (!hasUser) return@collectLatest   // 空会话不落盘
                    persistCurrent(sid, msgs)
                }
        }
    }

    private suspend fun persistCurrent(sid: Long, msgs: List<ChatMessage>) {
        val now = System.currentTimeMillis()
        val title = msgs.first { it.role == Role.USER }
            .text.replace('\n', ' ').take(20)
        val existed = sessions.any { it.id == sid }
        sessions = sessions.map { s ->
            if (s.id == sid) s.copy(
                title = if (s.title == "新会话") title else s.title,
                messages = msgs.takeLast(200),        // 单会话封顶 200 条，防无限膨胀
                updatedAt = now,
            ) else s
        }.toMutableList()
        if (!existed) sessions.add(ChatSession(sid, title, msgs.takeLast(200), now))
        sessionsStore.save(sessions.sortedByDescending { it.updatedAt }.takeLast(50))
        _uiState.update { it.copy(sessions = displaySessions()) }
    }

    /** 会话栏排序：当前会话置顶，其余按最近使用倒序 */
    private fun displaySessions(): List<ChatSession> {
        val current = sessions.firstOrNull { it.id == currentSessionId }
            ?: ChatSession(currentSessionId, "新会话")
        return listOf(current) + sessions
            .filter { it.id != currentSessionId }
            .sortedByDescending { it.updatedAt }
    }

    private fun welcome() = ChatMessage(nextId++, Role.ASSISTANT, when {
        current().id == Presets.LOCAL_ONDEVICE.id && !repo.ready ->
            "本地模式已选中，但模型文件还没就位：把 ${LlamaEngine.MODEL_NAME}\n推到 ${app.getExternalFilesDir(null)}\n（电脑端：adb push <模型文件> 该目录）"
        current().id == Presets.LOCAL_ONDEVICE.id ->
            "你好，我是跑在你手机里的 Qwen2.5-1.5B——飞行模式也拦不住我。"
        repo.ready -> "你好，我是 ${current().label} 上的助手，随便聊点什么吧。"
        else -> "你好！当前供应商「${current().label}」还没填 API Key——点右上角 ⚙ 设置，填好保存就能聊了。"
    })

    /** 设置页保存：更新某家供应商的档案（key/model/baseUrl）并落盘 */
    fun updateProvider(index: Int, config: ProviderConfig) {
        providers[index] = config
        viewModelScope.launch { store.save(providers) }
        rebuildIfNeeded(index)
    }

    /** 设置页切换当前供应商：下一条消息就走新家（先改内存立即生效，落盘异步） */
    fun selectProvider(index: Int) {
        selected = index
        viewModelScope.launch { store.setSelected(index) }
        rebuildIfNeeded(index)
    }

    private fun rebuildIfNeeded(changed: Int) {
        if (changed == _uiState.value.selectedIndex) {
            repo = buildEngine(current())
            _uiState.update {
                it.copy(
                    ready = repo.ready,
                    providerLabel = current().label,
                    providers = providers.toList(),
                    selectedIndex = changed,
                )
            }
        } else {
            _uiState.update { it.copy(providers = providers.toList(), selectedIndex = changed) }
        }
    }

    /** 用户点发送：先把用户消息上屏，再进入"生成 → 调工具 → 回喂 → 再生成"的 Agent 循环 */
    fun send(text: String) {
        val content = text.trim()
        if (content.isEmpty() || _uiState.value.isLoading) return

        // 没配 Key 不挡界面也不发请求，只在"要用的这一刻"提示去哪补
        if (!repo.ready) {
            _uiState.update {
                it.copy(errorHint = "「${current().label}」还没配置 API Key：点右上角 ⚙ 填好保存，就能发消息了")
            }
            return
        }

        val userMsg = ChatMessage(nextId++, Role.USER, content)
        _uiState.update {
            it.copy(messages = it.messages + userMsg, isLoading = true, errorHint = null)
        }

        streamJob = viewModelScope.launch {
            var anyReply = false
            try {
                // Agent 循环：模型要么直接回答（结束），要么请求调工具（执行后回喂再来一轮）
                var round = 0
                while (true) {
                    round++
                    if (round > MAX_TOOL_ROUNDS) {
                        _uiState.update { it.copy(errorHint = "工具调用超过 $MAX_TOOL_ROUNDS 轮，已强制停止（模型可能陷入循环）") }
                        break
                    }
                    var assistantId = -1L
                    val toolCalls = mutableListOf<StreamEvent.ToolCall>()
                    // 只带当前会话最近 20 条历史（含 TOOL 记录），避免请求体越来越大
                    repo.streamChat(_uiState.value.messages.takeLast(20), ToolRegistry.specs).collect { ev ->
                        when (ev) {
                            is StreamEvent.Token -> {
                                anyReply = true
                                _uiState.update { s ->
                                    if (assistantId == -1L) {
                                        // 第一个字到了：新建 AI 气泡
                                        val m = ChatMessage(nextId++, Role.ASSISTANT, ev.text)
                                        assistantId = m.id
                                        s.copy(messages = s.messages + m)
                                    } else {
                                        // 后续的字：往同一个气泡里追加
                                        s.copy(messages = s.messages.map {
                                            if (it.id == assistantId) it.copy(text = it.text + ev.text) else it
                                        })
                                    }
                                }
                            }
                            is StreamEvent.ToolCall -> toolCalls += ev
                        }
                    }
                    if (toolCalls.isEmpty()) break   // 纯文字回答：循环结束
                    // 后厨开火：逐条执行，结果作为 TOOL 消息上屏并进历史（下一轮模型看得到）
                    for (tc in toolCalls) {
                        val result = ToolExecutor.execute(app, tc.name, tc.arguments)
                        _uiState.update { s ->
                            s.copy(messages = s.messages + ChatMessage(
                                id = nextId++,
                                role = Role.TOOL,
                                text = "",
                                toolName = tc.name,
                                toolArgs = tc.arguments,
                                toolResult = result,
                            ))
                        }
                    }
                    // 继续下一轮：模型看到工具结果，生成最终确认
                }
                if (!anyReply) error("模型没有返回任何内容")
            } catch (e: CancellationException) {
                throw e   // 取消不是错误，原样上抛，不能吞
            } catch (e: Exception) {
                // UI 只显示"人话"；完整堆栈记进 logcat——喂 AI 时给 logcat 这份
                Log.e(TAG, "请求失败", e)
                _uiState.update { it.copy(errorHint = friendlyError(e)) }
            } finally {
                _uiState.update { it.copy(isLoading = false) }
            }
        }
    }

    fun dismissError() = _uiState.update { it.copy(errorHint = null) }

    /** 把技术报错翻译成"人话"——验收标准里"有提示、不崩溃"的提示部分 */
    private fun friendlyError(e: Exception): String = when (e) {
        is UnknownHostException -> "连不上服务器：检查一下网络（断网、飞行模式都会这样）"
        is ConnectException -> "连接失败：网络可能不可用"
        is SocketTimeoutException -> "请求超时：网络不稳定，稍等几秒再发一次"
        is HttpException -> when (e.code()) {
            401 -> "API Key 无效（401）：到设置里检查当前供应商的 Key"
            402 -> "账户余额不足（402）：去对应平台看看用量"
            429 -> "请求太频繁（429）：稍等几秒再发"
            else -> "服务器返回错误（HTTP ${e.code()}）"
        }
        is IOException -> "网络异常：${e.message ?: "连接中断"}"
        else -> "出错了：${e.message ?: e.javaClass.simpleName}"
    }
}
