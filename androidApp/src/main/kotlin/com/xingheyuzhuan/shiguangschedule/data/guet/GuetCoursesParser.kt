package com.xingheyuzhuan.shiguangschedule.data.guet

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import org.jsoup.Jsoup
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** 畅课（TronClass）API JSON 解析与时间/URL 辅助工具。 */
internal object GuetCoursesParser {
    private val json = Json { ignoreUnknownKeys = true }
    private val beijingZone = ZoneId.of("Asia/Shanghai")
    private val shortFormatter = DateTimeFormatter.ofPattern("MM-dd HH:mm").withZone(beijingZone)
    private val fullFormatter = DateTimeFormatter.ofPattern("yyyy.MM.dd HH:mm").withZone(beijingZone)

    private fun rootObject(raw: String): JsonObject =
        runCatching { json.parseToJsonElement(raw) as? JsonObject }.getOrNull() ?: JsonObject(emptyMap())

    private fun JsonObject.str(key: String): String =
        (get(key) as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()

    private fun JsonObject.longVal(key: String): Long =
        (get(key) as? JsonPrimitive)?.longOrNull ?: 0L

    private fun JsonObject.intVal(key: String): Int =
        (get(key) as? JsonPrimitive)?.intOrNull ?: 0

    private fun JsonObject.doubleVal(key: String): Double? =
        (get(key) as? JsonPrimitive)?.doubleOrNull

    private fun JsonObject.boolVal(key: String, default: Boolean = false): Boolean =
        (get(key) as? JsonPrimitive)?.booleanOrNull ?: default

    private fun JsonObject.obj(key: String): JsonObject =
        get(key) as? JsonObject ?: JsonObject(emptyMap())

    private fun JsonObject.arr(key: String): JsonArray =
        get(key) as? JsonArray ?: JsonArray(emptyList())

    private fun cleanHtml(html: String): String {
        if (html.isBlank()) return ""
        return Jsoup.parseBodyFragment(html).text().trim()
    }

    fun parseTodos(raw: String): List<GuetCourseTodo> {
        val list = rootObject(raw).arr("todo_list")
        return list.mapNotNull { elem ->
            val obj = elem as? JsonObject ?: return@mapNotNull null
            GuetCourseTodo(
                id = obj.longVal("id"),
                courseId = obj.longVal("course_id"),
                courseName = obj.str("course_name"),
                courseCode = obj.str("course_code"),
                title = obj.str("title").ifBlank { "未命名待办" },
                type = obj.str("type"),
                endTimeIso = obj.str("end_time"),
                isLocked = obj.boolVal("is_locked", false)
            )
        }.sortedWith(
            compareBy<GuetCourseTodo>(
                { it.endTimeIso.isBlank() },
                { runCatching { Instant.parse(it.endTimeIso).toEpochMilli() }.getOrDefault(Long.MAX_VALUE) }
            )
        )
    }

    fun parseCourses(raw: String): List<GuetCourseItem> {
        val list = rootObject(raw).arr("courses")
        return list.mapNotNull { elem ->
            val obj = elem as? JsonObject ?: return@mapNotNull null
            val instructors = obj.arr("instructors").mapNotNull { item ->
                (item as? JsonObject)?.str("name")?.takeIf { it.isNotBlank() }
            }
            GuetCourseItem(
                id = obj.longVal("id"),
                name = obj.str("display_name").ifBlank { obj.str("name") }.ifBlank { "未命名课程" },
                courseCode = obj.str("course_code"),
                instructors = instructors,
                studyCompleteness = obj.number("study_completeness"),
                isStarted = obj.boolVal("is_started", true),
                isClosed = obj.boolVal("is_closed", false)
            )
        }
    }

    fun parseHomeworks(raw: String): List<GuetCourseHomework> {
        val list = rootObject(raw).arr("homework_activities")
        return list.mapNotNull { elem ->
            val obj = elem as? JsonObject ?: return@mapNotNull null
            val data = obj.obj("data")
            GuetCourseHomework(
                id = obj.longVal("id"),
                title = obj.str("title").ifBlank { "未命名作业" },
                deadlineIso = obj.str("deadline").ifBlank { obj.str("end_time") },
                submitted = obj.boolVal("submitted", false),
                submitCount = obj.intVal("user_submit_count"),
                score = obj.str("score"),
                descriptionPlain = cleanHtml(data.str("description")),
                isClosed = obj.boolVal("is_closed", false)
            )
        }
    }

    fun parseBulletins(raw: String): List<GuetCourseBulletin> {
        val list = rootObject(raw).arr("bulletins")
        return list.mapNotNull { elem ->
            val obj = elem as? JsonObject ?: return@mapNotNull null
            GuetCourseBulletin(
                id = obj.longVal("id"),
                title = obj.str("title").ifBlank { "课程公告" },
                contentPlain = cleanHtml(obj.str("content")),
                createdAtIso = obj.str("created_at").ifBlank { obj.str("updated_at") }
            )
        }
    }

    fun parseRollcalls(raw: String): List<GuetCourseRollcall> {
        val list = rootObject(raw).arr("rollcalls")
        return list.mapNotNull { elem ->
            val obj = elem as? JsonObject ?: return@mapNotNull null
            GuetCourseRollcall(
                id = obj.longVal("id"),
                courseId = obj.longVal("course_id"),
                courseTitle = obj.str("course_title").ifBlank { obj.str("course_name") },
                title = obj.str("title"),
                type = obj.str("type"),
                status = obj.str("status"),
                source = obj.str("source"),
                rollcallTimeIso = obj.str("rollcall_time").ifBlank { obj.str("created_at") },
                endTimeIso = obj.str("end_time"),
                isRadar = obj.boolVal("is_radar", false),
                isNumber = obj.boolVal("is_number", false)
            )
        }
    }

    fun parseRecentCourses(raw: String): List<GuetRecentCourse> {
        val list = rootObject(raw).arr("visited_courses")
        return list.mapNotNull { elem ->
            val obj = elem as? JsonObject ?: return@mapNotNull null
            GuetRecentCourse(
                id = obj.longVal("id"),
                name = obj.str("name").ifBlank { "未命名课程" },
                courseCode = obj.str("course_code"),
                departmentName = obj.obj("department").str("name")
            )
        }
    }

    fun parseLatestBulletins(raw: String, sourceLabel: String): List<GuetCourseDynamicItem> {
        val list = rootObject(raw).arr("bulletins")
        return list.mapNotNull { elem ->
            val obj = elem as? JsonObject ?: return@mapNotNull null
            val id = obj.longVal("id").let { if (it != 0L) "${sourceLabel}_$it" else "${sourceLabel}_${obj.str("title").hashCode()}" }
            GuetCourseDynamicItem(
                id = id,
                title = obj.str("title").ifBlank { sourceLabel },
                summary = cleanHtml(obj.str("content")),
                timeIso = obj.str("created_at").ifBlank { obj.str("updated_at") },
                sourceLabel = sourceLabel
            )
        }
    }

    fun parseAlertMessages(raw: String): List<GuetCourseDynamicItem> {
        val root = rootObject(raw)
        val list = when {
            root.get("data") is JsonArray -> root.arr("data")
            root.get("messages") is JsonArray -> root.arr("messages")
            else -> JsonArray(emptyList())
        }
        return list.mapIndexedNotNull { idx, elem ->
            when (elem) {
                is JsonPrimitive -> {
                    val text = elem.contentOrNull?.trim().orEmpty()
                    if (text.isBlank()) null
                    else GuetCourseDynamicItem("alert_$idx", "系统提醒", text, "", "系统提醒")
                }
                is JsonObject -> {
                    val id = elem.longVal("id").let { if (it != 0L) "alert_$it" else "alert_$idx" }
                    val title = elem.str("title").ifBlank { elem.str("subject") }.ifBlank { "系统提醒" }
                    val summary = cleanHtml(elem.str("content").ifBlank { elem.str("message") })
                    GuetCourseDynamicItem(
                        id = id,
                        title = title,
                        summary = summary,
                        timeIso = elem.str("created_at").ifBlank { elem.str("updated_at") },
                        sourceLabel = "系统提醒"
                    )
                }
                else -> null
            }
        }
    }

    fun formatUtcToBeijing(iso: String): String {
        if (iso.isBlank()) return ""
        return runCatching {
            shortFormatter.format(Instant.parse(iso))
        }.getOrDefault(iso)
    }

    fun formatUtcToFullBeijing(iso: String): String {
        if (iso.isBlank()) return ""
        return runCatching {
            fullFormatter.format(Instant.parse(iso))
        }.getOrDefault(iso)
    }

    fun greetingForHour(hourOfDay: Int): String = when (hourOfDay) {
        in 5..10 -> "早上好"
        in 11..13 -> "中午好"
        in 14..17 -> "下午好"
        in 18..21 -> "晚上好"
        else -> "夜深了，请注意休息"
    }

    fun deadlineSummary(
        iso: String,
        nowEpochMillis: Long = System.currentTimeMillis()
    ): Pair<String, GuetDeadlineUrgency> {
        if (iso.isBlank()) return "无截止时间" to GuetDeadlineUrgency.NONE
        val target = runCatching { Instant.parse(iso) }.getOrNull()
            ?: return iso to GuetDeadlineUrgency.NONE
        val now = Instant.ofEpochMilli(nowEpochMillis)
        val minutes = Duration.between(now, target).toMinutes()
        if (minutes <= 0L) return "已截止" to GuetDeadlineUrgency.OVERDUE
        val hours = minutes / 60L
        val days = hours / 24L
        val remHours = hours % 24L
        val label = when {
            hours < 1L -> "剩 $minutes 分钟"
            hours < 24L -> "剩 $hours 小时"
            else -> if (remHours > 0L) "剩 ${days} 天 ${remHours} 小时" else "剩 ${days} 天"
        }
        val urgency = when {
            hours < 24L -> GuetDeadlineUrgency.URGENT_24H
            hours < 72L -> GuetDeadlineUrgency.SOON_72H
            else -> GuetDeadlineUrgency.NORMAL
        }
        return label to urgency
    }

    fun rollcallTypeLabel(type: String, isRadar: Boolean, isNumber: Boolean): String = when {
        isRadar || type == "radar_rollcall" -> "雷达点名"
        isNumber || type == "number_rollcall" -> "数字点名"
        type == "qr_rollcall" -> "二维码点名"
        else -> "课堂点名"
    }

    fun homeworkUrl(courseId: Long, activityId: Long): String =
        "https://courses.guet.edu.cn/course/$courseId/learning-activity#/homework/$activityId"

    fun courseUrl(courseId: Long): String =
        "https://courses.guet.edu.cn/course/$courseId/content#/"

    // 来源: apk-c/06-network-api.md & endpoints.json (inferred)。仅路径有静态证据，字段待校方样本确认。
    private fun payload(raw: String): JsonObject {
        val root = rootObject(raw)
        return root["data"] as? JsonObject ?: root
    }

    private fun rows(raw: String, key: String): List<JsonObject> {
        val root = runCatching { json.parseToJsonElement(raw) }.getOrNull()
        val body = (root as? JsonObject)?.get("data") ?: root
        return ((body as? JsonArray) ?: (body as? JsonObject)?.arr(key))
            ?.filterIsInstance<JsonObject>().orEmpty()
    }

    fun parseProfile(raw: String): GuetCourseProfile? {
        val body = payload(raw)
        val user = body["user"] as? JsonObject ?: body
        return GuetCourseProfile(user.longVal("id"), user.str("name"), user.str("department_name"))
            .takeIf { it.name.isNotBlank() }
    }

    fun parseTimetables(raw: String, courseId: Long = 0): List<GuetTimetableSlot> =
        rows(raw, "timetables").mapNotNull { row ->
            val day = row.intVal("weekday")
            if (day !in 1..7 || row.str("start_time").isBlank()) return@mapNotNull null
            GuetTimetableSlot(row.longVal("course_id").takeIf { it > 0 } ?: courseId,
                row.str("course_name"), GuetTeachingWeek(row.intVal("week"), row.str("week_start")),
                day, row.str("start_time"), row.str("end_time"), row.str("room"))
        }.sortedWith(compareBy({ it.week.number }, { it.weekday }, { it.start }))

    private fun JsonObject.title() = str("title").ifBlank { str("name") }

    fun parseExams(raw: String) = rows(raw, "exams").filter { it.title().isNotBlank() }.map {
        GuetCourseExam(it.longVal("id"), it.title(), it.str("end_time"))
    }

    fun parseTopics(raw: String) = rows(raw, "topics").filter { it.title().isNotBlank() }.map {
        GuetCourseTopic(it.longVal("id"), it.title(), cleanHtml(it.str("content")))
    }

    private fun JsonObject.number(key: String) = doubleVal(key)?.takeIf { it.isFinite() }

    fun parseScores(raw: String): GuetCourseScoreSummary? {
        val body = payload(raw)
        val items = rows(raw, if ("components" in body) "components" else "score_item_groups")
            .filter { it.title().isNotBlank() }.map {
                GuetScoreComponent(it.title(), it.number("weight"), it.number("score"))
            }
        return GuetCourseScoreSummary(body.number("total_score"), items)
            .takeIf { it.total != null || items.isNotEmpty() }
    }
}
