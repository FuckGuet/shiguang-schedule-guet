package com.xingheyuzhuan.shiguangschedule.data.guet

/** 仅查询本人数据，不提交选课、评教、学籍修改等操作。 */
enum class GuetAcademicFeature(val title: String, val description: String) {
    GRADES("成绩查询", "各学期成绩、学分和课程性质"),
    EXAMS("考试安排", "查看教务系统公布的考试时间和地点"),
    SELECTED_COURSES("已选课程", "选择学期查看选课记录，不进行选退课"),
    TRAINING_PLAN("培养计划", "查看培养方案模块及课程要求"),
    LEVEL_SCORES("等级考试成绩", "查看等级考试原始成绩与折算成绩；旧接口需账号核验"),
    MAKEUP_EXAMS("补考/缓考安排", "查看已公布的补缓考记录；不提交报名")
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
    val semesters: List<GuetAcademicSemester> = emptyList()
)

data class GuetAcademicSemester(val id: String, val label: String)
