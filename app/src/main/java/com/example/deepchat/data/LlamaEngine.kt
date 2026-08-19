package com.example.deepchat.data

import android.content.Context
import android.util.Log
import kotlinx.coroutines.Dispatchers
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

    override fun streamChat(history: List<ChatMessage>): Flow<String> = callbackFlow {
        pending = ByteArray(0)   // 上一次被中途停掉的生成可能留了半个汉字，清掉
        // 1) 加载（首次几秒，之后同款直接复用）
        if (!LlamaBridge.nativeLoadModel(modelPath, N_CTX, threads())) {
            close(IllegalStateException("本地模型加载失败：文件可能不完整，重新 push 一次 $modelPath"))
            return@callbackFlow
        }

        // 2) 拼 Qwen 的 ChatML 提示词——模板留在 Kotlin 侧，看得见改得动
        val prompt = buildPrompt(history)

        // 3) 阻塞生成 + 逐 token 回调。native 在本协程线程上跑，
        //    trySend 进 channel，收集端并行取——流式效果由此而来
        val finishedNaturally = LlamaBridge.generate(prompt) { bytes ->
            if (isClosedForSend) return@generate false   // 协程取消了：让 native 立刻停
            val (text, rest) = decodeUtf8Prefix(pending + bytes)
            pending = rest
            if (text.isNotEmpty()) trySend(text)
            true
        }
        if (finishedNaturally) close() else close(CancellationInterruption)
        awaitClose { }
    }.flowOn(Dispatchers.Default)

    /** 上一个 token 没解完的 UTF-8 尾巴（汉字被切成两半时的前半截） */
    private var pending = ByteArray(0)

    private fun threads() = Runtime.getRuntime().availableProcessors().coerceIn(2, 6)

    private fun buildPrompt(history: List<ChatMessage>): String = buildString {
        append("<|im_start|>system\n你是 DeepChat 的内置助手，用中文简洁回答。<|im_end|>\n")
        for (m in history) {
            append(if (m.role == Role.USER) "<|im_start|>user\n" else "<|im_start|>assistant\n")
            append(m.text).append("<|im_end|>\n")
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
        private const val N_CTX = 4096            // 上下文窗口；KV 缓存约百来 MB
        private const val MIN_MODEL_BYTES = 100L * 1024 * 1024   // 少于 100MB 视为没推到位

        private object CancellationInterruption : RuntimeException("已停止") {
            // 停止按钮触发的中断不该进错误横幅
        }
    }
}
