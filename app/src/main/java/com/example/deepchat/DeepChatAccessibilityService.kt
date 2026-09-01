package com.example.deepchat

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Intent
import android.graphics.Path
import android.graphics.Rect
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.example.deepchat.data.AccessibilityBridge
import com.example.deepchat.data.ScreenNode

/**
 * 阶段三收尾：无障碍服务——App 的“眼睛和手指”。
 *   眼睛：把当前屏幕的节点树拍成 ScreenNode 纯数据（格式化交给 ScreenDump）
 *   手指：dispatchGesture 在指定坐标点一下（tap_ui 工具的底层）
 *
 * 合规说明：只做“读屏幕 + 模拟点按”，不监听键盘输入、不上传任何屏幕内容；
 * 服务必须由用户在系统设置里手动开启，App 不能也不应该替用户开。
 */
class DeepChatAccessibilityService : AccessibilityService() {

    override fun onServiceConnected() {
        super.onServiceConnected()
        AccessibilityBridge.bind(this)      // 系统连上服务 → 桥通了
    }

    override fun onUnbind(intent: Intent?): Boolean {
        AccessibilityBridge.bind(null)      // 用户关掉服务的瞬间解除桥接
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        AccessibilityBridge.bind(null)   // 服务被系统异常回收时也把桥拆掉，防 isReady 误报
        super.onDestroy()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit  // 不需要监听事件流

    override fun onInterrupt() = Unit

    /** 当前屏幕 → 纯数据树。深度/宽度上限防病态 UI 树把内存打爆 */
    fun screenTree(): ScreenNode? {
        val root = rootInActiveWindow ?: return null
        return convert(root, 0)
    }

    private fun convert(node: AccessibilityNodeInfo, depth: Int): ScreenNode? {
        if (depth > 25) return null
        val r = Rect().also { node.getBoundsInScreen(it) }
        val children = mutableListOf<ScreenNode>()
        val count = minOf(node.childCount, 40)
        for (i in 0 until count) {
            node.getChild(i)?.let { child -> convert(child, depth + 1)?.let(children::add) }
        }
        return ScreenNode(
            text = node.text?.toString(),
            desc = node.contentDescription?.toString(),
            viewId = node.viewIdResourceName,
            left = r.left, top = r.top, right = r.right, bottom = r.bottom,
            clickable = node.isClickable,
            children = children,
        )
    }

    /** 在屏幕坐标 (x, y) 点一下（60ms 按压，等效轻点）。返回手势是否派发成功 */
    fun tapAt(x: Float, y: Float): Boolean {
        val path = Path().apply { moveTo(x, y); lineTo(x, y) }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 60))
            .build()
        return dispatchGesture(gesture, null, null)
    }

    fun performBack(): Boolean = performGlobalAction(GLOBAL_ACTION_BACK)
    fun performHome(): Boolean = performGlobalAction(GLOBAL_ACTION_HOME)
}
