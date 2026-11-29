package com.hzu.campus

import com.hzu.campus.net.QzClient
import org.junit.Assert.*
import org.junit.Test

/**
 * 趣智客户端的确定性测试。
 *
 * 错误码体系来自 2026-11-26 实测（真实请求 v3-api.china-qzxy.cn）：
 *   errorCode=1  参数校验不通过
 *   errorCode=8  登录失效，请重新登录
 *   errorCode=12 手机号或密码错误
 */
class QzClientTest {

    private fun client(): QzClient {
        val c = QzClient()
        // 让私有方法可测：用同一个类的公开行为间接测
        return c
    }

    @Test
    fun `密码加密 - MD5后10位大写`() {
        val c = client()
        // mypassword -> 34819d7beeabb9260a5c854bc85b3e44 -> 后10位 4BC85B3E44
        // （linyu 文档里的 C854BC85B3 是它自己算错的，以 Python hashlib 实测为准）
        assertEquals("4BC85B3E44", c.encryptPassword("mypassword"))
    }

    @Test
    fun `密码加密 - 输出格式为10位十六进制大写`() {
        val c = client()
        listOf("Abcdef2025!", "123456", "x", "一个很长的密码字符串用于测试").forEach { p ->
            val out = c.encryptPassword(p)
            assertEquals("长度应为10: $p", 10, out.length)
            assertTrue("应全大写十六进制: $p", out.matches(Regex("[0-9A-F]{10}")))
        }
    }

    @Test
    fun `密码加密 - 同输入同输出`() {
        val c = client()
        assertEquals(c.encryptPassword("abc123"), c.encryptPassword("abc123"))
        assertNotEquals(c.encryptPassword("abc123"), c.encryptPassword("abc124"))
    }

    @Test
    fun `会话恢复 - 合法 JSON`() {
        val c = client()
        val ok = c.restoreSession(
            """{"loginCode":"a1b2c3d4e5f6a7b8c9d0e1f2a3b4c5d6","userId":"12345678",
                "accountId":"12345","projectId":"999","telephone":"13800001111","name":"张三"}"""
        )
        assertTrue(ok)
        val s = c.getSession()!!
        assertEquals("a1b2c3d4e5f6a7b8c9d0e1f2a3b4c5d6", s.loginCode)
        assertEquals("12345678", s.userId)
        assertEquals("999", s.projectId)
        assertEquals("张三", s.name)
        // dump 后再 restore，往返一致
        val dump = c.dumpSession()!!
        val c2 = client()
        assertTrue(c2.restoreSession(dump))
        assertEquals(s.loginCode, c2.getSession()!!.loginCode)
    }

    @Test
    fun `会话恢复 - 非法或缺失字段`() {
        val c = client()
        assertFalse("空串应失败", c.restoreSession(""))
        assertFalse("坏 JSON 应失败", c.restoreSession("not json"))
        assertFalse("缺 loginCode 应失败", c.restoreSession("""{"userId":"1"}"""))
        assertFalse("缺 userId 应失败", c.restoreSession("""{"loginCode":"abc"}"""))
        assertNull(c.getSession())
    }
}
