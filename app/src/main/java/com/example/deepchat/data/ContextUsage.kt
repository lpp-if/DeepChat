package com.example.deepchat.data

/**
 * 上下文占用估算（输入卡发送键旁的小圆环，对照 DSH 的上下文弹窗）。
 * 纯 Kotlin 无 Android 依赖，JVM 单测直接跑。
 *
 * 为什么是"估算"而不是精确值：只有云端每轮回传的 prompt_tokens 是准的，
 * 但它给不出"系统提示词/工具/对话消息"三段的拆分；这里统一按字符数粗算，
 * 展示时全部带 ~ 前缀，诚实标注这是估计值。
 */
object ContextUsage {

    /**
     * 粗算 token：中文等全角字符按 1 字 1 token，其余按 4 字符 1 token 向上取整。
     * 对主流分词器（DeepSeek/Qwen/GLM）这个启发式误差通常在 ±30% 内，
     * 判断"上下文还剩多少"足够用了。
     */
    fun estimateTokens(text: String): Int {
        if (text.isEmpty()) return 0
        var wide = 0
        for (ch in text) {
            val c = ch.code
            // CJK 统一表意文字、CJK 符号标点、全角形式、CJK 扩展 A
            if (c in 0x4E00..0x9FFF || c in 0x3000..0x303F || c in 0xFF00..0xFFEF || c in 0x3400..0x4DBF) wide++
        }
        val narrow = text.length - wide
        return wide + (narrow + 3) / 4
    }

    /** 上下文三段拆分（DSH 弹窗的三行彩色圆点） */
    data class Breakdown(
        val systemTokens: Int,
        val toolsTokens: Int,
        val messagesTokens: Int,
        /** 该模型的上下文窗口（token），ProviderConfig.contextWindow */
        val windowTokens: Int,
    ) {
        val totalTokens: Int get() = systemTokens + toolsTokens + messagesTokens

        /** 占用比例 0..1，超过窗口封顶 1（圆环画满即可，不转圈） */
        val usedFraction: Float
            get() = if (windowTokens <= 0) 0f else (totalTokens.toFloat() / windowTokens).coerceIn(0f, 1f)
    }

    /**
     * 汇总当前会话的占用。入参要和真正发给引擎的内容一致：
     * 系统提示词/工具说明书按模式给（纯对话模式两段都是空串），消息带最近 20 条上限。
     */
    fun compute(
        systemPrompt: String,
        toolsJson: String,
        messages: List<ChatMessage>,
        windowTokens: Int,
    ) = Breakdown(
        systemTokens = estimateTokens(systemPrompt),
        toolsTokens = estimateTokens(toolsJson),
        // 工具消息的结果正文也算对话内容（本地模板里它以 "工具名 → 结果" 进提示词）
        messagesTokens = messages.sumOf { m -> estimateTokens(m.text + (m.toolResult ?: "")) },
        windowTokens = windowTokens,
    )

    /**
     * 按 token 预算从最新往回取历史。
     *
     * 为什么不用"最近 N 条"：滑动窗口每轮丢一条最老消息，请求前缀每轮都变，
     * DeepSeek 这类提示词缓存永远打不中（成本直接翻十倍）。按预算取，
     * 预算内一条不丢——前缀稳定，缓存命中；只有会话真超预算才从最老一端丢。
     * 最新一条永远保留：代理必须看得到当前指令。
     */
    fun historyWithinBudget(messages: List<ChatMessage>, maxTokens: Int): List<ChatMessage> {
        if (messages.isEmpty()) return messages
        var used = 0
        var start = messages.size
        while (start > 0) {
            val m = messages[start - 1]
            val cost = estimateTokens(m.text + (m.toolResult ?: ""))
            if (used + cost > maxTokens && start < messages.size) break
            used += cost
            start--
        }
        return messages.subList(start, messages.size).toList()
    }

    /**
     * token 数 → 人话："980" "~1.6K" "~58.7K" "~118K" "~6.4M"。
     * approximate=true 加 ~ 前缀（估算值）；真实账单（usage）传 false。
     */
    fun formatTokens(tokens: Int, approximate: Boolean = true): String {
        // 0 是精确的"空"，不该显示成 "~0"
        val prefix = if (approximate && tokens > 0) "~" else ""
        return when {
            tokens < 1000 -> "$prefix$tokens"
            tokens < 1_000_000 -> {
                val k = tokens / 1000.0
                val text = if (k >= 100) k.toInt().toString() else "%.1f".format(k).removeSuffix(".0")
                "${prefix}${text}K"
            }
            else -> "${prefix}%.1f".format(tokens / 1_000_000.0).removeSuffix(".0") + "M"
        }
    }
}
