package com.example.deepchat.data

import kotlinx.coroutines.flow.Flow

/**
 * "聊天引擎"统一接口——阶段一埋的供应商槽位正式启用：
 *   ChatRepository（云端 SSE）和 LlamaEngine（手机内 llama.cpp）
 *   实现同一个接口，界面层和 ViewModel 完全不感知差别。
 * 以后换 MNN、ExecuTorch，还是加新一家云，都只是多一个实现类。
 */
interface ChatEngine {
    /** 是否具备发消息的条件（云端=配了 Key；本地=模型文件就位） */
    val ready: Boolean

    /**
     * 流式输出事件流：普通文字片段（Token）或一条完整的工具调用请求（ToolCall）。
     * tools 非空时模型具备"点菜"能力；异常原样抛给调用方翻译。
     */
    fun streamChat(
        history: List<ChatMessage>,
        tools: List<ApiTool> = emptyList(),
    ): Flow<StreamEvent>
}
