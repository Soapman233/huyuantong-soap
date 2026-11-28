package com.hzu.campus.data

/** 一门课的一个上课时段（教务 kbList 的一行） */
data class ClassSlot(
    val courseName: String,
    val courseCode: String,
    val classId: String,          // jxb_id
    val teacher: String,
    val classroom: String,
    val building: String,         // lh
    val weekday: Int,             // 1..7
    val startPeriod: Int,         // 起始小节
    val endPeriod: Int,           // 结束小节
    val weeks: Set<Int>,          // 展开后的周次
    val rawZcd: String,           // 原始周次串，永远保留
    val credit: String,
    val courseType: String,       // kcxz 必修/选修
    val campus: String
) {
    /** 单双周标记：所有周次奇偶一致才标 */
    val parity: Parity
        get() {
            if (weeks.isEmpty()) return Parity.NONE
            val odd = weeks.count { it % 2 == 1 }
            return when {
                odd == weeks.size -> Parity.ODD
                odd == 0 -> Parity.EVEN
                else -> Parity.NONE
            }
        }

    enum class Parity { NONE, ODD, EVEN }
}

data class StudentInfo(
    val xh: String,
    val name: String,
    val className: String,   // BJMC
    val major: String,       // ZYMC
    val year: String,        // NJDM_ID
    val termName: String,    // XNMC e.g. 2025-2026
    val termInYear: String   // XQM  3=秋 12=春
)

data class Timetable(
    val student: StudentInfo,
    val slots: List<ClassSlot>,
    val practice: List<ClassSlot>,   // sjkList：无固定时间的实践课
    val semesterCode: String         // "2025-3"
)

data class GradeItem(
    val courseName: String,
    val credit: Double,
    val score: String,       // cj
    val gpa: Double,         // jd
    val teacher: String,
    val examType: String,    // ksxz
    val year: String,        // xnmmc
    val term: String,        // xqmmc
    val category: String,    // kclbmc
    val college: String      // kkbmmc
)

data class GradeReport(
    val items: List<GradeItem>,
    val totalCredit: Double,
    val weightedGpa: Double
)

data class ExamItem(
    val courseName: String,
    val date: String,        // 2026-07-06
    val startTime: String,   // 08:30
    val endTime: String,     // 10:30
    val classroom: String,
    val seat: String,
    val session: String,     // ksmc
    val teacher: String,
    val credit: String
)
