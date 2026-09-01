package com.example.deepchat.data

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 上下文占用估算的纯逻辑测试（输入卡旁的小圆环，对照 DSH 的上下文弹窗）。
 * 估算永远带 ~ 前缀展示——测试锚定的是"数量级正确 + 格式稳定"，不是分词器精度。
 */
class ContextUsageTest {

    /* ---------- estimateTokens：中文 1 字 1 token，其余 4 字符 1 token ---------- */

    @Test
    fun `空文本算 0`() {
        assertEquals(0, ContextUsage.estimateTokens(""))
    }

    @Test
    fun `纯中文按 1 字 1 token`() {
        assertEquals(4, ContextUsage.estimateTokens("设置闹钟"))
    }

    @Test
    fun `纯英文按 4 字符 1 token 向上取整`() {
        // 11 个字符 → (11+3)/4 = 3
        assertEquals(3, ContextUsage.estimateTokens("hello world"))
    }

    @Test
    fun `中英混排两段各算各的`() {
        // 2 个中文 + 5 个英文/空格 → 2 + (5+3)/4 = 4
        assertEquals(4, ContextUsage.estimateTokens("你好 hello"))
    }

    /* ---------- compute：系统提示词 + 工具说明书 + 对话消息 三段求和 ---------- */

    private fun msg(
        role: Role,
        text: String,
        toolResult: String? = null,
    ) = ChatMessage(id = 1L, role = role, text = text, toolResult = toolResult)

    @Test
    fun `三段 breakdown 求和与占比`() {
        val b = ContextUsage.compute(
            systemPrompt = "系统提示词",   // 5 tok
            toolsJson = "{\"a\":1}",       // 7 个 ASCII → (7+3)/4 = 2 tok
            messages = listOf(
                msg(Role.USER, "你好"),                      // 2
                msg(Role.TOOL, "", toolResult = "结果四个字"), // 5
            ),
            windowTokens = 1000,
        )
        assertEquals(5, b.systemTokens)
        assertEquals(2, b.toolsTokens)
        assertEquals(7, b.messagesTokens)
        assertEquals(14, b.totalTokens)
        assertEquals(0.014f, b.usedFraction, 0.0001f)
    }

    @Test
    fun `占用超过窗口时占比封顶 1`() {
        // "系统" = 2 tok，窗口只给 1 → 2.0 封顶成 1
        val b = ContextUsage.compute("系统", "", emptyList(), windowTokens = 1)
        assertEquals(1f, b.usedFraction, 0.0001f)
    }

    /* ---------- formatTokens：DSH 风格 980 / ~1.6K / ~118K / ~6.4M ---------- */

    @Test
    fun `小数字直接显示，估算值同样带波浪号`() {
        assertEquals("0", ContextUsage.formatTokens(0))
        assertEquals("~980", ContextUsage.formatTokens(980))
    }

    @Test
    fun `千位带 K 一位小数去尾零`() {
        assertEquals("~1.6K", ContextUsage.formatTokens(1600))
        assertEquals("~58.7K", ContextUsage.formatTokens(58_700))
        assertEquals("~118K", ContextUsage.formatTokens(118_000))
        assertEquals("~1M", ContextUsage.formatTokens(1_000_000))
        assertEquals("~6.4M", ContextUsage.formatTokens(6_400_000))
    }

    @Test
    fun `真实数字不带波浪号`() {
        assertEquals("1.6K", ContextUsage.formatTokens(1600, approximate = false))
        assertEquals("118K", ContextUsage.formatTokens(118_000, approximate = false))
        assertEquals("980", ContextUsage.formatTokens(980, approximate = false))
    }

    /* ---------- historyWithinBudget：预算内一条不丢（保缓存前缀），超预算从最老端丢 ---------- */

    private fun userMsg(text: String) = ChatMessage(id = 0L, role = Role.USER, text = text)

    @Test
    fun `预算够时装下全部历史`() {
        val all = listOf(userMsg("一"), userMsg("二"), userMsg("三"))
        assertEquals(all, ContextUsage.historyWithinBudget(all, 100))
    }

    @Test
    fun `超预算时丢最老的一条`() {
        val all = listOf(userMsg("最老"), userMsg("中间"), userMsg("最新"))
        val kept = ContextUsage.historyWithinBudget(all, 5)
        assertEquals(listOf("中间", "最新"), kept.map { it.text })
    }

    @Test
    fun `最新一条永远保留哪怕自己就超预算`() {
        val big = userMsg("甲".repeat(100))
        val kept = ContextUsage.historyWithinBudget(listOf(userMsg("旧"), big), 10)
        assertEquals(listOf(big), kept)
    }

    @Test
    fun `空历史安全`() {
        assertEquals(0, ContextUsage.historyWithinBudget(emptyList(), 100).size)
    }

    @Test
    fun `工具消息的结果正文也计入预算`() {
        val toolMsg = ChatMessage(id = 1L, role = Role.TOOL, text = "", toolResult = "字".repeat(20))
        val kept = ContextUsage.historyWithinBudget(listOf(userMsg("旧"), toolMsg, userMsg("新")), 21)
        // 工具结果 20 tok + "新" 1 tok = 21 恰好装下；再加"旧"就超 → 丢最老的"旧"
        assertEquals(listOf(toolMsg, userMsg("新")), kept)
    }
}
