package com.example.deepchat.ui

import com.example.deepchat.data.ChatMessage
import com.example.deepchat.data.Role
import com.example.deepchat.data.TokenUsage

/**
 * 轨迹页的数据层：把"消息列表"投影成 DSH 风格的时间线记录，再算出底部统计栏。
 *
 * 设计对照 DSH（@deepseek-ai/dsh）的 trajectory 模型：
 *   TrajectoryCellKind = system/user/context/message/tool/...
 *   AssistantMetricDetail = stepStartTime / firstTokenTime / outputTokens ...
 * 我们的消息列表天然存了这些事实（thinking/durationMs/usage 字段），
 * 所以"轨迹"不额外落盘——每次从 messages 现算，liveSteps 只补正在进行的尾巴。
 */

/** 轨迹页正在流动的一条记录（ Think 卡 / Tool 卡） */
data class StepUi(
    val id: Long,
    val kind: Kind,
    /** Think=思考文本；Tool=参数 JSON */
    val text: String,
    val toolName: String? = null,
    val toolResult: String? = null,
    val isError: Boolean = false,
    /** true = 还在流式增长/执行中 */
    val running: Boolean = false,
) {
    enum class Kind { THINK, TOOL }
}

/** 轨迹时间线上的一条（历史从消息投影，正在进行的从 liveSteps 追加） */
sealed class TrajectoryItem {
    /** 一轮的开始：用户发了什么 */
    data class Turn(val index: Int, val id: Long, val userText: String, val createdAt: Long) : TrajectoryItem()

    /** 思考记录 */
    data class Think(
        val id: Long,
        val text: String,
        val running: Boolean = false,
        val durationMs: Long? = null,
    ) : TrajectoryItem()

    /** 工具调用记录 */
    data class Tool(
        val id: Long,
        val name: String,
        val args: String,
        val result: String?,
        val isError: Boolean,
        val running: Boolean = false,
        val durationMs: Long? = null,
    ) : TrajectoryItem()

    /** 助手最终回答 */
    data class Answer(
        val id: Long,
        val text: String,
        val durationMs: Long? = null,
        val usage: TokenUsage? = null,
    ) : TrajectoryItem()
}

/**
 * 消息列表 → 轨迹时间线。
 * 判定"一条助手消息值得上轨迹"的规矩：有 thinking 或有 durationMs（正式生成的）。
 * 欢迎语、老版本消息两样皆无，自动不上榜——轨迹页只有 Agent 干活的记录。
 */
fun computeTrajectory(messages: List<ChatMessage>, liveSteps: List<StepUi>): List<TrajectoryItem> {
    val out = mutableListOf<TrajectoryItem>()
    var turn = 0
    for (m in messages) {
        when (m.role) {
            Role.USER -> {
                turn++
                out += TrajectoryItem.Turn(turn, m.id, m.text, m.createdAt)
            }
            Role.TOOL ->
                out += TrajectoryItem.Tool(
                    id = m.id,
                    name = m.toolName ?: "?",
                    args = m.toolArgs ?: "",
                    result = m.toolResult,
                    isError = m.isError,
                    durationMs = m.durationMs,
                )
            Role.ASSISTANT -> {
                val isRealReply = m.thinking != null || m.durationMs != null
                if (!isRealReply) continue
                m.thinking?.takeIf { it.isNotBlank() }?.let {
                    out += TrajectoryItem.Think(m.id * 10 + 1, it, durationMs = m.durationMs)
                }
                if (m.text.isNotBlank()) {
                    out += TrajectoryItem.Answer(m.id * 10 + 2, m.text, m.durationMs, m.usage)
                }
            }
        }
    }
    // 正在进行的尾巴（思考流/工具执行中）接在时间线末尾。
    // id 加大数偏移：live 步的计数器和消息 id 计数器是两套，不偏移会在 LazyColumn key 上撞车
    for (s in liveSteps) {
        val liveId = LIVE_KEY_BASE + s.id
        when (s.kind) {
            StepUi.Kind.THINK -> out += TrajectoryItem.Think(liveId, s.text, running = s.running)
            StepUi.Kind.TOOL -> out += TrajectoryItem.Tool(
                liveId, s.toolName ?: "?", s.text, s.toolResult, s.isError, running = s.running,
            )
        }
    }
    return out
}

private const val LIVE_KEY_BASE = 100_000_000L

/** 底部统计栏的数字（对照 DSH："3 轮 · 11 步 | LLM 8m25s · 工具调用 0.1s | 首 token 4.8s · 54 tok/s | …"） */
data class SessionMetrics(
    val rounds: Int = 0,
    val steps: Int = 0,
    val llmMs: Long = 0,
    val toolMs: Long = 0,
    val firstTokenMs: Long? = null,
    val inputTokens: Long = 0,
    val outputTokens: Long = 0,
    val cacheHitTokens: Long = 0,
    val cacheMissTokens: Long = 0,
) {
    /** 解码速度：输出 token 数 / LLM 总耗时。没数据时为 null */
    val tokensPerSec: Double?
        get() = if (outputTokens > 0 && llmMs > 0) outputTokens * 1000.0 / llmMs else null

    /** 提示词缓存命中率 0..1（成本优化的直接依据）。平台没报缓存账单时为 null */
    val cacheRate: Double?
        get() {
            val total = cacheHitTokens + cacheMissTokens
            return if (total > 0) cacheHitTokens.toDouble() / total else null
        }
}

fun computeMetrics(messages: List<ChatMessage>): SessionMetrics {
    var rounds = 0
    var steps = 0
    var llmMs = 0L
    var toolMs = 0L
    var ttftSum = 0L
    var ttftN = 0
    var input = 0L
    var output = 0L
    var cacheHit = 0L
    var cacheMiss = 0L
    for (m in messages) {
        when (m.role) {
            Role.TOOL -> {
                steps++
                toolMs += m.durationMs ?: 0L
            }
            Role.ASSISTANT -> if (m.durationMs != null) {
                rounds++
                llmMs += m.durationMs ?: 0L
                m.firstTokenMs?.let { ttftSum += it; ttftN++ }
                m.usage?.let {
                    input += it.inputTokens; output += it.outputTokens
                    cacheHit += (it.cacheHitTokens ?: 0)
                    cacheMiss += (it.cacheMissTokens ?: 0)
                }
            }
            else -> Unit
        }
    }
    return SessionMetrics(
        rounds = rounds,
        steps = steps,
        llmMs = llmMs,
        toolMs = toolMs,
        firstTokenMs = if (ttftN > 0) ttftSum / ttftN else null,
        inputTokens = input,
        outputTokens = output,
        cacheHitTokens = cacheHit,
        cacheMissTokens = cacheMiss,
    )
}

/** 统计栏一句话；没有记录就返回 null（不占地方） */
fun metricsLine(m: SessionMetrics): String? {
    if (m.rounds == 0 && m.steps == 0) return null
    val parts = mutableListOf<String>()
    parts += "${m.rounds} 轮 · ${m.steps} 步"
    parts += "LLM ${formatDuration(m.llmMs)} · 工具调用 ${formatDuration(m.toolMs)}"
    m.firstTokenMs?.let {
        val tps = m.tokensPerSec
        parts += "首 token 平均 ${formatDuration(it)}${tps?.let { t -> " · ${t.toInt()} tok/s" } ?: ""}"
    }
    m.cacheRate?.let { parts += "缓存命中 ${fmtRate(it)}" }
    if (m.inputTokens > 0 || m.outputTokens > 0) {
        parts += "输入 ${m.inputTokens} tok · 输出 ${m.outputTokens} tok"
    }
    return parts.joinToString("  |  ")
}

/** 手机底栏的摘要版：只放放得下的关键项，全量点统计栏弹窗看 */
fun metricsShortLine(m: SessionMetrics): String {
    val parts = mutableListOf("${m.rounds} 轮 · ${m.steps} 步", "LLM ${formatDuration(m.llmMs)}")
    m.tokensPerSec?.let { parts += "${it.toInt()} tok/s" }
    m.cacheRate?.let { parts += "缓存 ${fmtRate(it)}" }
    return parts.joinToString(" · ")
}

/** 命中率 → "96%"（向下取整，跟 DSH 页脚口径一致） */
private fun fmtRate(rate: Double): String = "${(rate * 100).toInt()}%"

/** 毫秒 → 人话：900ms / 4.8s / 8m25s */
fun formatDuration(ms: Long?): String {
    if (ms == null) return "—"
    return when {
        ms < 1000 -> "${ms}ms"
        ms < 60_000 -> "%.1fs".format(ms / 1000.0)
        else -> "%d分%02d秒".format(ms / 60_000, (ms % 60_000) / 1000)
    }
}
