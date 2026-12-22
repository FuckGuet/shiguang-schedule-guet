package com.xingheyuzhuan.shiguangschedule.data.guet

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
    val dynamics: List<GuetCourseDynamicItem> = emptyList()
)

data class GuetCourseDetail(
    val homeworks: List<GuetCourseHomework>,
    val bulletins: List<GuetCourseBulletin>,
    val rollcalls: List<GuetCourseRollcall>
)
