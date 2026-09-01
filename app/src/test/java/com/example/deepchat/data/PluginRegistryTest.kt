package com.example.deepchat.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** 插件注册表：清单解析/校验/目录加载/转 ApiTool/GET query 构造 */
class PluginRegistryTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private fun fullJson() = """
        {
          "id": "weather_query",
          "description": "查询天气",
          "parameters": {
            "type": "object",
            "properties": {"latitude": {"type": "number", "description": "纬度"}},
            "required": ["latitude"]
          },
          "url": "https://api.open-meteo.com/v1/forecast",
          "method": "GET",
          "extraParams": {"current_weather": "true"},
          "readOnly": true
        }
    """.trimIndent()

    // ---------- parse：合法与非法 ----------

    @Test
    fun parse_完整清单_字段齐全() {
        val m = PluginRegistry.parse(fullJson())
        assertNotNull(m)
        m!!
        assertEquals("weather_query", m.id)
        assertEquals("查询天气", m.description)
        assertEquals("GET", m.method)
        assertEquals("https://api.open-meteo.com/v1/forecast", m.url)
        assertEquals(mapOf("current_weather" to "true"), m.extraParams)
        assertTrue(m.readOnly)
        assertEquals(1, m.parameters?.properties?.size)
    }

    @Test
    fun parse_缺省_method默认POST_readOnly默认false() {
        val m = PluginRegistry.parse(
            """{"id":"t","description":"d","url":"https://x.dev/api"}"""
        )
        assertNotNull(m)
        m!!
        assertEquals("POST", m.method)
        assertEquals(false, m.readOnly)
        assertNull(m.parameters)
    }

    @Test
    fun parse_缺id或缺description或缺url_都算废() {
        assertNull(PluginRegistry.parse("""{"description":"d","url":"https://x.dev"}"""))
        assertNull(PluginRegistry.parse("""{"id":"t","url":"https://x.dev"}"""))
        assertNull(PluginRegistry.parse("""{"id":"t","description":"d"}"""))
    }

    @Test
    fun parse_非http_url与非法method_拒收() {
        assertNull(PluginRegistry.parse("""{"id":"t","description":"d","url":"ftp://x.dev"}"""))
        assertNull(PluginRegistry.parse("""{"id":"t","description":"d","url":"https://x.dev","method":"PUT"}"""))
    }

    @Test
    fun parse_非法JSON_返回null不抛() {
        assertNull(PluginRegistry.parse("{ 不是 json"))
    }

    @Test
    fun parse_id只允许字母数字下划线连字符() {
        assertNull(PluginRegistry.parse("""{"id":"坏 名字","description":"d","url":"https://x.dev"}"""))
        assertNotNull(PluginRegistry.parse("""{"id":"my-tool_2","description":"d","url":"https://x.dev"}"""))
    }

    // ---------- load：目录扫描 ----------

    @Test
    fun load_目录不存在_返回空不抛() {
        assertTrue(PluginRegistry.load(File(tmp.root, "nope")).isEmpty())
    }

    @Test
    fun load_坏文件与非json跳过_好清单保留() {
        tmp.newFile("good.json").writeText(fullJson())
        tmp.newFile("broken.json").writeText("{ 烂的")
        tmp.newFile("notes.txt").writeText("不是 json 文件")
        val list = PluginRegistry.load(tmp.root)
        assertEquals(1, list.size)
        assertEquals("weather_query", list[0].id)
    }

    @Test
    fun load_同id按文件名序先到先得() {
        tmp.newFile("a_weather.json").writeText(
            """{"id":"weather","description":"来自a","url":"https://a.dev"}"""
        )
        tmp.newFile("b_weather.json").writeText(
            """{"id":"weather","description":"来自b","url":"https://b.dev"}"""
        )
        val list = PluginRegistry.load(tmp.root)
        assertEquals(1, list.size)
        assertEquals("来自a", list[0].description)
    }

    // ---------- toApiTools ----------

    @Test
    fun toApiTools_映射name与description_无参数给空schema() {
        val m = PluginRegistry.parse("""{"id":"t1","description":"工具一","url":"https://x.dev"}""")!!
        val tools = PluginRegistry.toApiTools(listOf(m))
        assertEquals(1, tools.size)
        assertEquals("t1", tools[0].function.name)
        assertEquals("工具一", tools[0].function.description)
        assertEquals("object", tools[0].function.parameters.type)
        assertEquals("function", tools[0].type)
    }

    // ---------- buildQuery ----------

    @Test
    fun buildQuery_基础类型与extra合并_键值做URL编码() {
        val args = PluginRegistry.parseJson("""{"city":"北 京","days":3,"rain":true}""")!!
        val q = PluginRegistry.buildQuery(args, mapOf("key" to "a&b"))!!
        assertTrue(q.contains("city=%E5%8C%97+%E4%BA%AC"))
        assertTrue(q.contains("days=3"))
        assertTrue(q.contains("rain=true"))
        assertTrue(q.contains("key=a%26b"))
    }

    @Test
    fun buildQuery_嵌套对象拒收_空参数返回空串() {
        val nested = PluginRegistry.parseJson("""{"opt":{"a":1}}""")!!
        assertNull(PluginRegistry.buildQuery(nested, null))
        val empty = PluginRegistry.parseJson("""{}""")!!
        assertEquals("", PluginRegistry.buildQuery(empty, null))
    }
}
