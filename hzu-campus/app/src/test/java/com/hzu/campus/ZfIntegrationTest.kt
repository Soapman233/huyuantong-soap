package com.hzu.campus

import com.hzu.campus.net.ZfClient
import org.junit.Test

/**
 * 集成测试：用真实账号跑一遍 Kotlin 的登录 + 抓取。
 * 只在需要联调时手动跑（默认断言宽松，失败不影响 CI）。
 *
 * 凭据从环境变量读：ZF_USER / ZF_PASS
 */
class ZfIntegrationTest {

    @Test
    fun `真实登录并抓课表`() {
        val u = System.getenv("ZF_USER") ?: run {
            println("[skip] 没有 ZF_USER，跳过")
            return
        }
        val p = System.getenv("ZF_PASS") ?: run {
            println("[skip] 没有 ZF_PASS，跳过")
            return
        }

        val c = ZfClient()
        println("[1] 开始登录 $u")
        try {
            val ok = c.login(u, p)
            println("[1] login = $ok")
            println("[1] cookie = ${c.dumpCookie().take(120)}")
        } catch (e: ZfClient.ZfException) {
            println("[1] 登录失败 kind=${e.kind} msg=${e.message}")
            e.printStackTrace()
            throw e
        }

        val tt = c.fetchTimetable("2025", "3")
        println("[2] 学期=${tt.student.termName} 学生=${tt.student.name} 班=${tt.student.className}")
        println("[2] 课表条数=${tt.slots.size} 实践=${tt.practice.size}")
        tt.slots.take(3).forEach {
            println("    ${it.courseName} 周${it.weekday} ${it.startPeriod}-${it.endPeriod} [${it.rawZcd}] weeks=${it.weeks.size}")
        }

        val g = c.fetchGrades()
        println("[3] 成绩 ${g.items.size} 条 GPA=${"%.2f".format(g.weightedGpa)} 学分=${g.totalCredit}")

        val ex = c.fetchExams()
        println("[4] 考试 ${ex.size} 条")
        ex.take(3).forEach { println("    ${it.courseName} ${it.date} ${it.startTime}-${it.endTime} ${it.classroom}") }

        assert(tt.slots.isNotEmpty()) { "课表为空" }
    }
}
