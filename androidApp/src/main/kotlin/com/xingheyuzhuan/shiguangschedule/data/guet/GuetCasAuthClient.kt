package com.xingheyuzhuan.shiguangschedule.data.guet

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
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

internal data class CasDynamicCodeSendResult(
    val ok: Boolean,
    val mobile: String = "",
    val message: String = "",
    val cooldownSeconds: Int = 60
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

    data class DynamicCodeRequired(
        val sessionId: String,
        val message: String
    ) : CasAuthOutcome

    data class SliderRequired(val message: String) : CasAuthOutcome
    data class WrongCredentials(val message: String) : CasAuthOutcome
    data class Failed(val message: String) : CasAuthOutcome
}

/**
 * 桂电金智 CAS / WebVPN 公共原生认证引擎（对齐 FuckGuet/tronclass_plus 实测流程）。
 *
 * - 登录前剔除残留 JSESSIONID / route（保留 CASTGC）；
 * - 支持 WebVPN 代理前缀（/https/<cas-hex>/authserver/...）相对路径解析；
 * - 提交前按学号上报持久化 bfp 浏览器指纹；
 * - 支持图形验证码与二次短信/邮箱动态码（reAuthCheck）拾光原生闭环；
 * - 严禁将明文密码、验证码、Cookie 或 Ticket 写入日志或磁盘。
 */
internal object GuetCasAuthClient {
    private const val AES_CHARS = "ABCDEFGHJKMNPQRSTWXYZabcdefhijkmnprstwxyz2345678"
    private const val MAX_REDIRECTS = 10
    private const val MAX_BODY_BYTES = 512 * 1024
    private const val SESSION_TTL_MS = 2 * 60 * 1000L
    private const val REAUTH_PATH = "/authserver/reAuthCheck/reAuthLoginView.do"
    private val SESSION_COOKIE_NAMES = setOf("JSESSIONID", "route")
    private const val USER_AGENT =
        "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120 Mobile Safari/537.36"

    private val random = SecureRandom()

    private class PendingSession(
        val entryUrl: String,
        var loginUrl: String,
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

    /** 生成 32 位大写十六进制浏览器指纹（16 字节随机数）。 */
    fun generateBfp(): String {
        val bytes = ByteArray(16)
        random.nextBytes(bytes)
        return bytes.joinToString("") { "%02X".format(it) }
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

    /**
     * 基于当前 authserver 页 URL 解析相对接口路径，同时兼容直连与 WebVPN 代理前缀：
     * - https://cas.guet.edu.cn/authserver/login?service=... → https://cas.guet.edu.cn/authserver/<relative>
     * - https://v.guet.edu.cn/https/<hex>/authserver/login?... → https://v.guet.edu.cn/https/<hex>/authserver/<relative>
     * - https://cas.guet.edu.cn/authserver/reAuthCheck/reAuthLoginView.do → https://cas.guet.edu.cn/authserver/<relative>
     */
    fun resolveAuthEndpoint(currentUrl: String, relativePath: String): URI? = runCatching {
        val uri = URI(currentUrl)
        val path = uri.rawPath.orEmpty()
        val marker = "/authserver/"
        val idx = path.indexOf(marker)
        val basePath = if (idx >= 0) path.substring(0, idx + marker.length) else {
            val slash = path.lastIndexOf('/')
            if (slash >= 0) path.substring(0, slash + 1) else "/"
        }
        val cleanRel = relativePath.removePrefix("/")
        URI(uri.scheme, uri.rawAuthority, basePath, null, null).resolve(cleanRel)
    }.getOrNull()

    /** 清理指定域名下残留的 JSESSIONID / route 会话 Cookie（保留 CASTGC 等长期票据）。 */
    fun stripCasSessionCookies(jar: MutableMap<String, MutableMap<String, String>>, host: String?) {
        val bucket = host?.lowercase()?.let { jar[it] } ?: return
        SESSION_COOKIE_NAMES.forEach { bucket.remove(it) }
    }

    fun isReAuthUrl(url: String): Boolean = url.contains(REAUTH_PATH, ignoreCase = true)

    fun extractErrorTip(html: String): String? {
        val match = Regex(
            """<[^>]*\bid\s*=\s*["']showErrorTip["'][^>]*>(.*?)</[^>]+>""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
        ).find(html) ?: return null
        val text = match.groupValues[1]
            .replace(Regex("<[^>]+>"), " ")
            .replace("&nbsp;", " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        return text.takeIf { it.isNotBlank() }
    }

    fun isAllowedRedirect(uri: URI, allowedHosts: Set<String>): Boolean {
        val host = uri.host?.lowercase() ?: return false
        return uri.scheme.equals("https", ignoreCase = true) &&
            uri.rawUserInfo == null &&
            uri.port in listOf(-1, 443) &&
            host in allowedHosts
    }

    fun parseLoginForm(html: String): CasLoginForm? {
        val execution = extractInputValue(html, "execution")
            ?: extractById(html, "execution")
            ?: return null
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
        bfpProvider: ((String) -> String)? = null,
        callbackDetector: (String) -> Boolean
    ): CasAuthOutcome {
        pruneExpiredSessions()
        val normalizedHosts = allowedHosts.map { it.lowercase() }.toSet()
        val jar = mutableMapOf<String, MutableMap<String, String>>()
        initialCookies.forEach { (host, map) -> jar[host.lowercase()] = map.toMutableMap() }
        // 登录前清理残留 CAS 会话 Cookie，避免服务端误报密码错误
        normalizedHosts.forEach { stripCasSessionCookies(jar, it) }

        val first = followRedirects(entryUrl, normalizedHosts, jar, callbackDetector)
            ?: return CasAuthOutcome.Failed("连接学校统一认证服务失败")
        if (isReAuthUrl(first.finalUrl)) {
            val sessionId = UUID.randomUUID().toString()
            sessions[sessionId] = PendingSession(
                entryUrl = entryUrl,
                loginUrl = first.finalUrl,
                form = CasLoginForm(execution = "", salt = ""),
                username = username,
                password = password,
                allowedHosts = normalizedHosts,
                callbackDetector = callbackDetector,
                jar = jar
            )
            return CasAuthOutcome.DynamicCodeRequired(sessionId, "学校统一认证需要短信/邮箱动态验证码")
        }
        if (callbackDetector(first.finalUrl)) {
            return CasAuthOutcome.Success(first.finalUrl, snapshot(jar))
        }
        if (first.statusCode == 401) {
            val tip = extractErrorTip(first.body)
            return CasAuthOutcome.Failed(tip ?: "学校统一认证拒绝访问（HTTP 401）")
        }
        val form = parseLoginForm(first.body)
            ?: return CasAuthOutcome.Failed("未识别到统一认证登录表单")
        if (form.hasSlider) {
            return CasAuthOutcome.SliderRequired("学校统一认证当前触发了滑块验证，请改用网页完成一次滑块验证。")
        }

        // 上报持久化浏览器指纹（对齐 tronclass_plus）
        val bfp = bfpProvider?.invoke(username)?.takeIf { it.isNotBlank() } ?: generateBfp()
        reportFingerprint(first.finalUrl, bfp, jar)

        val session = PendingSession(
            entryUrl = entryUrl,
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
        return submitForm(session, captchaCode = "")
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
        if (outcome !is CasAuthOutcome.CaptchaRequired && outcome !is CasAuthOutcome.DynamicCodeRequired) {
            sessions.remove(sessionId)
        }
        if (outcome is CasAuthOutcome.Success) onSuccessPassword(session.password)
        return outcome
    }

    /** 发送二次验证动态码（对齐 tronclass_plus sendDynamicCode）。 */
    fun sendDynamicCode(sessionId: String): CasDynamicCodeSendResult {
        pruneExpiredSessions()
        val session = sessions[sessionId]
            ?: return CasDynamicCodeSendResult(false, message = "验证会话已过期，请重新触发登录")
        val uri = resolveAuthEndpoint(session.loginUrl, "dynamicCode/getDynamicCodeByReauth.do")
            ?: return CasDynamicCodeSendResult(false, message = "动态码接口地址无效")
        if (!isAllowedRedirect(uri, session.allowedHosts)) {
            return CasDynamicCodeSendResult(false, message = "动态码接口地址不在安全白名单内")
        }
        val formBody = "userName=${URLEncoder.encode(session.username, "UTF-8")}&authCodeTypeName=reAuthDynamicCodeType"
        val raw = runCatching { simplePost(uri, formBody, session.jar)?.toString(Charsets.UTF_8) }.getOrNull()
            ?: return CasDynamicCodeSendResult(false, message = "发送动态码请求失败，请检查网络")
        return runCatching {
            val obj = Json.parseToJsonElement(raw).jsonObject
            val res = (obj["res"] as? JsonPrimitive)?.contentOrNull.orEmpty()
            val mobile = (obj["mobile"] as? JsonPrimitive)?.contentOrNull.orEmpty()
            val msg = (obj["returnMessage"] as? JsonPrimitive)?.contentOrNull.orEmpty()
            val cooldown = (obj["codeTime"] as? JsonPrimitive)?.contentOrNull?.toIntOrNull()?.coerceIn(30, 300) ?: 60
            val ok = res.equals("success", ignoreCase = true)
            CasDynamicCodeSendResult(
                ok = ok,
                mobile = mobile,
                message = msg.ifBlank { if (ok) "验证码已发送" else "发送动态码失败" },
                cooldownSeconds = cooldown
            )
        }.getOrElse {
            CasDynamicCodeSendResult(false, message = "解析动态码响应失败")
        }
    }

    /** 提交二次验证动态码并在通过后继续完成原目标跳转（对齐 tronclass_plus reAuthCheck）。 */
    fun submitDynamicCode(
        sessionId: String,
        code: String,
        onSuccessPassword: (String) -> Unit = {}
    ): CasAuthOutcome {
        pruneExpiredSessions()
        val session = sessions[sessionId]
            ?: return CasAuthOutcome.Failed("验证会话已过期，请重新触发登录")
        val uri = resolveAuthEndpoint(session.loginUrl, "reAuthCheck/reAuthSubmit.do")
            ?: return CasAuthOutcome.Failed("动态码提交地址无效")
        if (!isAllowedRedirect(uri, session.allowedHosts)) {
            return CasAuthOutcome.Failed("动态码提交地址不在安全白名单内")
        }
        val fields = linkedMapOf(
            "service" to "",
            "reAuthType" to "3",
            "isMultifactor" to "true",
            "password" to "",
            "dynamicCode" to code.trim(),
            "uuid" to "",
            "answer1" to "",
            "answer2" to "",
            "otpCode" to "",
            "skipTmpReAuth" to "true"
        )
        val encoded = fields.entries.joinToString("&") { (k, v) ->
            "${URLEncoder.encode(k, "UTF-8")}=${URLEncoder.encode(v, "UTF-8")}"
        }
        val raw = runCatching { simplePost(uri, encoded, session.jar)?.toString(Charsets.UTF_8) }.getOrNull()
            ?: return CasAuthOutcome.Failed("提交动态码失败，请检查网络")
        val parsed = runCatching { Json.parseToJsonElement(raw).jsonObject }.getOrNull()
            ?: return CasAuthOutcome.Failed("解析动态码校验响应失败")
        val respCode = (parsed["code"] as? JsonPrimitive)?.contentOrNull.orEmpty()
        val respMsg = (parsed["msg"] as? JsonPrimitive)?.contentOrNull.orEmpty()
        if (respCode != "reAuth_success") {
            return CasAuthOutcome.DynamicCodeRequired(
                sessionId = sessionId,
                message = respMsg.ifBlank { "动态验证码不正确或已过期，请重试" }
            )
        }
        // 二次认证通过后重新访问原入口完成票据签发
        val resumed = followRedirects(session.entryUrl, session.allowedHosts, session.jar, session.callbackDetector)
        sessions.remove(sessionId)
        if (resumed != null && session.callbackDetector(resumed.finalUrl)) {
            onSuccessPassword(session.password)
            return CasAuthOutcome.Success(resumed.finalUrl, snapshot(session.jar))
        }
        return CasAuthOutcome.Failed("二次验证已通过，但跳转未完成，请点击刷新重试")
    }

    private fun submitForm(session: PendingSession, captchaCode: String): CasAuthOutcome {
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
            "rememberMe" to "true",
            "captcha" to captchaCode,
            "execution" to session.form.execution,
            "_eventId" to session.form.eventId,
            "cllt" to session.form.cllt,
            "dllt" to session.form.dllt,
            "lt" to session.form.lt
        )
        if (captchaCode.isNotBlank()) fields["captchaResponse"] = captchaCode

        val encodedBody = fields.entries.joinToString("&") { (k, v) ->
            "${URLEncoder.encode(k, "UTF-8")}=${URLEncoder.encode(v, "UTF-8")}"
        }
        val response = postAndFollow(submitUri.toString(), encodedBody, session.allowedHosts, session.jar, session.callbackDetector)
            ?: return CasAuthOutcome.Failed("提交统一认证失败，请检查网络")
        if (isReAuthUrl(response.finalUrl)) {
            session.loginUrl = response.finalUrl
            val id = sessions.entries.firstOrNull { it.value === session }?.key ?: UUID.randomUUID().toString().also {
                sessions[it] = session
            }
            return CasAuthOutcome.DynamicCodeRequired(id, "学校统一认证需要短信/邮箱动态验证码")
        }
        if (session.callbackDetector(response.finalUrl)) {
            return CasAuthOutcome.Success(response.finalUrl, snapshot(session.jar))
        }

        val body = response.body
        val tip = extractErrorTip(body)
        val nextForm = parseLoginForm(body)
        if (nextForm != null) {
            session.form = nextForm
            session.loginUrl = response.finalUrl
        }
        if (nextForm?.hasSlider == true || body.contains("滑块") || body.contains("滑动")) {
            return CasAuthOutcome.SliderRequired("学校统一认证要求滑块验证，请改用网页完成一次滑块验证。")
        }
        val hintText = tip ?: body
        if (hintText.contains("验证码") && (hintText.contains("错误") || hintText.contains("无效") || hintText.contains("过期") || hintText.contains("输入"))) {
            val id = sessions.entries.firstOrNull { it.value === session }?.key ?: UUID.randomUUID().toString().also {
                sessions[it] = session
            }
            val img = fetchCaptchaImage(response.finalUrl, session.jar)
            return CasAuthOutcome.CaptchaRequired(id, img, tip ?: "验证码不正确或已过期，请重新输入")
        }
        if (response.statusCode == 401 || hintText.contains("用户名或密码") || hintText.contains("密码有误") ||
            hintText.contains("密码错误") || hintText.contains("认证失败")
        ) {
            val msg = tip ?: "统一认证学号或密码不正确，请核对后重试"
            return if (msg.contains("密码") || msg.contains("用户名") || msg.contains("认证")) {
                CasAuthOutcome.WrongCredentials(msg)
            } else {
                CasAuthOutcome.Failed(msg)
            }
        }
        if (nextForm?.hasGraphicCaptcha == true) {
            val id = sessions.entries.firstOrNull { it.value === session }?.key ?: UUID.randomUUID().toString().also {
                sessions[it] = session
            }
            val img = fetchCaptchaImage(response.finalUrl, session.jar)
            return CasAuthOutcome.CaptchaRequired(id, img, "请输入图形验证码完成认证")
        }
        return CasAuthOutcome.Failed(tip ?: "统一认证未完成，请稍后重试或使用网页兜底")
    }

    private fun reportFingerprint(loginUrl: String, bfp: String, jar: MutableMap<String, MutableMap<String, String>>) {
        val uri = resolveAuthEndpoint(loginUrl, "bfp/info?bfp=${URLEncoder.encode(bfp, "UTF-8")}&_=${System.currentTimeMillis()}")
            ?: return
        runCatching { simpleGet(uri, jar) }
    }

    private fun checkNeedCaptcha(loginUrl: String, username: String, jar: MutableMap<String, MutableMap<String, String>>): Boolean {
        val uri = resolveAuthEndpoint(
            loginUrl,
            "checkNeedCaptcha.htl?username=${URLEncoder.encode(username, "UTF-8")}&_=${System.currentTimeMillis()}"
        ) ?: return false
        val text = runCatching { simpleGet(uri, jar)?.toString(Charsets.UTF_8) }.getOrNull().orEmpty()
        return text.contains("\"isNeed\":true", ignoreCase = true)
    }

    private fun fetchCaptchaImage(loginUrl: String, jar: MutableMap<String, MutableMap<String, String>>): ByteArray? {
        val uri = resolveAuthEndpoint(loginUrl, "getCaptcha.htl?${System.currentTimeMillis()}") ?: return null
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

    private fun simplePost(uri: URI, formBody: String, jar: MutableMap<String, MutableMap<String, String>>): ByteArray? {
        val conn = uri.toURL().openConnection() as HttpURLConnection
        return try {
            conn.requestMethod = "POST"
            conn.instanceFollowRedirects = false
            conn.doOutput = true
            conn.connectTimeout = 8000
            conn.readTimeout = 10000
            conn.setRequestProperty("User-Agent", USER_AGENT)
            conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
            cookieHeader(uri.host, jar)?.let { conn.setRequestProperty("Cookie", it) }
            conn.outputStream.use { it.write(formBody.toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            collectCookies(uri.host, conn, jar)
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            stream?.use { readBounded(it) }
        } finally {
            conn.disconnect()
        }
    }

    private data class PageResponse(val statusCode: Int, val finalUrl: String, val body: String)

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
            // 注意：绝不在 attempt == 0 发出第一次真实请求前用 callbackDetector 短路，
            // 否则 https://v.guet.edu.cn/ 入口在未登录时会直接误判已登录。
            if (attempt > 0 && callbackDetector(currentUri.toString())) {
                return PageResponse(200, currentUri.toString(), "")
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
                        return PageResponse(code, next.toString(), "")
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
                return PageResponse(code, currentUri.toString(), text)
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
