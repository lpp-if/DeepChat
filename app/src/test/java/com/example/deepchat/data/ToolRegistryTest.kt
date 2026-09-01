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
