package com.example.deepchat.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 工具结果裁剪的纯逻辑测试：本地 4K 窗口预算下，超长工具结果保留头 60% + 尾 40%，
 * 中间显式标注省略字数（不静默——模型和轨迹页都看得到被裁了）。
 */
class ContextClipTest {

    @Test
    fun `不超长的文本原样返回`() {
        val text = "短文本"
        assertEquals(text, ContextClip.headTail(text, 1200))
    }

    @Test
    fun `上限恰好等于长度时原样返回`() {
        val text = "x".repeat(1200)
        assertEquals(text, ContextClip.headTail(text, 1200))
    }

    @Test
    fun `超长时保留头尾并标注省略字数`() {
        val text = (1..2000).joinToString("") { if (it % 2 == 0) "甲" else "乙" }
        val clipped = ContextClip.headTail(text, 1200)
        // 头 720 + 尾 480
        assertTrue(clipped.startsWith(text.take(720)))
        assertTrue(clipped.endsWith(text.takeLast(480)))
        assertTrue(clipped.contains("省略 800 字"))
    }

    @Test
    fun `上限为 0 直接给空串`() {
        assertEquals("", ContextClip.headTail("随便什么", 0))
    }

    @Test
    fun `空文本安全`() {
        assertEquals("", ContextClip.headTail("", 1200))
    }
}
