package com.xingheyuzhuan.shiguangschedule.data.guet

/** 仅查询本人数据或全校公开开课信息，不提交选课、评教、学籍修改等操作。 */
enum class GuetAcademicFeature(val title: String, val description: String) {
    GRADES("成绩查询", "各学期成绩、学分与课程性质"),
    LAB_SCHEDULE("实验课表", "查看前后各 240 天的实验安排"),
    EXAMS("考试安排", "查看教务系统公布的考试时间地点"),
    SELECTED_COURSES("已选课程", "按学期查看已选教学班记录"),
    TRAINING_PLAN("培养方案", "查看培养方案模块与课程要求"),
    ALL_SCHOOL_COURSES("全校开课", "按学期检索全校教学班与余量"),
    STUDENT_PROFILE("学籍信息", "查看姓名、学院、专业与培养层次")
}

data class GuetAcademicEntry(
    val title: String,
    val subtitle: String = "",
    val fields: List<Pair<String, String>> = emptyList()
)

data class GuetAcademicResult(
    val feature: GuetAcademicFeature,
    val ok: Boolean,
    val message: String,
    val entries: List<GuetAcademicEntry> = emptyList(),
    val semesters: List<GuetAcademicSemester> = emptyList(),
    val page: Int = 1,
    val hasMore: Boolean = false,
    val totalCount: Int = entries.size,
    val needCaptcha: Boolean = false
)

data class GuetAcademicSemester(val id: String, val label: String)
