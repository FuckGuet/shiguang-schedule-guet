package com.xingheyuzhuan.shiguangschedule.data.guet

import android.util.Log
import android.webkit.CookieManager
import com.xingheyuzhuan.shiguangschedule.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.koin.core.annotation.Single
import java.net.HttpURLConnection
import java.net.URI
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * GUET 专版：教务会话过期后的自动重新登录（含验证码 OCR）。
 *
 * 协议流程（本科新一代教务 LDAP 登录）：
 *
 * ```
 * 1) GET  {base}/student/ldap/login             → HTML；正则 \bNEED_CAPTCHA\s*=\s*true\b 判断是否需要验证码
 * 2) GET  {base}/student/ldap/login-captcha?d=  → 验证码图片（仅在需要时）
 * 3) GET  {base}/student/ldap/login-salt        → 盐值
 * 4)      password = Base64_NO_WRAP( RSA/ECB/PKCS1Padding( salt + "-" + 明文密码 ) )   // 见 GuetLoginCrypto
 * 5) POST {base}/student/ldap/login             → JSON {"username":..,"password":..,"captcha":"<识别结果>"}
 *        成功 = {"result":true}；message 含"验证码"+"误" → 换一张重试；含"密码"+"误" → 凭据错误
 * ```
 *
 * base：校内 `https://bkjwtest.guet.edu.cn`（备用 `https://bkjw.guet.edu.cn`）。
 * 验证码识别失败/OCR 不可用时不猜：返回 [Outcome.CaptchaRequired]，由 Worker 发通知请用户手动登录。
 */
@Single
class GuetAutoLogin(
    private val credentialStore: GuetCredentialStore,
    private val captchaSolver: GuetCaptchaSolver
) {

    sealed interface Outcome {
        data class Success(val cookieHeader: String, val host: String) : Outcome
        data object CaptchaRequired : Outcome
        data class WrongCredentials(val message: String) : Outcome
        data class Failed(val message: String) : Outcome
    }

    private sealed interface PostResult {
        data class Ok(val cookieHeader: String) : PostResult
        data object CaptchaWrong : PostResult
        data class Rejected(val message: String) : PostResult
        data class Error(val message: String) : PostResult
    }

    data class ManualCaptchaSession(
        val sessionId: String,
        val imageBytes: ByteArray
    )

    private class PendingManualSession(
        val host: String,
        val username: String,
        val password: String,
        val jar: MutableMap<String, String>,
        val createdAt: Long = System.currentTimeMillis()
    )

    private val manualSessions = ConcurrentHashMap<String, PendingManualSession>()

    /** 启动一次原生手动验证码会话（保留同源 Cookie Jar，供拾光原生弹窗展示）。 */
    suspend fun startManualCaptcha(): ManualCaptchaSession? = withContext(Dispatchers.IO) {
        pruneManualSessions()
        val (username, password) = credentialStore.load() ?: return@withContext null
        for (host in HOSTS) {
            val jar = LinkedHashMap<String, String>()
            val loginResp = request("$host/student/ldap/login", "GET", null, jar) ?: continue
            if (loginResp.first != 200) continue
            val captchaBytes = requestBytes("$host/student/ldap/login-captcha?d=${System.currentTimeMillis()}", jar)
                ?: continue
            if (captchaBytes.isEmpty()) continue
            val id = UUID.randomUUID().toString()
            manualSessions[id] = PendingManualSession(host, username, password, jar)
            return@withContext ManualCaptchaSession(id, captchaBytes)
        }
        null
    }

    suspend fun refreshManualCaptcha(sessionId: String): ManualCaptchaSession? = withContext(Dispatchers.IO) {
        val pending = manualSessions[sessionId] ?: return@withContext null
        val bytes = requestBytes("${pending.host}/student/ldap/login-captcha?d=${System.currentTimeMillis()}", pending.jar)
            ?: return@withContext null
        if (bytes.isEmpty()) return@withContext null
        ManualCaptchaSession(sessionId, bytes)
    }

    suspend fun submitManualCaptcha(sessionId: String, code: String): Outcome = withContext(Dispatchers.IO) {
        val pending = manualSessions[sessionId]
            ?: return@withContext Outcome.Failed("验证码会话已过期，请刷新重试")
        when (val result = postLogin(pending.host, pending.username, pending.password, captcha = code.trim(), jar = pending.jar)) {
            is PostResult.Ok -> {
                manualSessions.remove(sessionId)
                seedWebViewCookies(pending.host, pending.jar)
                Outcome.Success(result.cookieHeader, pending.host)
            }
            PostResult.CaptchaWrong -> Outcome.CaptchaRequired
            is PostResult.Rejected -> {
                manualSessions.remove(sessionId)
                classifyRejection(result.message)
            }
            is PostResult.Error -> Outcome.Failed(result.message)
        }
    }

    private fun pruneManualSessions() {
        val now = System.currentTimeMillis()
        manualSessions.entries.removeIf { now - it.value.createdAt > 5 * 60 * 1000L }
    }

    suspend fun login(): Outcome = withContext(Dispatchers.IO) {
        val cred = credentialStore.load()
            ?: return@withContext Outcome.Failed("未保存凭据")
        val (username, password) = cred

        var lastMessage = ""
        for (host in HOSTS) {
            when (val outcome = tryHost(host, username, password)) {
                is Outcome.Failed -> {
                    lastMessage = outcome.message
                    if (BuildConfig.DEBUG) Log.d(TAG, "$host 登录失败")
                }
                else -> return@withContext outcome
            }
        }
        Outcome.Failed(lastMessage.ifBlank { "所有登录入口均不可用" })
    }

    private suspend fun tryHost(host: String, username: String, password: String): Outcome {
        val jar = LinkedHashMap<String, String>()
        return try {
            val loginResp = request("$host/student/ldap/login", "GET", null, jar)
                ?: return Outcome.Failed("无法访问 $host/student/ldap/login")
            if (loginResp.first != 200) return Outcome.Failed("$host 登录页返回 HTTP ${loginResp.first}")
            val loginPage = loginResp.second ?: ""

            val needCaptcha = NEED_CAPTCHA.containsMatchIn(loginPage)
            if (BuildConfig.DEBUG) Log.d(TAG, "$host NEED_CAPTCHA=$needCaptcha")

            // 情况一：初始页面未要求验证码，直接尝试；若服务端动态要求验证码，则保留当前 jar 会话 Cookie 无缝转入 OCR 重试。
            if (!needCaptcha) {
                when (val result = postLogin(host, username, password, captcha = "", jar = jar)) {
                    is PostResult.Ok -> {
                        seedWebViewCookies(host, jar)
                        return Outcome.Success(result.cookieHeader, host)
                    }
                    is PostResult.Rejected -> return classifyRejection(result.message)
                    is PostResult.Error -> return Outcome.Failed(result.message)
                    PostResult.CaptchaWrong -> {
                        if (BuildConfig.DEBUG) Log.d(TAG, "$host 首次提交后动态要求验证码，保留会话 Cookie 转入 OCR 重试")
                    }
                }
            }

            // 情况二：需要验证码 → 逐次识别重试（保留会话 Cookie，每次换新验证码）
            repeat(MAX_CAPTCHA_ATTEMPTS) { attempt ->
                val captchaBytes = requestBytes("$host/student/ldap/login-captcha?d=${System.currentTimeMillis()}", jar)
                    ?: return Outcome.Failed("验证码图片获取失败（尝试 ${attempt + 1}）")

                val code = captchaSolver.solve(captchaBytes)
                if (code.isNullOrBlank()) {
                    Log.w(TAG, "验证码识别失败（第 ${attempt + 1} 次），交由用户手动处理")
                    return Outcome.CaptchaRequired
                }
                if (BuildConfig.DEBUG) {
                    Log.d(TAG, "第 ${attempt + 1} 次识别完成")
                }

                when (val result = postLogin(host, username, password, captcha = code, jar = jar)) {
                    is PostResult.Ok -> {
                        seedWebViewCookies(host, jar)
                        return Outcome.Success(result.cookieHeader, host)
                    }
                    PostResult.CaptchaWrong -> Unit // 换一张继续
                    is PostResult.Rejected -> return classifyRejection(result.message)
                    is PostResult.Error -> return Outcome.Failed(result.message)
                }
            }
            Log.w(TAG, "验证码尝试 $MAX_CAPTCHA_ATTEMPTS 次均失败")
            Outcome.CaptchaRequired
        } catch (e: Exception) {
            Outcome.Failed(e.message ?: e.toString())
        }
    }

    private fun classifyRejection(message: String): Outcome = when {
        message.contains("密码") && message.contains("误") -> Outcome.WrongCredentials(message)
        message.contains("验证码") && message.contains("误") -> Outcome.CaptchaRequired
        else -> Outcome.Failed("登录被拒绝：$message")
    }

    /** 取盐值 → 加密 → POST，返回结构化结果。 */
    private fun postLogin(
        host: String,
        username: String,
        password: String,
        captcha: String,
        jar: MutableMap<String, String>
    ): PostResult {
        val saltResp = request("$host/student/ldap/login-salt", "GET", null, jar)
            ?: return PostResult.Error("未取到登录盐值（无响应）")
        val salt = (saltResp.second ?: "").trim()
        if (salt.isEmpty()) return PostResult.Error("登录盐值为空（HTTP ${saltResp.first}）")

        val encrypted = GuetLoginCrypto.encryptPassword(salt, password)
        val body = JSONObject()
            .put("username", username)
            .put("password", encrypted)
            .put("captcha", captcha)
            .toString()

        val postResp = request("$host/student/ldap/login", "POST", body, jar)
            ?: return PostResult.Error("登录请求无响应（$host）")
        val responseText = postResp.second ?: ""
        val json = runCatching { JSONObject(responseText) }.getOrNull()
            ?: return PostResult.Error("登录响应不可解析：${responseText.take(120)}")

        if (json.optBoolean("result", false)) {
            val cookieHeader = jar.entries.joinToString("; ") { "${it.key}=${it.value}" }
            if (BuildConfig.DEBUG) Log.d(TAG, "$host 登录成功，取得 ${jar.size} 个 Cookie")
            return PostResult.Ok(cookieHeader)
        }

        val message = json.optString("message", "")
        val dynamicNeedCaptcha = json.optBoolean("needCaptcha", false)
        return if (dynamicNeedCaptcha || (message.contains("验证码") && message.contains("误"))) {
            PostResult.CaptchaWrong
        } else {
            PostResult.Rejected(message)
        }
    }

    /**
     * 执行一次请求，返回 (状态码, 响应体)；响应头中的 Set-Cookie 会被并入 [jar]。
     * 返回 null 表示连接层面失败。
     */
    private fun request(
        url: String,
        method: String,
        body: String?,
        jar: MutableMap<String, String>
    ): Pair<Int, String?>? = execute(url, method, body, jar, readBytes = false)
        ?.let { (code, data) -> code to data?.toString(Charsets.UTF_8) }

    /** 读取二进制响应（验证码图片）。 */
    private fun requestBytes(url: String, jar: MutableMap<String, String>): ByteArray? =
        execute(url, "GET", null, jar, readBytes = true)?.second

    private fun execute(
        url: String,
        method: String,
        body: String?,
        jar: MutableMap<String, String>,
        readBytes: Boolean
    ): Pair<Int, ByteArray?>? {
        var currentUri = runCatching { URI(url) }.getOrNull() ?: return null
        var currentMethod = method
        var currentBody = body

        repeat(MAX_REDIRECTS + 1) { attempt ->
            val conn = runCatching { currentUri.toURL().openConnection() as HttpURLConnection }.getOrNull()
                ?: return null
            try {
                conn.requestMethod = currentMethod
                conn.connectTimeout = 10_000
                conn.readTimeout = 15_000
                conn.instanceFollowRedirects = false
                conn.setRequestProperty("Accept", "application/json, image/*, text/html, */*")
                conn.setRequestProperty(
                    "User-Agent",
                    "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120 Mobile Safari/537.36"
                )
                if (jar.isNotEmpty()) {
                    conn.setRequestProperty("Cookie", jar.entries.joinToString("; ") { "${it.key}=${it.value}" })
                }
                currentBody?.let { payload ->
                    conn.doOutput = true
                    conn.setRequestProperty("Content-Type", "application/json;charset=UTF-8")
                    conn.outputStream.use { it.write(payload.toByteArray(Charsets.UTF_8)) }
                }

                val code = conn.responseCode
                collectCookies(conn, jar)

                if (code in 300..399 && attempt < MAX_REDIRECTS) {
                    val location = conn.getHeaderField("Location") ?: return null
                    val nextUri = runCatching { currentUri.resolve(location) }.getOrNull() ?: return null
                    val sameOrigin = nextUri.scheme.equals("https", ignoreCase = true) &&
                        nextUri.host.equals(currentUri.host, ignoreCase = true) &&
                        nextUri.port in listOf(-1, 443) &&
                        nextUri.rawUserInfo == null
                    if (!sameOrigin) {
                        Log.w(TAG, "阻止跨站或非HTTPS重定向: ${nextUri.host}")
                        return null
                    }
                    if (code != 307 && code != 308) {
                        currentMethod = "GET"
                        currentBody = null
                    }
                    currentUri = nextUri
                    return@repeat
                }

                val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                val data = stream?.use { it.readBytes() }
                return code to data
            } catch (e: Exception) {
                if (BuildConfig.DEBUG) {
                    Log.d(TAG, "请求失败：${e.javaClass.simpleName}")
                }
                return null
            } finally {
                runCatching { conn.disconnect() }
            }
        }
        return null
    }

    private fun collectCookies(conn: HttpURLConnection, jar: MutableMap<String, String>) {
        runCatching {
            conn.headerFields?.forEach { (key, values) ->
                if (key != null && key.equals("Set-Cookie", ignoreCase = true)) {
                    values?.forEach { raw ->
                        val pair = raw.substringBefore(';')
                        val idx = pair.indexOf('=')
                        if (idx > 0) {
                            val name = pair.substring(0, idx).trim()
                            val value = pair.substring(idx + 1).trim()
                            if (name.isNotEmpty() && !value.equals("DELETED", ignoreCase = true)) {
                                jar[name] = value
                            }
                        }
                    }
                }
            }
        }
    }

    /** 把登录 Cookie 写回 WebView 的 CookieManager，让页面内导入流程也能复用会话。 */
    private suspend fun seedWebViewCookies(host: String, jar: Map<String, String>) {
        withContext(Dispatchers.Main) {
            runCatching {
                val cm = CookieManager.getInstance()
                jar.forEach { (k, v) -> cm.setCookie(host, "$k=$v; path=/") }
                cm.flush()
            }
        }
    }

    private companion object {
        const val TAG = "GuetAutoLogin"
        const val MAX_CAPTCHA_ATTEMPTS = 5
        const val MAX_REDIRECTS = 3

        val HOSTS = listOf(
            "https://bkjwtest.guet.edu.cn",
            "https://bkjw.guet.edu.cn"
        )

        val NEED_CAPTCHA = Regex("\\bNEED_CAPTCHA\\s*=\\s*true\\b")
    }
}
