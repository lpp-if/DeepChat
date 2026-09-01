package com.example.deepchat.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenDumpTest {

    private fun node(
        text: String? = null, desc: String? = null, clickable: Boolean = false,
        children: List<ScreenNode> = emptyList(),
    ) = ScreenNode(text = text, desc = desc, viewId = null,
        left = 0, top = 0, right = 100, bottom = 40, clickable = clickable, children = children)

    @Test
    fun `摘要输出可点标记和尺寸 空标签节点跳过`() {
        val root = node(children = listOf(
            node(text = "设置", clickable = true),
            node(children = listOf(node(text = "关于手机"))),   // 空标签容器被跳过，子项照常输出
        ))
        val out = ScreenDump.summarize(root)
        assertEquals("- [可点] 设置 (100x40)\n- 关于手机 (100x40)", out)
    }

    @Test
    fun `文字里的换行替换成空格 保证一行一个元素`() {
        val out = ScreenDump.summarize(node(text = "第一行\n第二行"))
        assertEquals("- 第一行 第二行 (100x40)", out)
    }

    @Test
    fun `超过 maxChars 截断并标注`() {
        val root = node(children = (1..50).map { node(text = "条目$it") })
        val out = ScreenDump.summarize(root, maxChars = 60)
        assertTrue(out.endsWith("…（屏幕元素过多已截断）"))
        assertTrue(out.length <= 60 + "\n…（屏幕元素过多已截断）".length)
    }

    @Test
    fun `查找目标 完全匹配加可点击 优先级最高`() {
        val root = node(children = listOf(
            node(text = "设置存储"),                       // 包含"设置"但不可点
            node(text = "更多设置", clickable = true),      // 包含"设置"且可点
            node(desc = "设置", clickable = true),          // desc 完全匹配且可点 → 应选它
        ))
        assertEquals("设置", ScreenDump.findTarget(root, "设置")?.desc)
    }

    @Test
    fun `查找目标 可点击的包含匹配胜过不可点击的`() {
        val root = node(children = listOf(
            node(text = "设置存储"),                        // 完全匹配？否——是包含
            node(text = "更多设置", clickable = true),
        ))
        assertEquals("更多设置", ScreenDump.findTarget(root, "设置")?.text)
    }

    @Test
    fun `查找目标 找不到或空查询返回 null`() {
        val root = node(children = listOf(node(text = "关于手机")))
        assertNull(ScreenDump.findTarget(root, "不存在的东西"))
        assertNull(ScreenDump.findTarget(root, "  "))
    }

    @Test
    fun `查找目标 大小写不敏感`() {
        val root = node(children = listOf(node(text = "Settings", clickable = true)))
        assertEquals("Settings", ScreenDump.findTarget(root, "settings")?.text)
    }

    @Test
    fun `查找目标 跳过 0 面积节点`() {
        // 零面积节点的中心=左上角，点了会误点别处；唯一匹配是 0 面积时返回 null
        val zero = node(text = "幽灵按钮", clickable = true).let {
            it.copy(left = 10, top = 10, right = 10, bottom = 10)
        }
        val root = node(children = listOf(zero))
        assertNull(ScreenDump.findTarget(root, "幽灵按钮"))
    }
}
