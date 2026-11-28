package com.hzu.campus

import com.hzu.campus.data.WeekParser
import org.junit.Assert.*
import org.junit.Test

/**
 * 周次解析回归测试。
 * 用例全部来自 2026-11-25 湖州学院真实课表抓取的 zcd 原文（班级信息已脱敏）。
 */
class WeekParserTest {

    @Test
    fun `真实数据 - 连续区间`() {
        val r = WeekParser.parse("11-12周")
        assertEquals(setOf(11, 12), r.weeks)
        assertTrue(r.ok)
    }

    @Test
    fun `真实数据 - 两段最常见`() {
        val r = WeekParser.parse("2-3周,6-18周")
        assertEquals(setOf(2, 3) + (6..18).toSet(), r.weeks)
    }

    @Test
    fun `真实数据 - 三段`() {
        val r = WeekParser.parse("2-3周,6-15周,17-18周")
        assertEquals(setOf(2, 3) + (6..15).toSet() + setOf(17, 18), r.weeks)
    }

    @Test
    fun `真实数据 - 单个周次带第字`() {
        assertEquals(setOf(10), WeekParser.parse("第10周").weeks)
        assertEquals(setOf(16), WeekParser.parse("第16周").weeks)
    }

    @Test
    fun `真实数据 - 全部 nine 种形态都能解析`() {
        val raw = listOf(
            "11-12周", "11-18周", "15-18周", "6-13周", "7-12周",
            "2-3周,6-18周", "2-3周,6-15周,17-18周", "第10周", "第16周"
        )
        raw.forEach {
            val r = WeekParser.parse(it)
            assertTrue("解析失败: $it", r.ok)
            assertTrue("空结果: $it", r.weeks.isNotEmpty())
        }
    }

    @Test
    fun `防御 - 单周标记`() {
        val r = WeekParser.parse("1-15周(单)")
        assertEquals(setOf(1, 3, 5, 7, 9, 11, 13, 15), r.weeks)
        assertEquals(WeekParser.Result.Parity.ODD, r.parity)
    }

    @Test
    fun `防御 - 双周标记`() {
        val r = WeekParser.parse("2-16周(双)")
        assertEquals((2..16 step 2).toSet(), r.weeks)
        assertEquals(WeekParser.Result.Parity.EVEN, r.parity)
    }

    @Test
    fun `防御 - 无周字的区间`() {
        assertEquals(setOf(1, 2, 3, 4, 5, 6, 7, 8, 10, 11, 12, 13, 14, 15, 16),
            WeekParser.parse("1-8,10-16周").weeks)
    }

    @Test
    fun `防御 - 全角逗号和括号`() {
        // 1-8周（单），10-16周 —— 「单」在括号里，缺失会退化成全周次
        val r = WeekParser.parse("1-8周（单），10-16周")
        assertTrue(r.ok)
        // 注意：整串带「单」时，奇偶过滤作用于全部区段（正方语义如此）
        assertEquals(WeekParser.Result.Parity.ODD, r.parity)
        assertTrue("应包含第 1 周", 1 in r.weeks)
        assertTrue("应包含第 15 周(来自 10-16 段的奇数)", 15 in r.weeks)
        assertFalse("偶数周应被过滤", 2 in r.weeks)
    }

    @Test
    fun `防御 - 全角逗号不影响分段`() {
        // 不带奇偶标记时，全角逗号必须能正确分段（注意 9 周确实不在范围内）
        val r = WeekParser.parse("1-8周，10-16周")
        assertEquals((1..8).toSet() + (10..16).toSet(), r.weeks)
    }

    @Test
    fun `防御 - 脏数据不崩溃`() {
        listOf(null, "", "  ", "abc", "1-", "-5", "0周", "99-100周").forEach {
            val r = WeekParser.parse(it)
            assertNotNull("崩溃于 $it", r)
        }
    }

    @Test
    fun `防御 - 超范围周次被截断`() {
        val r = WeekParser.parse("1-99周", totalWeeks = 20)
        assertEquals((1..20).toSet(), r.weeks)
    }

    @Test
    fun `格式化 - 压回可读文本`() {
        assertEquals("1-3周", WeekParser.format(setOf(1, 2, 3)))
        assertEquals("1-3,6-7周", WeekParser.format(setOf(1, 2, 3, 6, 7)))
        assertEquals("5周", WeekParser.format(setOf(5)))
        assertEquals("", WeekParser.format(emptySet()))
    }

    @Test
    fun `节次解析`() {
        assertEquals(Pair(1, 2), WeekParser.parsePeriod("1-2"))
        assertEquals(Pair(10, 12), WeekParser.parsePeriod("10-12"))
        assertEquals(Pair(3, 5), WeekParser.parsePeriod("3-5"))
        assertEquals(Pair(4, 4), WeekParser.parsePeriod("4"))
        assertNull(WeekParser.parsePeriod(""))
        assertNull(WeekParser.parsePeriod(null))
    }
}
