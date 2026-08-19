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

/**
 * 云端聊天仓库：对外只暴露一个 streamChat()，界面层完全不需要知道 HTTP 细节。
 * 实现 ChatEngine 接口——和本地引擎（LlamaEngine）可互换，ViewModel 不感知差别。
 * 任何 OpenAI 兼容平台（DeepSeek / GLM / MiMo / Ollama）都走同一条 SSE 流水线。
 */
class ChatRepository(private val config: ProviderConfig) : ChatEngine {

    /** Key 没配置时不发请求，由界面在"要发消息的那一刻"提示 */
    override val ready: Boolean = config.apiKey.isNotBlank()

    private val gson = com.google.gson.Gson()

    private val okHttp = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)   // 流式回复会持续较久，读超时要放宽
        .build()

    private val api = Retrofit.Builder()
        .baseUrl(normalize(config.baseUrl))
        .client(okHttp)
        .addConverterFactory(GsonConverterFactory.create())
        .build()
        .create(DeepSeekApi::class.java)

    /** Retrofit 要求 baseUrl 以 / 结尾，用户手填的地址带不带都兼容 */
    private fun normalize(url: String): String =
        if (url.endsWith("/")) url else "$url/"

    /**
     * 把最近的历史发过去，流式地吐出模型新增的文字片段。
     * 断网 / 超时 / Key 失效等异常会原样抛出，由调用方（ViewModel）统一翻译成提示。
     */
    override fun streamChat(history: List<ChatMessage>): Flow<String> = flow {
        Log.d(TAG, "请求 ${config.label} (${config.model})，携带历史 ${history.size} 条")
        val request = ChatRequest(
            model = config.model,
            messages = history.map {
                ApiMessage(
                    role = if (it.role == Role.USER) "user" else "assistant",
                    content = it.text,
                )
            }
        )

        api.chatCompletions(request, "Bearer ${config.apiKey}").use { body ->
            val source = body.source()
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
                val piece = chunk.choices?.firstOrNull()?.delta?.content
                if (!piece.isNullOrEmpty()) emit(piece)
            }
        }
    }.flowOn(Dispatchers.IO)
}
