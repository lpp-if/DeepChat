package com.example.deepchat.ui

import android.app.Application
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.deepchat.data.ApiTool
import com.example.deepchat.data.ChatEngine
import com.example.deepchat.data.ChatMessage
import com.example.deepchat.data.ChatRepository
import com.example.deepchat.data.ChatSession
import com.example.deepchat.data.LlamaBridge
import com.example.deepchat.data.LlamaEngine
import com.example.deepchat.data.ContextUsage
import com.example.deepchat.data.PluginManifest
import com.example.deepchat.data.PluginRegistry
import com.example.deepchat.data.Presets
import com.example.deepchat.data.ProviderConfig
import com.example.deepchat.data.Role
import com.example.deepchat.data.SettingsStore
import com.example.deepchat.data.SessionsStore
import com.example.deepchat.data.StreamEvent
import com.example.deepchat.data.ToolExecutor
import com.example.deepchat.data.ToolRegistry
import com.example.deepchat.data.TokenUsage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import retrofit2.HttpException
import java.io.File
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

/** 和 ChatRepository 用同一个标签，一条命令过滤全 App 日志 */
private const val TAG = "DeepChat"

/** Agent 循环安全阀：工具调用轮数上限，防小模型陷入"调工具-调工具"死循环 */
private const val MAX_TOOL_ROUNDS = 5

/** 工具执行审批请求（变更前确认/计划模式下弹窗用） */
data class ToolApproval(
    val toolName: String,
    val toolArgs: String,
    /** true = 计划模式（一次性批准本轮所有工具） */
    val isPlan: Boolean,
)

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
    /** 正在进行的轨迹记录（思考流/工具执行中），落盘前由 messages 接管 */
    val liveSteps: List<StepUi> = emptyList(),
    /** 底部状态一行字："思考中" / "正在调用 set_alarm"，null = 不显示 */
    val statusText: String? = null,
    /** 权限档位（输入卡盾牌）：confirm=变更前确认 / auto=自动编辑 / plan=计划模式 / full=完全访问 */
    val permMode: String = "full",
    /** 非空 = 正在等用户批准工具执行（弹确认框） */
    val pendingApproval: ToolApproval? = null,
    /** 权限开关旧字段，保留兼容 */
    val agentMode: Boolean = true,
    val isLoading: Boolean = false,
    val errorHint: String? = null,
)

class ChatViewModel(private val app: Application) : AndroidViewModel(app) {

    private val store = SettingsStore(app)
    private val sessionsStore = SessionsStore(app)

    // 占位值：真实档案在 init 里异步读（DataStore 读取是挂起函数，构造器里等不了）
    private var providers = Presets.all().toMutableList()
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
    private var nextStepId = 1L

    /** 全部已落盘的会话（内存镜像）。当前会话如果还没发过消息，只存在于 UI 状态里 */
    private var sessions = mutableListOf<ChatSession>()
    private var currentSessionId = 0L

    /** 当前流式任务的工作句柄：停止按钮/切换会话的原理都是"取消这个 Job" */
    private var streamJob: kotlinx.coroutines.Job? = null

    /** 审批挂起点：弹窗按钮通过 approveTool() 往这里放行/拒绝 */
    private var approvalChannel: kotlinx.coroutines.channels.Channel<Boolean>? = null

    /** 插件清单与说明书：启动时扫 plugins/ 目录读一次，进程内冻结（前缀稳定 → 缓存才命中） */
    private var pluginManifests: List<PluginManifest> = emptyList()
    private var pluginTools: List<ApiTool> = emptyList()

    fun stop() {
        streamJob?.cancel()
        streamJob = null
    }

    /** 界面彻底退出（旋转屏幕不触发，返回桌面/关掉才触发）：停掉在跑的流，本地模型还给系统 */
    override fun onCleared() {
        streamJob?.cancel()
        LlamaBridge.nativeFree()   // cpp 侧有判空：没加载过就是空操作
        super.onCleared()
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
            providers = store.load()
            selected = store.selectedIndex().coerceIn(0, providers.size - 1)
            repo = buildEngine(current())

            // 万物皆插件：扫外部私有目录 plugins/*.json（adb push 即装，重启生效）。
            // 坏清单在 PluginRegistry 里跳过，这里兜底防意外——插件是外部输入，不能带崩主程序
            runCatching {
                val dir = File(app.getExternalFilesDir(null), "plugins")
                pluginManifests = PluginRegistry.load(dir)
                pluginTools = PluginRegistry.toApiTools(pluginManifests)
                if (pluginManifests.isNotEmpty()) {
                    Log.d(TAG, "插件加载：${pluginManifests.size} 个（${pluginManifests.joinToString { it.id!! }}）")
                }
            }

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

    private fun welcome() = ChatMessage(
        nextId++, Role.ASSISTANT, when {
            current().id == Presets.LOCAL_ONDEVICE.id && !repo.ready ->
                "本地模式已选中，但模型文件还没就位：把 ${LlamaEngine.MODEL_NAME}\n推到 ${app.getExternalFilesDir(null)}\n（电脑端：adb push <模型文件> 该目录）"
            current().id == Presets.LOCAL_ONDEVICE.id ->
                "你好，我是跑在你手机里的 Qwen2.5-1.5B——飞行模式也拦不住我。"
            repo.ready -> "你好，我是 ${current().label} 上的助手，随便聊点什么吧。"
            else -> "你好！当前供应商「${current().label}」还没填 API Key——点右上角 ⚙ 设置，填好保存就能聊了。"
        },
        createdAt = System.currentTimeMillis(),
    )

    /** 设置页保存：更新某家供应商的档案（key/model/baseUrl）并落盘 */
    fun updateProvider(index: Int, config: ProviderConfig) {
        providers[index] = config
        viewModelScope.launch { store.save(providers) }
        rebuildIfNeeded(index)
    }

    /** 设置页切换当前供应商：下一条消息就走新家（先改内存立即生效，落盘异步） */
    fun selectProvider(index: Int) {
        if (index == selected) return   // 点的就是现任，别折腾
        selected = index
        viewModelScope.launch { store.setSelected(index) }
        // 换供应商必须重建引擎：旧实现只在"选的还是当前"时才重建，导致
        // 界面标签换成新供应商、请求却仍发给旧家（标签与实际发到哪对不上）
        repo = buildEngine(current())
        _uiState.update {
            it.copy(
                ready = repo.ready,
                providerLabel = current().label,
                providers = providers.toList(),
                selectedIndex = index,
            )
        }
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

    /** 用户点发送：先把用户消息上屏，再进入"生成 → 调工具 → 回喂 → 再生成"的 Agent 循环。
     *  每一轮都顺手记录轨迹素材：思考流、首 token 延迟、耗时、token 账单——轨迹页的数据源。 */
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

        val userMsg = ChatMessage(nextId++, Role.USER, content, createdAt = System.currentTimeMillis())
        _uiState.update {
            it.copy(
                messages = it.messages + userMsg,
                isLoading = true,
                errorHint = null,
                liveSteps = emptyList(),
                statusText = "思考中",
            )
        }

        streamJob = viewModelScope.launch {
            var anyReply = false
            try {
                // Agent 循环：模型要么直接回答（结束），要么请求调工具（执行后回喂再来一轮）
                var round = 0
                var pendingLlmMs = 0L   // 纯工具轮（没有文字输出）的 LLM 耗时，累计到本轮最终回答上
                while (true) {
                    round++
                    if (round > MAX_TOOL_ROUNDS) {
                        _uiState.update { it.copy(errorHint = "工具调用超过 $MAX_TOOL_ROUNDS 轮，已强制停止（模型可能陷入循环）") }
                        break
                    }
                    var assistantId = -1L
                    var thinkStepId = -1L
                    val thinking = StringBuilder()
                    val toolCalls = mutableListOf<StreamEvent.ToolCall>()
                    var usage: TokenUsage? = null
                    var firstTokenAt: Long? = null
                    val roundStart = System.currentTimeMillis()

                    // 纯对话模式（盾牌关闭）不带工具说明书：模型不会收到点菜能力
                    // 万物皆插件：内置说明书 + plugins/ 目录里的清单，模型分不出谁是插件
                    val tools = if (_uiState.value.agentMode) ToolRegistry.specs + pluginTools else emptyList()
                    // 历史按 token 预算取而不是"最近 N 条"：预算内一条不丢，请求前缀稳定，
                    // DeepSeek 的提示词缓存才命中（滑动窗口每轮丢消息=每轮全价重算）。本地 4K 窗口预算收紧
                    val cfg = current()
                    val historyBudget = if (cfg.id == Presets.LOCAL_ONDEVICE.id) 2048 else cfg.contextWindow / 2
                    val history = ContextUsage.historyWithinBudget(_uiState.value.messages, historyBudget)
                    repo.streamChat(history, tools).collect { ev ->
                        when (ev) {
                            is StreamEvent.Thinking -> {
                                if (firstTokenAt == null) firstTokenAt = System.currentTimeMillis()
                                thinking.append(ev.text)
                                // 思考流实时进轨迹页（DSH 的 "Think ·" 记录）
                                _uiState.update { s ->
                                    if (thinkStepId == -1L) {
                                        thinkStepId = nextStepId++
                                        s.copy(liveSteps = s.liveSteps + StepUi(
                                            thinkStepId, StepUi.Kind.THINK, ev.text, running = true))
                                    } else {
                                        s.copy(liveSteps = s.liveSteps.map {
                                            if (it.id == thinkStepId) it.copy(text = it.text + ev.text) else it
                                        })
                                    }
                                }
                            }
                            is StreamEvent.Token -> {
                                if (firstTokenAt == null) firstTokenAt = System.currentTimeMillis()
                                anyReply = true
                                _uiState.update { s ->
                                    var st = if (s.statusText == "思考中") s.copy(statusText = null) else s
                                    if (assistantId == -1L) {
                                        // 第一个字到了：新建 AI 消息
                                        val m = ChatMessage(nextId++, Role.ASSISTANT, ev.text, createdAt = System.currentTimeMillis())
                                        assistantId = m.id
                                        st.copy(messages = st.messages + m)
                                    } else {
                                        // 后续的字：往同一条消息里追加
                                        st.copy(messages = st.messages.map {
                                            if (it.id == assistantId) it.copy(text = it.text + ev.text) else it
                                        })
                                    }
                                }
                            }
                            is StreamEvent.ToolCall -> toolCalls += ev
                            is StreamEvent.RoundStats -> usage = ev.usage
                        }
                    }

                    // 一轮收尾：把计时/思考/账单写进助手消息（轨迹页从消息投影，这就是落盘）。
                    // 这轮只有工具调用没有文字时没有助手消息，耗时先寄存，累进本轮最终回答
                    val roundMs = System.currentTimeMillis() - roundStart
                    _uiState.update { s ->
                        val msgs = if (assistantId == -1L) s.messages else s.messages.map {
                            if (it.id == assistantId) it.copy(
                                thinking = thinking.toString().ifEmpty { null },
                                durationMs = roundMs + pendingLlmMs,
                                firstTokenMs = firstTokenAt?.let { t0 -> t0 - roundStart },
                                usage = usage,
                            ) else it
                        }
                        s.copy(
                            messages = msgs,
                            liveSteps = s.liveSteps.map { it.copy(running = false) },
                        )
                    }
                    if (toolCalls.isEmpty()) break   // 纯文字回答：循环结束
                    pendingLlmMs += roundMs

                    // 后厨开火：逐条执行，结果作为 TOOL 消息上屏并进历史（下一轮模型看得到）。
                    // 权限门控：confirm=改状态的工具逐个审批；plan=本轮首个工具前审批一次；full/auto=直接跑
                    _uiState.update { it.copy(statusText = null) }
                    var planApproved = false
                    for (tc in toolCalls) {
                        // 插件清单可以自证只读（readOnly: true）——confirm 档免审批，等同内置 read_file
                        val mutating = tc.name != "read_file" &&
                            PluginRegistry.find(pluginManifests, tc.name)?.readOnly != true
                        val needAsk = when (_uiState.value.permMode) {
                            "confirm" -> mutating
                            "plan" -> !planApproved
                            else -> false
                        }
                        if (needAsk) {
                            _uiState.update { s -> s.copy(
                                statusText = null,
                                pendingApproval = ToolApproval(tc.name, tc.arguments, isPlan = s.permMode == "plan"),
                            ) }
                            val ch = Channel<Boolean>(1)
                            approvalChannel = ch
                            val ok = ch.receive()          // 挂起等用户在弹窗里点批准/拒绝
                            approvalChannel = null
                            _uiState.update { it.copy(pendingApproval = null) }
                            if (ok && _uiState.value.permMode == "plan") planApproved = true
                            if (!ok) {
                                // 拒绝也要让模型知道：结果喂回历史，下一轮它会用嘴回复
                                _uiState.update { s -> s.copy(
                                    messages = s.messages + ChatMessage(
                                        id = nextId++, role = Role.TOOL, text = "",
                                        toolName = tc.name, toolArgs = tc.arguments,
                                        toolResult = "（用户拒绝了本次工具调用）",
                                        durationMs = 0L, createdAt = System.currentTimeMillis(),
                                    ),
                                    liveSteps = s.liveSteps + StepUi(
                                        nextStepId++, StepUi.Kind.TOOL, tc.arguments,
                                        toolName = tc.name, toolResult = "（用户拒绝）", isError = true,
                                    ),
                                ) }
                                break
                            }
                        }
                        _uiState.update { s -> s.copy(statusText = "正在调用 ${tc.name}") }
                        val t0 = System.currentTimeMillis()
                        val result = try {
                            // 工具执行整体挪 IO 线程：插件要发真 HTTP，主线程联网直接
                            // NetworkOnMainThreadException；内置的文件读写大点也会卡主线程
                            withContext(Dispatchers.IO) {
                                // 先查插件（HTTP 执行器，复用进程级 OkHttp），查不到落内置四件套
                                val plugin = PluginRegistry.find(pluginManifests, tc.name)
                                if (plugin != null) PluginRegistry.execute(ChatRepository.sharedOkHttp, plugin, tc.arguments)
                                else ToolExecutor.execute(app, tc.name, tc.arguments)
                            }
                        } catch (e: Exception) {
                            "执行失败：${e.message ?: e.javaClass.simpleName}"
                        }
                        val toolMs = System.currentTimeMillis() - t0
                        val isError = result.startsWith("执行失败") || result.startsWith("未知工具") ||
                            result.startsWith("这台设备") || result.startsWith("参数")
                        _uiState.update { s ->
                            s.copy(
                                messages = s.messages + ChatMessage(
                                    id = nextId++,
                                    role = Role.TOOL,
                                    text = "",
                                    toolName = tc.name,
                                    toolArgs = tc.arguments,
                                    toolResult = result,
                                    durationMs = toolMs,
                                    isError = isError,
                                    createdAt = System.currentTimeMillis(),
                                ),
                                liveSteps = s.liveSteps + StepUi(
                                    nextStepId++, StepUi.Kind.TOOL, tc.arguments,
                                    toolName = tc.name, toolResult = result, isError = isError,
                                ),
                            )
                        }
                    }
                    // 继续下一轮：模型看到工具结果，生成最终确认
                    _uiState.update { it.copy(statusText = "思考中") }
                }
                if (!anyReply) error("模型没有返回任何内容")
            } catch (e: CancellationException) {
                throw e   // 取消不是错误，原样上抛，不能吞
            } catch (e: Exception) {
                // UI 只显示"人话"；完整堆栈记进 logcat——喂 AI 时给 logcat 这份
                Log.e(TAG, "请求失败", e)
                _uiState.update { it.copy(errorHint = friendlyError(e)) }
            } finally {
                approvalChannel = null
                _uiState.update { it.copy(isLoading = false, liveSteps = emptyList(), statusText = null, pendingApproval = null) }
            }
        }
    }

    fun dismissError() = _uiState.update { it.copy(errorHint = null) }

    /** 输入卡盾牌：切换"完全权限（可调工具）/ 纯对话" */
    fun setAgentMode(on: Boolean) = _uiState.update { it.copy(agentMode = on, permMode = if (on) "full" else "confirm") }

    /** DSH 四档权限：confirm=变更前确认 / auto=自动编辑 / plan=计划模式 / full=完全访问 */
    fun setPermMode(mode: String) = _uiState.update { it.copy(permMode = mode, agentMode = mode != "off") }

    /** 审批框按钮回传：true=放行，false=拒绝 */
    fun approveTool(ok: Boolean) {
        approvalChannel?.trySend(ok)
    }

    /** 输入卡 High/Off：改当前供应商的思考模式（复用设置页的保存与引擎重建逻辑） */
    fun setThinkingMode(mode: String?) {
        val idx = _uiState.value.selectedIndex
        if (idx in providers.indices) {
            updateProvider(idx, providers[idx].copy(thinkingMode = mode))
        }
    }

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
