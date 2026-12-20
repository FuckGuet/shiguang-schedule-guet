package com.xingheyuzhuan.shiguangschedule.data.guet

import kotlinx.serialization.json.*
import org.jsoup.Jsoup

/** 按 APK 中本科新版 DTO 的字段重新实现，不沿用旧教务 JSON 结构。 */
internal object GuetAcademicParser {
    private val json = Json { ignoreUnknownKeys = true }
    private fun obj(raw: String) = json.parseToJsonElement(raw) as? JsonObject
        ?: error("响应不是 JSON 对象")
    private fun JsonObject.text(key: String): String = (get(key) as? JsonPrimitive)?.contentOrNull.orEmpty()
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

    /** APK Merge.termNameToCode 从 allSemesters 子节点读取编号与学期名称。 */
    fun semesters(html: String): List<GuetAcademicSemester> = Jsoup.parse(html)
        .select("#allSemesters > [value]")
        .map { GuetAcademicSemester(it.attr("value"), it.ownText().trim()) }
        .filter { it.id.matches(Regex("[0-9]+")) && it.label.isNotBlank() }
        .distinctBy { it.id }.also { require(it.size <= 100) { "学期列表过长" } }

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

    /** URLPaths.AASSelectedCourse 的 dataId 必须来自当前页面，而非 APK 中写死的 67651。 */
    fun selectedCoursePath(html: String, semesterId: String): String {
        require(semesterId.matches(Regex("[0-9]+"))) { "学期编号无效" }
        val doc = Jsoup.parse(html)
        val scripts = doc.select("script").joinToString("\n") { it.data() }
        fun number(key: String): String? {
            val values = Regex("\\b$key[\"']?\\s*[:=]\\s*[\"']?([0-9]+)(?=[\"'\\s,;}])")
                .findAll(scripts).map { it.groupValues[1] }.distinct().toList()
            require(values.size <= 1) { "查询参数存在歧义" }
            return values.singleOrNull()
        }
        val dataId = number("dataId") ?: error("课表页未提供 dataId；不使用闭源 APK 写死的编号")
        val bizType = number("bizTypeId") ?: error("课表页未提供 bizTypeId，无法确认已选课程查询参数")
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

    fun examTypeIds(html: String): List<String> = Jsoup.parse(html).select("button[value]")
        .map { it.attr("value") }.filter { it.matches(Regex("[0-9]+")) }.distinct().also {
            require(it.size <= 20) { "考试类型数量异常，停止继续请求" }
        }

    /** 对应闭源 ExamInfo.fromUndergraduate 的 unfinished 行结构。 */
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
            val location = children.last()!!.text()
            val extra = if (children.size > 2) children[children.size - 3].text() else ""
            GuetAcademicEntry(
                title = cells[1].text().ifBlank { "未命名考试" },
                subtitle = datetime,
                fields = fields("地点" to location, "说明" to extra)
            )
        }.distinct()
    }

    private fun legacyRows(raw: String): List<JsonObject> {
        val root = obj(raw)
        require((root["success"] as? JsonPrimitive)?.booleanOrNull == true) { "旧教务接口未返回成功状态" }
        val data = root["data"] as? JsonArray ?: error("旧教务响应缺少 data 数组")
        require(data.size <= 5000) { "教务记录数量异常" }
        return data.map { it as? JsonObject ?: error("教务记录不是对象") }
    }

    /** Fetch.CET 与 FunctionMenu：stage 为考试成绩，score 为折算成绩。 */
    fun levelScores(raw: String): List<GuetAcademicEntry> = legacyRows(raw).map { row ->
        require(row.text("code").isNotBlank() && row.text("term").isNotBlank()) { "等级考试记录缺少考试代码或学期" }
        require(listOf("stage", "score").any { row[it] is JsonPrimitive && row[it] != JsonNull }) { "等级考试记录缺少成绩字段" }
        GuetAcademicEntry(row.text("code"), row.text("term"), fields(
            "考试成绩" to row.text("stage"), "折算成绩" to row.text("score"), "证书编号" to row.text("card")))
    }

    fun makeupExams(raw: String): List<GuetAcademicEntry> = legacyRows(raw).map { row ->
        require(row.text("cname").isNotBlank() && row.text("term").isNotBlank()) { "补缓考记录缺少课程名称或学期" }
        GuetAcademicEntry(row.text("cname"), row.text("term"), fields(
            "课号" to row.text("courseno"), "日期" to row.text("examdate"),
            "时间" to row.text("kssj"), "教室" to row.text("croomno"),
            "教室名称" to row.text("croomname"), "类别" to row.text("lb")))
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
