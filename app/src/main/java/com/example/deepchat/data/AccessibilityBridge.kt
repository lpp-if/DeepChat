package com.example.deepchat.data

import com.example.deepchat.DeepChatAccessibilityService

/**
 * 服务与应用层之间的“桥”：服务由系统起停，生命周期不由我们控制；
 * 工具执行器永远只跟这个单例说话。服务没开就返回带指引的中文提示——
 * 模型看到提示会转告用户怎么开，而不是让整轮对话崩掉。
 */
object AccessibilityBridge {

    @Volatile
    private var service: DeepChatAccessibilityService? = null

    fun bind(s: DeepChatAccessibilityService?) { service = s }

    val isReady: Boolean get() = service != null

    private const val NOT_READY =
        "无障碍服务未开启：请到手机的 系统设置 → 无障碍 → 已安装的应用（或下载的应用）→ DeepChat 屏幕助手 开启后重试"

    fun readScreen(): String {
        val s = service ?: return NOT_READY
        val root = s.screenTree() ?: return "当前读不到屏幕内容（可能在锁屏或没有前台界面窗口）"
        // 本地引擎上下文只有 4096 token，屏幕摘要要克制；2000 字以上就可能挤爆
        val dump = ScreenDump.summarize(root, maxChars = 1500)
        return if (dump.isEmpty()) "屏幕上没有可读的文字元素" else dump
    }

    fun tapByText(text: String): String {
        val s = service ?: return NOT_READY
        val q = text.trim()
        if (q.isEmpty()) return "参数缺失：text"
        val target = ScreenDump.findTarget(s.screenTree() ?: return "当前读不到屏幕内容", q)
            ?: return "屏幕上没找到文字为「$q」的元素，建议先调用 read_screen 看当前屏幕"
        return if (s.tapAt(target.centerX.toFloat(), target.centerY.toFloat()))
            "已点击「${target.label}」" else "点击手势派发失败"
    }

    fun goBack(): String = if (service?.performBack() == true) "已执行返回" else NOT_READY_OR_FAIL
    fun goHome(): String = if (service?.performHome() == true) "已回到桌面" else NOT_READY_OR_FAIL

    private const val NOT_READY_OR_FAIL = "无障碍服务未开启或操作失败，请确认服务已开启后重试"
}
