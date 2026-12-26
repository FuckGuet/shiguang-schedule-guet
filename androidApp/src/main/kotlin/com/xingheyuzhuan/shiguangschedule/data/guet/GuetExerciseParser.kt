package com.xingheyuzhuan.shiguangschedule.data.guet

import kotlinx.serialization.json.*
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

internal fun JsonObject.field(key: String) = (get(key) as? JsonPrimitive)?.contentOrNull.orEmpty()
internal fun JsonObject.value(key: String) = field(key).ifBlank { "—" }

internal object GuetExerciseParser {
    private fun time(raw: String): String {
        val epoch = raw.toLongOrNull() ?: return "时间未知"
        return SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.CHINA).apply {
            timeZone = TimeZone.getTimeZone("Asia/Shanghai")
        }.format(Date(epoch))
    }

    fun runs(stats: JsonObject, records: JsonObject, page: Int): ExerciseResult {
        val target = stats.field("targetDistance").toDoubleOrNull()?.takeIf { it > 0 }?.let { "$it 公里" } ?: "待配置"
        val completed = stats.field("completedDistance").toDoubleOrNull()?.takeIf { it.isFinite() }
            ?.let { String.format(Locale.ROOT, "%.2f 公里", it) } ?: "—"
        val summary = ExerciseRunSummary(stats.value("semesterName"), completed, target, stats.value("passCount") + " 次")
        val runs = records.getValue("list").jsonArray.map { item ->
            val run = item.jsonObject
            ExerciseRunRecord(run.field("semesterName").ifBlank { summary.semesterName },
                time(run.field("startTime")), time(run.field("endTime")), run.value("displayRunningDistance"),
                run.value("displayRunningTime"), run.value("displayRunningSpeed"),
                run.value("displayValidRunningDistance"), run.field("isPass").toBooleanStrictOrNull())
        }
        return ExerciseResult(summary = summary, records = runs, message = if (runs.isEmpty()) "暂无跑步记录" else "",
            more = (records.field("total").toLongOrNull() ?: 0) > page * 10L)
    }

    fun points(data: JsonArray) = data.map { it.jsonObject }
        .sortedByDescending { it.field("timestamp").toLongOrNull() }
        .map { ExerciseRow(it.value("pointName"), time(it.field("timestamp")) +
            "\n有效 ${it.value("effectiveDistance")} 米 · 累计 ${it.value("sumDistance")} 米") }

    private fun level(obj: JsonObject) = when (val level = obj.value("level")) {
        "FAIL" -> "不及格"
        "PASS" -> "及格"
        "GOOD" -> "良好"
        "EXCELLENT" -> "优秀"
        else -> level
    }

    fun scores(summary: JsonObject, years: JsonArray, grades: JsonArray,
               best: (Long, Long) -> JsonObject): List<ExerciseRow> = buildList {
        val names = grades.associate { it.jsonObject.field("id") to it.jsonObject.value("name") }
        add(ExerciseRow("综合成绩", "${summary.value("score")} 分 · ${level(summary)}"))
        for (entry in years) {
            val year = entry.jsonObject
            val grade = year.field("gradeId")
            val title = year.value("schoolYear") + " 学年 · " + (names[grade] ?: "年级未知")
            add(ExerciseRow(title, "总分 ${year.value("totalScore")} · ${level(year)} · 加分 ${year.value("extraScore")}"))
            val detail = best(year.field("id").toLong(), grade.toLong())
            for (item in detail.getValue("items").jsonArray) {
                val obj = item.jsonObject
                val text = buildList<String> {
                    if (detail.field("showItemGrades") == "true") add(obj.value("grades") + obj.field("itemUnit"))
                    if (detail.field("showItemPoints") == "true") add(obj.value("score") + " 分")
                    if (detail.field("showItemLevel") == "true") add(level(obj))
                }.joinToString(" · ")
                add(ExerciseRow(obj.value("itemName"), if (obj.field("isTested") == "false") "未测试" else text.ifBlank { "暂未公布" }))
            }
        }
    }

    fun face(data: JsonObject): ExerciseRow {
        val user = data.getValue("user").jsonObject
        val status = when {
            "photo" !in user -> "采集状态未知"
            user.field("photo").isBlank() -> "暂无采集照片"
            else -> "已有照片（不代表核验通过）"
        }
        val masked = user.field("nickname").take(1).let { if (it.isBlank()) "未提供" else "$it**" }
        val count = (data["permissions"] as? JsonArray)?.size
        return ExerciseRow(status, user.value("schoolName") + " · $masked" + (count?.let { " · $it 项权限" } ?: ""))
    }
}
