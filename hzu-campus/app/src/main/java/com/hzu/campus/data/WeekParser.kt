package com.hzu.campus.data

/**
 * 正方教务 周次字符串解析器。
 *
 * 实测到的真实形态（2026-11-25，湖州学院某大一班级）：
 *   11-12周                      连续区间
 *   2-3周,6-18周                 多段（最常见）
 *   2-3周,6-15周,17-18周         三段
 *   第10周                       单周次，带「第」前缀
 *
 * 尚未观测但必须防御：
 *   1-15周(单) / 2-16周(双)      奇偶
 *   1-8,10-16周                  无「周」字
 *   1-16周/1-8周                 多教师拼接
 *
 * 设计原则：解析失败不抛异常，返回空集 + 保留原文，让 UI 降级显示。
 */
object WeekParser {

    private val RANGE = Regex("""(\d{1,2})\s*[-–~至]\s*(\d{1,2})""")
    private val SINGLE = Regex("""(\d{1,2})""")
    private val ODD = Regex("""单""")
    private val EVEN = Regex("""双""")

    data class Result(
        val weeks: Set<Int>,
        val parity: Parity,
        val ok: Boolean
    ) {
        enum class Parity { NONE, ODD, EVEN }
    }

    /**
     * 解析 zcd 字段。
     * @param totalWeeks 学期总周数上限，防止脏数据展开成几百周
     */
    fun parse(raw: String?, totalWeeks: Int = 30): Result {
        if (raw.isNullOrBlank()) return Result(emptySet(), Result.Parity.NONE, false)

        // 归一化：去空白、全角转半角
        var s = raw.trim()
            .replace('（', '(').replace('）', ')')
            .replace('，', ',')
            .replace('；', ';')

        // 🔴 奇偶标记必须在删括号【之前】判断：
        //    真实写法常见 "1-15周(单)"，先把括号删了就再也看不到「单」字。
        var parity = Result.Parity.NONE
        if (ODD.containsMatchIn(s)) parity = Result.Parity.ODD
        else if (EVEN.containsMatchIn(s)) parity = Result.Parity.EVEN

        // 去掉所有「第」「周」和括号内容，只留数字、逗号、连字符
        s = s.replace("第", "")
            .replace("周", "")
            .replace(Regex("""\([^)]*\)"""), "")

        val out = sortedSetOf<Int>()

        // 按逗号（及分号）分段
        for (seg in s.split(',', ';', '、')) {
            val t = seg.trim()
            if (t.isEmpty()) continue

            val range = RANGE.find(t)
            if (range != null) {
                val a = range.groupValues[1].toIntOrNull() ?: continue
                val b = range.groupValues[2].toIntOrNull() ?: a
                val lo = minOf(a, b).coerceAtLeast(1)
                val hi = maxOf(a, b).coerceAtMost(totalWeeks)
                if (lo <= hi) for (w in lo..hi) out.add(w)
                continue
            }

            // 段内可能还有遗漏的单数字
            for (m in SINGLE.findAll(t)) {
                val w = m.value.toIntOrNull() ?: continue
                if (w in 1..totalWeeks) out.add(w)
            }
        }

        // 应用奇偶过滤（同时保留 parity 供 UI 显示「单/双」角标）
        val filtered = when (parity) {
            Result.Parity.ODD -> out.filter { it % 2 == 1 }.toSet()
            Result.Parity.EVEN -> out.filter { it % 2 == 0 }.toSet()
            Result.Parity.NONE -> out
        }

        return Result(filtered, parity, filtered.isNotEmpty())
    }

    /** 把周次集合压回可读文本，用于 UI 兜底：{2,3,6..18} -> "2-3,6-18周" */
    fun format(weeks: Set<Int>): String {
        if (weeks.isEmpty()) return ""
        val sorted = weeks.sorted()
        val parts = mutableListOf<String>()
        var start = sorted[0]
        var prev = sorted[0]
        for (i in 1 until sorted.size) {
            val w = sorted[i]
            if (w == prev + 1) {
                prev = w
            } else {
                parts += if (start == prev) "$start" else "$start-$prev"
                start = w; prev = w
            }
        }
        parts += if (start == prev) "$start" else "$start-$prev"
        return parts.joinToString(",") + "周"
    }

    /** 节次 "1-2" / "10-12" -> Pair(1,2) */
    fun parsePeriod(jcs: String?): Pair<Int, Int>? {
        if (jcs.isNullOrBlank()) return null
        val m = RANGE.find(jcs)
        if (m != null) {
            val a = m.groupValues[1].toIntOrNull() ?: return null
            val b = m.groupValues[2].toIntOrNull() ?: a
            return Pair(minOf(a, b), maxOf(a, b))
        }
        val single = SINGLE.find(jcs)?.value?.toIntOrNull() ?: return null
        return Pair(single, single)
    }
}
