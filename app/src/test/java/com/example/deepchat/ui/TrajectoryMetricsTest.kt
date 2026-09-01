package com.example.deepchat.ui

import com.example.deepchat.data.ChatMessage
import com.example.deepchat.data.Role
import com.example.deepchat.data.TokenUsage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 缓存命中率聚合测试：DeepSeek 报 prompt_cache_hit/miss_tokens，汇总出"缓存 96%" */
class TrajectoryMetricsTest {

    private fun assistantMsg(hit: Int?, miss: Int?) = ChatMessage(
        id = 1L,
        role = Role.ASSISTANT,
        text = "回复",
        durationMs = 1000L,
        usage = TokenUsage(
            inputTokens = (hit ?: 0) + (miss ?: 0),
            outputTokens = 10,
            cacheHitTokens = hit,
            cacheMissTokens = miss,
        ),
    )

    @Test
    fun `命中率 = 命中除以命中加未命中`() {
        val m = computeMetrics(listOf(assistantMsg(hit = 9600, miss = 400)))
        assertEquals(0.96, m.cacheRate!!, 0.0001)
    }

    @Test
    fun `多轮账单求和后再算命中率`() {
        val m = computeMetrics(
            listOf(assistantMsg(hit = 5000, miss = 500), assistantMsg(hit = 5000, miss = 250)),
        )
        assertEquals(10000.0 / 10750, m.cacheRate!!, 0.0001)
        assertEquals(10000L, m.cacheHitTokens)
        assertEquals(750L, m.cacheMissTokens)
    }

    @Test
    fun `平台没报缓存账单时命中率为 null`() {
        val m = computeMetrics(listOf(assistantMsg(hit = null, miss = null)))
        assertNull(m.cacheRate)
    }

    @Test
    fun `本地消息没有 usage 也不影响`() {
        val m = computeMetrics(listOf(ChatMessage(id = 2L, role = Role.USER, text = "你好")))
        assertNull(m.cacheRate)
        assertEquals(0, m.rounds)
    }
}
