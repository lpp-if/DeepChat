package com.example.deepchat.data

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import java.util.concurrent.TimeUnit

/** 统一日志标签：电脑上 adb logcat -s DeepChat 一条命令就能只看本 App 的日志 */
private const val TAG = "DeepChat"

/** 带工具时的系统人设：把"必须动手、别光说"讲清楚，各家大模型都更稳 */
const val AGENT_SYSTEM_PROMPT =
    "你是手机上的 AI 助手 DeepChat。你可以调用提供的工具直接在手机上执行操作。" +
        "用户请求设闹钟、读写文件等操作时，必须调用对应工具而不是只口头描述；" +
        "工具结果返回后，用一句简短的中文向用户确认。"

/**
 * 云端聊天仓库：对外只暴露一个 streamChat()，界面层完全不需要知道 HTTP 细节。
 * 实现 ChatEngine 接口——和本地引擎（LlamaEngine）可互换，ViewModel 不感知差别。
 * 任何 OpenAI 兼容平台（DeepSeek / GLM / MiMo / Ollama）都走同一条 SSE 流水线。
 */
class ChatRepository(private val config: ProviderConfig) : ChatEngine {

    /** Key 没配置时不发请求，由界面在"要发消息的那一刻"提示 */
    override val ready: Boolean = config.apiKey.isNotBlank()

    private val gson = com.google.gson.Gson()

    private val api = Retrofit.Builder()
        .baseUrl(normalize(config.baseUrl))
        .client(sharedOkHttp)
        .addConverterFactory(GsonConverterFactory.create())
        .build()
        .create(DeepSeekApi::class.java)

    /** Retrofit 要求 baseUrl 以 / 结尾，用户手填的地址带不带都兼容 */
    private fun normalize(url: String): String =
        if (url.endsWith("/")) url else "$url/"

    /**
     * 流式返回事件：普通文字走 Token，模型决定调工具时走 ToolCall。
     * 断网 / 超时 / Key 失效等异常会原样抛出，由调用方（ViewModel）统一翻译成提示。
     */
    override fun streamChat(
        history: List<ChatMessage>,
        tools: List<ApiTool>,
    ): Flow<StreamEvent> = flow {
        Log.d(TAG, "请求 ${config.label} (${config.model})，携带历史 ${history.size} 条，工具 ${tools.size} 个")
        val request = ChatRequest(
            model = config.model,
            messages = buildApiMessages(history, withTools = tools.isNotEmpty()),
            tools = tools.ifEmpty { null },
            tool_choice = if (tools.isEmpty()) null else "auto",
            // 思考三档（DSH 的 低/高/最高）：低=关思考秒回；高=开思考；最高=开思考+拉满推理档。
            // 只在用户明确选了档位时传参（GLM/MiMo 实测有效；乱发给别家可能被拒）
            thinking = when (config.effectiveThinking) {
                "low" -> ThinkingConfig("disabled")
                "high", "max" -> ThinkingConfig("enabled")
                else -> null
            },
            reasoning_effort = if (config.effectiveThinking == "max") "high" else null,
        )

        api.chatCompletions(request, "Bearer ${config.apiKey}").use { body ->
            val source = body.source()
            // 工具调用分片按 index 累积：id/name 先到，arguments 切成多片陆续到
            data class PendingCall(var id: String, var name: String, val args: StringBuilder)

            val pending = LinkedHashMap<Int, PendingCall>()
            var usage: ApiUsage? = null
            while (true) {
                currentCoroutineContext().ensureActive()   // 协程被取消时立刻停下，不硬读
                val line = source.readUtf8Line() ?: break  // 读到 null 说明服务器关流了
                if (!line.startsWith("data:")) continue    // 跳过空行、注释行
                val payload = line.removePrefix("data:").trim()
                if (payload.isEmpty()) continue
                if (payload == "[DONE]") {                 // 流结束标记（各家通用）
                    Log.d(TAG, "流正常结束")
                    break
                }
                val chunk = runCatching { gson.fromJson(payload, ChatChunk::class.java) }
                    .getOrNull() ?: continue               // 偶发异常行直接跳过，不崩
                // 用量在最后一片（choices 为空），必须先于 choices 判空取，否则永远丢
                chunk.usage?.let { usage = it }
                val choice = chunk.choices?.firstOrNull() ?: continue
                val delta = choice.delta ?: continue
                delta.reasoning_content?.let { if (it.isNotEmpty()) emit(StreamEvent.Thinking(it)) }
                delta.content?.let { if (it.isNotEmpty()) emit(StreamEvent.Token(it)) }
                delta.tool_calls?.forEach { tc ->
                    val idx = tc.index ?: 0
                    val p = pending.getOrPut(idx) { PendingCall(tc.id ?: "call_$idx", "", StringBuilder()) }
                    tc.id?.let { p.id = it }
                    tc.function?.name?.let { p.name += it }
                    tc.function?.arguments?.let { p.args.append(it) }
                }
            }
            // 分片收齐后再统一放行（顺序上工具调用总在文字之后，不抢跑）
            pending.values.forEach { p ->
                Log.d(TAG, "模型请求调用工具：${p.name}(${p.args})")
                emit(StreamEvent.ToolCall(p.name, p.args.toString()))
            }
            // 一轮的 token 账单最后结：没拿到（部分平台不发）就发 null，界面按"未知"处理
            emit(StreamEvent.RoundStats(usage?.let {
                // 缓存命中：DeepSeek 给专用字段；OpenAI 系平台只有 cached_tokens，
                // 未命中 = prompt 总量减命中（缓存的意义就是把 prompt 分成"便宜的命中的+全价的未命中的"）
                val hit = it.prompt_cache_hit_tokens ?: it.prompt_tokens_details?.cached_tokens
                val miss = it.prompt_cache_miss_tokens
                    ?: hit?.let { h -> it.prompt_tokens?.let { p -> p - h } }
                TokenUsage(
                    inputTokens = it.prompt_tokens ?: 0,
                    outputTokens = it.completion_tokens ?: 0,
                    thinkingTokens = it.completion_tokens_details?.reasoning_tokens ?: 0,
                    cacheHitTokens = hit,
                    cacheMissTokens = miss,
                )
            }))
        }
    }.flowOn(Dispatchers.IO)

    /**
     * 聊天记录 → API 消息。TOOL 角色的本地消息要展开成 OpenAI 协议的两条：
     * assistant(tool_calls) + tool(结果)，下一轮模型才能"看到"自己调过什么、结果如何。
     */
    private fun buildApiMessages(history: List<ChatMessage>, withTools: Boolean): List<ApiMessage> {
        val out = mutableListOf<ApiMessage>()
        if (withTools) out += ApiMessage(role = "system", content = AGENT_SYSTEM_PROMPT)
        for (m in history) {
            when (m.role) {
                Role.USER -> out += ApiMessage(role = "user", content = m.text)
                Role.ASSISTANT -> out += ApiMessage(role = "assistant", content = m.text)
                Role.TOOL -> {
                    val callId = "call_${m.id}"
                    out += ApiMessage(
                        role = "assistant",
                        tool_calls = listOf(ApiToolCall(
                            id = callId,
                            function = ApiToolCallFunction(m.toolName ?: "", m.toolArgs ?: "{}"),
                        )),
                    )
                    out += ApiMessage(
                        role = "tool",
                        // 云端长上下文不截断（模型要看全貌，前缀稳定也喂缓存）；
                        // 只留一根保险丝：单条结果大得离谱时首尾保留，防手滑拖垮请求
                        content = ContextClip.headTail(m.toolResult ?: "", TOOL_RESULT_FUSE_CHARS),
                        tool_call_id = callId,
                    )
                }
            }
        }
        return out
    }

    companion object {
        /** 云端单条工具结果的保险丝（字符）。正常结果原样进，超十万字才动刀 */
        private const val TOOL_RESULT_FUSE_CHARS = 100_000

        /** 进程级共享一个 OkHttpClient：连接池/线程池只有一套，换供应商不再各建一套等 GC。
         *  插件执行器也搭这一套（PluginRegistry.execute），全 App 出网就这一个口子 */
        val sharedOkHttp = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)   // 流式回复会持续较久，读超时要放宽
            .build()
    }
}
