package com.example.deepchat.data

/**
 * 界面上显示的一条消息。
 * id 是唯一标识，给消息列表当 key 用（Compose 增删消息时靠它认出"谁是谁"）。
 */
data class ChatMessage(
    val id: Long,
    val role: Role,
    val text: String,
)

enum class Role { USER, ASSISTANT }

/**
 * 一个会话：标题自动取首条用户消息前 20 字。
 * updatedAt 用于会话栏排序（最近用的排前面）；空会话（没发过消息）不落盘。
 */
data class ChatSession(
    val id: Long,
    val title: String,
    val messages: List<ChatMessage> = emptyList(),
    val updatedAt: Long = 0L,
)

/* ---------- 以下是发给 DeepSeek 的 JSON 结构（DTO：Data Transfer Object） ---------- */

/** 请求体里的单条 message */
data class ApiMessage(
    val role: String,      // "user" 或 "assistant"
    val content: String,
)

/** POST /chat/completions 的请求体（OpenAI 兼容格式，各家通用） */
data class ChatRequest(
    val model: String,
    val messages: List<ApiMessage>,
    val stream: Boolean = true,   // true = 流式返回，打字机效果的关键开关
)

/**
 * 流式返回中的一个数据块。
 * Gson 反序列化不走 Kotlin 构造器，JSON 里没有的字段直接是 null，
 * 所以这里全部声明为可空，取值时用 ?. 逐层判空。
 */
data class ChatChunk(
    val choices: List<Choice>?,
) {
    data class Choice(
        val delta: Delta?,
    )

    data class Delta(
        val content: String?,
    )
}
