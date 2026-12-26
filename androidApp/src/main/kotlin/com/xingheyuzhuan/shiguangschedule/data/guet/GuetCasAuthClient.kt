package com.xingheyuzhuan.shiguangschedule.data.guet

import java.net.HttpURLConnection
import java.net.URI
import java.net.URLEncoder
import java.security.SecureRandom
import java.util.Base64
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

internal data class CasLoginForm(
    val execution: String,
    val salt: String,
    val lt: String = "",
    val eventId: String = "submit",
    val cllt: String = "userNameLogin",
    val dllt: String = "generalLogin",
    val action: String = "",
    val hasSlider: Boolean = false,
    val hasGraphicCaptcha: Boolean = false
)

internal sealed interface CasAuthOutcome {
    data class Success(
        val finalUrl: String,
        val cookies: Map<String, Map<String, String>>
    ) : CasAuthOutcome {
        fun cookieHeaderFor(host: String): String =
            cookies[host.lowercase()].orEmpty().entries.joinToString("; ") { "${it.key}=${it.value}" }
    }

    data class CaptchaRequired(
        val sessionId: String,
        val imageBytes: ByteArray?,
        val message: String
    ) : CasAuthOutcome

    data class SliderRequired(val message: String) : CasAuthOutcome
    data class WrongCredentials(val message: String) : CasAuthOutcome
    data class Failed(val message: String) : CasAuthOutcome
}

/**
 * 桂电金智 CAS / WebVPN 公共原生认证引擎。
 *
 * - 纯原生 HTTP + AES-128-CBC 密码加密，无需跳转 WebView；
 * - 遇到图形验证码时保留内存 Cookie Jar，供拾光原生弹窗展示并提交；
 * - 遇到前端滑块风控时明确返回 [CasAuthOutcome.SliderRequired]，由上层决定是否走网页兜底；
 * - 严禁将明文密码、验证码、Cookie 或 Ticket 写入日志或磁盘。
 */
internal object GuetCasAuthClient {
    private const val AES_CHARS = "ABCDEFGHJKMNPQRSTWXYZabcdefhijkmnprstwxyz2345678"
    private const val MAX_REDIRECTS = 10
    private const val MAX_BODY_BYTES = 512 * 1024
    private const val SESSION_TTL_MS = 2 * 60 * 1000L
    private const val USER_AGENT =
        "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120 Mobile Safari/537.36"

    private val random = SecureRandom()

    private class PendingSession(
        val loginUrl: String,
        var form: CasLoginForm,
        val username: String,
        val password: String,
        val allowedHosts: Set<String>,
        val callbackDetector: (String) -> Boolean,
        val jar: MutableMap<String, MutableMap<String, String>>,
        val createdAt: Long = System.currentTimeMillis()
    )

    private val sessions = ConcurrentHashMap<String, PendingSession>()

    private fun randomAesString(length: Int): String = buildString(length) {
        repeat(length) { append(AES_CHARS[random.nextInt(AES_CHARS.length)]) }
    }

    /** 金智 CAS 标准 AES-128-CBC 加密（64 字节随机前缀 + 明文，16 字节 salt，16 字节随机 IV）。 */
    fun encryptCasPassword(
        password: String,
        salt: String,
        randomPrefix: String? = null,
        randomIv: String? = null
    ): String {
        val trimmedSalt = salt.trim()
        if (trimmedSalt.length != 16) return password
        val prefix = randomPrefix ?: randomAesString(64)
        val iv = randomIv ?: randomAesString(16)
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(
            Cipher.ENCRYPT_MODE,
            SecretKeySpec(trimmedSalt.toByteArray(Charsets.UTF_8), "AES"),
            IvParameterSpec(iv.toByteArray(Charsets.UTF_8))
        )
        val encrypted = cipher.doFinal((prefix + password).toByteArray(Charsets.UTF_8))
        return Base64.getEncoder().encodeToString(encrypted)
    }

    fun isAllowedRedirect(uri: URI, allowedHosts: Set<String>): Boolean {
        val host = uri.host?.lowercase() ?: return false
        return uri.scheme.equals("https", ignoreCase = true) &&
            uri.rawUserInfo == null &&
            uri.port in listOf(-1, 443) &&
            host in allowedHosts
    }

    fun parseLoginForm(html: String): CasLoginForm? {
        val execution = extractInputValue(html, "execution") ?: return null
        val salt = extractInputValue(html, "pwdEncryptSalt")
            ?: extractById(html, "pwdEncryptSalt")
            ?: ""
        val lt = extractInputValue(html, "lt").orEmpty()
        val eventId = extractInputValue(html, "_eventId").orEmpty().ifBlank { "submit" }
        val cllt = extractInputValue(html, "cllt").orEmpty().ifBlank { "userNameLogin" }
        val dllt = extractInputValue(html, "dllt").orEmpty().ifBlank { "generalLogin" }
        val action = Regex("""<form\b[^>]*\baction\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
            .find(html)?.groupValues?.getOrNull(1).orEmpty()
        val lower = html.lowercase()
        val hasSlider = Regex("""\b(blockpuzzle|slidercaptcha|captcha-slider|tcaptcha|slidecaptcha)\b""")
            .containsMatchIn(lower)
        val hasGraphicCaptcha = !hasSlider && (
            "captcharesponse" in lower || "getcaptcha.htl" in lower || "captcha.html" in lower
        )
        return CasLoginForm(
            execution = execution,
            salt = salt,
            lt = lt,
            eventId = eventId,
            cllt = cllt,
            dllt = dllt,
            action = action,
            hasSlider = hasSlider,
            hasGraphicCaptcha = hasGraphicCaptcha
        )
    }

    private fun extractInputValue(html: String, name: String): String? {
        val tagRegex = Regex("""<input\b[^>]*\bname\s*=\s*["']${Regex.escape(name)}["'][^>]*>""", RegexOption.IGNORE_CASE)
        val tag = tagRegex.find(html)?.value ?: return null
        return Regex("""\bvalue\s*=\s*["']([^"']*)["']""", RegexOption.IGNORE_CASE)
            .find(tag)?.groupValues?.getOrNull(1)
    }

    private fun extractById(html: String, id: String): String? {
        val tagRegex = Regex("""<input\b[^>]*\bid\s*=\s*["']${Regex.escape(id)}["'][^>]*>""", RegexOption.IGNORE_CASE)
        val tag = tagRegex.find(html)?.value ?: return null
        return Regex("""\bvalue\s*=\s*["']([^"']*)["']""", RegexOption.IGNORE_CASE)
            .find(tag)?.groupValues?.getOrNull(1)
    }

    fun startAuth(
        entryUrl: String,
        username: String,
        password: String,
        allowedHosts: Set<String>,
        initialCookies: Map<String, Map<String, String>> = emptyMap(),
        callbackDetector: (String) -> Boolean
    ): CasAuthOutcome {
        pruneExpiredSessions()
        val normalizedHosts = allowedHosts.map { it.lowercase() }.toSet()
        val jar = mutableMapOf<String, MutableMap<String, String>>()
        initialCookies.forEach { (host, map) -> jar[host.lowercase()] = map.toMutableMap() }

        val first = followRedirects(entryUrl, normalizedHosts, jar, callbackDetector)
            ?: return CasAuthOutcome.Failed("连接学校统一认证服务失败")
        if (callbackDetector(first.finalUrl)) {
            return CasAuthOutcome.Success(first.finalUrl, snapshot(jar))
        }
        val form = parseLoginForm(first.body)
            ?: return CasAuthOutcome.Failed("未识别到统一认证登录表单")
        if (form.hasSlider) {
            return CasAuthOutcome.SliderRequired("学校统一认证当前触发了滑块验证，请改用网页完成一次滑块验证。")
        }

        val session = PendingSession(
            loginUrl = first.finalUrl,
            form = form,
            username = username,
            password = password,
            allowedHosts = normalizedHosts,
            callbackDetector = callbackDetector,
            jar = jar
        )
        val needCaptcha = form.hasGraphicCaptcha || checkNeedCaptcha(first.finalUrl, username, jar)
        if (needCaptcha) {
            val sessionId = UUID.randomUUID().toString()
            sessions[sessionId] = session
            val img = fetchCaptchaImage(first.finalUrl, jar)
            return CasAuthOutcome.CaptchaRequired(sessionId, img, "学校统一认证需要图形验证码")
        }
        return submitForm(session, captchaCode = null)
    }

    fun refreshCaptcha(sessionId: String): ByteArray? {
        pruneExpiredSessions()
        val session = sessions[sessionId] ?: return null
        return fetchCaptchaImage(session.loginUrl, session.jar)
    }

    fun submitCaptcha(
        sessionId: String,
        code: String,
        onSuccessPassword: (String) -> Unit = {}
    ): CasAuthOutcome {
        pruneExpiredSessions()
        val session = sessions[sessionId]
            ?: return CasAuthOutcome.Failed("验证码会话已过期，请重新触发认证")
        val outcome = submitForm(session, captchaCode = code.trim())
        if (outcome !is CasAuthOutcome.CaptchaRequired) sessions.remove(sessionId)
        if (outcome is CasAuthOutcome.Success) onSuccessPassword(session.password)
        return outcome
    }

    private fun submitForm(session: PendingSession, captchaCode: String?): CasAuthOutcome {
        val submitUri = runCatching {
            val base = URI(session.loginUrl)
            if (session.form.action.isBlank()) base else base.resolve(session.form.action)
        }.getOrNull() ?: return CasAuthOutcome.Failed("统一认证提交地址无效")
        if (!isAllowedRedirect(submitUri, session.allowedHosts)) {
            return CasAuthOutcome.Failed("统一认证提交地址不在安全白名单内")
        }

        val encryptedPassword = if (session.form.salt.length == 16) {
            encryptCasPassword(session.password, session.form.salt)
        } else {
            session.password
        }
        val fields = linkedMapOf(
            "username" to session.username,
            "password" to encryptedPassword,
            "execution" to session.form.execution,
            "_eventId" to session.form.eventId,
            "cllt" to session.form.cllt,
            "dllt" to session.form.dllt
        )
        if (session.form.lt.isNotBlank()) fields["lt"] = session.form.lt
        if (!captchaCode.isNullOrBlank()) fields["captcha"] = captchaCode
        if (!captchaCode.isNullOrBlank()) fields["captchaResponse"] = captchaCode

        val encodedBody = fields.entries.joinToString("&") { (k, v) ->
            "${URLEncoder.encode(k, "UTF-8")}=${URLEncoder.encode(v, "UTF-8")}"
        }
        val response = postAndFollow(submitUri.toString(), encodedBody, session.allowedHosts, session.jar, session.callbackDetector)
            ?: return CasAuthOutcome.Failed("提交统一认证失败，请检查网络")
        if (session.callbackDetector(response.finalUrl)) {
            return CasAuthOutcome.Success(response.finalUrl, snapshot(session.jar))
        }

        val body = response.body
        val nextForm = parseLoginForm(body)
        if (nextForm != null) {
            session.form = nextForm
        }
        if (nextForm?.hasSlider == true || body.contains("滑块") || body.contains("滑动")) {
            return CasAuthOutcome.SliderRequired("学校统一认证要求滑块验证，请改用网页完成一次滑块验证。")
        }
        if (body.contains("验证码") && (body.contains("错误") || body.contains("无效") || body.contains("过期") || body.contains("输入"))) {
            val id = sessions.entries.firstOrNull { it.value === session }?.key ?: UUID.randomUUID().toString().also {
                sessions[it] = session
            }
            val img = fetchCaptchaImage(response.finalUrl, session.jar)
            return CasAuthOutcome.CaptchaRequired(id, img, "验证码不正确或已过期，请重新输入")
        }
        if (body.contains("用户名或密码") || body.contains("密码有误") || body.contains("密码错误") || body.contains("认证失败")) {
            return CasAuthOutcome.WrongCredentials("统一认证学号或密码不正确，请核对后重试")
        }
        if (nextForm?.hasGraphicCaptcha == true) {
            val id = sessions.entries.firstOrNull { it.value === session }?.key ?: UUID.randomUUID().toString().also {
                sessions[it] = session
            }
            val img = fetchCaptchaImage(response.finalUrl, session.jar)
            return CasAuthOutcome.CaptchaRequired(id, img, "请输入图形验证码完成认证")
        }
        return CasAuthOutcome.Failed("统一认证未完成，请稍后重试或使用网页兜底")
    }

    private fun checkNeedCaptcha(loginUrl: String, username: String, jar: MutableMap<String, MutableMap<String, String>>): Boolean {
        val uri = runCatching {
            URI(loginUrl).resolve("/authserver/checkNeedCaptcha.htl?username=${URLEncoder.encode(username, "UTF-8")}&_=${System.currentTimeMillis()}")
        }.getOrNull() ?: return false
        val text = runCatching { simpleGet(uri, jar)?.toString(Charsets.UTF_8) }.getOrNull().orEmpty()
        return text.contains("\"isNeed\":true", ignoreCase = true)
    }

    private fun fetchCaptchaImage(loginUrl: String, jar: MutableMap<String, MutableMap<String, String>>): ByteArray? {
        val uri = runCatching {
            URI(loginUrl).resolve("/authserver/getCaptcha.htl?${System.currentTimeMillis()}")
        }.getOrNull() ?: return null
        return runCatching { simpleGet(uri, jar) }.getOrNull()?.takeIf { it.isNotEmpty() }
    }

    private fun simpleGet(uri: URI, jar: MutableMap<String, MutableMap<String, String>>): ByteArray? {
        val conn = uri.toURL().openConnection() as HttpURLConnection
        return try {
            conn.requestMethod = "GET"
            conn.instanceFollowRedirects = false
            conn.connectTimeout = 8000
            conn.readTimeout = 10000
            conn.setRequestProperty("User-Agent", USER_AGENT)
            cookieHeader(uri.host, jar)?.let { conn.setRequestProperty("Cookie", it) }
            val code = conn.responseCode
            collectCookies(uri.host, conn, jar)
            if (code !in 200..299) null else conn.inputStream.use { readBounded(it) }
        } finally {
            conn.disconnect()
        }
    }

    private data class PageResponse(val finalUrl: String, val body: String)

    private fun followRedirects(
        startUrl: String,
        allowedHosts: Set<String>,
        jar: MutableMap<String, MutableMap<String, String>>,
        callbackDetector: (String) -> Boolean
    ): PageResponse? = executeLoop(startUrl, method = "GET", body = null, allowedHosts, jar, callbackDetector)

    private fun postAndFollow(
        startUrl: String,
        formBody: String,
        allowedHosts: Set<String>,
        jar: MutableMap<String, MutableMap<String, String>>,
        callbackDetector: (String) -> Boolean
    ): PageResponse? = executeLoop(startUrl, method = "POST", body = formBody, allowedHosts, jar, callbackDetector)

    private fun executeLoop(
        startUrl: String,
        method: String,
        body: String?,
        allowedHosts: Set<String>,
        jar: MutableMap<String, MutableMap<String, String>>,
        callbackDetector: (String) -> Boolean
    ): PageResponse? {
        var currentUri = runCatching { URI(startUrl) }.getOrNull() ?: return null
        var currentMethod = method
        var currentBody = body

        repeat(MAX_REDIRECTS + 1) { attempt ->
            if (callbackDetector(currentUri.toString())) {
                return PageResponse(currentUri.toString(), "")
            }
            if (!isAllowedRedirect(currentUri, allowedHosts)) return null

            val conn = runCatching { currentUri.toURL().openConnection() as HttpURLConnection }.getOrNull() ?: return null
            try {
                conn.requestMethod = currentMethod
                conn.instanceFollowRedirects = false
                conn.useCaches = false
                conn.connectTimeout = 8000
                conn.readTimeout = 12000
                conn.setRequestProperty("User-Agent", USER_AGENT)
                conn.setRequestProperty("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                cookieHeader(currentUri.host, jar)?.let { conn.setRequestProperty("Cookie", it) }
                currentBody?.let { payload ->
                    conn.doOutput = true
                    conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
                    conn.outputStream.use { it.write(payload.toByteArray(Charsets.UTF_8)) }
                }
                val code = conn.responseCode
                collectCookies(currentUri.host, conn, jar)
                if (code in 300..399 && attempt < MAX_REDIRECTS) {
                    val loc = conn.getHeaderField("Location") ?: return null
                    val next = runCatching { currentUri.resolve(loc) }.getOrNull() ?: return null
                    if (callbackDetector(next.toString())) {
                        return PageResponse(next.toString(), "")
                    }
                    if (!isAllowedRedirect(next, allowedHosts)) return null
                    if (code != 307 && code != 308) {
                        currentMethod = "GET"
                        currentBody = null
                    }
                    currentUri = next
                    return@repeat
                }
                val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                val text = stream?.use { readBounded(it).toString(Charsets.UTF_8) }.orEmpty()
                return PageResponse(currentUri.toString(), text)
            } catch (_: Exception) {
                return null
            } finally {
                runCatching { conn.disconnect() }
            }
        }
        return null
    }

    private fun readBounded(stream: java.io.InputStream): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(8192)
        var total = 0
        while (true) {
            val n = stream.read(buf)
            if (n <= 0) break
            total += n
            if (total > MAX_BODY_BYTES) break
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }

    private fun cookieHeader(host: String?, jar: Map<String, Map<String, String>>): String? {
        val map = host?.lowercase()?.let { jar[it] } ?: return null
        if (map.isEmpty()) return null
        return map.entries.joinToString("; ") { "${it.key}=${it.value}" }
    }

    private fun collectCookies(host: String?, conn: HttpURLConnection, jar: MutableMap<String, MutableMap<String, String>>) {
        val keyHost = host?.lowercase() ?: return
        val bucket = jar.getOrPut(keyHost) { linkedMapOf() }
        conn.headerFields?.forEach { (k, values) ->
            if (k != null && k.equals("Set-Cookie", ignoreCase = true)) {
                values?.forEach { raw ->
                    val pair = raw.substringBefore(';')
                    val idx = pair.indexOf('=')
                    if (idx > 0) {
                        val name = pair.substring(0, idx).trim()
                        val value = pair.substring(idx + 1).trim()
                        if (name.isNotEmpty() && !value.equals("DELETED", ignoreCase = true)) {
                            bucket[name] = value
                        }
                    }
                }
            }
        }
    }

    private fun snapshot(jar: Map<String, Map<String, String>>): Map<String, Map<String, String>> =
        jar.mapValues { it.value.toMap() }

    internal fun pruneExpiredSessions() = pruneExpired(sessions) { it.createdAt }

    internal fun <T> pruneExpired(
        entries: ConcurrentHashMap<String, T>,
        now: Long = System.currentTimeMillis(),
        createdAt: (T) -> Long
    ) {
        entries.entries.removeIf { now - createdAt(it.value) >= SESSION_TTL_MS }
    }
}
