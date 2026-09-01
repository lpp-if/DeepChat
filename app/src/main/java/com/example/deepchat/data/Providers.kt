package com.example.deepchat.data

/**
 * 供应商档案：连哪家 API、用什么模型、拿什么钥匙。
 * 阶段一升级版：App 不再绑死 DeepSeek，任何 OpenAI 兼容平台都能接。
 *
 * @param id      稳定标识（存偏好用，改名不影响）
 * @param label   显示名
 * @param baseUrl 形如 "https://api.deepseek.com/"，末尾带不带 / 都行，代码会归一
 * @param model   模型名，形如 "deepseek-chat" / "glm-4-flash" / "mimo-v2.5-pro"
 * @param apiKey  sk- 开头的密钥，只存在本机 SharedPreferences，不上传
 * @param thinkingMode 思考开关：null=跟随默认不传参；"on"=强制开；"off"=关。
 *                     只对认 thinking.type 参数的平台有意义（GLM/MiMo 实测有效）
 */
data class ProviderConfig(
    val id: String,
    val label: String,
    val baseUrl: String,
    val model: String,
    val apiKey: String = "",
    val thinkingMode: String? = null,
    /** 上下文窗口（token），输入卡旁的上下文占用圆环用。只是展示估算的分母，不参与请求 */
    val contextWindow: Int = 128_000,
) {
    /** 归一后的思考档位（低/高/最高）。兼容旧值：on→high、off→low；null 跟随平台默认 */
    val effectiveThinking: String?
        get() = when (thinkingMode) {
            "low", "high", "max" -> thinkingMode
            "on" -> "high"
            "off" -> "low"
            else -> null
        }
}

/**
 * 预置供应商清单——三家都是 OpenAI 兼容格式，SSE 解析层完全复用。
 * 新增一家 = 在这里加一行，界面上自动出现。
 */
object Presets {
    val DEEPSEEK = ProviderConfig(
        id = "deepseek",
        label = "DeepSeek",
        baseUrl = "https://api.deepseek.com/",
        model = "deepseek-chat",
    )
    val GLM = ProviderConfig(
        id = "glm",
        label = "智谱 GLM",
        baseUrl = "https://open.bigmodel.cn/api/paas/v4/",
        model = "glm-4-flash",   // flash 档便宜/有免费额度，具体以平台价格页为准
    )
    /**
     * 小米 MiMo 开放平台。模型名带 "v"（mimo-v2.5-pro，不是 mimo-2.5-pro，
     * 写错会报 Unsupported model）。thinking.type 参数实测有效：
     * 关思考能把 7.6s 的回复压到 1.7s。
     */
    val MIMO = ProviderConfig(
        id = "mimo",
        label = "小米 MiMo",
        baseUrl = "https://token-plan-cn.xiaomimimo.com/v1/",
        model = "mimo-v2.5-pro",
        contextWindow = 1_000_000,   // MiMo 官方标称 1M 上下文
    )
    val CUSTOM = ProviderConfig(
        id = "custom",
        label = "自定义（OpenAI 兼容）",
        baseUrl = "",
        model = "",
    )

    /**
     * 阶段二·第一站：连电脑上跑的 Ollama，模型在电脑、界面在手机。
     * 127.0.0.1 是手机自己的回环地址——adb reverse 把它转发到电脑的 11434 端口。
     * Ollama 不校验 Key，但 App 的"没配 Key 就提醒"逻辑要求非空，所以填个占位值。
     */
    val LOCAL_OLLAMA = ProviderConfig(
        id = "local_ollama",
        label = "本地模型（电脑 Ollama）",
        baseUrl = "http://127.0.0.1:11434/v1/",
        model = "qwen2.5:1.5b",
        apiKey = "local",
        contextWindow = 8192,   // Ollama 默认窗口偏小；模型自定义了 num_ctx 时这里偏保守
    )

    /**
     * 阶段二·终点站：llama.cpp 在手机里直接推理，飞行模式可用。
     * baseUrl 不走网络仅占位；模型文件由 adb push 放进 App 外部目录（见 LlamaEngine）。
     */
    val LOCAL_ONDEVICE = ProviderConfig(
        id = "local_ondevice",
        label = "本地模型（手机内嵌·离线）",
        baseUrl = "local",
        model = "qwen2.5-1.5b-instruct-q4_k_m.gguf",
        apiKey = "local",
        contextWindow = LlamaEngine.N_CTX,
    )

    fun all(defaultDeepSeekKey: String): List<ProviderConfig> = listOf(
        DEEPSEEK.copy(apiKey = defaultDeepSeekKey),
        GLM,
        MIMO,
        CUSTOM,
        LOCAL_OLLAMA,
        LOCAL_ONDEVICE,
    )
}
