package com.example.deepchat.data

import com.google.gson.Gson
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.net.URLEncoder

/**
 * 万物皆插件·第一步：声明式工具注册表。
 *
 * 插件 = 外部目录里的一个 JSON 清单（不发版不编译，扔进目录重启生效）：
 *   { "id": "weather_query",            // 工具名，模型按它点菜（字母数字下划线连字符）
 *     "description": "查询天气...",      // 给模型看的说明书
 *     "parameters": { ... },           // OpenAI 参数 schema，可选
 *     "url": "https://...",            // HTTP 调用点
 *     "method": "GET",                 // 缺省 POST，只认 GET/POST
 *     "extraParams": {"k":"v"},        // 固定参数：GET 进 query，POST 进 body
 *     "readOnly": true }               // true = "变更前确认"档免审批（等同 read_file）
 *
 * 内置 4 个工具（ToolRegistry）一条不动，插件只是叠加：请求时两个来源合并发模型，
 * 执行时先查插件再落内置。目录用外部私有区（getExternalFilesDir/plugins）：
 * adb 能直接 push，和模型文件同一个路数。进程内只在启动时读一次——工具集冻结，
 * 请求前缀才稳定，提示词缓存命中率才有意义。
 */

data class PluginManifest(
    val id: String? = null,
    val description: String? = null,
    val parameters: ToolParametersSchema? = null,
    val url: String? = null,
    val method: String? = null,
    /** 固定附加参数：GET 合并进 query，POST 合并进 body（字符串值） */
    val extraParams: Map<String, String>? = null,
    /** true = 只读工具，confirm 档免审批；缺省按可变更处理（宁多问一次） */
    val readOnly: Boolean = false,
)

object PluginRegistry {

    private val gson = Gson()

    /** 单清单解析+校验：缺字段/非法 URL/越界方法/非法 JSON 一律 null（废清单跳过不炸） */
    fun parse(json: String): PluginManifest? {
        val m = runCatching { gson.fromJson(json, PluginManifest::class.java) }.getOrNull() ?: return null
        val id = m.id?.trim() ?: return null
        if (!id.matches(Regex("[A-Za-z0-9_-]{1,64}"))) return null
        if (m.description.isNullOrBlank()) return null
        val url = m.url?.trim() ?: return null
        if (!url.startsWith("http://") && !url.startsWith("https://")) return null
        val method = (m.method ?: "POST").uppercase()
        if (method !in setOf("GET", "POST")) return null
        return m.copy(id = id, description = m.description.trim(), url = url, method = method)
    }

    /** 扫目录：按文件名排序、只认 *.json、坏文件跳过、同 id 先到先得 */
    fun load(dir: File): List<PluginManifest> {
        val files = dir.listFiles { f -> f.isFile && f.extension.equals("json", ignoreCase = true) }
            ?: return emptyList()
        return files.sortedBy { it.name }
            .mapNotNull { f -> runCatching { parse(f.readText()) }.getOrNull() }
            .distinctBy { it.id }
    }

    /** 拼进请求的说明书：和内置工具同一个 ApiTool 格式，模型分不出谁是插件 */
    fun toApiTools(manifests: List<PluginManifest>): List<ApiTool> = manifests.map { m ->
        ApiTool(function = ApiFunction(
            name = m.id!!,
            description = m.description!!,
            parameters = m.parameters ?: ToolParametersSchema(),
        ))
    }

    fun find(manifests: List<PluginManifest>, name: String): PluginManifest? =
        manifests.firstOrNull { it.id == name }

    /** 供测试与 GET 组装用：参数 JSON → JsonObject（坏 JSON 返回 null） */
    fun parseJson(json: String): JsonObject? =
        runCatching { JsonParser.parseString(json).asJsonObject }.getOrNull()

    /** GET 的 query 串：参数值只允许基础类型（嵌套对象请用 POST），extra 固定参数合并在后 */
    fun buildQuery(args: JsonObject, extra: Map<String, String>?): String? {
        val parts = mutableListOf<String>()
        fun put(k: String, v: String) {
            parts.add(URLEncoder.encode(k, "UTF-8") + "=" + URLEncoder.encode(v, "UTF-8"))
        }
        for ((k, v) in args.entrySet()) {
            val p = v.takeIf { it.isJsonPrimitive }?.asString ?: return null
            put(k, p)
        }
        extra?.forEach { (k, v) -> put(k, v) }
        return parts.joinToString("&")
    }

    /** 插件执行器：替模型去调它的 HTTP 端点，响应原文回喂。错误统一"执行失败："前缀（UI 标红靠它） */
    fun execute(client: OkHttpClient, m: PluginManifest, argumentsJson: String): String = try {
        val args = parseJson(argumentsJson) ?: return "参数不是合法 JSON：$argumentsJson"
        val request = when (m.method) {
            "GET" -> {
                val query = buildQuery(args, m.extraParams)
                    ?: return "GET 参数里只支持基础类型（数字/字符串/布尔），嵌套对象请改用 POST"
                val sep = if (query.isEmpty()) "" else if ('?' in m.url!!) "&" else "?"
                Request.Builder().url(m.url + sep + query).get().build()
            }
            else -> {
                if (!m.extraParams.isNullOrEmpty()) {
                    m.extraParams.forEach { (k, v) -> args.addProperty(k, v) }
                }
                Request.Builder().url(m.url!!)
                    .post(args.toString().toRequestBody("application/json".toMediaType()))
                    .build()
            }
        }
        client.newCall(request).execute().use { resp ->
            val text = resp.body?.string().orEmpty()
            val clipped = if (text.length > 100_000) text.take(100_000) + "\n…（过长已截断）" else text
            if (resp.isSuccessful) clipped.ifEmpty { "（HTTP ${resp.code}，响应为空）" }
            else "执行失败：HTTP ${resp.code}：${clipped.take(300)}"
        }
    } catch (e: Exception) {
        "执行失败：${e.message ?: e.javaClass.simpleName}"
    }
}
