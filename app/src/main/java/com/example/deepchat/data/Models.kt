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
    /** ASSISTANT 专用：思考过程原文（reasoning_content / <think> 标签内容） */
    val thinking: String? = null,
    /** TOOL=工具执行耗时；ASSISTANT=这一轮 LLM 总耗时。轨迹页的时间线全靠它 */
    val durationMs: Long? = null,
    /** ASSISTANT 专用：首 token 延迟（发出请求到吐出第一个字） */
    val firstTokenMs: Long? = null,
    /** ASSISTANT 专用：本轮 token 用量（云上有、本地无） */
    val usage: TokenUsage? = null,
    /** TOOL 专用：执行失败标记（轨迹页标红用） */
    val isError: Boolean = false,
    /** 消息产生时刻（epoch ms）。0 = 老数据没存过，界面就不显示时间 */
    val createdAt: Long = 0L,
)

/** 一次回复的 token 账本（存储/界面用，字段名和 API 的 snake_case 解耦） */
data class TokenUsage(
    val inputTokens: Int = 0,
    val outputTokens: Int = 0,
    val thinkingTokens: Int = 0,
    /** 提示词缓存命中/未命中 token（DeepSeek 账单专有）。null = 平台没报，界面就不显示缓存项 */
    val cacheHitTokens: Int? = null,
    val cacheMissTokens: Int? = null,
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
    /** 思考开关（GLM/MiMo 认这个参数）：type = "enabled" / "disabled"。不传 = 跟随平台默认 */
    val thinking: ThinkingConfig? = null,
    /** 思考深度（OpenAI 风格参数，MiMo 接受）："high" = 最高档 */
    val reasoning_effort: String? = null,
)

/** thinking.type 的载体（GLM 与 MiMo 开放平台同款格式，实测有效） */
data class ThinkingConfig(val type: String)

/**
 * 流式返回中的一个数据块。
 * Gson 反序列化不走 Kotlin 构造器，JSON 里没有的字段直接是 null，
 * 所以这里全部声明为可空，取值时用 ?. 逐层判空。
 */
data class ChatChunk(
    val choices: List<Choice>?,
    /** 用量统计：DeepSeek/GLM 通常在最后一个分片携带（choices 为空的那个分片） */
    val usage: ApiUsage?,
) {
    data class Choice(
        val delta: Delta?,
        val finish_reason: String? = null,   // "stop" / "tool_calls" / "length"
    )

    data class Delta(
        val content: String?,
        /** 思考过程增量（DeepSeek R1 / GLM 思考模型的 reasoning_content 字段） */
        val reasoning_content: String? = null,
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

/** API 返回的 usage 原始结构（snake_case 是 OpenAI 协议定的，改不了） */
data class ApiUsage(
    val prompt_tokens: Int? = null,
    val completion_tokens: Int? = null,
    val completion_tokens_details: CompletionDetails? = null,
    val prompt_tokens_details: PromptDetails? = null,
    // DeepSeek 专有的缓存账单；OpenAI 系平台只在 prompt_tokens_details 里给 cached_tokens
    val prompt_cache_hit_tokens: Int? = null,
    val prompt_cache_miss_tokens: Int? = null,
) {
    data class CompletionDetails(val reasoning_tokens: Int? = null)
    data class PromptDetails(val cached_tokens: Int? = null)
}
