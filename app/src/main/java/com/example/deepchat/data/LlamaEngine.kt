package com.example.deepchat.data

import android.content.Context
import android.util.Log
import com.google.gson.Gson
import com.google.gson.JsonObject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.ProducerScope
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flowOn
import java.io.File

private const val TAG = "DeepChat"

/**
 * 手机内嵌推理引擎：llama.cpp 加载 GGUF，飞行模式也能聊。
 * 和 ChatRepository 实现同一个 ChatEngine 接口——ViewModel 只是"换了个引擎对象"。
 *
 * 阶段三：本地模型没有 API 级 tools 字段可走，走的是 Qwen 官方的文本协议——
 *   发：把工具说明书塞进 system 提示词
 *   收：在 token 流里实时识别 <tool_call>...</tool_call> 标记
 * 识别到完整工具调用就停止本轮生成（stop 由 App 做，不让模型继续自言自语）。
 *
 * 模型文件放 App 外部私有目录（adb 能直接 push 进去，不用 root）：
 *   /sdcard/Android/data/com.example.deepchat/files/qwen2.5-1.5b-instruct-q4_k_m.gguf
 */
class LlamaEngine(private val context: Context) : ChatEngine {

    private val modelFile: File
        get() = File(context.getExternalFilesDir(null), MODEL_NAME)

    /** ready = 模型文件已推到位。加载是懒的：首次发消息才真正载入内存 */
    override val ready: Boolean
        get() = modelFile.length() > MIN_MODEL_BYTES

    /** 给设置页/欢迎语展示的完整落位路径 */
    val modelPath: String
        get() = modelFile.absolutePath

    /** 上一个 token 没解完的 UTF-8 尾巴（汉字被切成两半时的前半截） */
    private var pending = ByteArray(0)

    /** 文本扫描缓冲：攒着还没判定是不是标记（<think> / <tool_call>）的文字 */
    private var scanBuf = ""

    /** 是否正处于 <think>…</think> 思考段里（R1 蒸馏模型会输出这对标签） */
    private var inThink = false

    /** 本轮生成是否因识别到工具调用而主动停止 */
    private var stoppedByToolCall = false

    private val gson = Gson()

    override fun streamChat(
        history: List<ChatMessage>,
        tools: List<ApiTool>,
    ): Flow<StreamEvent> = callbackFlow {
        pending = ByteArray(0)      // 上一次被中途停掉的生成可能留了半个汉字，清掉
        scanBuf = ""
        inThink = false
        stoppedByToolCall = false

        // 1) 加载（首次几秒，之后同款直接复用）
        if (!LlamaBridge.nativeLoadModel(modelPath, N_CTX, threads())) {
            close(IllegalStateException("本地模型加载失败：文件可能不完整，重新 push 一次 $modelPath"))
            return@callbackFlow
        }

        // 2) 拼 Qwen 的 ChatML 提示词——模板留在 Kotlin 侧，看得见改得动
        val prompt = buildPrompt(history, tools)

        // 3) 阻塞生成 + 逐 token 回调。native 在本协程线程上跑，
        //    trySend 进 channel，收集端并行取——流式效果由此而来
        val finishedNaturally = LlamaBridge.generate(prompt) { bytes ->
            if (isClosedForSend) return@generate false   // 协程取消了：让 native 立刻停
            val (text, rest) = decodeUtf8Prefix(pending + bytes)
            pending = rest
            if (text.isNotEmpty()) onText(text) else true
        }
        flushTail()   // 生成结束时缓冲里可能还有没放行的残字
        if (finishedNaturally || stoppedByToolCall) close() else close(CancellationInterruption)
        awaitClose { }
    }.flowOn(Dispatchers.Default)

    /**
     * 文本流状态机（双模式）：
     *   正常态 —— 放行正文，盯着 <think>（进思考态）和 <tool_call>（发事件并停机）
     *   思考态 —— 放行思考片段（Thinking 事件），盯着 </think>（回正常态）
     * 标记可能被切成任意碎块到达（"<tool_" 和 "_call>" 分在两个 token 里），所以必须缓冲判定。
     * 挂在 ProducerScope 上是为了拿 trySend——只有 flow 作用域里才有这个发送通道。
     */
    private fun ProducerScope<StreamEvent>.onText(text: String): Boolean {
        scanBuf += text
        while (true) {
            if (inThink) {
                val close = scanBuf.indexOf(THINK_CLOSE)
                if (close < 0) {
                    // 结束标记还没到：放行确定安全的部分，末尾"疑似半个标记"扣住
                    val hold = holdLen(scanBuf, listOf(THINK_CLOSE))
                    val emitLen = scanBuf.length - hold
                    if (emitLen > 0) {
                        trySend(StreamEvent.Thinking(scanBuf.substring(0, emitLen)))
                        scanBuf = scanBuf.substring(emitLen)
                    }
                    return true
                }
                if (close > 0) trySend(StreamEvent.Thinking(scanBuf.substring(0, close)))
                scanBuf = scanBuf.substring(close + THINK_CLOSE.length)
                inThink = false
                continue
            }

            // 正常态：找最先出现的起始标记
            val openThink = scanBuf.indexOf(THINK_OPEN)
            val openTool = scanBuf.indexOf(TOOL_OPEN)
            val first = listOf(openThink, openTool).filter { it >= 0 }.minOrNull()
            if (first == null) {
                // 没有起始标记：放行全部，但末尾"疑似半个标记"的部分扣住等下一个 token
                val hold = holdLen(scanBuf, listOf(THINK_OPEN, TOOL_OPEN))
                val emitLen = scanBuf.length - hold
                if (emitLen > 0) {
                    trySend(StreamEvent.Token(scanBuf.substring(0, emitLen)))
                    scanBuf = scanBuf.substring(emitLen)
                }
                return true
            }
            // 起始标记前的正常文字先放行
            if (first > 0) trySend(StreamEvent.Token(scanBuf.substring(0, first)))

            if (scanBuf.startsWith(THINK_OPEN, first)) {
                scanBuf = scanBuf.substring(first + THINK_OPEN.length)
                inThink = true
                continue
            }

            // <tool_call> 分支：等结束标记齐了再解析
            val close = scanBuf.indexOf(TOOL_CLOSE, first + TOOL_OPEN.length)
            if (close < 0) {
                // 结束标记还没到：从起始标记开始留在缓冲里等下半段
                scanBuf = scanBuf.substring(first)
                return true
            }
            val json = scanBuf.substring(first + TOOL_OPEN.length, close).trim()
            scanBuf = scanBuf.substring(close + TOOL_CLOSE.length)
            val parsed = parseToolCall(json)
            if (parsed != null) {
                Log.d(TAG, "本地模型请求调用工具：${parsed.name}(${parsed.arguments})")
                stoppedByToolCall = true
                trySend(parsed)
                return false   // 停止生成：执行工具、喂结果是下一轮的事
            }
            // JSON 解析失败（模型格式写坏了）：当普通文字放出去——这正是误判率统计的素材
            trySend(StreamEvent.Token("$TOOL_OPEN$json$TOOL_CLOSE"))
        }
    }

    /** 结束标记永远没等到（生成到头了）：缓冲里剩什么放什么（在思考段里就当思考放） */
    private fun ProducerScope<StreamEvent>.flushTail() {
        if (scanBuf.isNotEmpty()) {
            trySend(if (inThink) StreamEvent.Thinking(scanBuf) else StreamEvent.Token(scanBuf))
            scanBuf = ""
        }
    }

    /**
     * 末尾最多扣住这么长的"标记前缀"：完整标记上面已经查过，
     * 这里只处理被切碎的尾巴（如 "…</thi" 可能是 </think> 的前半截）。
     */
    private fun holdLen(s: String, tags: List<String>): Int {
        val maxLen = tags.maxOf { it.length } - 1
        for (k in minOf(s.length, maxLen) downTo 1) {
            val suffix = s.substring(s.length - k)
            if (tags.any { it.startsWith(suffix) }) return k
        }
        return 0
    }

    /** 模型输出的 JSON → ToolCall。格式坏了返回 null（交给上层当普通文字处理） */
    private fun parseToolCall(json: String): StreamEvent.ToolCall? {
        val obj = runCatching { gson.fromJson(json, JsonObject::class.java) }.getOrNull() ?: return null
        val name = obj.get("name")?.takeIf { !it.isJsonNull }?.asString ?: return null
        val args = obj.get("arguments") ?: obj.get("parameters")
        val argsStr = when {
            args == null || args.isJsonNull -> "{}"
            args.isJsonObject -> args.toString()
            args.isJsonPrimitive && args.asString.trim().startsWith("{") -> args.asString
            else -> "{}"
        }
        return StreamEvent.ToolCall(name, argsStr)
    }

    private fun threads() = Runtime.getRuntime().availableProcessors().coerceIn(2, 6)

    private fun buildPrompt(history: List<ChatMessage>, tools: List<ApiTool>): String = buildString {
        append("<|im_start|>system\n$SYSTEM_LINE")
        if (tools.isNotEmpty()) {
            append("\n\n你可以调用以下工具（JSON 规格）：\n")
            append(ToolRegistry.specsJson())
            append("\n需要调用工具时，必须严格按此格式输出，不要附加多余解释：\n")
            append("<tool_call>\n{\"name\": \"工具名\", \"arguments\": {\"参数名\": 值}}\n</tool_call>")
        }
        append("<|im_end|>\n")
        for (m in history) {
            when (m.role) {
                Role.USER ->
                    append("<|im_start|>user\n").append(m.text).append("<|im_end|>\n")
                Role.ASSISTANT ->
                    append("<|im_start|>assistant\n").append(m.text).append("<|im_end|>\n")
                // Qwen 官方模板：工具结果以 user 身份、包在 <tool_response> 里回喂。
                // 本地 4K 窗口金贵：单条结果超预算就首尾保留（云端仓库不在此限，见 ContextClip 注释）
                Role.TOOL ->
                    append("<|im_start|>user\n<tool_response>\n")
                        .append(m.toolName).append(" → ")
                        .append(ContextClip.headTail(m.toolResult ?: "", LOCAL_TOOL_RESULT_CHARS))
                        .append("\n</tool_response><|im_end|>\n")
            }
        }
        append("<|im_start|>assistant\n")
    }

    /** 只解码"完整的 UTF-8 前缀"，残缺尾巴留到下一个 token 拼上再解 */
    private fun decodeUtf8Prefix(bytes: ByteArray): Pair<String, ByteArray> {
        var i = 0
        while (i < bytes.size) {
            val b = bytes[i].toInt() and 0xFF
            val len = when {
                b < 0x80 -> 1
                b shr 5 == 0b110 -> 2
                b shr 4 == 0b1110 -> 3
                b shr 3 == 0b11110 -> 4
                else -> 1
            }
            if (i + len > bytes.size) break   // 尾巴不完整
            i += len
        }
        return String(bytes, 0, i, Charsets.UTF_8) to bytes.copyOfRange(i, bytes.size)
    }

    companion object {
        const val MODEL_NAME = "qwen2.5-1.5b-instruct-q4_k_m.gguf"

        /** 本地版人设（云端对应 ChatRepository.AGENT_SYSTEM_PROMPT）。抽成常量：上下文占用估算也要算它 */
        const val SYSTEM_LINE = "你是 DeepChat 的内置助手，用中文简洁回答。"
        const val N_CTX = 4096            // 上下文窗口；KV 缓存约百来 MB。Providers 的圆环分母也用它

        /** 本地单条工具结果的提示词预算（字符）。系统+说明书+20 条历史+生成都要从 4K 里分 */
        private const val LOCAL_TOOL_RESULT_CHARS = 1200
        private const val MIN_MODEL_BYTES = 100L * 1024 * 1024   // 少于 100MB 视为没推到位
        private const val TOOL_OPEN = "<tool_call>"
        private const val TOOL_CLOSE = "</tool_call>"
        private const val THINK_OPEN = "<think>"
        private const val THINK_CLOSE = "</think>"

        private object CancellationInterruption : RuntimeException("已停止") {
            // 停止按钮触发的中断不该进错误横幅
        }
    }
}
