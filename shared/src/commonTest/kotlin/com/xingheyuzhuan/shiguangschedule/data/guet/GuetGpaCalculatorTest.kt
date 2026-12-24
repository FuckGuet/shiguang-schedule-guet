package com.xingheyuzhuan.shiguangschedule.data.guet

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class GuetGpaCalculatorTest {
    private fun grade(score: String, credits: String = "1") = GuetAcademicEntry(
        "测试课程", fields = listOf("成绩" to score, "学分" to credits)
    )

    @Test fun weightsBothAveragesAndIncludesFailedCourses() {
        val rows = listOf(grade("100", "1.5"), grade("60"), grade("59", "0.5"), grade("待定"))
        val summary = assertNotNull(GuetGpaCalculator.summarize(rows))
        assertEquals(3, summary.courseCount)
        assertEquals(3.0, summary.totalCredits)
        assertEquals(239.5 / 3, summary.weightedAverage, 1e-8)
        assertEquals(8.5 / 3, summary.gpa, 1e-8)
    }

    @Test fun convertsQualitativeGradesExactly() {
        val labels = listOf("优", "良", "中", "及格", "合格", "通过", "不及格", "不合格")
        val scores = listOf(95, 85, 75, 65, 65, 65, 40, 40)
        for ((label, score) in labels.zip(scores)) {
            val summary = assertNotNull(GuetGpaCalculator.summarize(listOf(grade(label))))
            assertEquals(score.toDouble(), summary.weightedAverage)
            assertEquals(if (score < 60) 0.0 else (score - 50) / 10.0, summary.gpa)
        }
    }

    @Test fun skipsInvalidScoresAndCredits() {
        assertNull(GuetGpaCalculator.summarize(emptyList()))
        assertNull(GuetGpaCalculator.summarize(listOf(
            grade("-1"), grade("101"), grade("NaN"), grade("缺考"), grade("80", "0"),
            grade("80", "-1"), grade("80", "Infinity"), grade("80", "")
        )))
    }
}
