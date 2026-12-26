package com.xingheyuzhuan.shiguangschedule.data.guet

import kotlinx.serialization.json.*
import java.net.HttpURLConnection
import java.net.URL
import com.xingheyuzhuan.shiguangschedule.data.guet.GuetExerciseEndpoints as E
import com.xingheyuzhuan.shiguangschedule.data.guet.GuetExercisePolicy as Policy
import com.xingheyuzhuan.shiguangschedule.data.guet.GuetExerciseParser as Parser

internal class ExerciseExpired : Exception()

internal class GuetExerciseClient(private val channel: GuetExerciseChannel, private val cookie: String) {
    private val base = E.base(channel)
    private val auth = "/system/auth"
    private val h5 = "/anonymous/h5"

    private fun request(path: String, access: String? = null, body: String? = null): JsonElement {
        val connection = URL("$base/admin-api$path").openConnection() as HttpURLConnection
        try {
            with(connection) {
                instanceFollowRedirects = false
                useCaches = false
                connectTimeout = 8000
                readTimeout = 12000
                setRequestProperty("tenant-id", E.TENANT_ID)
                setRequestProperty("Referer", "$base/")
                if (access != null) setRequestProperty("Authorization", "Bearer $access")
                if (channel == GuetExerciseChannel.WEBVPN) {
                    if (cookie.isBlank()) throw ExerciseExpired()
                    setRequestProperty("Cookie", cookie)
                } else setRequestProperty("x-kl-kfa-ajax-request", "Ajax_Request")
                if (body != null) {
                    requestMethod = "POST"
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json")
                    outputStream.use { it.write(body.toByteArray()) }
                }
                val status = responseCode
                val refreshing = path.startsWith("$auth/refresh-token")
                if (status == 401 || status in 300..399 || refreshing && status in 400..499) throw ExerciseExpired()
                check(status in 200..299)
                val text = inputStream.bufferedReader().use { it.readText() }.trimStart()
                if (text.startsWith('<')) throw ExerciseExpired()
                val result = Json.parseToJsonElement(text).jsonObject
                val code = result.field("code").toInt()
                if (code == 401 || code != 0 && refreshing) throw ExerciseExpired()
                check(code == 0)
                return result.getValue("data")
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

    fun query(store: GuetExerciseTokenStore, initial: ExerciseSession, q: ExerciseQuery): ExerciseResult {
        var current = initial
        var renewed = false
        fun get(path: String): JsonElement = try {
            request(path, current.access)
        } catch (expired: ExerciseExpired) {
            if (renewed) throw expired
            renewed = true
            val fresh = session(request("$auth/refresh-token?refreshToken=" + Policy.encode(current.refresh), body = ""))
            current = ExerciseSession(fresh.access, fresh.refresh, initial.cookie)
            store.save(current)
            request(path, current.access)
        }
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
