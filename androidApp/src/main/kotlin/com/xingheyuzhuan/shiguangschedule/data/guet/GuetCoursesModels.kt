package com.xingheyuzhuan.shiguangschedule.data.guet

import kotlinx.serialization.Serializable
import com.xingheyuzhuan.shiguangschedule.ui.guet.courses.TronThemeMode

enum class GuetDeadlineUrgency {
    OVERDUE,
    URGENT_24H,
    SOON_72H,
    NORMAL,
    NONE
}

data class GuetCourseTodo(
    val id: Long,
    val courseId: Long,
    val courseName: String,
    val courseCode: String,
    val title: String,
    val type: String,
    val endTimeIso: String,
    val isLocked: Boolean
)

@Serializable
data class GuetCourseItem(
    val id: Long,
    val name: String,
    val courseCode: String,
    val instructors: List<String>,
    val studyCompleteness: Double?,
    val isStarted: Boolean,
    val isClosed: Boolean
)

data class GuetCourseHomework(
    val id: Long,
    val title: String,
    val deadlineIso: String,
    val submitted: Boolean,
    val submitCount: Int,
    val score: String,
    val descriptionPlain: String,
    val isClosed: Boolean
)

data class GuetCourseBulletin(
    val id: Long,
    val title: String,
    val contentPlain: String,
    val createdAtIso: String
)

data class GuetCourseRollcall(
    val id: Long,
    val courseId: Long,
    val courseTitle: String,
    val title: String,
    val type: String,
    val status: String,
    val source: String,
    val rollcallTimeIso: String,
    val endTimeIso: String,
    val isRadar: Boolean,
    val isNumber: Boolean
)

data class GuetRecentCourse(
    val id: Long,
    val name: String,
    val courseCode: String,
    val departmentName: String
)

data class GuetCourseDynamicItem(
    val id: String,
    val title: String,
    val summary: String,
    val timeIso: String,
    val sourceLabel: String
)

data class GuetCoursesDashboard(
    val todos: List<GuetCourseTodo>,
    val courses: List<GuetCourseItem>,
    val radarRollcalls: List<GuetCourseRollcall>,
    val recentCourses: List<GuetRecentCourse> = emptyList(),
    val dynamics: List<GuetCourseDynamicItem> = emptyList(),
    val slots: List<GuetTimetableSlot> = emptyList(),
    val profile: GuetCourseProfile? = null,
    val isDemoData: Boolean = false,
    val warning: String? = null
)

data class GuetCourseDetail(
    val homeworks: List<GuetCourseHomework>,
    val bulletins: List<GuetCourseBulletin>,
    val rollcalls: List<GuetCourseRollcall>,
    val exams: List<GuetCourseExam> = emptyList(),
    val topics: List<GuetCourseTopic> = emptyList(),
    val scores: GuetCourseScoreSummary? = null,
    val warning: String? = null
)

@Serializable
data class GuetTeachingWeek(val number: Int, val startDate: String = "")

@Serializable
data class GuetTimetableSlot(
    val courseId: Long, val courseName: String, val week: GuetTeachingWeek,
    val weekday: Int, val start: String, val end: String, val room: String
)

data class GuetScoreComponent(val name: String, val weight: Double?, val score: Double?)
data class GuetCourseScoreSummary(val total: Double?, val components: List<GuetScoreComponent>)
data class GuetCourseExam(val id: Long, val title: String, val endTime: String)
data class GuetCourseTopic(val id: Long, val title: String, val summary: String)
data class GuetCourseProfile(val id: Long, val name: String, val department: String)

@Serializable
data class GuetCoursesPrefs(val theme: TronThemeMode = TronThemeMode.SYSTEM, val large: Boolean = false)
