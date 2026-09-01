package com.example.deepchat.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PhoneControlToolsTest {

    @Test
    fun `read_screen 只读 tap_ui 和返回类不是只读`() {
        assertTrue("read_screen" in ToolRegistry.readOnlyTools)
        assertTrue("tap_ui" !in ToolRegistry.readOnlyTools)
        assertTrue("go_back" !in ToolRegistry.readOnlyTools)
        assertTrue("go_home" !in ToolRegistry.readOnlyTools)
    }

    @Test
    fun `schema 里登记了四个新工具`() {
        val names = ToolRegistry.specs.map { it.function.name }
        listOf("read_screen", "tap_ui", "go_back", "go_home").forEach {
            assertTrue("$it 不在 schema 里" , it in names)
        }
    }

    @Test
    fun `服务未绑定时 read_screen 返回指引 而不是异常`() {
        AccessibilityBridge.bind(null)
        val out = ToolExecutor.execute(null, "read_screen", "{}")
        assertTrue(out.contains("无障碍服务未开启"))
    }

    @Test
    fun `tap_ui 缺参数返回中文提示`() {
        val out = ToolExecutor.execute(null, "tap_ui", "{}")
        assertTrue(out.contains("text"))
    }
}
