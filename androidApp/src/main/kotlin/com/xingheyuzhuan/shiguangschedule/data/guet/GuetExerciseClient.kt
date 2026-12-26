package com.xingheyuzhuan.shiguangschedule.data.guet

import kotlinx.serialization.json.*
import java.net.HttpURLConnection
import java.net.URL
import com.xingheyuzhuan.shiguangschedule.data.guet.GuetExerciseEndpoints as E
import com.xingheyuzhuan.shiguangschedule.data.guet.GuetExercisePolicy as Policy
import com.xingheyuzhuan.shiguangschedule.data.guet.GuetExerciseParser as Parser

internal class ExerciseExpired(val stageReason: String = "expired") : Exception(stageReason)

internal class GuetExerciseClient(private val channel: GuetExerciseChannel, private val cookie: String) {
    companion object {
        internal fun parseEnvelope(text: String, refreshing: Boolean): JsonElement {
            if (text.trimStart().startsWith('<')) throw ExerciseExpired("html_fallback")
            val result = Json.parseToJsonElement(text).jsonObject
            val code = result.field("code").toInt()
            if (code == 401 || code != 0 && refreshing) throw ExerciseExpired("code_$code")
            check(code == 0)
            return result["data"] ?: JsonNull
        }
    }

    private val base = E.base(channel)
    private val auth = "/system/auth"
    private val h5 = "/anonymous/h5"

    private fun request(path: String, access: String? = null, body: String? = null, jpeg: ByteArray? = null, photoUrl: String? = null): JsonElement {
        val connection = URL(photoUrl ?: "$base/admin-api$path").openConnection() as HttpURLConnection
        try {
            with(connection) {
                instanceFollowRedirects = false
                useCaches = false
                connectTimeout = 8000
                readTimeout = 12000
                setRequestProperty("User-Agent", GuetCasAuthClient.USER_AGENT)
                if (jpeg != null || photoUrl != null) {
                    Policy.uploadHeaders(requireNotNull(access), channel, cookie).forEach { (name, value) ->
                        setRequestProperty(name, value)
                    }
                } else {
                    setRequestProperty("tenant-id", E.TENANT_ID)
                    setRequestProperty("Referer", "$base/")
                    if (access != null) setRequestProperty("Authorization", "Bearer $access")
                    setRequestProperty("x-kl-kfa-ajax-request", "Ajax_Request")
                    if (channel == GuetExerciseChannel.WEBVPN) {
                        if (cookie.isBlank()) throw ExerciseExpired("blank_cookie")
                        setRequestProperty("Cookie", cookie)
                    }
                }
                if (jpeg != null) {
                    require(jpeg.size in 1..2097152)
                    val boundary = java.util.UUID.randomUUID().toString()
                    requestMethod = "POST"
                    doOutput = true
                    setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
                    val part = "--$boundary\r\nContent-Disposition: form-data; name=\"file\"; filename=\"face.jpg\"\r\n" +
                        "Content-Type: image/jpeg\r\n\r\n"
                    val end = "\r\n--$boundary--\r\n"
                    setFixedLengthStreamingMode(part.length + jpeg.size + end.length)
                    outputStream.use { it.write(part.toByteArray()); it.write(jpeg); it.write(end.toByteArray()) }
                }
                if (body != null) {
                    requestMethod = if (path.endsWith("/update-photo")) "PUT" else "POST"
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json")
                    outputStream.use { it.write(body.toByteArray()) }
                }
                val status = responseCode
                val refreshing = path.startsWith("$auth/refresh-token")
                if (status in 300..399 && (photoUrl != null || jpeg != null || path.endsWith("/update-photo"))) error("禁止重定向")
                if (status == 401 || status in 300..399 || refreshing && status in 400..499) {
                    throw ExerciseExpired("http_$status")
                }
                check(status in 200..299)
                val bytes = inputStream.use { if (photoUrl != null) it.readLimited(FACE_PHOTO_MAX_BYTES) else it.readBytes() }
                if (photoUrl != null && Policy.isPhoto(bytes)) {
                    downloaded = bytes
                    return JsonNull
                }
                if (photoUrl != null && bytes.firstOrNull() != 123.toByte()) error("照片格式无效")
                return parseEnvelope(bytes.decodeToString(), refreshing)
            }
        } finally {
            connection.disconnect()
        }
    }

    fun redirect(): String {
        val query = Policy.redirectQuery("type=50&redirectUri=&clientTag=admin-h5")
        return request("$auth/social-auth-redirect?$query").jsonPrimitive.content
    }

    private fun session(data: JsonElement) = ExerciseSession(data.jsonObject.field("accessToken"),
        data.jsonObject.field("refreshToken"), if (channel == GuetExerciseChannel.WEBVPN) cookie else "")

    fun login(code: String, state: String) = session(request("$auth/social-login", body = buildJsonObject {
        put("type", 50)
        put("code", code)
        put("state", state)
    }.toString()))

    private var downloaded: ByteArray? = null

    private inner class Requests(val store: GuetExerciseTokenStore, var current: ExerciseSession) {
        fun get(path: String, body: String? = null, jpeg: ByteArray? = null, photoUrl: String? = null): JsonElement {
            fun send() = request(path, current.access, body, jpeg, photoUrl)
            return try { send() } catch (expired: ExerciseExpired) {
                current = session(request("$auth/refresh-token?refreshToken=" + Policy.encode(current.refresh), body = ""))
                store.save(current)
                send()
            }
        }
    }

    fun submit(store: GuetExerciseTokenStore, initial: ExerciseSession, jpeg: ByteArray) {
        val requests = Requests(store, initial)
        val url = requests.get("/infra/file/upload", jpeg = jpeg).jsonPrimitive.content
        require(Policy.allowedFacePhotoUrl(url, channel) != null)
        requests.get("$h5/data/student/self/update-photo", body = buildJsonObject { put("photo", url) }.toString())
    }

    fun face(store: GuetExerciseTokenStore, initial: ExerciseSession, preview: (ByteArray?, Boolean) -> ExerciseFace): ExerciseResult {
        val requests = Requests(store, initial)
        val data = requests.get("$auth/get-permission-info").jsonObject
        val raw = data.getValue("user").jsonObject.field("photo")
        val url = Policy.allowedFacePhotoUrl(raw, channel)
        downloaded = null
        if (url != null) {
            try { requests.get("", photoUrl = url) }
            catch (expired: ExerciseExpired) { throw expired }
            catch (_: Exception) { downloaded = null }
        }
        val face = preview(downloaded, raw.isNotBlank())
        return ExerciseResult(listOf(Parser.face(data)), face = face,
            message = if (face.existing && face.school == null) "校方照片暂无法安全预览" else "")
    }

    fun query(store: GuetExerciseTokenStore, initial: ExerciseSession, q: ExerciseQuery): ExerciseResult {
        val requests = Requests(store, initial)
        fun get(path: String) = requests.get(path)
        val running = "$h5/exercise/running-record/get-login-student"
        val test = "$h5/physical-test/student"
        return when (q.section) {
            ExerciseSection.RUN -> {
                val filter = q.passed?.let { "&isPass=$it" }.orEmpty()
                Parser.runs(get("$running-statistic").jsonObject,
                    get("$running-record?pageNo=${q.page}&pageSize=10$filter").jsonObject, q.page)
            }
            ExerciseSection.POINTS -> {
                val date = java.time.LocalDate.parse(q.date)
                ExerciseResult(Parser.points(get("$h5/exercise/sunshine-point/my-records?date=$date").jsonArray))
            }
            ExerciseSection.SCORE -> ExerciseResult(Parser.scores(get("$test/score").jsonObject,
                get("$test/grade/score").jsonArray, get("$h5/data/grade/list-all").jsonArray) { id, grade ->
                get("$test/grade/all-item/best-score?gradeScoreId=$id&gradeId=$grade").jsonObject
            })
            ExerciseSection.FACE -> ExerciseResult(listOf(Parser.face(get("$auth/get-permission-info").jsonObject)))
        }
    }
}
