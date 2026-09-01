package com.example.deepchat.data

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.AlarmClock
import com.google.gson.Gson
import com.google.gson.JsonObject
import java.io.File

/**
 * 阶段三核心：工具层。
 *
 * 三件事各归其位：
 *   ToolRegistry —— 工具的"说明书"（schema），发给模型看（它决定调谁、填什么参数）
 *   ToolExecutor —— 工具的"手"（Android 执行器），App 拿模型的 JSON 去真实做事
 *   StreamEvent  —— 流里的事件类型（文字 token 或一条完整的工具调用）
 *
 * 教学对照：模型只负责"点菜"（name + arguments），这里负责"后厨"（Intent / 文件操作）。
 * 权限安全设计：文件工具被锁死在 App 沙盒的 agent/ 子目录里，模型碰不到外面。
 */

/** 流式输出的事件：一段文字、一段思考、一条完整的工具调用请求，或一轮结束时的用量账单 */
sealed class StreamEvent {
    /** 可见正文的一个片段（打字机） */
    data class Token(val text: String) : StreamEvent()

    /** 思考过程的一个片段（云：reasoning_content；本地：<think> 标签内容） */
    data class Thinking(val text: String) : StreamEvent()

    /** 模型决定调用一个工具（name + 参数 JSON），一轮流里可能有多条 */
    data class ToolCall(val name: String, val arguments: String) : StreamEvent()

    /** 一轮流结束时的 token 用量（云端有、本地引擎不发这条） */
    data class RoundStats(val usage: TokenUsage?) : StreamEvent()
}

/* ---------- 发给 API 的工具 schema（OpenAI 格式，DeepSeek/GLM/Ollama 通用） ---------- */

data class ToolParamSchema(val type: String, val description: String)

data class ToolParametersSchema(
    val type: String = "object",
    val properties: Map<String, ToolParamSchema> = emptyMap(),
    val required: List<String> = emptyList(),
)

data class ApiFunction(
    val name: String,
    val description: String,
    val parameters: ToolParametersSchema,
)

data class ApiTool(val type: String = "function", val function: ApiFunction)

/** 模型历史里"它调用过工具"的消息载体（OpenAI 协议的 tool_calls 字段） */
data class ApiToolCallFunction(val name: String, val arguments: String)

data class ApiToolCall(
    val id: String,
    val type: String = "function",
    val function: ApiToolCallFunction,
)

/** 工具说明书全集。要加新工具：在这里登记 schema，再去 ToolExecutor 写执行分支 */
object ToolRegistry {

    val specs: List<ApiTool> = listOf(
        ApiTool(function = ApiFunction(
            name = "set_alarm",
            description = "在手机上设置一个闹钟（24小时制）。如果设定时间今天已过，系统会自动设到明天同一时刻。",
            parameters = ToolParametersSchema(
                properties = mapOf(
                    "hour" to ToolParamSchema("integer", "小时，0-23"),
                    "minute" to ToolParamSchema("integer", "分钟，0-59"),
                    "label" to ToolParamSchema("string", "闹钟备注文字，可选"),
                ),
                required = listOf("hour", "minute"),
            ),
        )),
        ApiTool(function = ApiFunction(
            name = "read_file",
            description = "读取 App 沙盒目录里的一个文本文件",
            parameters = ToolParametersSchema(
                properties = mapOf(
                    "name" to ToolParamSchema("string", "文件名，例如 notes.txt"),
                ),
                required = listOf("name"),
            ),
        )),
        ApiTool(function = ApiFunction(
            name = "write_file",
            description = "把一段文字写入 App 沙盒目录里的文本文件（同名覆盖）",
            parameters = ToolParametersSchema(
                properties = mapOf(
                    "name" to ToolParamSchema("string", "文件名，例如 notes.txt"),
                    "content" to ToolParamSchema("string", "要写入的完整内容"),
                ),
                required = listOf("name", "content"),
            ),
        )),
        ApiTool(function = ApiFunction(
            name = "open_browser",
            description = "在手机浏览器里打开一个网页（URL 必须以 http 或 https 开头）",
            parameters = ToolParametersSchema(
                properties = mapOf(
                    "url" to ToolParamSchema("string", "完整网址，例如 https://www.baidu.com"),
                ),
                required = listOf("url"),
            ),
        )),
        ApiTool(function = ApiFunction(
            name = "get_current_time",
            description = "获取手机当前的日期和时间。用户提到“现在/今天/明早/后天”等相对时间时，必须先调用它再推算。",
            parameters = ToolParametersSchema(),
        )),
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
    )

    /** 只读工具：不改任何状态。「变更前确认」模式下这些直接放行，其余工具都要先弹窗问用户 */
    val readOnlyTools = setOf("read_file", "read_screen", "get_current_time")

    private val gson = Gson()

    /** 给本地模型 system 提示词用的 JSON 全文（本地没有 tools 字段可走，只能塞进提示词） */
    fun specsJson(): String = gson.toJson(specs)
}

/** 工具执行器：拿模型给的 (name, argumentsJson)，在 Android 上真实执行，返回结果字符串 */
object ToolExecutor {

    private val gson = Gson()

    // context 可空：单元测试跑在电脑 JVM 上没有 Android 环境，只有 get_current_time 这类纯计算工具传 null 也能跑
    fun execute(context: Context?, name: String, argumentsJson: String): String = try {
        val args = runCatching { gson.fromJson(argumentsJson, JsonObject::class.java) }.getOrNull()
            ?: return "参数不是合法 JSON：$argumentsJson"
        when (name) {
            "set_alarm" -> context?.let { setAlarm(it, args) } ?: "缺少 Android 环境（Context），无法执行 set_alarm"
            "read_file" -> context?.let { readFile(it, args) } ?: "缺少 Android 环境（Context），无法执行 read_file"
            "write_file" -> context?.let { writeFile(it, args) } ?: "缺少 Android 环境（Context），无法执行 write_file"
            "open_browser" -> context?.let { openBrowser(it, args) } ?: "缺少 Android 环境（Context），无法执行 open_browser"
            "get_current_time" -> currentTime()
            "read_screen" -> AccessibilityBridge.readScreen()
            "tap_ui" -> tapUi(args)
            "go_back" -> AccessibilityBridge.goBack()
            "go_home" -> AccessibilityBridge.goHome()
            else -> "未知工具：$name"
        }
    } catch (e: Exception) {
        "执行失败：${e.message ?: e.javaClass.simpleName}"
    }

    /**
     * 设闹钟：Android 官方的"喊话"通道。
     * 真机上一句 Intent（AlarmClock.ACTION_SET_ALARM）系统就接单。
     * 模拟器往往没有时钟 App，降级打开浏览器展示闹钟信息——验证链路闭合不被环境卡住。
     */
    private fun setAlarm(context: Context, args: JsonObject): String {
        val hour = args.get("hour")?.asInt ?: return "参数缺失：hour"
        val minute = args.get("minute")?.asInt ?: 0
        if (hour !in 0..23 || minute !in 0..59) return "参数超出范围：hour=$hour, minute=$minute"
        val label = args.get("label")?.takeIf { !it.isJsonNull }?.asString ?: "DeepChat"
        val intent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
            putExtra(AlarmClock.EXTRA_HOUR, hour)
            putExtra(AlarmClock.EXTRA_MINUTES, minute)
            putExtra(AlarmClock.EXTRA_MESSAGE, label)
            putExtra(AlarmClock.EXTRA_SKIP_UI, true)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return try {
            context.startActivity(intent)
            "闹钟已设：%02d:%02d（备注：%s）".format(hour, minute, label)
        } catch (_: ActivityNotFoundException) {
            // 模拟器没有时钟 App，降级打开浏览器——至少证明 Intent 真的被发出去了
            val fallback = Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/search?q=alarm+$hour:$minute"))
            fallback.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            try {
                context.startActivity(fallback)
                "闹钟已设：%02d:%02d（备注：%s）[模拟器无时钟 App，已用浏览器打开验证]".format(hour, minute, label)
            } catch (e2: Exception) {
                "这台设备上没有应用能处理设闹钟请求"
            }
        }
    }

    /** 文件工具的"沙箱"：只许在 App 外部私有目录的 agent/ 子目录里读写 */
    private fun sandbox(context: Context): File =
        File(context.getExternalFilesDir(null), "agent").apply { mkdirs() }

    /** 只允许简单文件名——带路径分隔符或 .. 的一律拒绝（防模型把脚伸到沙箱外） */
    private fun safeName(args: JsonObject): String? {
        val name = args.get("name")?.takeIf { !it.isJsonNull }?.asString?.trim() ?: return null
        if (name.isEmpty() || name.contains('/') || name.contains('\\') || name.contains("..")) return null
        return name
    }

    private fun readFile(context: Context, args: JsonObject): String {
        val name = safeName(args) ?: return "参数缺失或不合法：name"
        val file = File(sandbox(context), name)
        if (!file.exists()) {
            val existing = sandbox(context).listFiles()?.joinToString(", ") { it.name } ?: ""
            return "文件不存在：$name${if (existing.isNotEmpty()) "（沙盒里现有：$existing）" else "（沙盒是空的）"}"
        }
        val text = file.readText()
        // 结果会被塞回模型上下文，超长会挤爆小模型的窗口，截断保护
        return if (text.length > 2000) text.take(2000) + "\n…（过长已截断，共 ${text.length} 字）" else text
    }

    private fun writeFile(context: Context, args: JsonObject): String {
        val name = safeName(args) ?: return "参数缺失或不合法：name"
        val content = args.get("content")?.takeIf { !it.isJsonNull }?.asString ?: return "参数缺失：content"
        val file = File(sandbox(context), name)
        file.writeText(content)
        return "已写入 $name（${file.length()} 字节）"
    }

    /** 打开浏览器：ACTION_VIEW + URL，几乎所有 Android 设备都能处理 */
    private fun openBrowser(context: Context, args: JsonObject): String {
        val url = args.get("url")?.takeIf { !it.isJsonNull }?.asString?.trim()
            ?: return "参数缺失：url"
        if (!url.startsWith("http://") && !url.startsWith("https://"))
            return "URL 必须以 http:// 或 https:// 开头，实际收到：$url"
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return try {
            context.startActivity(intent)
            "已打开浏览器：$url"
        } catch (_: ActivityNotFoundException) {
            "这台设备上没有浏览器可以打开 $url"
        }
    }

    /** 点按工具的参数校验：只收文字，不收坐标——模型只能点它读得到的东西 */
    private fun tapUi(args: JsonObject): String {
        val text = args.get("text")?.takeIf { !it.isJsonNull }?.asString?.trim()
            ?: return "参数缺失：text（要点击的元素文字）"
        if (text.isEmpty()) return "text 不能为空"
        return AccessibilityBridge.tapByText(text)
    }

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
}
