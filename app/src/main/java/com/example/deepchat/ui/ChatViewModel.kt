package com.example.deepchat.ui

import android.app.Application
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.deepchat.BuildConfig
import com.example.deepchat.data.ChatEngine
import com.example.deepchat.data.ChatMessage
import com.example.deepchat.data.ChatRepository
import com.example.deepchat.data.LlamaEngine
import com.example.deepchat.data.Presets
import com.example.deepchat.data.ProviderConfig
import com.example.deepchat.data.Role
import com.example.deepchat.data.SettingsStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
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

/**
 * 界面需要的全部状态：供应商档案、消息列表、是否在等回复、错误提示。
 * 界面只读这份状态、只发用户动作，逻辑全部留在 ViewModel——"单向数据流"。
 */
data class ChatUiState(
    val ready: Boolean = true,
    val providerLabel: String = "",
    val providers: List<ProviderConfig> = emptyList(),
    val selectedIndex: Int = 0,
    val messages: List<ChatMessage> = emptyList(),
    val isLoading: Boolean = false,
    val errorHint: String? = null,
)

class ChatViewModel(private val app: Application) : AndroidViewModel(app) {

    private val store = SettingsStore(app)
    private val messagesStore = com.example.deepchat.data.MessagesStore(app)
    private var providers = store.load(BuildConfig.DEEPSEEK_API_KEY)

    /** 供应商 → 引擎：云端走 Retrofit，手机内嵌走 llama.cpp。槽位换实现，其余零改动 */
    private fun buildEngine(cfg: ProviderConfig): ChatEngine =
        if (cfg.id == Presets.LOCAL_ONDEVICE.id) LlamaEngine(app) else ChatRepository(cfg)

    private var repo: ChatEngine = buildEngine(current())

    private fun current(): ProviderConfig = providers[store.selectedIndex.coerceIn(0, providers.size - 1)]

    private val _uiState = MutableStateFlow(
        ChatUiState(
            ready = repo.ready,
            providerLabel = current().label,
            providers = providers,
            selectedIndex = store.selectedIndex,
            messages = emptyList(),   // 启动先空屏，历史由 init 异步加载（DataStore 读取很快）
        )
    )
    val uiState: StateFlow<ChatUiState> = _uiState.asStateFlow()

    private var nextId = 1L

    /** 当前流式任务的工作句柄：停止按钮的原理就是"取消这个 Job" */
    private var streamJob: kotlinx.coroutines.Job? = null

    /** 停止生成：协程被取消后，流式读取会立刻中断，已生成的半截回复保留 */
    fun stop() {
        streamJob?.cancel()
        streamJob = null
    }

    /** 清空对话：把内存和 DataStore 里的记录一起清掉，回到欢迎语 */
    fun clearChat() {
        streamJob?.cancel()
        streamJob = null
        viewModelScope.launch { messagesStore.clear() }
        _uiState.update { it.copy(messages = listOf(welcome()), errorHint = null) }
    }

    init {
        // 装货：启动时读一次历史；有历史就恢复（id 续号），没有才发欢迎语
        viewModelScope.launch {
            val saved = messagesStore.messages.first()
            if (saved.isNotEmpty()) {
                nextId = saved.maxOf { it.id } + 1
                _uiState.update { it.copy(messages = saved) }
            } else {
                _uiState.update { it.copy(messages = listOf(welcome())) }
            }
        }
        // 落盘：消息列表一变就保存；collectLatest 让高频变更不排队写盘（旧的保存被新的取消）
        viewModelScope.launch {
            uiState.map { it.messages }.distinctUntilChanged().collectLatest { list ->
                if (list.isNotEmpty()) messagesStore.save(list)
            }
        }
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
        store.save(providers)
        rebuildIfNeeded(index)
    }

    /** 设置页切换当前供应商：下一条消息就走新家 */
    fun selectProvider(index: Int) {
        store.selectedIndex = index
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

    /** 用户点发送：先把用户消息上屏，再流式接收回复 */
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
            var assistantId = -1L
            try {
                // 只带最近 20 条历史，避免请求体越来越大、越来越贵
                repo.streamChat(_uiState.value.messages.takeLast(20)).collect { piece ->
                    _uiState.update { s ->
                        if (assistantId == -1L) {
                            // 第一个字到了：新建 AI 气泡
                            val m = ChatMessage(nextId++, Role.ASSISTANT, piece)
                            assistantId = m.id
                            s.copy(messages = s.messages + m)
                        } else {
                            // 后续的字：往同一个气泡里追加
                            s.copy(messages = s.messages.map {
                                if (it.id == assistantId) it.copy(text = it.text + piece) else it
                            })
                        }
                    }
                }
                if (assistantId == -1L) error("模型没有返回任何内容")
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
