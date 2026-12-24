package com.xingheyuzhuan.shiguangschedule.data.guet

data class GuetGpaSummary(
    val courseCount: Int,
    val totalCredits: Double,
    val weightedAverage: Double,
    val gpa: Double
)

/** 仅按本地成绩记录估算，不推断学校的重修、免修或课程排除规则。 */
object GuetGpaCalculator {
    private fun score(value: String): Double? = when (value) {
        "优", "优秀" -> 95.0
        "良", "良好" -> 85.0
        "中", "中等" -> 75.0
        "及格", "合格", "通过" -> 65.0
        "不及格", "不合格" -> 40.0
        else -> value.toDoubleOrNull()?.takeIf { it in 0.0..100.0 }
    }

    fun summarize(entries: List<GuetAcademicEntry>): GuetGpaSummary? {
        var count = 0
        var credits = 0.0
        var weightedScores = 0.0
        var weightedPoints = 0.0
        for (entry in entries) {
            val fields = entry.fields.toMap()
            val mark = score(fields["成绩"].orEmpty().trim()) ?: continue
            val credit = fields["学分"]?.trim()?.toDoubleOrNull() ?: continue
            if (!credit.isFinite() || credit <= 0.0) continue
            val points = if (mark < 60) 0.0 else ((mark - 50) / 10.0).coerceIn(1.0, 5.0)
            credits += credit
            weightedScores += mark * credit
            weightedPoints += points * credit
            count++
        }
        if (count == 0) return null
        return GuetGpaSummary(count, credits, weightedScores / credits, weightedPoints / credits)
    }
}
