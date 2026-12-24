package com.xingheyuzhuan.shiguangschedule.data.guet

import android.util.Log
import com.xingheyuzhuan.shiguangschedule.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.koin.core.annotation.Single
import java.net.HttpURLConnection
import java.net.URL

/**
 * GUET 专版：**原生**学期发现。
 *
 * 闭源 GUET课程表 的学期列表取自它自己的服务器（`guetcob.com/semesters/<Role>`）；
 * 本专版没有私有后端，因此直接从学校的课表页解析（与 JS 适配器同一套正则）：
 *   - `<option value="12345">2025-2026 第一学期</option>`
 *   - JS 变量 / data 属性里的 `semesterId`
 */
@Single
class GuetSemesterDiscovery {

    data class Semester(val id: String, val label: String)

    /** 学期发现结果：除学期列表外，一并带回课表页 HTML（用于解析开学日期）。 */
    data class Result(val semesters: List<Semester>, val html: String)

    suspend fun discover(baseUrl: String, cookieHeader: String?): Result =
        withContext(Dispatchers.IO) {
            val normalizedBase = if (baseUrl.endsWith("/")) baseUrl else "$baseUrl/"
            val url = normalizedBase + "student/for-std/course-table"
            val html = runCatching { httpGet(url, cookieHeader) }.getOrElse {
                Log.w(TAG, "课表页获取失败：${it.javaClass.simpleName}")
                return@withContext Result(emptyList(), "")
            } ?: return@withContext Result(emptyList(), "")

            val found = LinkedHashMap<String, String>()

            OPTION_RE.findAll(html).forEach { m ->
                val id = m.groupValues[1]
                val label = m.groupValues[2].replace(Regex("\\s+"), " ").trim()
                if (label.isNotEmpty()) found[id] = label
            }
            VAR_RE.findAll(html).forEach { m ->
                found.putIfAbsent(m.groupValues[1], "学期 ${m.groupValues[1]}")
            }

            val list = found.map { Semester(it.key, it.value) }
            if (BuildConfig.DEBUG) Log.d(TAG, "发现学期 ${list.size} 个：${list.take(5)}")
            Result(list, html)
        }

    /** 从课表页 HTML 中解析学期开始日期（多种字段名 / 中文日期写法）。 */
    fun extractStartDate(html: String): String? {
        if (html.isBlank()) return null

        JSON_KEY_RE.findAll(html).forEach { m ->
            normalizeDate(m.groupValues[2])?.let { return it }
        }
        DATE_PATS.forEach { re ->
            val m = re.find(html) ?: return@forEach
            normalizeDate(m.groupValues[1])?.let { return it }
        }
        return null
    }

    /**
     * 兜底：页面显示"第 N 周"时反推开学日期（本周一 − (N−1)×7 天）。
     * 与 JS 适配脚本保持同一算法，保证原生链路也能显示正确的当前周。
     */
    fun deriveStartDateFromWeekText(html: String): String? {
        val m = WEEK_TEXT_RE.find(html) ?: return null
        val n = m.groupValues[1].toIntOrNull() ?: return null
        if (n !in 1..30) return null
        val monday = java.time.LocalDate.now()
            .with(java.time.temporal.TemporalAdjusters.previousOrSame(java.time.DayOfWeek.MONDAY))
        val start = monday.minusWeeks((n - 1).toLong())
        if (BuildConfig.DEBUG) Log.d(TAG, "由页面「第${n}周」反推开学日期：$start")
        return start.toString()
    }

    private fun normalizeDate(raw: String): String? {
        val m = DATE_RE.find(raw) ?: return null
        val y = m.groupValues[1]
        val mo = m.groupValues[2].padStart(2, '0')
        val d = m.groupValues[3].padStart(2, '0')
        return "$y-$mo-$d"
    }

    private fun httpGet(url: String, cookieHeader: String?): String? {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 10_000
            readTimeout = 15_000
            instanceFollowRedirects = true
            setRequestProperty("Accept", "text/html, application/json, */*")
            setRequestProperty(
                "User-Agent",
                "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120 Mobile Safari/537.36"
            )
            if (!cookieHeader.isNullOrBlank()) setRequestProperty("Cookie", cookieHeader)
        }
        return try {
            if (conn.responseCode != 200) return null
            conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            runCatching { conn.disconnect() }
        }
    }

    private companion object {
        const val TAG = "GuetSemesterDiscovery"
        val OPTION_RE = Regex(
            "<option[^>]+value=[\"']?(\\d{3,})[\"']?[^>]*>([^<]{0,60})</option>",
            RegexOption.IGNORE_CASE
        )
        val VAR_RE = Regex("semesterId[\"']?\\s*[:=]\\s*[\"']?(\\d{3,})", RegexOption.IGNORE_CASE)
        val DATE_RE = Regex("(\\d{4})[-/年.](\\d{1,2})[-/月.](\\d{1,2})")
        val WEEK_TEXT_RE = Regex("第\\s*(\\d{1,2})\\s*周")
        val JSON_KEY_RE = Regex(
            "\"(semesterStartDate|startDate|start_date|firstWeekStartDate|beginDate|semesterStart)\"" +
                "\\s*:\\s*\"([^\"]{4,20})\"",
            RegexOption.IGNORE_CASE
        )
        val DATE_PATS = listOf(
            Regex("第一周[^0-9]{0,24}(\\d{4}[-/年.]\\d{1,2}[-/月.]\\d{1,2})"),
            Regex("开始日期[^0-9]{0,12}(\\d{4}[-/年.]\\d{1,2}[-/月.]\\d{1,2})"),
            Regex("(\\d{4}[-/年.]\\d{1,2}[-/月.]\\d{1,2})\\s*[-~至]\\s*\\d{4}[-/年.]\\d{1,2}")
        )
    }
}
