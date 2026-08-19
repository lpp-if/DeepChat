package com.example.deepchat.data

/**
 * JNI 声明：方法名和 cpp/llama-jni.cpp 里的 Java_com_example_deepchat_data_LlamaBridge_* 一一对应。
 * loadLibrary("llamajni") 会顺带装上它依赖的 llama/ggml 和 c++_shared。
 */
object LlamaBridge {
    init {
        System.loadLibrary("llamajni")
    }

    /** 每个 token 回调一片"原始字节"——可能是半个汉字，解码攒在 LlamaEngine 里做。
     *  返回 false 表示"别生成了"（协程已取消），native 循环立刻停。 */
    fun interface TokenCallback {
        fun onToken(bytes: ByteArray): Boolean
    }

    /** 加载模型（同款已加载则秒回）。成功返回 true。 */
    external fun nativeLoadModel(path: String, nCtx: Int, nThreads: Int): Boolean

    external fun nativeIsLoaded(): Boolean
    external fun nativeFree()

    /** 阻塞式逐 token 生成，片段经 callback 送出；正常返回=自然结束 */
    external fun nativeGenerate(prompt: String, callback: TokenCallback)

    fun generate(prompt: String, onToken: (ByteArray) -> Boolean): Boolean {
        var ok = true
        nativeGenerate(prompt, TokenCallback { bytes -> if (!onToken(bytes)) { ok = false; false } else true })
        return ok
    }
}
