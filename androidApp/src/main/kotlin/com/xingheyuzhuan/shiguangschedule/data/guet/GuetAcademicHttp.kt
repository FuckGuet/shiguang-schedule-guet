package com.xingheyuzhuan.shiguangschedule.data.guet

import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URI

/** 仅接收教务同源请求；日志不包含路径、请求头或正文。 */
internal object GuetAcademicHttp {
    private val ALLOWED_HOSTS = setOf("bkjwtest.guet.edu.cn", "bkjw.guet.edu.cn")
    private const val MAX_RESPONSE_BYTES = 4 * 1024 * 1024
    private val loginPath = Regex("authserver|/login(?:[./;]|$)", RegexOption.IGNORE_CASE)
    private val loginHtml = Regex("""pwdEncryptSalt|<title[^>]*>[^<]*(统一身份认证|登录)|<input[^>]*type=['"]?password""", RegexOption.IGNORE_CASE)

    data class HttpResp(val code: Int, val body: String, val finalUri: URI, val location: String? = null)

    fun academicOrigin(host: String): URI {
        val base = URI(host)
        require(base.scheme == "https" && base.host in ALLOWED_HOSTS && base.port == -1 && base.rawAuthority == base.host &&
            base.rawUserInfo == null && base.rawQuery == null && base.rawFragment == null &&
            (base.rawPath.isNullOrEmpty() || base.rawPath == "/")) { "教务来源不在允许范围" }
        return URI("https://${base.host}/")
    }

    fun request(
        base: URI,
        method: String,
        path: String,
        cookie: String,
        extraHeaders: Map<String, String> = emptyMap(),
        jsonBody: String? = null,
        followRedirects: Boolean = true,
        logTag: String = "ACADEMIC"
    ): HttpResp {
        require(method == "GET" || method == "POST")
        require(extraHeaders.keys.all { it in setOf("Authorization", "X-Access-Token", "X-Requested-With") })
        require(cookie.isNotBlank()) { "会话已过期，请重新登录" }
        var uri = academicOrigin(base.toString()).resolve(path)
        var currentMethod = method
        var currentBody = jsonBody
        repeat(4) { attempt ->
            require(uri.scheme == "https" && uri.host == base.host && uri.port == base.port &&
                uri.rawUserInfo == null && uri.rawAuthority == base.host) {
                "请求或跳转离开当前教务主机，已停止（不外发会话）"
            }
            check(!loginPath.containsMatchIn(uri.path)) { "会话已过期，请重新登录" }
            val conn = uri.toURL().openConnection() as HttpURLConnection
            try {
                conn.requestMethod = currentMethod
                conn.connectTimeout = 12_000
                conn.readTimeout = 20_000
                conn.instanceFollowRedirects = false
                conn.setRequestProperty("Cookie", cookie)
                conn.setRequestProperty("Accept", "application/json, text/html, */*")
                extraHeaders.forEach { (name, value) -> conn.setRequestProperty(name, value) }
                currentBody?.let { payload ->
                    conn.doOutput = true
                    conn.setRequestProperty("Content-Type", "application/json;charset=UTF-8")
                    conn.outputStream.use { it.write(payload.toByteArray(Charsets.UTF_8)) }
                }
                val code = conn.responseCode
                GuetLog.write(logTag, "$currentMethod HTTP=$code")
                if (code in 300..399) {
                    if (!followRedirects) return HttpResp(code, "", uri, conn.getHeaderField("Location"))
                    check(attempt < 3) { "教务跳转次数过多" }
                    val location = conn.getHeaderField("Location") ?: error("重定向缺少地址")
                    val next = uri.resolve(location)
                    if (code != 307 && code != 308) {
                        currentMethod = "GET"
                        currentBody = null
                    }
                    uri = next
                } else {
                    val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                    val body = stream?.use { s ->
                        val output = ByteArrayOutputStream()
                        val buffer = ByteArray(8192)
                        while (true) {
                            val count = s.read(buffer)
                            if (count < 0) break
                            check(output.size() + count <= MAX_RESPONSE_BYTES) { "响应过大，已停止解析" }
                            output.write(buffer, 0, count)
                        }
                        output.toString("UTF-8")
                    }.orEmpty()
                    if (code == 200) {
                        check(!loginHtml.containsMatchIn(body)) {
                            "会话已过期，请重新登录"
                        }
                    }
                    return HttpResp(code, body, uri, conn.getHeaderField("Location"))
                }
            } finally {
                conn.disconnect()
            }
        }
        error("教务跳转次数过多")
    }
}
