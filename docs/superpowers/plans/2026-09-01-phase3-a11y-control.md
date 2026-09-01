# 阶段三收尾：无障碍手机控制链路 Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 让 DeepChat 里的 AI 能"看见"当前屏幕（read_screen）并替用户点按/返回/回桌面（tap_ui / go_back / go_home），补上路线图阶段三剩余的无障碍链路，并对齐 DSH 移动端的核心能力。

**Architecture:** 新增一个 AccessibilityService 作为 App 的"眼睛和手指"，通过单例桥 `AccessibilityBridge` 暴露给现有 `ToolExecutor`；屏幕节点树先拍平成纯 Kotlin 数据类 `ScreenNode`（`ScreenDump` 负责格式化/查找，可在 JVM 单元测试里跑），服务层只做"framework 节点 ↔ ScreenNode"的转换和手势派发。工具权限门控复用上一阶段的四档模式：只读工具直接放行，点按/返回属于"变更"，在「变更前确认」档要先弹窗问用户。

**Tech Stack:** Kotlin、AccessibilityService（canRetrieveWindowContent + canPerformGestures）、JUnit4（本项目首次引入单元测试）。

**Spec:** 无独立规格文档。需求来源 = `D:\lpp\个人技术发展路线-端侧AI（阶段版）.txt` 阶段三剩余任务（学 AccessibilityService：让程序能代替人点按操作）+ 用户既定目标（DSH 移动端能力对齐）。据此做出的裁定均为临时裁定，最终报告中向用户列出。

## Global Constraints

- 代码注释、用户可见字符串、工具返回值全部用中文，教学向注释风格与现有文件一致（对照 `data/AgentTools.kt`）。
- 不新增任何运行时依赖；唯一允许的新依赖是 `testImplementation("junit:junit:4.13.2")`。
- 构建环境（Git Bash，工作目录必须是仓库根 `D:\lpp\DeepChat`）：先 `export JAVA_HOME="/c/Users/35292/.jdks/jbr-21.0.11"` 再跑 `./gradlew`。
- 判定构建成败必须看到 `BUILD SUCCESSFUL` 字样且输出里没有 `FAILED`、`e:`；禁止用管道尾行判断。
- 工具的返回字符串会原样回喂给模型：错误信息也必须带中文说明和下一步指引，不抛异常。
- 安全红线：`tap_ui` 只接受"屏幕上真实存在的文字"作为参数，绝不接受坐标（模型只能点它读得到的东西）；文件工具沙箱（`agent/` 子目录）不得放松；只读工具集合语义不得破坏「变更前确认」模式。
- 禁止改动 `dsh-ui-reference/`（本地参考材料）和用户本机 DSH 安装（`C:\Users\35292\AppData\Roaming\npm\node_modules\@deepseek-ai\dsh`，只读）。
- commit 信息用中文一行，风格对齐现有 `git log`（如"阶段三核心：function calling + Agent 工具调用闭环"）。
- minSdk 26 / compileSdk 35 / 现有包结构（数据层在 `data/`）不动；服务类放应用根包 `com.example.deepchat`。

---

### Task 1: get_current_time 工具 + 只读工具集合 + 单元测试地基

背景：模型不知道"现在"是几点，用户说"明早 8 点"时它会瞎猜；同时上一阶段的权限门控把"是否要弹窗确认"硬编码成了 `tc.name != "read_file"`，新工具加入后需要换成集合判断。

**Files:**
- Modify: `app/build.gradle.kts`（dependencies 块）
- Modify: `app/src/main/java/com/example/deepchat/data/AgentTools.kt`
- Modify: `app/src/main/java/com/example/deepchat/ui/ChatViewModel.kt`（约 408 行）
- Create: `app/src/test/java/com/example/deepchat/data/ToolRegistryTest.kt`

**Interfaces:**
- Consumes: 现有 `ToolRegistry.specs`、`ToolExecutor.execute(context, name, argumentsJson)`、`ChatViewModel` 中的 `val mutating = tc.name != "read_file"`。
- Produces: `ToolRegistry.readOnlyTools: Set<String>`（初始值 `setOf("read_file", "get_current_time")`，Task 4 会往里加 `read_screen`）；执行器新分支 `"get_current_time"`。后续任务的工具若不改状态，就加进这个集合。

- [ ] **Step 1: 加 JUnit 依赖**

在 `app/build.gradle.kts` 的 `dependencies { }` 块末尾追加：

```kotlin
    // 单元测试：纯逻辑（工具注册表、屏幕摘要）跑在电脑 JVM 上，秒级反馈
    testImplementation("junit:junit:4.13.2")
```

- [ ] **Step 2: 写失败测试**

创建 `app/src/test/java/com/example/deepchat/data/ToolRegistryTest.kt`：

```kotlin
package com.example.deepchat.data

import org.junit.Assert.assertTrue
import org.junit.Test

class ToolRegistryTest {

    @Test
    fun `只读集合包含读文件和取时间 不包含写文件`() {
        assertTrue("read_file" in ToolRegistry.readOnlyTools)
        assertTrue("get_current_time" in ToolRegistry.readOnlyTools)
        assertTrue("write_file" !in ToolRegistry.readOnlyTools)
    }

    @Test
    fun `schema 里登记了 get_current_time`() {
        val names = ToolRegistry.specs.map { it.function.name }
        assertTrue("get_current_time" in names)
    }

    @Test
    fun `执行 get_current_time 返回带日期时间的结果`() {
        val result = ToolExecutor.execute(null, "get_current_time", "{}")
        assertTrue(result.contains("现在"))
        assertTrue(Regex("\\d{4}-\\d{2}-\\d{2}").containsMatchIn(result))
        assertTrue(result.contains("星期"))
    }
}
```

（`execute` 第一个参数传 `null`：该分支不碰 Context。）

- [ ] **Step 3: 跑测试确认失败**

```bash
export JAVA_HOME="/c/Users/35292/.jdks/jbr-21.0.11"
./gradlew :app:testDebugUnitTest
```
预期：编译失败，`readOnlyTools` / `get_current_time` 未定义（Unresolved reference）。

- [ ] **Step 4: 实现**

`AgentTools.kt` — `ToolRegistry` 里（`specs` 列表之后、`private val gson` 之前）加：

```kotlin
    /** 只读工具：不改任何状态。「变更前确认」模式下这些直接放行，其余工具都要先弹窗问用户 */
    val readOnlyTools = setOf("read_file", "get_current_time")
```

`specs` 列表末尾（`open_browser` 条目之后）加一条：

```kotlin
        ApiTool(function = ApiFunction(
            name = "get_current_time",
            description = "获取手机当前的日期和时间。用户提到“现在/今天/明早/后天”等相对时间时，必须先调用它再推算。",
            parameters = ToolParametersSchema(),
        )),
```

`ToolExecutor.execute` 的 `when (name)` 里（`"open_browser" -> openBrowser(context, args)` 之后）加：

```kotlin
            "get_current_time" -> currentTime()
```

`ToolExecutor` 里加私有函数（放在 `openBrowser` 之后）：

```kotlin
    /** 模型不知道“现在”是几点——相对时间（明早8点）必须先问手机 */
    private fun currentTime(): String {
        val cal = java.util.Calendar.getInstance()
        val wd = listOf("日", "一", "二", "三", "四", "五", "六")[cal.get(java.util.Calendar.DAY_OF_WEEK) - 1]
        return "现在是 %04d-%02d-%02d 星期%s %02d:%02d（24小时制）。相对时间请以此为准推算。".format(
            cal.get(java.util.Calendar.YEAR), cal.get(java.util.Calendar.MONTH) + 1,
            cal.get(java.util.Calendar.DAY_OF_MONTH), wd,
            cal.get(java.util.Calendar.HOUR_OF_DAY), cal.get(java.util.Calendar.MINUTE),
        )
    }
```

`ChatViewModel.kt` 约 408 行，把：

```kotlin
                        val mutating = tc.name != "read_file"
```

改成：

```kotlin
                        val mutating = tc.name !in ToolRegistry.readOnlyTools
```

并在 import 区（`import com.example.deepchat.data.ToolExecutor` 附近）加：

```kotlin
import com.example.deepchat.data.ToolRegistry
```

- [ ] **Step 5: 跑测试确认通过**

```bash
./gradlew :app:testDebugUnitTest
```
预期：`BUILD SUCCESSFUL`，3 个测试全过。

- [ ] **Step 6: Commit**

```bash
git add app/build.gradle.kts app/src/main/java/com/example/deepchat/data/AgentTools.kt app/src/main/java/com/example/deepchat/ui/ChatViewModel.kt app/src/test/java/com/example/deepchat/data/ToolRegistryTest.kt
git commit -m "阶段三收尾①：get_current_time 工具 + 只读工具集合（确认模式免弹窗白名单）+ JUnit 测试地基"
```

---

### Task 2: ScreenModel 纯逻辑（节点树摘要 + 点按目标查找）

背景：无障碍节点树是 Android framework 类，JVM 里没法测。先把"格式化"和"按文字找点按目标"做成纯 Kotlin，TDD 全覆盖；Task 3 的服务层只负责数据转换。

**Files:**
- Create: `app/src/main/java/com/example/deepchat/data/ScreenModel.kt`
- Create: `app/src/test/java/com/example/deepchat/data/ScreenDumpTest.kt`

**Interfaces:**
- Consumes: 无（纯 Kotlin，零 Android 依赖）。
- Produces（Task 3、Task 4 依赖，签名一字不能差）:
  - `data class ScreenNode(text: String?, desc: String?, viewId: String?, left: Int, top: Int, right: Int, bottom: Int, clickable: Boolean, children: List<ScreenNode>)`，带计算属性 `centerX/centerY: Int` 和 `label: String`
  - `object ScreenDump { fun summarize(root: ScreenNode, maxChars: Int = 4000): String; fun findTarget(root: ScreenNode, query: String): ScreenNode? }`

- [ ] **Step 1: 写失败测试**

创建 `app/src/test/java/com/example/deepchat/data/ScreenDumpTest.kt`：

```kotlin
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
}
```

注意 `查找目标 可点击的包含匹配胜过不可点击的` 这条：`"设置存储"` 是**包含**匹配且不可点（得分 0+0+1），`"更多设置"` 是包含匹配且可点（0+2+1）——选后者。

- [ ] **Step 2: 跑测试确认失败**

```bash
export JAVA_HOME="/c/Users/35292/.jdks/jbr-21.0.11"
./gradlew :app:testDebugUnitTest
```
预期：编译失败，`ScreenNode` / `ScreenDump` 未定义。

- [ ] **Step 3: 实现 ScreenModel.kt**

创建 `app/src/main/java/com/example/deepchat/data/ScreenModel.kt`：

```kotlin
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
     * 按文字找点按目标，打分制：完全匹配 +2、可点击 +2、有可见面积 +1。
     * 得分相同取树序靠前的（一般就是视觉上靠前的）。找不到返回 null。
     */
    fun findTarget(root: ScreenNode, query: String): ScreenNode? {
        val q = query.trim()
        if (q.isEmpty()) return null
        var best: ScreenNode? = null
        var bestScore = -1
        fun walk(node: ScreenNode) {
            val exact = node.text == q || node.desc == q
            val hit = exact || node.text?.contains(q) == true || node.desc?.contains(q) == true
            if (hit) {
                val visible = node.right > node.left && node.bottom > node.top
                val score = (if (exact) 2 else 0) + (if (node.clickable) 2 else 0) + (if (visible) 1 else 0)
                if (score > bestScore) { best = node; bestScore = score }
            }
            node.children.forEach(::walk)
        }
        walk(root)
        return best
    }
}
```

- [ ] **Step 4: 跑测试确认通过**

```bash
./gradlew :app:testDebugUnitTest
```
预期：`BUILD SUCCESSFUL`，本任务 6 条 + Task 1 的 3 条全过。

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/com/example/deepchat/data/ScreenModel.kt app/src/test/java/com/example/deepchat/data/ScreenDumpTest.kt
git commit -m "阶段三收尾②：ScreenNode/ScreenDump 纯逻辑（屏幕摘要格式化 + 点按目标打分查找），TDD 全覆盖"
```

---

### Task 3: 无障碍服务骨架（服务类 + 清单 + 桥接单例）

背景：AccessibilityService 由系统起停、生命周期不由我们控制；执行器只跟单例桥 `AccessibilityBridge` 说话，服务没开就返回带指引的中文提示。本任务不新增工具（Task 4 做），交付"服务能编译、能被系统绑定、桥接状态正确"。

**Files:**
- Create: `app/src/main/java/com/example/deepchat/DeepChatAccessibilityService.kt`
- Create: `app/src/main/java/com/example/deepchat/data/AccessibilityBridge.kt`
- Create: `app/src/main/res/xml/accessibility_service_config.xml`
- Modify: `app/src/main/AndroidManifest.xml`
- Modify: `app/src/main/res/values/strings.xml`
- Create: `app/src/test/java/com/example/deepchat/data/AccessibilityBridgeTest.kt`

**Interfaces:**
- Consumes: Task 2 的 `ScreenNode` / `ScreenDump.summarize` / `ScreenDump.findTarget`。
- Produces（Task 4 依赖，签名一字不能差）:
  - `object AccessibilityBridge { fun bind(s: DeepChatAccessibilityService?); val isReady: Boolean; fun readScreen(): String; fun tapByText(text: String): String; fun goBack(): String; fun goHome(): String }`
  - 服务类方法 `screenTree(): ScreenNode?`、`tapAt(x: Float, y: Float): Boolean`、`performBack(): Boolean`、`performHome(): Boolean`

- [ ] **Step 1: 写失败测试（桥未绑定时必须返回带指引的中文提示）**

创建 `app/src/test/java/com/example/deepchat/data/AccessibilityBridgeTest.kt`：

```kotlin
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
```

- [ ] **Step 2: 跑测试确认失败**

```bash
export JAVA_HOME="/c/Users/35292/.jdks/jbr-21.0.11"
./gradlew :app:testDebugUnitTest
```
预期：编译失败，`AccessibilityBridge` 未定义。

- [ ] **Step 3: 实现桥 + 服务 + 配置 + 清单**

创建 `app/src/main/java/com/example/deepchat/data/AccessibilityBridge.kt`：

```kotlin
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
        val dump = ScreenDump.summarize(root)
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
```

创建 `app/src/main/java/com/example/deepchat/DeepChatAccessibilityService.kt`：

```kotlin
package com.example.deepchat

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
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

    override fun onUnbind(): Boolean {
        AccessibilityBridge.bind(null)      // 用户关掉服务的瞬间解除桥接
        return super.onUnbind()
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
```

创建 `app/src/main/res/xml/accessibility_service_config.xml`：

```xml
<?xml version="1.0" encoding="utf-8"?>
<!-- 只声明真正需要的两个能力：读屏幕内容 + 派发手势。事件只听窗口切换（服务必须至少配一种） -->
<accessibility-service xmlns:android="http://schemas.android.com/apk/res/android"
    android:accessibilityEventTypes="typeWindowStateChanged"
    android:accessibilityFeedbackType="feedbackGeneric"
    android:accessibilityFlags="flagDefault|flagReportViewIds"
    android:canRetrieveWindowContent="true"
    android:canPerformGestures="true"
    android:notificationTimeout="100"
    android:description="@string/accessibility_service_desc" />
```

`app/src/main/res/values/strings.xml` 追加（保留现有内容）：

```xml
    <string name="accessibility_service_label">DeepChat 屏幕助手</string>
    <string name="accessibility_service_desc">供 DeepChat 内的 AI 助手读取当前屏幕内容并模拟点按，用于聊天式操作手机。仅在本机运行，不上传任何屏幕内容。</string>
```

`app/src/main/AndroidManifest.xml` 的 `<application>` 里（`</activity>` 之后）加：

```xml
        <!-- 阶段三收尾：无障碍服务（AI 的“眼睛和手指”：读屏 + 模拟点按） -->
        <service
            android:name=".DeepChatAccessibilityService"
            android:exported="false"
            android:label="@string/accessibility_service_label"
            android:permission="android.permission.BIND_ACCESSIBILITY_SERVICE">
            <intent-filter>
                <action android:name="android.accessibilityservice.AccessibilityService" />
            </intent-filter>
            <meta-data
                android:name="android.accessibilityservice"
                android:resource="@xml/accessibility_service_config" />
        </service>
```

- [ ] **Step 4: 跑测试 + 编译确认**

```bash
./gradlew :app:testDebugUnitTest :app:compileDebugKotlin
```
预期：`BUILD SUCCESSFUL`，全部测试过（含 Task 1/2 的）。若 manifest 合并或资源引用报错，按报错修到绿。

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/com/example/deepchat/DeepChatAccessibilityService.kt app/src/main/java/com/example/deepchat/data/AccessibilityBridge.kt app/src/main/res/xml/accessibility_service_config.xml app/src/main/AndroidManifest.xml app/src/main/res/values/strings.xml app/src/test/java/com/example/deepchat/data/AccessibilityBridgeTest.kt
git commit -m "阶段三收尾③：无障碍服务骨架（读屏+手势点按）、AccessibilityBridge 单例桥、清单与配置；未开启时返回中文指引"
```

---

### Task 4: 接入工具链（read_screen / tap_ui / go_back / go_home）+ 权限门控 + README

背景：桥通了，最后把它挂进模型的"菜单"（schema）和"后厨"（执行器），并确认权限门控语义：read_screen 是只读直接放行；tap_ui/go_back/go_home 会改变屏幕，在「变更前确认」档必须弹窗。

**Files:**
- Modify: `app/src/main/java/com/example/deepchat/data/AgentTools.kt`
- Create: `app/src/test/java/com/example/deepchat/data/PhoneControlToolsTest.kt`
- Modify: `README.md`

**Interfaces:**
- Consumes: Task 1 的 `readOnlyTools`、Task 3 的 `AccessibilityBridge.readScreen()/tapByText()/goBack()/goHome()`。
- Produces: 模型可用 4 个新工具；`readOnlyTools == setOf("read_file", "read_screen", "get_current_time")`。`ChatViewModel` 无需再改（Task 1 已换成集合判断）。

- [ ] **Step 1: 写失败测试**

创建 `app/src/test/java/com/example/deepchat/data/PhoneControlToolsTest.kt`：

```kotlin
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
```

- [ ] **Step 2: 跑测试确认失败**

```bash
export JAVA_HOME="/c/Users/35292/.jdks/jbr-21.0.11"
./gradlew :app:testDebugUnitTest
```
预期：失败——`read_screen` 不在 readOnlyTools、schema 里没有新工具名。

- [ ] **Step 3: 实现**

`AgentTools.kt`：

1）`ToolRegistry.readOnlyTools` 改为：

```kotlin
    /** 只读工具：不改任何状态。「变更前确认」模式下这些直接放行，其余工具都要先弹窗问用户 */
    val readOnlyTools = setOf("read_file", "read_screen", "get_current_time")
```

2）`specs` 列表末尾追加四个：

```kotlin
        ApiTool(function = ApiFunction(
            name = "read_screen",
            description = "读取手机当前屏幕上可见的界面元素（文字、按钮、列表项，标注了哪些可点）。操作手机前先调用它看清屏幕。",
            parameters = ToolParametersSchema(),
        )),
        ApiTool(function = ApiFunction(
            name = "tap_ui",
            description = "点击当前屏幕上文字或内容描述为 text 的元素。只能点屏幕上真实显示的文字，拿不准就先 read_screen 确认。",
            parameters = ToolParametersSchema(
                properties = mapOf(
                    "text" to ToolParamSchema("string", "要点击的元素文字，需与屏幕上显示的文字一致"),
                ),
                required = listOf("text"),
            ),
        )),
        ApiTool(function = ApiFunction(
            name = "go_back",
            description = "在手机上执行系统返回（相当于按返回键）",
            parameters = ToolParametersSchema(),
        )),
        ApiTool(function = ApiFunction(
            name = "go_home",
            description = "回到手机桌面（相当于按 Home 键）",
            parameters = ToolParametersSchema(),
        )),
```

3）`ToolExecutor.execute` 的 `when (name)` 追加：

```kotlin
            "read_screen" -> AccessibilityBridge.readScreen()
            "tap_ui" -> tapUi(args)
            "go_back" -> AccessibilityBridge.goBack()
            "go_home" -> AccessibilityBridge.goHome()
```

4）`ToolExecutor` 加私有函数：

```kotlin
    /** 点按工具的参数校验：只收文字，不收坐标——模型只能点它读得到的东西 */
    private fun tapUi(args: JsonObject): String {
        val text = args.get("text")?.takeIf { !it.isJsonNull }?.asString?.trim()
            ?: return "参数缺失：text（要点击的元素文字）"
        if (text.isEmpty()) return "text 不能为空"
        return AccessibilityBridge.tapByText(text)
    }
```

`README.md`：在功能列表（阶段三相关条目附近）追加小节，内容如下（Markdown 原样粘贴）：

```markdown
### 阶段三收尾：无障碍手机控制链路

AI 有了"眼睛和手指"：`read_screen` 读当前屏幕元素，`tap_ui` 按文字点按界面，`go_back` / `go_home` 执行返回和回桌面，另有 `get_current_time` 让模型知道"现在"是几点。

- 首次使用需手动开启：系统设置 → 无障碍 → 已安装的应用 → DeepChat 屏幕助手。
- 安全设计：模型只能点"屏幕上真实显示的文字"，不接受任意坐标；点按/返回属于变更操作，「变更前确认」档会先弹窗征求批准，`read_screen` / `read_file` / `get_current_time` 等只读工具直接放行。
- 屏幕摘要与目标查找是纯 Kotlin（`ScreenModel.kt`），有 JVM 单元测试；服务层只做节点转换与手势派发。
```

- [ ] **Step 4: 跑全部测试 + 编译**

```bash
./gradlew :app:testDebugUnitTest :app:compileDebugKotlin
```
预期：`BUILD SUCCESSFUL`，全部测试过（Task 1-4 共 15 条）。

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/com/example/deepchat/data/AgentTools.kt app/src/test/java/com/example/deepchat/data/PhoneControlToolsTest.kt README.md
git commit -m "阶段三收尾④：read_screen/tap_ui/go_back/go_home 接入工具链，点按走确认门控，README 更新"
```

---

### Task 5: 真机链路验收（控制器执行，不派子代理）

在 MuMu 模拟器上端到端验证（adb 无法输入中文，用英文提问、模型输出中文）：

- [ ] `./gradlew installDebug` 装进模拟器
- [ ] `adb shell settings put secure enabled_accessibility_services com.example.deepchat/com.example.deepchat.DeepChatAccessibilityService && adb shell settings put secure accessibility_enabled 1` 打开服务
- [ ] 对话"what is on the screen right now? use read_screen"→ 轨迹页出现 read_screen 工具卡且返回真实屏幕元素
- [ ] 「变更前确认」档下让它 tap 某个元素 → 弹出审批对话框；批准后屏幕真的点了
- [ ] "go back" → 返回生效；拒绝路径回喂后模型正常作答
- [ ] 恢复：`adb shell settings put secure enabled_accessibility_services ""`（可选）
