package com.xingheyuzhuan.shiguangschedule.data.guet

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull

/**
 * 桂电智慧课堂（classroom.guet.edu.cn）纯函数响应解析器。
 * 字段路径参照 FuckGuet/classroomlive 实测 API 记录。
 */
object GuetSmartClassParser {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val jwtRegex = Regex("""eyJ[A-Za-z0-9_-]+\.[A-Za-z0-9_-]+\.[A-Za-z0-9_-]+""")

    /** 从 `_token` Cookie（可能经 URL 编码的 Yii 序列化字符串）或原始字符串中提取 JWT。 */
    fun extractJwtFromTokenCookie(rawValue: String): String? {
        val trimmed = rawValue.trim()
        if (trimmed.isEmpty()) return null
        jwtRegex.find(trimmed)?.value?.let { return it }
        val decoded = percentDecode(trimmed)
        return jwtRegex.find(decoded)?.value
    }

    /** 5002 = 未传 token，5006 = token 解码失败/过期。 */
    fun isTokenExpiredCode(code: Int?): Boolean = code == 5002 || code == 5006

    fun parseCode(rawJson: String): Int? {
        val root = parseObject(rawJson) ?: return null
        return root["code"].asIntOrNull()
    }

    fun parseMessage(rawJson: String): String {
        val root = parseObject(rawJson) ?: return ""
        return root["msg"].asStringOrEmpty().ifBlank { root["message"].asStringOrEmpty() }
    }

    /** 从 `search-live-course-list?quantum_id=0` 提取当日节次骨架。 */
    fun parseQuantums(rawJson: String): List<GuetSmartClassQuantum> {
        val root = parseObject(rawJson) ?: return emptyList()
        val node = dataNode(root)
        val arr = (node["list"] as? JsonArray) ?: (root["list"] as? JsonArray) ?: return emptyList()
        return arr.mapNotNull { elem ->
            val obj = elem as? JsonObject ?: return@mapNotNull null
            val id = obj["id"].asStringOrEmpty()
            if (id.isEmpty()) return@mapNotNull null
            val name = obj["name"].asStringOrEmpty()
            val begin = trimHm(obj["class_begin_time"].asStringOrEmpty())
            val end = trimHm(obj["class_end_time"].asStringOrEmpty())
            val range = if (begin.isNotEmpty() && end.isNotEmpty()) "$begin-$end" else ""
            GuetSmartClassQuantum(id = id, name = name, timeRange = range)
        }
    }

    /** 解析 `search-live-course-list` 指定时段下的课程列表。 */
    fun parseLiveCourseList(
        rawJson: String,
        date: String,
        quantumId: String,
        quantumName: String = "",
        quantumTime: String = ""
    ): List<GuetSmartClassCourse> {
        val root = parseObject(rawJson) ?: return emptyList()
        val node = dataNode(root)
        val arr = (node["list"] as? JsonArray) ?: (root["list"] as? JsonArray) ?: return emptyList()
        val out = mutableListOf<GuetSmartClassCourse>()
        for (elem in arr) {
            val item = elem as? JsonObject ?: continue
            val itemId = item["id"].asStringOrEmpty()
            val inner = item["list"] as? JsonArray
            if (inner != null) {
                if ((itemId.isNotEmpty() && itemId == quantumId) ||
                    inner.any { (it as? JsonObject)?.containsKey("course_id") == true }
                ) {
                    for (c in inner) {
                        val courseObj = c as? JsonObject ?: continue
                        out.add(
                            mapOneCourse(courseObj, date).let { mapped ->
                                mapped.copy(
                                    quantum = quantumName.ifBlank { mapped.quantum },
                                    quantumTime = mapped.quantumTime.ifBlank { quantumTime }
                                )
                            }
                        )
                    }
                    continue
                }
            }
            if (item.containsKey("course_id")) {
                out.add(
                    mapOneCourse(item, date).let { mapped ->
                        mapped.copy(
                            quantum = quantumName.ifBlank { mapped.quantum },
                            quantumTime = mapped.quantumTime.ifBlank { quantumTime }
                        )
                    }
                )
            }
        }
        return deduplicateCourses(out)
    }

    /** 解析 `get-my-course-day?day=YYYY-MM-DD`（兼容 `list` 为时间戳键对象或数组）。 */
    fun parseMyCourseDay(rawJson: String, date: String): List<GuetSmartClassCourse> {
        val root = parseObject(rawJson) ?: return emptyList()
        val listNode = root["list"] ?: dataNode(root)["list"] ?: return emptyList()
        val out = mutableListOf<GuetSmartClassCourse>()
        when (listNode) {
            is JsonObject -> {
                for ((_, value) in listNode) {
                    val bucket = value as? JsonObject ?: continue
                    val courses = bucket["course"] as? JsonArray ?: continue
                    for (c in courses) {
                        val obj = c as? JsonObject ?: continue
                        out.add(mapOneCourse(obj, date))
                    }
                }
            }
            is JsonArray -> {
                for (item in listNode) {
                    val bucket = item as? JsonObject ?: continue
                    val courses = bucket["course"] as? JsonArray ?: continue
                    for (c in courses) {
                        val obj = c as? JsonObject ?: continue
                        out.add(mapOneCourse(obj, date))
                    }
                }
            }
            else -> Unit
        }
        return deduplicateCourses(out)
    }

    /** 从 `get-sub-info` 解析直播/回放多机位地址。 */
    fun parseCamerasFromSubInfo(rawJson: String, quality: String = "best"): List<GuetSmartClassCamera> {
        val root = parseObject(rawJson) ?: return emptyList()
        val data = dataNode(root)
        val out = mutableListOf<GuetSmartClassCamera>()

        val liveUrl = data["live_url"] as? JsonObject
        if (liveUrl != null) {
            pickStream(liveUrl["output"] as? JsonObject, quality)?.let { url ->
                out.add(GuetSmartClassCamera("teacher", "主画面(教师)", url, "sub_info.live_url.output"))
            }
            pickStream(liveUrl["output_student"] as? JsonObject, quality)?.let { url ->
                out.add(GuetSmartClassCamera("student", "学生机位", url, "sub_info.live_url.output_student"))
            }
            pickStream(liveUrl["output_tts"] as? JsonObject, quality)?.let { url ->
                out.add(GuetSmartClassCamera("screen", "屏幕/板书", url, "sub_info.live_url.output_tts"))
            }
        }

        val videoList = data["video_list"]
        val items: List<JsonObject> = when (videoList) {
            is JsonArray -> videoList.mapNotNull { it as? JsonObject }
            is JsonObject -> videoList.values.mapNotNull { it as? JsonObject }
            else -> emptyList()
        }
        for (it in items) {
            val previewUrl = it["preview_url"].asStringOrEmpty()
            if (isAllowedMediaOrImageUrl(previewUrl)) {
                val ty = it["type"].asStringOrEmpty()
                val (key, label) = when (ty) {
                    "3" -> "teacher" to "主画面(教师)"
                    "4" -> "student" to "学生机位"
                    else -> "screen" to "屏幕/板书"
                }
                out.add(GuetSmartClassCamera(key, label, previewUrl, "sub_info.video_list"))
            }
        }

        return deduplicateCameras(out)
    }

    /** 从 `get-sub-info` 解析归一化场次状态。 */
    fun parseSubInfoState(rawJson: String): Pair<GuetSmartClassState, String> {
        val root = parseObject(rawJson) ?: return GuetSmartClassState.ENDED to GuetSmartClassState.ENDED.label
        val data = dataNode(root)
        val subStatus = data["sub_status"].asStringOrEmpty()
        val label = data["status_label"].asStringOrEmpty()
        val replayReady = hasVideoPreview(data["video_list"])
        val state = normalizeState(subStatus, replayReady, label)
        return state to state.label
    }

    /** 解析平台 AI 语音识别全文 `search-trans-result?sub_id=&format=json`。 */
    fun parseAsrResult(rawJson: String): List<GuetSmartClassAsrSegment> {
        val root = parseObject(rawJson) ?: return emptyList()
        val list = (root["list"] as? JsonArray)
            ?: (dataNode(root)["list"] as? JsonArray)
            ?: return emptyList()
        val out = mutableListOf<GuetSmartClassAsrSegment>()
        for (entry in list) {
            val obj = entry as? JsonObject ?: continue
            val allContent = obj["all_content"] as? JsonArray ?: continue
            for (segElem in allContent) {
                val seg = segElem as? JsonObject ?: continue
                val text = seg["Text"].asStringOrEmpty().ifBlank { seg["text"].asStringOrEmpty() }.trim()
                if (text.isEmpty()) continue
                val begin = seg["BeginSec"].asIntOrNull() ?: seg["begin_sec"].asIntOrNull() ?: 0
                val end = seg["EndSec"].asIntOrNull() ?: seg["end_sec"].asIntOrNull() ?: begin
                val trans = seg["TransText"].asStringOrEmpty().ifBlank { seg["trans_text"].asStringOrEmpty() }.trim()
                out.add(GuetSmartClassAsrSegment(beginSec = begin.coerceAtLeast(0), endSec = end.coerceAtLeast(0), text = text, transText = trans))
            }
        }
        return out.sortedBy { it.beginSec }
    }

    /** 将 ASR 字幕导出为可分享/复制的纯文本。 */
    fun formatAsrTxt(title: String, segments: List<GuetSmartClassAsrSegment>, withTimestamps: Boolean): String {
        val sb = StringBuilder()
        if (title.isNotBlank()) {
            sb.append(title.trim()).append("\n\n")
        }
        for (seg in segments) {
            if (withTimestamps) {
                sb.append('[').append(formatSeconds(seg.beginSec)).append("] ")
            }
            sb.append(seg.text)
            if (seg.transText.isNotBlank()) {
                sb.append('\n').append(seg.transText)
            }
            sb.append('\n')
        }
        return sb.toString().trimEnd()
    }

    fun formatSeconds(sec: Int): String {
        val s = sec.coerceAtLeast(0)
        val hours = s / 3600
        val minutes = (s % 3600) / 60
        val seconds = s % 60
        fun pad(v: Int) = if (v < 10) "0$v" else "$v"
        return if (hours > 0) "${pad(hours)}:${pad(minutes)}:${pad(seconds)}" else "${pad(minutes)}:${pad(seconds)}"
    }

    /** 根据当前播放秒数匹配对应的 AI 字幕分段（供播放器内嵌 CC 字幕使用）。 */
    fun findActiveSubtitle(segments: List<GuetSmartClassAsrSegment>, currentSec: Int): GuetSmartClassAsrSegment? {
        if (segments.isEmpty() || currentSec < 0) return null
        // 优先精确命中 [beginSec, endSec]
        var lo = 0
        var hi = segments.lastIndex
        var candidateIdx = -1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            if (segments[mid].beginSec <= currentSec) {
                candidateIdx = mid
                lo = mid + 1
            } else {
                hi = mid - 1
            }
        }
        if (candidateIdx < 0) return null
        val seg = segments[candidateIdx]
        val nextBegin = segments.getOrNull(candidateIdx + 1)?.beginSec
        val effectiveEnd = when {
            seg.endSec > seg.beginSec -> seg.endSec
            nextBegin != null && nextBegin > seg.beginSec -> minOf(nextBegin - 1, seg.beginSec + 6)
            else -> seg.beginSec + 6
        }
        return if (currentSec <= effectiveEnd) seg else null
    }

    /** 解析课件 PPT 列表 `pptnote/v1/schedule/search-ppt`。 */
    fun parsePptList(rawJson: String): List<GuetSmartClassPptSlide> {
        val root = parseObject(rawJson) ?: return emptyList()
        val list = (root["list"] as? JsonArray)
            ?: (dataNode(root)["list"] as? JsonArray)
            ?: return emptyList()
        val slides = mutableListOf<GuetSmartClassPptSlide>()
        list.forEachIndexed { idx, elem ->
            val obj = elem as? JsonObject ?: return@forEachIndexed
            val id = obj["id"].asStringOrEmpty().ifBlank { "${idx + 1}" }
            val contentRaw = obj["content"].asStringOrEmpty()
            val contentObj = if (contentRaw.isNotBlank()) parseObject(contentRaw) else obj["content"] as? JsonObject
            val imageUrl = contentObj?.get("pptimgurl").asStringOrEmpty()
                .ifBlank { obj["pptimgurl"].asStringOrEmpty() }
            val thumbUrl = contentObj?.get("pptthumb").asStringOrEmpty()
                .ifBlank { obj["pptthumb"].asStringOrEmpty() }
                .ifBlank { imageUrl }
            val finalImage = imageUrl.ifBlank { thumbUrl }
            if (!isAllowedMediaOrImageUrl(finalImage)) return@forEachIndexed
            val createdMs = contentObj?.get("created").asLongOrNull() ?: 0L
            slides.add(
                GuetSmartClassPptSlide(
                    id = id,
                    index = slides.size + 1,
                    thumbUrl = if (isAllowedMediaOrImageUrl(thumbUrl)) thumbUrl else finalImage,
                    imageUrl = finalImage,
                    createdMs = createdMs
                )
            )
        }
        return slides
    }

    /** 允许合法 HTTP/HTTPS 媒体或图片地址（用于过滤异常/非 HTTP 字段）。 */
    fun isAllowedMediaOrImageUrl(url: String): Boolean {
        val u = url.trim()
        return u.startsWith("https://", ignoreCase = true) || u.startsWith("http://", ignoreCase = true)
    }

    private fun mapOneCourse(c: JsonObject, date: String): GuetSmartClassCourse {
        val label = c["status_label"].asStringOrEmpty()
        val subStatus = c["sub_status"].asStringOrEmpty()
        val replayReady = hasVideoPreview(c["video_list"])
        val state = normalizeState(subStatus, replayReady, label)
        val courseId = c["course_id"].asStringOrEmpty().ifBlank { c["id"].asStringOrEmpty() }
        val subId = c["sub_id"].asStringOrEmpty()
        val title = c["title"].asStringOrEmpty()
        val teacher = c["lecturer_name"].asStringOrEmpty().ifBlank { c["realname"].asStringOrEmpty() }
        val college = c["kkxy_name"].asStringOrEmpty()
        val room = c["room_name"].asStringOrEmpty()
        val subTitle = c["sub_title"].asStringOrEmpty()
        val beginTs = c["course_begin"].asLongOrNull()
        val overTs = c["course_over"].asLongOrNull()
        val quantumTime = if (beginTs != null && overTs != null && beginTs > 0 && overTs > 0) {
            "${epochToHm(beginTs)}-${epochToHm(overTs)}"
        } else {
            ""
        }
        return GuetSmartClassCourse(
            courseId = courseId,
            subId = subId,
            title = title,
            subTitle = subTitle,
            teacher = teacher,
            college = college,
            room = room,
            date = date,
            quantumTime = quantumTime,
            subStatus = subStatus,
            state = state,
            statusLabel = state.label,
            replayReady = replayReady || state == GuetSmartClassState.READY
        )
    }

    private fun normalizeState(subStatus: String, replayReady: Boolean, label: String): GuetSmartClassState {
        return when (subStatus) {
            "1" -> GuetSmartClassState.LIVE
            "2" -> GuetSmartClassState.UPCOMING
            "3" -> if (replayReady) GuetSmartClassState.READY else GuetSmartClassState.GENERATING
            "4", "6" -> GuetSmartClassState.READY
            else -> when {
                label.contains("直播") -> GuetSmartClassState.LIVE
                label.contains("回放") -> GuetSmartClassState.READY
                label.contains("未开始") -> GuetSmartClassState.UPCOMING
                else -> GuetSmartClassState.ENDED
            }
        }
    }

    private fun hasVideoPreview(videoList: JsonElement?): Boolean {
        val items: List<JsonObject> = when (videoList) {
            is JsonArray -> videoList.mapNotNull { it as? JsonObject }
            is JsonObject -> videoList.values.mapNotNull { it as? JsonObject }
            else -> emptyList()
        }
        return items.any { isAllowedMediaOrImageUrl(it["preview_url"].asStringOrEmpty()) }
    }

    private fun pickStream(obj: JsonObject?, quality: String): String? {
        if (obj == null) return null
        val order = when (quality) {
            "720" -> listOf("m3u8_lhd", "m3u8", "m3u8_lsd", "flv_lhd")
            "worst" -> listOf("m3u8_lsd", "m3u8", "m3u8_lhd", "flv_lsd")
            else -> listOf("m3u8", "m3u8_lhd", "m3u8_lsd", "flv")
        }
        for (k in order) {
            val s = obj[k].asStringOrEmpty()
            if (isAllowedMediaOrImageUrl(s)) return s
        }
        for ((k, v) in obj) {
            if (k.contains("m3u8", ignoreCase = true)) {
                val s = v.asStringOrEmpty()
                if (isAllowedMediaOrImageUrl(s)) return s
            }
        }
        return null
    }

    private fun deduplicateCourses(list: List<GuetSmartClassCourse>): List<GuetSmartClassCourse> {
        val seen = HashSet<String>()
        return list.filter { c ->
            val key = "${c.courseId}-${c.subId}"
            if (c.courseId.isBlank() && c.subId.isBlank()) true else seen.add(key)
        }
    }

    private fun deduplicateCameras(list: List<GuetSmartClassCamera>): List<GuetSmartClassCamera> {
        val seenUrls = HashSet<String>()
        val unique = list.filter { seenUrls.add(it.url) }
        val counts = HashMap<String, Int>()
        return unique.map { cam ->
            val n = (counts[cam.key] ?: 0) + 1
            counts[cam.key] = n
            if (n > 1) cam.copy(key = "${cam.key}_$n", label = "${cam.label} #$n") else cam
        }
    }

    private fun epochToHm(epochSec: Long): String {
        val secInDay = (((epochSec + 8 * 3600) % 86400) + 86400) % 86400
        val h = (secInDay / 3600).toInt()
        val m = ((secInDay % 3600) / 60).toInt()
        val hh = if (h < 10) "0$h" else "$h"
        val mm = if (m < 10) "0$m" else "$m"
        return "$hh:$mm"
    }

    private fun trimHm(raw: String): String {
        val s = raw.trim()
        return if (s.length >= 5) s.substring(0, 5) else s
    }

    private fun dataNode(root: JsonObject): JsonObject =
        (root["data"] as? JsonObject) ?: root

    private fun parseObject(raw: String): JsonObject? =
        runCatching { json.parseToJsonElement(raw) as? JsonObject }.getOrNull()

    private fun JsonElement?.asStringOrEmpty(): String {
        if (this == null || this is JsonNull) return ""
        return (this as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
    }

    private fun JsonElement?.asIntOrNull(): Int? {
        if (this == null || this is JsonNull) return null
        val p = this as? JsonPrimitive ?: return null
        return p.intOrNull ?: p.contentOrNull?.trim()?.toIntOrNull()
    }

    private fun JsonElement?.asLongOrNull(): Long? {
        if (this == null || this is JsonNull) return null
        val p = this as? JsonPrimitive ?: return null
        return p.longOrNull ?: p.contentOrNull?.trim()?.toLongOrNull()
    }

    private fun percentDecode(input: String): String {
        val bytes = ArrayList<Byte>(input.length)
        var i = 0
        while (i < input.length) {
            val ch = input[i]
            if (ch == '%' && i + 2 < input.length) {
                val hex = input.substring(i + 1, i + 3).toIntOrNull(16)
                if (hex != null) {
                    bytes.add(hex.toByte())
                    i += 3
                    continue
                }
            }
            bytes.add(ch.code.toByte())
            i++
        }
        return bytes.toByteArray().decodeToString()
    }
}
