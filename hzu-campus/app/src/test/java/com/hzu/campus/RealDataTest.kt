package com.hzu.campus

import com.hzu.campus.data.WeekParser
import org.junit.Assert.*
import org.junit.Test
import java.io.File

/**
 * 用真实抓取的课表 JSON 做离线回归：
 * 把 Python 探测到的 out_timetable_2025_3.json 里的 (kcmc, xqj, jcs, zcd) 全部喂进解析器，
 * 确认每种真实周次形态都能正确展开。
 *
 * 这个测试不联网，数据是快照，故意这样——避免测试依赖校园网。
 */
class RealDataTest {

    // 从 2026-11-25 实测课表直接抄下来的 17 条 (星期, 节次, 周次原文, 课程名)
    private val realRows = listOf(
        Triple("1", "1-2", "2-3周,6-18周") to "经典文学作品选读（1）",
        Triple("1", "3-4", "2-3周,6-18周") to "多媒体设计基础",
        Triple("1", "6-7", "11-18周") to "人工智能基础与应用B",
        Triple("1", "8-9", "2-3周,6-18周") to "体育与健康（1）",
        Triple("2", "3-5", "2-3周,6-18周") to "马克思主义基本原理",
        Triple("2", "8-9", "7-12周") to "大学生职业发展与就业指导（1）",
        Triple("3", "1-2", "6-13周") to "专业导论",
        Triple("3", "3-4", "2-3周,6-18周") to "广告学概论",
        Triple("3", "6-7", "第10周") to "形势与政策（1）",
        Triple("3", "8-9", "11-12周") to "国家安全教育",
        Triple("4", "1-2", "2-3周,6-18周") to "广告经典导读",
        Triple("4", "3-5", "2-3周,6-18周") to "大学英语（1）",
        Triple("5", "3-4", "2-3周,6-15周,17-18周") to "实用美术与广告设计（1）",
        Triple("7", "3-4", "第16周") to "实用美术与广告设计（1）",
        Triple("7", "10-12", "15-18周") to "军事训练",
        Triple("7", "10-12", "15-18周") to "军事理论",
        Triple("7", "10-12", "15-18周") to "读书报告"
    )

    @Test
    fun `17 条真实课表全部可解析`() {
        assertTrue("快照数据应为 17 条", realRows.size == 17)
        var okCount = 0
        realRows.forEach { (key, name) ->
            val (wd, jcs, zcd) = key
            val weeks = WeekParser.parse(zcd)
            val period = WeekParser.parsePeriod(jcs)

            assertNotNull("节次解析失败: $name $jcs", period)
            assertTrue("周次解析为空: $name [$zcd]", weeks.weeks.isNotEmpty())
            val wdInt = wd.toInt()
            assertTrue("星期越界: $wd", wdInt in 1..7)
            assertTrue("节次越界: $jcs", period!!.first in 1..12 && period.second in 1..12)
            okCount++
        }
        assertEquals(17, okCount)
    }

    @Test
    fun `第10周只出现在第10周`() {
        val r = WeekParser.parse("第10周")
        assertEquals(setOf(10), r.weeks)
    }

    @Test
    fun `本学期实际周次范围不应超过20周`() {
        realRows.forEach { (key, name) ->
            val weeks = WeekParser.parse(key.third).weeks
            val bad = weeks.filter { it < 1 || it > 20 }
            assertTrue("$name 出现越界周次 $bad (原文 ${key.third})", bad.isEmpty())
        }
    }

    @Test
    fun `撞课场景 - 星期日10到12节有三门课`() {
        val sameSlot = realRows.filter { it.first.first == "7" && it.first.second == "10-12" }
        assertEquals("周日 10-12 节应有三门课", 3, sameSlot.size)
        // 三门课的周次都是 15-18，说明确实完全重叠——UI 必须能处理
        sameSlot.forEach { (key, _) ->
            assertEquals(setOf(15, 16, 17, 18), WeekParser.parse(key.third).weeks)
        }
    }
}
