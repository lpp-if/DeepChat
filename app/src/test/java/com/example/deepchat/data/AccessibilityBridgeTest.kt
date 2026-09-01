package com.example.deepchat.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AccessibilityBridgeTest {

    @Test
    fun `服务未绑定 readScreen 返回开启指引`() {
        AccessibilityBridge.bind(null)
        assertFalse(AccessibilityBridge.isReady)
        val out = AccessibilityBridge.readScreen()
        assertTrue(out.contains("无障碍服务未开启"))
        assertTrue(out.contains("无障碍"))
    }

    @Test
    fun `服务未绑定 点按和返回也返回指引而不是抛异常`() {
        AccessibilityBridge.bind(null)
        assertTrue(AccessibilityBridge.tapByText("设置").contains("无障碍服务未开启"))
        assertTrue(AccessibilityBridge.goBack().contains("无障碍服务未开启"))
        assertTrue(AccessibilityBridge.goHome().contains("无障碍服务未开启"))
    }
}
