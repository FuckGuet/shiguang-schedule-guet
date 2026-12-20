package com.xingheyuzhuan.shiguangschedule.data.guet

import android.content.Context
import android.util.Log
import android.webkit.CookieManager
import com.xingheyuzhuan.shiguangschedule.data.model.CourseImportExport
import com.xingheyuzhuan.shiguangschedule.data.model.CourseImportExport.ImportCourseJsonModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import org.koin.core.annotation.Single
import java.net.HttpURLConnection
import java.net.URL

/**
 * GUET 专版：课表抓取客户端（Kotlin 侧，与 JS 适配脚本解析同一套字段）。
 *
 * 会话来源：直接复用 WebView 的 Cookie（用户手动登录后持久化在 `CookieManager` 中），
 * 因此**不需要保存学号/密码**。会话失效时返回 [Outcome.SessionExpired]，
 * 由 Worker 发通知请用户重新登录，而不是静默失败。
 *
 * 取数接口（逆向自 GUET课程表 v7.36.2 / URLPaths.AASCourseList）：
 *   GET {base}student/for-std/course-table/semester/{id}/print-data?hasExperiment=true&semesterId={id}
 * 返回结构：studentTableVms[0].activities[]（见 Gson/GoToClass_ClassInfo.fromUndergraduate）
 */
@Single
class GuetTimetableClient(private val appContext: Context) {

    sealed interface Outcome {
        data class Success(
            val courses: List<ImportCourseJsonModel>,
            /** print-data 响应里的学期开始/结束日期（yyyy-MM-dd） */
            val startDate: String? = null,
            val endDate: String? = null,
            /** 由 activity 的 startUnit/startTime、endUnit/endTime 推导出的节次时间 */
            val timeSlots: List<CourseImportExport.TimeSlotJsonModel> = emptyList()
        ) : Outcome
        data object SessionExpired : Outcome
        data class Failed(val message: String) : Outcome
    }

    suspend fun fetch(
        baseUrl: String,
        semesterId: String,
        cookieOverride: String? = null
    ,
        useDerivedSlots: Boolean = false): Outcome = withContext(Dispatchers.IO) {
        val normalizedBase = if (baseUrl.endsWith("/")) baseUrl else "$baseUrl/"
        val url = normalizedBase +
            "student/for-std/course-table/semester/$semesterId/print-data" +
            "?hasExperiment=true&semesterId=$semesterId"

        // 优先使用调用方传入的会话（自动重登后拿到的新 Cookie），否则复用 WebView 会话
        val cookie = cookieOverride?.takeIf { it.isNotBlank() }
            ?: runCatching { cookieFor(normalizedBase) }.getOrNull()
        if (cookie.isNullOrBlank()) {
            Log.d(TAG, "无可用会话 Cookie，判定为会话失效")
            return@withContext Outcome.SessionExpired
        }

        val conn = runCatching { URL(url).openConnection() as HttpURLConnection }.getOrElse {
            return@withContext Outcome.Failed("无法连接：${it.message}")
        }

        try {
            conn.requestMethod = "GET"
            conn.connectTimeout = 10_000
            conn.readTimeout = 15_000
            conn.instanceFollowRedirects = false
            conn.setRequestProperty("Cookie", cookie)
            conn.setRequestProperty("Accept", "application/json, text/plain, */*")
            conn.setRequestProperty(
                "User-Agent",
                "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120 Mobile Safari/537.36"
            )

            val code = conn.responseCode
            if (code in 300..399) {
                Log.d(TAG, "被重定向（$code），会话已失效")
                return@withContext Outcome.SessionExpired
            }
            if (code == 401 || code == 403) {
                return@withContext Outcome.SessionExpired
            }
            if (code != 200) {
                return@withContext Outcome.Failed("HTTP $code")
            }

            val body = conn.inputStream.bufferedReader().use { it.readText() }
            runCatching {
                val root = org.json.JSONObject(body)
                val keys = root.keys().asSequence().toList()
                GuetLog.write("FETCH", "print-data HTTP=$code 学期=$semesterId 长度=${body.length} 顶层键=$keys")
                val vms = root.optJSONArray("studentTableVms")
                val vm0 = vms?.optJSONObject(0)
                if (vm0 != null) {
                    GuetLog.write("FETCH", "studentTableVms[0] 键=" + vm0.keys().asSequence().toList())
                    val acts = vm0.optJSONArray("activities")
                    if (acts != null && acts.length() > 0) {
                        val a0 = acts.optJSONObject(0)
                        GuetLog.write("FETCH", "activity[0] 键=" + (a0?.keys()?.asSequence()?.toList() ?: emptyList<String>()))
                        GuetLog.write("FETCH", "activity[0] 原文=" + (a0?.toString() ?: "").take(600))
                    }
                }
                // 全量搜一遍像日期的字段，直接告诉我在哪
                val dateLike = Regex("\\\"[A-Za-z_]*[Dd]ate[A-Za-z_]*\\\"\\s*:\\s*\\\"[^\\\"]{4,20}\\\"")
                val hits = dateLike.findAll(body).map { it.value }.take(8).toList()
                GuetLog.write("FETCH", "响应内日期类字段=" + hits)
            }.onFailure { GuetLog.write("FETCH", "解析 print-data 顶层结构失败：" + it.message) }
            if (body.isBlank()) return@withContext Outcome.Failed("响应为空")
            if (body.trimStart().startsWith("<")) {
                // 返回了登录页 HTML
                Log.d(TAG, "响应为 HTML（登录页），会话已失效")
                return@withContext Outcome.SessionExpired
            }

            val parsed = parseCourses(body, useDerivedSlots)
            val start = Regex("\"startDate\"\\s*:\\s*\"(\\d{4}-\\d{2}-\\d{2})\"").find(body)?.groupValues?.get(1)
            val end = Regex("\"endDate\"\\s*:\\s*\"(\\d{4}-\\d{2}-\\d{2})\"").find(body)?.groupValues?.get(1)
            GuetLog.write("FETCH", "解析结果：课程=${parsed.first.size} 开学=$start 结束=$end 节次=${parsed.second.size}")
            Outcome.Success(parsed.first, start, end, parsed.second)
        } catch (e: Exception) {
            Outcome.Failed(e.message ?: e.toString())
        } finally {
            runCatching { conn.disconnect() }
        }
    }

    /** 取节次时间（课程时间段）：GET {base}comm/gethours → [{number,startTime,endTime}] */
    suspend fun fetchTimeSlots(baseUrl: String, cookieOverride: String? = null): List<CourseImportExport.TimeSlotJsonModel> =
        withContext(Dispatchers.IO) {
            val normalizedBase = if (baseUrl.endsWith("/")) baseUrl else "$baseUrl/"
            val cookie = cookieOverride?.takeIf { it.isNotBlank() }
                ?: runCatching { cookieFor(normalizedBase) }.getOrNull()
            val text = runCatching {
                val conn = URL(normalizedBase + "comm/gethours").openConnection() as HttpURLConnection
                try {
                    conn.requestMethod = "GET"
                    conn.connectTimeout = 10_000
                    conn.readTimeout = 15_000
                    if (!cookie.isNullOrBlank()) conn.setRequestProperty("Cookie", cookie)
                    val code = conn.responseCode
                    if (code != 200) {
                        GuetLog.write("SLOTS", "comm/gethours HTTP=$code（非 200）")
                        return@runCatching ""
                    }
                    val raw = conn.inputStream.bufferedReader().use { it.readText() }
                    GuetLog.write("SLOTS", "comm/gethours HTTP=200 长度=${raw.length} 响应前400字=" + raw.take(400).replace("\n", " "))
                    raw
                } finally { runCatching { conn.disconnect() } }
            }.getOrDefault("")

            val slots = ArrayList<CourseImportExport.TimeSlotJsonModel>()
            runCatching {
                val arr = org.json.JSONArray(text)
                val map = LinkedHashMap<Int, CourseImportExport.TimeSlotJsonModel>()
                for (i in 0 until arr.length()) {
                    val it = arr.optJSONObject(i) ?: continue
                    val no = it.optString("nodeno", "").toIntOrNull() ?: continue
                    val probe = it.optString("memo", "").ifBlank { it.optString("nodename", "") }
                    val times = TIME_RE.findAll(probe).map { m -> m.value }.toList()
                    if (times.size < 2) continue
                    map[no] = CourseImportExport.TimeSlotJsonModel(
                        number = no,
                        startTime = normalizeTime(times[0]),
                        endTime = normalizeTime(times[1])
                    )
                }
                map.values.sortedBy { it.number }.forEach { slots.add(it) }
            }
            Log.d(TAG, "作息时间段：${slots.size} 节")
            slots
        }

    private fun normalizeTime(raw: String): String {
        val p = raw.split(":")
        return (if (p[0].length == 1) "0" + p[0] else p[0]) + ":" + p[1]
    }

    /** 从 WebView Cookie 中取出该地址的会话（WebView API 需在主线程访问）。 */
    private suspend fun cookieFor(baseUrl: String): String? = withContext(Dispatchers.Main) {
        runCatching { CookieManager.getInstance().getCookie(baseUrl) }.getOrNull()
    }


    /** 规范化为 HH:mm（兼容 8:00 / 08:00:00 / 带空白），失败返回 null */
    private fun normalizeSlotTime(raw: String?): String? {
        val s = raw?.trim().orEmpty()
        if (s.isEmpty()) return null
        val m = Regex("(\\d{1,2}):(\\d{2})(?::\\d{2})?").find(s) ?: return null
        val h = m.groupValues[1].toIntOrNull() ?: return null
        val mi = m.groupValues[2].toIntOrNull() ?: return null
        if (h !in 0..23 || mi !in 0..59) return null
        return (if (h < 10) "0$h" else "$h") + ":" + (if (mi < 10) "0$mi" else "$mi")
    }

    /** 与拾光 validateTimeSlotsOrThrow 同规则的自校验：编号连续、HH:mm、start<end、不重叠 */
    private fun isSlotTableValid(slots: List<CourseImportExport.TimeSlotJsonModel>): Boolean {
        if (slots.isEmpty()) return false
        var lastEnd = -1
        slots.sortedBy { it.number }.forEachIndexed { index, slot ->
            if (slot.number != index + 1) return false
            val timeRe = Regex("^\\d{2}:\\d{2}$")
            if (!timeRe.matches(slot.startTime) || !timeRe.matches(slot.endTime)) return false
            val st = slot.startTime.substring(0, 2).toInt() * 60 + slot.startTime.substring(3, 5).toInt()
            val et = slot.endTime.substring(0, 2).toInt() * 60 + slot.endTime.substring(3, 5).toInt()
            if (st >= et) return false
            if (lastEnd != -1 && st < lastEnd) return false
            lastEnd = et
        }
        return true
    }


    /** 各种时间写法 → 当天分钟数（HH:mm、HH:mm:ss、H:mm、HHmm、纯分钟、epoch 毫秒） */
    private fun parseClock(raw: String?): Int? {
        val s = raw?.trim().orEmpty()
        if (s.isEmpty() || s == "null") return null
        Regex("(\\d{1,2}):(\\d{2})(?::(\\d{2}))?").find(s)?.let { m ->
            val h = m.groupValues[1].toIntOrNull()
            val mi = m.groupValues[2].toIntOrNull()
            if (h != null && mi != null && h in 0..23 && mi in 0..59) return h * 60 + mi
        }
        val digits = s.filter { it.isDigit() }
        val n = digits.toLongOrNull() ?: return null
        if (n > 10_000_000_000L) { // epoch 毫秒
            val lt = java.time.Instant.ofEpochMilli(n).atZone(java.time.ZoneId.systemDefault()).toLocalTime()
            return lt.hour * 60 + lt.minute
        }
        if (digits.length in 3..4 && n in 0..2359) {
            val h = (n / 100).toInt(); val mi = (n % 100).toInt()
            if (h in 0..23 && mi in 0..59) return h * 60 + mi
        }
        if (n in 0..1439) return n.toInt()
        return null
    }

    private fun toMinutes(hhmm: String): Int? {
        val h = hhmm.substringBefore(":").toIntOrNull() ?: return null
        val m = hhmm.substringAfter(":").toIntOrNull() ?: return null
        return h * 60 + m
    }

    private fun fmtClock(minutes: Int): String {
        val m = ((minutes % 1440) + 1440) % 1440
        return (if (m / 60 < 10) "0" else "") + (m / 60) + ":" + (if (m % 60 < 10) "0" else "") + (m % 60)
    }

    private fun vote(store: HashMap<Int, HashMap<Int, Int>>, section: Int, minutes: Int) {
        val m = store.getOrPut(section) { HashMap() }
        m[minutes] = (m[minutes] ?: 0) + 1
    }

    /** 众数（票数最多的时间；平票取更小的值，保证作息自早向晚） */
    private fun mode(m: HashMap<Int, Int>?): Int? {
        if (m.isNullOrEmpty()) return null
        val best = m.maxWithOrNull(compareBy({ it.value }, { -it.key })) ?: return null
        return best.key
    }

    /**
     * 解析 print-data JSON → (课程列表, 节次时间表)。
     * 节次时间来自 activity 的 `startUnit`+`startTime`、`endUnit`+`endTime`
     * （新版教务没有 /comm/gethours，实测返回 404）。
     */
    private fun parseCourses(
        body: String,
        useDerivedSlots: Boolean
    ): Pair<List<ImportCourseJsonModel>, List<CourseImportExport.TimeSlotJsonModel>> {
        val root = JSONObject(body)
        val vms: JSONArray = root.optJSONArray("studentTableVms") ?: JSONArray()
        val result = ArrayList<ImportCourseJsonModel>()
        val startVotes = HashMap<Int, HashMap<Int, Int>>()
        val endVotes = HashMap<Int, HashMap<Int, Int>>()
        val rawSamples = ArrayList<String>()
        val blocks = LinkedHashMap<String, Int>()
        val rawUnitPairs = ArrayList<Pair<Int, Int>>()

        for (i in 0 until vms.length()) {
            val vm = vms.optJSONObject(i) ?: continue
            val activities = vm.optJSONArray("activities") ?: continue

            for (j in 0 until activities.length()) {
                val a = activities.optJSONObject(j) ?: continue

                val day = a.optInt("weekday", 0)
                val startSection = a.optInt("startUnit", 0)
                val endSection = a.optInt("endUnit", 0)

                val weeks = ArrayList<Int>()
                a.optJSONArray("weekIndexes")?.let { arr ->
                    for (k in 0 until arr.length()) {
                        val w = arr.optInt(k, 0)
                        if (w in 1..39) weeks.add(w)
                    }
                }

                if (day == 0 || startSection == 0 || endSection == 0 || weeks.isEmpty()) continue

                val positions = listOf(
                    a.optString("roomDescribe", ""),
                    a.optString("room", ""),
                    a.optString("roomCode", "")
                ).filter { it.isNotBlank() }

                val teachers = ArrayList<String>()
                a.optJSONArray("teachers")?.let { arr ->
                    for (k in 0 until arr.length()) {
                        val t = arr.optString(k, "")
                        if (t.isNotBlank()) teachers.add(t)
                    }
                }

                // 收集节次时间（投票）：起始节取 startTime，结束节取 endTime
                val rawStart = a.optString("startTime", "").trim()
                val rawEnd = a.optString("endTime", "").trim()
                if (rawStart.isNotEmpty() || rawEnd.isNotEmpty()) {
                    rawSamples.add("$startSection~$endSection:$rawStart-$rawEnd")
                }
                val bs = parseClock(rawStart)
                val be = parseClock(rawEnd)
                if (bs != null && be != null && be > bs && endSection >= startSection) {
                    val key = "$startSection|$endSection|$bs|$be"
                    blocks[key] = (blocks[key] ?: 0) + 1
                }

                rawUnitPairs.add(startSection to endSection)

                val name = a.optString("courseName", "").ifBlank { a.optString("lessonCode", "未知课程") }
                val credit = if (a.has("credits") && !a.isNull("credits")) a.optDouble("credits").toFloat() else null

                result.add(
                    ImportCourseJsonModel(
                        name = name,
                        teacher = teachers.joinToString(","),
                        position = positions.joinToString(" "),
                        day = day,
                        startSection = startSection,
                        endSection = endSection,
                        weeks = weeks,
                        credit = credit
                    )
                )
            }
        }
        Log.d(TAG, "解析到课程 ${result.size} 条")
        // ① 块内等分 → 教务各节的实测时间（仅用于建立节号映射，不再据此生成作息表）
        val unitStartMin = HashMap<Int, Int>()
        val unitEndMin = HashMap<Int, Int>()
        blocks.forEach { (key, weight) ->
            val parts = key.split("|")
            if (parts.size != 4) return@forEach
            val from = parts[0].toIntOrNull() ?: return@forEach
            val to = parts[1].toIntOrNull() ?: return@forEach
            val bs = parts[2].toIntOrNull() ?: return@forEach
            val be = parts[3].toIntOrNull() ?: return@forEach
            val n = to - from + 1
            if (n <= 0) return@forEach
            val per = if (n == 1) be - bs else ((be - bs) - (n - 1) * BREAK_MINUTES) / n
            if (per <= 0) return@forEach
            for (i in 0 until n) {
                val sMin = bs + i * (per + BREAK_MINUTES)
                val eMin = sMin + per
                if (weight >= (unitStartMin[from + i]?.let { 1 } ?: 0)) {
                    unitStartMin[from + i] = sMin
                    unitEndMin[from + i] = eMin
                }
            }
        }

        // ② 教务节号 → 官方小节号：按实测开始时间与官方表匹配（±10 分钟）
        val official = GUET_STANDARD_SLOTS
        val unitToOfficial = HashMap<Int, Int>()
        unitStartMin.forEach { (unit, startMin) ->
            val hit = official.minByOrNull { kotlin.math.abs(toMinutes(it.startTime)!! - startMin) }
            if (hit != null && kotlin.math.abs(toMinutes(hit.startTime)!! - startMin) <= 10) {
                unitToOfficial[unit] = hit.number
            }
        }
        GuetLog.write(
            "SLOTS",
            "节号映射=" + unitToOfficial.entries.sortedBy { it.key }.joinToString(" ") { it.key.toString() + "→" + it.value } +
                "；教务实测=" + unitStartMin.entries.sortedBy { it.key }.joinToString(" ") { it.key.toString() + ":" + fmtClock(it.value) + "-" + fmtClock(unitEndMin[it.key] ?: it.value) }
        )

        // ③ 课程节号重写为官方小节号（无映射的保持原值）
        val remapped = result.map { c ->
            c.copy(
                startSection = unitToOfficial[c.startSection] ?: c.startSection,
                endSection = unitToOfficial[c.endSection] ?: c.endSection
            )
        }
        result.clear()
        result.addAll(remapped)

        // ④ 作息表：以官方 11 小节为基准（derived 模式仅在实测偏差 >10 分钟时采用实测值）
        val derivedByOfficial = HashMap<Int, Pair<Int, Int>>()
        unitToOfficial.forEach { (unit, off) ->
            val st = unitStartMin[unit] ?: return@forEach
            val en = unitEndMin[unit] ?: return@forEach
            derivedByOfficial[off] = st to en
        }
        val slots = if (useDerivedSlots) {
            official.map { o ->
                val d = derivedByOfficial[o.number]
                val os = toMinutes(o.startTime)!!
                if (d != null && kotlin.math.abs(d.first - os) > 10) {
                    CourseImportExport.TimeSlotJsonModel(o.number, fmtClock(d.first), fmtClock(d.second))
                } else o
            }
        } else official
        GuetLog.write(
            "SLOTS",
            "节次表=" + slots.joinToString(" ") { it.number.toString() + ":" + it.startTime + "-" + it.endTime } +
                "；模式=" + (if (useDerivedSlots) "推导" else "官方标准")
        )
        return result to slots
    }

    companion object {
        const val TAG = "GuetTimetableClient"

        /**
         * 官方《桂林电子科技大学作息时间表（花江校区）》（2025 版标准），11 小节。
         * 早读 7:45—8:15；课间 5 分钟，2-3 节间 25 分钟，6-7 节间 25 分钟，9-10 节间 10 分钟。
         * 推导表与它比对：一致用推导，不一致以本模板为准。
         */
        val GUET_STANDARD_SLOTS = listOf(
            CourseImportExport.TimeSlotJsonModel(1, "08:25", "09:10"),
            CourseImportExport.TimeSlotJsonModel(2, "09:15", "10:00"),
            CourseImportExport.TimeSlotJsonModel(3, "10:25", "11:10"),
            CourseImportExport.TimeSlotJsonModel(4, "11:15", "12:00"),
            CourseImportExport.TimeSlotJsonModel(5, "14:30", "15:15"),
            CourseImportExport.TimeSlotJsonModel(6, "15:20", "16:05"),
            CourseImportExport.TimeSlotJsonModel(7, "16:30", "17:15"),
            CourseImportExport.TimeSlotJsonModel(8, "17:20", "18:05"),
            CourseImportExport.TimeSlotJsonModel(9, "19:30", "20:15"),
            CourseImportExport.TimeSlotJsonModel(10, "20:25", "21:10"),
            CourseImportExport.TimeSlotJsonModel(11, "21:20", "22:05")
        )

        /** 块内课间休息分钟数（用于把连堂块拆成单节） */
        const val BREAK_MINUTES = 5

        /** 与拾光原项目默认作息一致的 13 节（CourseTableRepository） */
        val DEFAULT_SLOTS = listOf(
            CourseImportExport.TimeSlotJsonModel(1, "08:00", "08:45"),
            CourseImportExport.TimeSlotJsonModel(2, "08:50", "09:35"),
            CourseImportExport.TimeSlotJsonModel(3, "09:50", "10:35"),
            CourseImportExport.TimeSlotJsonModel(4, "10:40", "11:25"),
            CourseImportExport.TimeSlotJsonModel(5, "11:30", "12:15"),
            CourseImportExport.TimeSlotJsonModel(6, "14:00", "14:45"),
            CourseImportExport.TimeSlotJsonModel(7, "14:50", "15:35"),
            CourseImportExport.TimeSlotJsonModel(8, "15:45", "16:30"),
            CourseImportExport.TimeSlotJsonModel(9, "16:35", "17:20"),
            CourseImportExport.TimeSlotJsonModel(10, "18:30", "19:15"),
            CourseImportExport.TimeSlotJsonModel(11, "19:20", "20:05"),
            CourseImportExport.TimeSlotJsonModel(12, "20:10", "20:55"),
            CourseImportExport.TimeSlotJsonModel(13, "21:10", "21:55")
        )
        val TIME_RE = Regex("\\d{1,2}:\\d{2}")

        /** 内置节次表（activity 缺时间时兜底；与 guet.js 一致） */
        val FALLBACK_SLOTS = listOf(
            CourseImportExport.TimeSlotJsonModel(1, "08:00", "08:45"),
            CourseImportExport.TimeSlotJsonModel(2, "08:55", "09:40"),
            CourseImportExport.TimeSlotJsonModel(3, "10:00", "10:45"),
            CourseImportExport.TimeSlotJsonModel(4, "10:55", "11:40"),
            CourseImportExport.TimeSlotJsonModel(5, "14:00", "14:45"),
            CourseImportExport.TimeSlotJsonModel(6, "14:55", "15:40"),
            CourseImportExport.TimeSlotJsonModel(7, "16:00", "16:45"),
            CourseImportExport.TimeSlotJsonModel(8, "16:55", "17:40"),
            CourseImportExport.TimeSlotJsonModel(9, "19:00", "19:45"),
            CourseImportExport.TimeSlotJsonModel(10, "19:55", "20:40"),
            CourseImportExport.TimeSlotJsonModel(11, "20:50", "21:35"),
            CourseImportExport.TimeSlotJsonModel(12, "21:45", "22:30")
        )
    }
}
