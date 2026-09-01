package com.example.deepchat.data

/**
 * 工具结果裁剪（上下文工程的"确定性"一档，无 LLM 参与）。
 *
 * 与旧的"只留头部硬截断"的区别：屏幕元素列表、长文件这类内容的关键信息
 * 经常出现在尾部（按钮、总结行），只留头会丢；这里保留头 60% + 尾 40%，
 * 中间用显式标记写明省略了多少字——模型和轨迹页都看得到"被裁过"，不静默。
 */
object ContextClip {

    /** 头部保留比例（尾部拿剩下的 40%） */
    private const val HEAD_RATIO = 60 / 100.0

    /**
     * 超长文本保留首尾。maxChars 是裁后正文的预算（标记文字另算），
     * 不超限原样返回——调用方放心传预算，别自己先判长度。
     */
    fun headTail(text: String, maxChars: Int): String {
        if (text.isEmpty() || maxChars <= 0) return ""
        if (text.length <= maxChars) return text
        val head = (maxChars * HEAD_RATIO).toInt()
        val tail = maxChars - head
        val elided = text.length - head - tail
        return text.take(head) + "\n…（中间省略 $elided 字）\n" + text.takeLast(tail)
    }
}
