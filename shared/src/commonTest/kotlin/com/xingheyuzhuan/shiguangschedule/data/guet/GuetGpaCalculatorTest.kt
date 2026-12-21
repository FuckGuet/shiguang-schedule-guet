package com.xingheyuzhuan.shiguangschedule.data.guet

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class GuetGpaCalculatorTest {
    @Test
    fun calculatesWeightedScoreAndFivePointGpaIncludingRatingGrades() {
        val entries = listOf(
            GuetAcademicEntry("高等数学", "2025-2026-1", listOf("成绩" to "90", "学分" to "4.0")),
            GuetAcademicEntry("大学体育", "2025-2026-1", listOf("成绩" to "良", "学分" to "1.0")),
            GuetAcademicEntry("未公布课程", "2025-2026-1", listOf("成绩" to "", "学分" to "2.0"))
        )
        val summary = GuetGpaCalculator.summarize(entries)!!
        assertEquals(2, summary.countedCourses)
        assertEquals(1, summary.skippedCourses)
        assertEquals(5.0, summary.totalCredits)
        // (4*90 + 1*85) / 5 = 89.0
        assertEquals(89.0, summary.weightedScore)
        // (4*4.0 + 1*3.5) / 5 = 3.9
        assertEquals(3.9, summary.gpaFivePoint)
    }

    @Test
    fun failingGradeProducesZeroFivePointGpa() {
        val entries = listOf(
            GuetAcademicEntry("某必修", "2025-2026-1", listOf("成绩" to "不及格", "学分" to "2.0"))
        )
        val summary = GuetGpaCalculator.summarize(entries)!!
        assertEquals(40.0, summary.weightedScore)
        assertEquals(0.0, summary.gpaFivePoint)
    }

    @Test
    fun returnsNullWhenNoValidCreditsOrScoresExist() {
        assertNull(GuetGpaCalculator.summarize(emptyList()))
        assertNull(
            GuetGpaCalculator.summarize(
                listOf(GuetAcademicEntry("体育", "", listOf("成绩" to "待定", "学分" to "0")))
            )
        )
    }
}
