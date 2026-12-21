package com.xingheyuzhuan.shiguangschedule.data.guet

import kotlin.math.roundToInt

data class GuetGpaSummary(
    val countedCourses: Int,
    val skippedCourses: Int,
    val totalCredits: Double,
    val weightedScore: Double,
    val gpaFivePoint: Double
)

/**
 * 本地成绩加权与五分制绩点估算器（参考 apk-b Grades 等级折算规则）。
 * 结果仅供个人参考，官方学分绩以教务系统公布为准。
 */
object GuetGpaCalculator {
    fun scoreToNumeric(raw: String): Double? {
        val text = raw.trim()
        if (text.isEmpty()) return null
        text.toDoubleOrNull()?.let { numeric ->
            return if (numeric in 0.0..100.0) numeric else null
        }
        return when {
            text.contains("优秀") || text == "优" -> 90.0
            text.contains("良好") || text == "良" -> 85.0
            text.contains("中等") || text == "中" -> 75.0
            text.contains("不合格") || text.contains("不及格") -> 40.0
            text.contains("合格") || text.contains("及格") -> 65.0
            else -> null
        }
    }

    fun scoreToFivePoint(score: Double): Double {
        if (score < 60.0) return 0.0
        return ((score - 50.0) / 10.0).coerceIn(0.0, 5.0)
    }

    fun summarize(entries: List<GuetAcademicEntry>): GuetGpaSummary? {
        if (entries.isEmpty()) return null
        var counted = 0
        var skipped = 0
        var totalCredits = 0.0
        var weightedScoreSum = 0.0
        var weightedGpaSum = 0.0

        entries.forEach { entry ->
            val fieldsMap = entry.fields.toMap()
            val credit = fieldsMap["学分"]?.trim()?.toDoubleOrNull()
            val score = fieldsMap["成绩"]?.let { scoreToNumeric(it) }
            if (credit == null || credit <= 0.0 || score == null) {
                skipped++
            } else {
                counted++
                totalCredits += credit
                weightedScoreSum += credit * score
                weightedGpaSum += credit * scoreToFivePoint(score)
            }
        }
        if (counted == 0 || totalCredits <= 0.0) return null
        return GuetGpaSummary(
            countedCourses = counted,
            skippedCourses = skipped,
            totalCredits = round2(totalCredits),
            weightedScore = round2(weightedScoreSum / totalCredits),
            gpaFivePoint = round2(weightedGpaSum / totalCredits)
        )
    }

    private fun round2(value: Double): Double = (value * 100.0).roundToInt() / 100.0
}
