package com.example.deepchat.data

/**
 * 屏幕的“纯数据镜像”：把无障碍节点树拍成我们自己的数据类，
 * 格式化 / 查找逻辑就能脱离 Android 在 JVM 单元测试里跑（服务层只做转换）。
 */
data class ScreenNode(
    val text: String? = null,
    val desc: String? = null,
    val viewId: String? = null,
    val left: Int = 0,
    val top: Int = 0,
    val right: Int = 0,
    val bottom: Int = 0,
    val clickable: Boolean = false,
    val children: List<ScreenNode> = emptyList(),
) {
    val centerX: Int get() = (left + right) / 2
    val centerY: Int get() = (top + bottom) / 2

    /** 给模型看的一行摘要标签：文字 > 内容描述 > viewId */
    val label: String
        get() = text?.takeIf { it.isNotBlank() } ?: desc?.takeIf { it.isNotBlank() } ?: viewId ?: ""
}

object ScreenDump {

    /**
     * 节点树 → 一行一个元素的纯文本（回喂给模型的屏幕快照）。
     * 空标签节点（纯布局容器）跳过；换行压成空格；超长截断保护上下文窗口。
     */
    fun summarize(root: ScreenNode, maxChars: Int = 4000): String {
        val sb = StringBuilder()
        fun walk(node: ScreenNode) {
            if (sb.length > maxChars) return
            val lbl = node.label
            if (lbl.isNotBlank()) {
                if (node.clickable) sb.append("- [可点] ") else sb.append("- ")
                sb.append(lbl.replace('\n', ' '))
                sb.append(" (").append(node.right - node.left)
                    .append("x").append(node.bottom - node.top).append(")\n")
            }
            node.children.forEach(::walk)
        }
        walk(root)
        val out = sb.toString().trim()
        return if (out.length > maxChars) out.take(maxChars) + "\n…（屏幕元素过多已截断）" else out
    }

    /**
     * 按文字找点按目标，打分制：完全匹配 +2、可点击 +2。
     * 大小写不敏感（模型经常吐小写英文，"settings" 也该找到 "Settings"）。
     * 零面积/不可见节点直接跳过——它们的中心=左上角，点了会误点别处；
     * 可见性从"加分项"升级成"硬门槛"后，得分简化为精确+可点两项。
     * 得分相同取树序靠前的（严格大于才替换，一般就是视觉上靠前的）。找不到返回 null。
     */
    fun findTarget(root: ScreenNode, query: String): ScreenNode? {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return null
        var best: ScreenNode? = null
        var bestScore = -1
        fun walk(node: ScreenNode) {
            val text = node.text?.lowercase()
            val desc = node.desc?.lowercase()
            val exact = text == q || desc == q
            val hit = exact || text?.contains(q) == true || desc?.contains(q) == true
            // 可见性是硬过滤：0 面积节点不进候选，得分里就不再给可见加分了
            if (hit && node.right > node.left && node.bottom > node.top) {
                val score = (if (exact) 2 else 0) + (if (node.clickable) 2 else 0)
                if (score > bestScore) { best = node; bestScore = score }
            }
            node.children.forEach(::walk)
        }
        walk(root)
        return best
    }
}
