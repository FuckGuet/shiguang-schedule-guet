package com.xingheyuzhuan.shiguangschedule.data.guet

import kotlinx.serialization.json.*
import org.jsoup.Jsoup

/** 桂电本科新一代教务系统只读响应解析器。 */
internal object GuetAcademicParser {
    private val json = Json { ignoreUnknownKeys = true }
    private fun obj(raw: String) = json.parseToJsonElement(raw) as? JsonObject
        ?: error("响应不是 JSON 对象")
    private fun JsonObject.text(key: String): String {
        val el = get(key) ?: return ""
        return when (el) {
            is JsonPrimitive -> el.contentOrNull.orEmpty()
            is JsonObject -> el.text("nameZh").ifBlank { el.text("name") }.ifBlank { el.text("textZh") }
            else -> ""
        }
    }
    private fun JsonObject.child(key: String) = get(key) as? JsonObject ?: JsonObject(emptyMap())
    private fun fields(vararg pairs: Pair<String, String>) = pairs.filter { it.second.isNotBlank() }
    private fun plain(value: String) = Jsoup.parseBodyFragment(value).text()

    fun studentId(html: String, username: String): String {
        val scripts = Jsoup.parse(html).select("script").joinToString("\n") { it.data() }
        val assignment = Regex("\\bstudentsList\\s*=\\s*").find(scripts)
            ?: error("学生信息页缺少 studentsList，暂不猜测学生编号")
        val parser = GuetPageLiteral(scripts, assignment.range.last + 1)
        val students = parser.parse() as? JsonArray ?: error("studentsList 格式异常")
        parser.assignmentEnd()
        val matches = students.mapNotNull { it as? JsonObject }
            .filter { it.text("code").equals(username, ignoreCase = true) }
        require(matches.size == 1) { "学生信息页中没有匹配当前学号的 studentId" }
        return matches.single().text("id").takeIf { it.matches(Regex("[0-9]+")) }
            ?: error("学生信息页中没有匹配当前学号的 studentId")
    }

    /** 二级回退：从 /student/for-std/student-info 重定向后的 /info/{id} 提取，同时校验页面包含当前学号。 */
    fun studentIdFromRedirect(path: String, html: String, username: String): String? {
        if (username.isBlank()) return null
        val id = Regex("/info/([0-9]+)(?:/|$)").find(path)?.groupValues?.getOrNull(1) ?: return null
        return if (html.contains(username, ignoreCase = true)) id else null
    }

    /** 从 /student/for-std/course-select HTML 提取选课微服务 SSO JWT。 */
    fun ssoToken(html: String): String? =
        Regex("course-selection/\\?token=([A-Za-z0-9_\\-.]+)").find(html)?.groupValues?.getOrNull(1)

    /** 从选课微服务 /multiple-students 响应中解析与当前学号一致的 studentId。 */
    fun studentIdFromMultipleStudents(raw: String, username: String): String? {
        val list = extractStudentObjects(raw) ?: return null
        val matches = list.filter { it.text("code").equals(username, ignoreCase = true) }
        if (matches.size == 1) {
            return matches.single().text("id").takeIf { it.matches(Regex("[0-9]+")) }
        }
        return null
    }

    /** 解析学籍档案（兼容 /multiple-students JSON 与 student-info 的 studentsList HTML）。 */
    fun studentProfileFromApi(raw: String, username: String): List<GuetAcademicEntry> {
        val list = extractStudentObjects(raw) ?: return emptyList()
        val matches = list.filter { it.text("code").equals(username, ignoreCase = true) }
        val target = when {
            matches.size == 1 -> matches.single()
            matches.isEmpty() -> error("学籍接口未匹配到当前学号")
            else -> error("学籍接口返回多条匹配记录")
        }
        return listOf(formatStudentProfile(target, username))
    }

    fun studentProfileFromHtml(html: String, username: String): List<GuetAcademicEntry> {
        val scripts = Jsoup.parse(html).select("script").joinToString("\n") { it.data() }
        val assignment = Regex("\\bstudentsList\\s*=\\s*").find(scripts)
            ?: error("学生信息页缺少 studentsList")
        val parser = GuetPageLiteral(scripts, assignment.range.last + 1)
        val students = parser.parse() as? JsonArray ?: error("studentsList 格式异常")
        parser.assignmentEnd()
        val matches = students.mapNotNull { it as? JsonObject }
            .filter { it.text("code").equals(username, ignoreCase = true) }
        require(matches.size == 1) { "学生信息页中没有匹配当前学号的记录" }
        return listOf(formatStudentProfile(matches.single(), username))
    }

    private fun extractStudentObjects(raw: String): List<JsonObject>? {
        val root = json.parseToJsonElement(raw) as? JsonObject ?: return null
        val data = root["data"] ?: return null
        return when (data) {
            is JsonArray -> data.mapNotNull { it as? JsonObject }
            is JsonObject -> listOf(data)
            else -> null
        }
    }

    private fun formatStudentProfile(student: JsonObject, fallbackUsername: String): GuetAcademicEntry {
        val name = student.text("nameZh").ifBlank { student.text("name") }.ifBlank { "未公布" }
        val code = student.text("code").ifBlank { fallbackUsername }
        val education = student.child("education")
        val department = student.text("department").ifBlank { student.child("department").text("nameZh") }
            .ifBlank { education.text("department") }
        val major = student.text("major").ifBlank { student.child("major").text("nameZh") }
            .ifBlank { education.text("major") }
        val adminclass = student.text("adminclass").ifBlank { student.text("adminClass") }
            .ifBlank { student.text("className") }
        val grade = student.text("grade").ifBlank { education.text("grade") }
        val eduType = student.text("bizType").ifBlank { student.text("educationName") }
            .ifBlank { education.text("nameZh") }.ifBlank { student.text("studyType") }
        val status = student.text("status").ifBlank { student.text("studentStatus") }
            .ifBlank { student.text("inSchool") }
        val campus = student.text("campus").ifBlank { education.text("campus") }
        return GuetAcademicEntry(
            title = name,
            subtitle = "学号：$code",
            fields = fields(
                "年级" to grade,
                "学院" to department,
                "专业" to major,
                "班级" to adminclass,
                "校区" to campus,
                "培养层次" to eduType,
                "学籍状态" to status,
                "学生编号" to student.text("id")
            )
        )
    }

    fun labSchedule(raw: String): List<GuetAcademicEntry> {
        fun JsonObject.rows(key: String) = (get(key) as? JsonArray).orEmpty().filterIsInstance<JsonObject>()
        val weeks = obj(raw).rows("result")
        return buildList {
            for (week in weeks) for (day in week.rows("dayVos")) {
                for (row in day.rows("scheduleItemList")) {
                    fun value(key: String) = row.text(key).ifBlank { day.text(key) }.ifBlank { week.text(key) }
                    val title = value("taskName").ifBlank { value("subjectName") }
                    if (title.isBlank()) continue
                    val slots = listOf(value("lessonBegin"), value("lessonEnd"))
                        .filter { it.isNotBlank() }.distinct().joinToString("-")
                    val rooms = (row["labNames"] as? JsonArray)?.mapNotNull {
                        (it as? JsonPrimitive)?.contentOrNull
                    }?.joinToString("、") ?: value("labNames")
                    add(GuetAcademicEntry(
                        title, value("schoolTime"),
                        fields(
                            "周次" to value("weekNum"), "星期" to value("weekDay"), "节次" to slots,
                            "实验室" to rooms, "教师" to value("teacherName"), "说明" to value("description")
                        )
                    ))
                }
            }
        }
    }

    fun grades(raw: String): List<GuetAcademicEntry> {
        val grouped = obj(raw)["semesterId2studentGrades"] as? JsonObject
            ?: error("成绩响应缺少 semesterId2studentGrades，不能当作无成绩")
        return grouped.entries.flatMap { (term, value) ->
            val rows = value as? JsonArray ?: error("学期成绩不是数组")
            rows.map { element ->
                val row = element as? JsonObject ?: error("成绩记录格式异常")
                GuetAcademicEntry(
                    title = row.text("courseName").ifBlank { "未命名课程" },
                    subtitle = row.text("semesterName").ifBlank { "学期 $term" },
                    fields = fields(
                        "成绩" to (row.text("gaGrade") + row.text("fillAGrace")),
                        "学分" to row.text("credits"),
                        "通过情况" to when (row.text("passed")) { "true" -> "已通过"; "false" -> "未通过"; else -> "未公布" },
                        "课程代码" to row.text("courseCode"),
                        "课程类别" to row.text("courseType"),
                        "课程性质" to row.text("courseProperty"),
                        "成绩明细" to plain(row.text("gradeDetail"))
                    )
                )
            }
        }.distinct()
    }

    /** 兼容 #allSemesters、select#semester 与其他 semester 下拉框。 */
    fun semesters(html: String): List<GuetAcademicSemester> {
        val doc = Jsoup.parse(html)
        val selectors = listOf(
            "#allSemesters > [value]",
            "select#semester option[value]",
            "select[id*=semester] option[value], select[name*=semester] option[value]"
        )
        for (selector in selectors) {
            val found = doc.select(selector)
                .map { GuetAcademicSemester(it.attr("value").trim(), it.ownText().trim()) }
                .filter { it.id.matches(Regex("[0-9]+")) && it.label.isNotBlank() }
                .distinctBy { it.id }
            if (found.isNotEmpty()) {
                require(found.size <= 100) { "学期列表过长" }
                return found
            }
        }
        return emptyList()
    }

    fun currentSemesterId(html: String): String {
        val doc = Jsoup.parse(html)
        val selected = doc.select("select[id*=semester] option[selected], select[name*=semester] option[selected]")
            .map { it.attr("value") }.filter { it.matches(Regex("[0-9]+")) }.distinct()
        if (selected.size == 1) return selected.single()
        val scripts = doc.select("script").joinToString("\n") { it.data() }
        val ids = Regex("\\bsemesterId[\"']?\\s*[:=]\\s*[\"']?([0-9]+)")
            .findAll(scripts).map { it.groupValues[1] }.distinct().toList()
        require(ids.size == 1) { "无法唯一确定当前学期，暂不使用学期列表第一项" }
        return ids.single()
    }

    /** 优先使用课表页中的 dataId/bizTypeId；缺失时可安全回退到已验证的当前 studentId 与本科标准 bizTypeId=2。 */
    fun selectedCoursePath(
        html: String,
        semesterId: String,
        fallbackStudentId: String? = null
    ): String {
        require(semesterId.matches(Regex("[0-9]+"))) { "学期编号无效" }
        val doc = Jsoup.parse(html)
        val scripts = doc.select("script").joinToString("\n") { it.data() }
        fun number(key: String): String? {
            val values = Regex("\\b$key[\"']?\\s*[:=]\\s*[\"']?([0-9]+)(?=[\"'\\s,;}])")
                .findAll(scripts).map { it.groupValues[1] }.distinct().toList()
            require(values.size <= 1) { "查询参数存在歧义" }
            return values.singleOrNull()
        }
        val validFallbackId = fallbackStudentId?.takeIf { it.matches(Regex("[0-9]+")) }
        val dataId = number("dataId")
            ?: validFallbackId
            ?: error("课表页未提供 dataId；不使用硬编码编号")
        val bizType = number("bizTypeId")
            ?: if (validFallbackId != null) "2" else error("课表页未提供 bizTypeId，无法确认已选课程查询参数")
        return "student/for-std/course-table/get-data?dataId=$dataId&bizTypeId=$bizType&semesterId=$semesterId"
    }

    fun selectedCourses(raw: String): List<GuetAcademicEntry> {
        val lessons = obj(raw)["lessons"] as? JsonArray ?: error("响应缺少 lessons，不能当作未选课")
        return lessons.map { element ->
            val lesson = element as? JsonObject ?: error("选课记录格式异常")
            val course = lesson.child("course")
            GuetAcademicEntry(
                title = course.text("nameZh").ifBlank { "未命名课程" },
                subtitle = lesson.child("semester").text("nameZh"),
                fields = fields(
                    "教学班号" to lesson.text("code"), "课程代码" to course.text("code"),
                    "学分" to course.text("credits"),
                    "课程类别" to course.child("courseType").text("name"),
                    "课程性质" to course.child("courseProperty").text("name"),
                    "授课类型" to lesson.text("lessonKindText"), "备注" to lesson.text("remark")
                )
            )
        }.distinct()
    }

    /** 解析全校开课查询 /student/for-std/lesson-search/semester/{sid}/search/{studentId}。 */
    fun allSchoolCourses(raw: String): Pair<List<GuetAcademicEntry>, Int> {
        val root = obj(raw)
        val rows = root["data"] as? JsonArray ?: error("全校开课响应缺少 data 数组")
        val total = ((root["_page_"] as? JsonObject)?.get("totalRows") as? JsonPrimitive)?.intOrNull ?: rows.size
        val entries = rows.mapNotNull { element ->
            val row = element as? JsonObject ?: return@mapNotNull null
            val course = row.child("course")
            val title = course.text("nameZh").ifBlank { row.text("courseName") }.ifBlank { row.text("nameZh") }.ifBlank { "未命名课程" }
            val lessonCode = row.text("code")
            val teachers = parseTeachers(row)
            val stdCount = row.text("stdCount")
            val limitCount = row.text("limitCount")
            val capacity = when {
                stdCount.isNotBlank() && limitCount.isNotBlank() -> "$stdCount / $limitCount"
                limitCount.isNotBlank() -> "上限 $limitCount"
                else -> ""
            }
            val schedule = row.text("dateTimePlacePersonText")
                .ifBlank { row.text("scheduleText") }
                .ifBlank { row.text("dateTimePlaceText") }
                .let { if (it.isNotBlank()) plain(it) else "" }
            GuetAcademicEntry(
                title = title,
                subtitle = listOf(lessonCode, teachers).filter { it.isNotBlank() }.joinToString(" · "),
                fields = fields(
                    "课程代码" to course.text("code"),
                    "学分" to course.text("credits").ifBlank { row.text("credits") },
                    "人数/上限" to capacity,
                    "开课院系" to row.text("openDepartment").ifBlank { course.text("department") },
                    "时间地点" to schedule,
                    "课程性质" to course.child("courseProperty").text("name").ifBlank { row.text("courseProperty") }
                )
            )
        }
        return entries to total
    }

    private fun parseTeachers(row: JsonObject): String {
        val assignments = row["teacherAssignmentList"] as? JsonArray
        if (assignments != null && assignments.isNotEmpty()) {
            val names = assignments.mapNotNull { item ->
                val obj = item as? JsonObject ?: return@mapNotNull null
                obj.text("name").ifBlank { obj.child("person").text("nameZh") }.ifBlank { obj.child("teacher").text("nameZh") }
                    .takeIf { it.isNotBlank() }
            }.distinct()
            if (names.isNotEmpty()) return names.joinToString("、")
        }
        val teachers = row["teachers"] as? JsonArray
        if (teachers != null && teachers.isNotEmpty()) {
            val names = teachers.mapNotNull { item ->
                when (item) {
                    is JsonPrimitive -> item.contentOrNull?.takeIf { it.isNotBlank() }
                    is JsonObject -> item.text("nameZh").ifBlank { item.text("name") }.takeIf { it.isNotBlank() }
                    else -> null
                }
            }.distinct()
            if (names.isNotEmpty()) return names.joinToString("、")
        }
        return row.text("teacherName")
    }

    fun examTypeIds(html: String): List<String> = Jsoup.parse(html).select("button[value]")
        .map { it.attr("value") }.filter { it.matches(Regex("[0-9]+")) }.distinct().also {
            require(it.size <= 20) { "考试类型数量异常，停止继续请求" }
        }

    /** 对应本科新版 ExamInfo 的 unfinished 行结构。 */
    fun exams(html: String): List<GuetAcademicEntry> {
        val doc = Jsoup.parse(html)
        val rows = doc.select(".unfinished")
        if (rows.isEmpty()) {
            val emptyMessage = Regex("暂无(?:[^。；]{0,20})考试|没有(?:[^。；]{0,20})考试|无考试").containsMatchIn(doc.text())
            val examTable = doc.select("table").any { table ->
                val headers = table.select("th").text()
                headers.contains("考试") && (headers.contains("课程") || headers.contains("时间"))
            }
            require(emptyMessage || examTable) {
                "考试详情页面结构变化，不能当作无考试"
            }
            return emptyList()
        }
        return rows.map { row ->
            val cells = row.select("td")
            require(cells.size >= 2) { "考试记录缺少时间地点或课程单元格" }
            val first = cells[0]
            val children = first.children()
            require(children.size >= 2) { "考试时间地点结构变化" }
            val datetime = children[children.size - 2].text()
            val location = children.last()?.text().orEmpty()
            val extra = if (children.size > 2) children[children.size - 3].text() else ""
            GuetAcademicEntry(
                title = cells[1].text().ifBlank { "未命名考试" },
                subtitle = datetime,
                fields = fields("地点" to location, "说明" to extra)
            )
        }.distinct()
    }

    fun trainingPlan(raw: String): List<GuetAcademicEntry> {
        val queue = ArrayDeque<Pair<JsonObject, String>>()
        queue.add(obj(raw) to "")
        val out = mutableListOf<GuetAcademicEntry>()
        var visited = 0
        while (queue.isNotEmpty()) {
            require(++visited <= 5000) { "培养计划模块过多" }
            val (module, parent) = queue.removeFirst()
            val path = listOf(parent, module.text("nameZh").ifBlank { module.text("name") })
                .filter { it.isNotBlank() }.joinToString(" / ")
            (module["planCourses"] as? JsonArray)?.forEach { element ->
                val plan = element as? JsonObject ?: return@forEach
                val course = plan.child("course")
                out += GuetAcademicEntry(
                    course.text("nameZh").ifBlank { "未命名课程" }, path,
                    fields("课程代码" to course.text("code"), "学分" to course.text("credits"),
                        "课程类别" to plan.child("courseType").text("name"),
                        "课程性质" to plan.child("courseProperty").text("name"))
                )
            }
            (module["children"] as? JsonArray)?.forEach { child ->
                (child as? JsonObject)?.let { queue.add(it to path) }
            }
        }
        require(out.isNotEmpty() || obj(raw).containsKey("planCourses") || obj(raw).containsKey("children")) {
            "培养计划响应结构变化"
        }
        return out.distinct()
    }
}
