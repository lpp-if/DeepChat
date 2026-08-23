package com.example.deepchat.data

/**
 * 界面上显示的一条消息。
 * id 是唯一标识，给消息列表当 key 用（Compose 增删消息时靠它认出"谁是谁"）。
 */
data class ChatMessage(
    val id: Long,
    val role: Role,
    val text: String,
    /** TOOL 角色专用：一次工具调用的三要素（调了谁、参数 JSON、结果） */
    val toolName: String? = null,
    val toolArgs: String? = null,
    val toolResult: String? = null,
)

enum class Role { USER, ASSISTANT, TOOL }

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

/** 请求体里的单条 message（role: user / assistant / system / tool） */
data class ApiMessage(
    val role: String,
    val content: String? = null,
    /** assistant 发起工具调用时的载体（OpenAI 协议） */
    val tool_calls: List<ApiToolCall>? = null,
    /** role == "tool" 时对应的调用 id，让服务器知道这条结果回答的是哪次调用 */
    val tool_call_id: String? = null,
)

/** POST /chat/completions 的请求体（OpenAI 兼容格式，各家通用） */
data class ChatRequest(
    val model: String,
    val messages: List<ApiMessage>,
    val stream: Boolean = true,   // true = 流式返回，打字机效果的关键开关
    val tools: List<ApiTool>? = null,   // 阶段三：工具说明书，带上它模型才会"点菜"
    val tool_choice: String? = null,    // "auto" = 模型自己决定调不调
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
        val finish_reason: String? = null,   // "stop" / "tool_calls" / "length"
    )

    data class Delta(
        val content: String?,
        /** 工具调用分片：id/name 只在第一片出现，arguments 切成多片陆续到达 */
        val tool_calls: List<ToolCallDelta>? = null,
    )

    data class ToolCallDelta(
        val index: Int? = null,
        val id: String? = null,
        val function: FunctionDelta? = null,
    )

    data class FunctionDelta(
        val name: String? = null,
        val arguments: String? = null,
    )
}
