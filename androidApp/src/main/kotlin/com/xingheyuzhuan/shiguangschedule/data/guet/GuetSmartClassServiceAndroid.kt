package com.xingheyuzhuan.shiguangschedule.data.guet

import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.xingheyuzhuan.shiguangschedule.ui.settings.guet.GuetNativeAuthChallenge
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.koin.core.annotation.Single
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.ConcurrentHashMap

/**
 * 桂电智慧课堂（classroom.guet.edu.cn）Android 端服务实现。
 * 复用 GuetCredentialStore + GuetCasCookieStore + GuetCasAuthClient 统一认证体系。
 */
@Single(createdAtStart = true)
class GuetSmartClassServiceAndroid(
    private val context: Context,
    private val credentialStore: GuetCredentialStore,
    private val casCookieStore: GuetCasCookieStore
) : GuetSmartClassService {

    private val tokenStore = GuetSmartClassTokenStore(context)
    private val authLock = Mutex()
    private val bfpPrefs by lazy { context.getSharedPreferences("guet_cas_bfp", Context.MODE_PRIVATE) }
    private val imageCache = LruCache<String, ImageBitmap>(40)

    private enum class LoginMode { SILENT, MANUAL, MANUAL_SAVE }

    private data class PendingCasContext(
        val username: String,
        val mode: LoginMode,
        val createdAt: Long = System.currentTimeMillis()
    )

    private val casContexts = ConcurrentHashMap<String, PendingCasContext>()

    init {
        GuetSmartClassServiceRegistry.service = this
        registerGuetSmartClassPlayerSlot()
    }

    override fun savedUsername(): String = credentialStore.load()?.first.orEmpty()

    override fun today(): String = LocalDate.now(ZoneId.of("Asia/Shanghai")).toString()

    override fun shiftDate(date: String, deltaDays: Int): String =
        runCatching { LocalDate.parse(date).plusDays(deltaDays.toLong()).toString() }
            .getOrElse { today() }

    private fun getOrCreateBfp(username: String): String {
        val key = "bfp_${username.trim()}"
        val existing = bfpPrefs.getString(key, null)
        if (!existing.isNullOrBlank()) return existing
        val created = GuetCasAuthClient.generateBfp()
        bfpPrefs.edit().putString(key, created).apply()
        return created
    }

    private fun decodeBitmap(bytes: ByteArray?): ImageBitmap? =
        bytes?.let { runCatching { BitmapFactory.decodeByteArray(it, 0, it.size)?.asImageBitmap() }.getOrNull() }

    private fun extractJwtFromCookies(cookies: Map<String, Map<String, String>>): String? {
        val hostMap = cookies[GuetSmartClassClient.HOST].orEmpty()
        hostMap["_token"]?.let { GuetSmartClassParser.extractJwtFromTokenCookie(it) }?.let { return it }
        for ((_, map) in cookies) {
            map["_token"]?.let { GuetSmartClassParser.extractJwtFromTokenCookie(it) }?.let { return it }
        }
        return null
    }

    private sealed interface AuthStepResult {
        data class Ready(val jwt: String) : AuthStepResult
        data class NeedAuth(val message: String, val challenge: GuetNativeAuthChallenge) : AuthStepResult
    }

    private fun handleCasOutcome(
        outcome: CasAuthOutcome,
        username: String,
        mode: LoginMode
    ): AuthStepResult {
        return when (outcome) {
            is CasAuthOutcome.Success -> {
                casCookieStore.saveMerged(username, outcome.cookies)
                val jwt = extractJwtFromCookies(outcome.cookies)
                if (jwt.isNullOrBlank()) {
                    AuthStepResult.NeedAuth(
                        "统一认证已通过，但未收到智慧课堂令牌，请重试。",
                        GuetNativeAuthChallenge.Credentials(initialUsername = username, message = "未获取到智慧课堂令牌，请重新验证。")
                    )
                } else {
                    tokenStore.save(SmartClassSession(username, jwt))
                    AuthStepResult.Ready(jwt)
                }
            }
            is CasAuthOutcome.CaptchaRequired -> {
                GuetCasAuthClient.pruneExpiredSessions()
                GuetCasAuthClient.pruneExpired(casContexts) { it.createdAt }
                casContexts[outcome.sessionId] = PendingCasContext(username, mode)
                AuthStepResult.NeedAuth(
                    outcome.message,
                    GuetNativeAuthChallenge.Captcha(
                        sessionId = outcome.sessionId,
                        image = decodeBitmap(outcome.imageBytes),
                        allowWebFallback = false,
                        message = outcome.message
                    )
                )
            }
            is CasAuthOutcome.DynamicCodeRequired -> {
                GuetCasAuthClient.pruneExpiredSessions()
                GuetCasAuthClient.pruneExpired(casContexts) { it.createdAt }
                casContexts[outcome.sessionId] = PendingCasContext(username, mode)
                AuthStepResult.NeedAuth(
                    outcome.message,
                    GuetNativeAuthChallenge.DynamicCode(
                        sessionId = outcome.sessionId,
                        allowWebFallback = false,
                        message = outcome.message
                    )
                )
            }
            is CasAuthOutcome.SliderRequired -> AuthStepResult.NeedAuth(
                outcome.message,
                GuetNativeAuthChallenge.Credentials(initialUsername = username, message = outcome.message)
            )
            is CasAuthOutcome.WrongCredentials -> {
                if (mode == LoginMode.SILENT) credentialStore.setAutoLoginPaused(true)
                AuthStepResult.NeedAuth(
                    outcome.message,
                    GuetNativeAuthChallenge.Credentials(initialUsername = username, message = outcome.message)
                )
            }
            is CasAuthOutcome.Failed -> AuthStepResult.NeedAuth(
                outcome.message,
                GuetNativeAuthChallenge.Credentials(initialUsername = username, message = outcome.message)
            )
        }
    }

    private fun startSmartClassAuthLocked(
        username: String,
        password: String,
        mode: LoginMode
    ): AuthStepResult {
        return try {
            val outcome = GuetCasAuthClient.startAuth(
                entryUrl = GuetSmartClassClient.CAS_LOGIN_ENTRY,
                username = username,
                password = password,
                allowedHosts = setOf(GuetSmartClassClient.HOST, GuetSmartClassClient.CAS_HOST),
                initialCookies = casCookieStore.load(username),
                bfpProvider = ::getOrCreateBfp,
                followCallbackTarget = true
            ) { _, cookies ->
                extractJwtFromCookies(cookies) != null
            }
            handleCasOutcome(outcome, username, mode)
        } catch (e: Exception) {
            val msg = "智慧课堂统一认证失败（${e.javaClass.simpleName}），请稍后重试。"
            AuthStepResult.NeedAuth(
                msg,
                GuetNativeAuthChallenge.Credentials(initialUsername = username, message = msg)
            )
        }
    }

    private suspend fun ensureJwt(forceRefresh: Boolean = false): AuthStepResult = authLock.withLock {
        if (!forceRefresh) {
            tokenStore.load()?.jwt?.takeIf { it.isNotBlank() }?.let { return@withLock AuthStepResult.Ready(it) }
        }
        val saved = credentialStore.load()
        if (saved == null) {
            return@withLock AuthStepResult.NeedAuth(
                "请使用桂电统一身份认证账号登录智慧课堂",
                GuetNativeAuthChallenge.Credentials(initialUsername = "", message = "请输入桂电统一身份认证学号与密码")
            )
        }
        val (user, pass) = saved
        if (credentialStore.isAutoLoginPaused()) {
            val msg = "已暂停自动登录，请重新输入统一认证密码"
            return@withLock AuthStepResult.NeedAuth(
                msg,
                GuetNativeAuthChallenge.Credentials(initialUsername = user, message = msg)
            )
        }
        withContext(Dispatchers.IO) {
            startSmartClassAuthLocked(user, pass, LoginMode.SILENT)
        }
    }

    private suspend fun <T> withAuthenticatedClient(
        onNeedAuth: (String, GuetNativeAuthChallenge) -> T,
        onError: (String) -> T,
        block: suspend (GuetSmartClassClient) -> T
    ): T {
        val first = ensureJwt(forceRefresh = false)
        val jwt = when (first) {
            is AuthStepResult.Ready -> first.jwt
            is AuthStepResult.NeedAuth -> return onNeedAuth(first.message, first.challenge)
        }
        return try {
            block(GuetSmartClassClient(jwt))
        } catch (_: SmartClassTokenExpiredException) {
            tokenStore.clear()
            val retry = ensureJwt(forceRefresh = true)
            when (retry) {
                is AuthStepResult.Ready -> runCatching { block(GuetSmartClassClient(retry.jwt)) }
                    .getOrElse { onError(it.message ?: "请求失败，请重试") }
                is AuthStepResult.NeedAuth -> onNeedAuth(retry.message, retry.challenge)
            }
        } catch (e: Exception) {
            onError(e.message ?: "网络请求失败，请检查网络后重试")
        }
    }

    override suspend fun loadMyCourses(date: String): GuetSmartClassListResult = withAuthenticatedClient(
        onNeedAuth = { msg, ch -> GuetSmartClassListResult(ok = false, date = date, message = msg, needAuth = true, authChallenge = ch) },
        onError = { msg -> GuetSmartClassListResult(ok = false, date = date, message = msg) }
    ) { client ->
        val list = withContext(Dispatchers.IO) { client.getMyCourseDay(date) }
        GuetSmartClassListResult(ok = true, date = date, courses = list)
    }

    override suspend fun loadAllCourses(date: String): GuetSmartClassListResult = withAuthenticatedClient(
        onNeedAuth = { msg, ch -> GuetSmartClassListResult(ok = false, date = date, message = msg, needAuth = true, authChallenge = ch) },
        onError = { msg -> GuetSmartClassListResult(ok = false, date = date, message = msg) }
    ) { client ->
        val list = client.getAllCoursesByDate(date)
        GuetSmartClassListResult(ok = true, date = date, courses = list)
    }

    override suspend fun loadCourseDetail(courseId: String, subId: String): GuetSmartClassDetailResult = withAuthenticatedClient(
        onNeedAuth = { msg, ch -> GuetSmartClassDetailResult(ok = false, message = msg, needAuth = true, authChallenge = ch) },
        onError = { msg -> GuetSmartClassDetailResult(ok = false, message = msg) }
    ) { client ->
        val raw = withContext(Dispatchers.IO) { client.getSubInfoRaw(courseId, subId) }
        val (state, label) = GuetSmartClassParser.parseSubInfoState(raw)
        val parsed = GuetSmartClassParser.parseCamerasFromSubInfo(raw)
        val probed = if (parsed.isNotEmpty()) client.probeCameras(parsed) else emptyList()
        GuetSmartClassDetailResult(ok = true, cameras = probed, state = state, statusLabel = label)
    }

    override suspend fun loadAsr(subId: String): GuetSmartClassAsrResult = withAuthenticatedClient(
        onNeedAuth = { msg, ch -> GuetSmartClassAsrResult(ok = false, message = msg, needAuth = true, authChallenge = ch) },
        onError = { msg -> GuetSmartClassAsrResult(ok = false, message = msg) }
    ) { client ->
        val segs = withContext(Dispatchers.IO) { client.getAsr(subId) }
        GuetSmartClassAsrResult(ok = true, segments = segs)
    }

    override suspend fun loadPpt(courseId: String, subId: String): GuetSmartClassPptResult = withAuthenticatedClient(
        onNeedAuth = { msg, ch -> GuetSmartClassPptResult(ok = false, message = msg, needAuth = true, authChallenge = ch) },
        onError = { msg -> GuetSmartClassPptResult(ok = false, message = msg) }
    ) { client ->
        val slides = withContext(Dispatchers.IO) { client.getPpt(courseId, subId) }
        GuetSmartClassPptResult(ok = true, slides = slides)
    }

    override suspend fun loadImage(url: String): ImageBitmap? {
        imageCache.get(url)?.let { return it }
        return withContext(Dispatchers.IO) {
            val bytes = GuetSmartClassClient("").downloadImageBytes(url) ?: return@withContext null
            val bmp = decodeBitmap(bytes) ?: return@withContext null
            imageCache.put(url, bmp)
            bmp
        }
    }

    override fun shareText(title: String, content: String): Boolean {
        return runCatching {
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_SUBJECT, title)
                putExtra(Intent.EXTRA_TEXT, content)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            val chooser = Intent.createChooser(intent, "分享课堂语音识别全文").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(chooser)
            true
        }.getOrDefault(false)
    }

    override fun openExternalPlayer(url: String, title: String): Boolean {
        if (!GuetSmartClassParser.isAllowedMediaOrImageUrl(url)) return false
        return runCatching {
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(Uri.parse(url), if (url.contains(".m3u8", true)) "application/x-mpegURL" else "video/*")
                putExtra(Intent.EXTRA_TITLE, title)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    override suspend fun clearSession() {
        authLock.withLock {
            tokenStore.clear()
            casContexts.clear()
            imageCache.evictAll()
        }
    }

    override suspend fun loginNative(
        username: String,
        password: String,
        saveAccount: Boolean
    ): GuetSmartClassListResult = authLock.withLock {
        val user = username.trim()
        if (user.isEmpty() || password.isEmpty()) {
            return@withLock GuetSmartClassListResult(
                ok = false,
                message = "请输入学号与密码",
                needAuth = true,
                authChallenge = GuetNativeAuthChallenge.Credentials(initialUsername = user, message = "请输入学号与密码")
            )
        }
        val mode = if (saveAccount) LoginMode.MANUAL_SAVE else LoginMode.MANUAL
        val res = withContext(Dispatchers.IO) { startSmartClassAuthLocked(user, password, mode) }
        when (res) {
            is AuthStepResult.Ready -> {
                if (saveAccount) {
                    credentialStore.save(user, password)
                }
                GuetSmartClassListResult(ok = true, message = "登录成功")
            }
            is AuthStepResult.NeedAuth -> GuetSmartClassListResult(
                ok = false,
                message = res.message,
                needAuth = true,
                authChallenge = res.challenge
            )
        }
    }

    override suspend fun refreshAuthCaptcha(sessionId: String): GuetNativeAuthChallenge.Captcha? =
        withContext(Dispatchers.IO) {
            val bytes = GuetCasAuthClient.refreshCaptcha(sessionId) ?: return@withContext null
            GuetNativeAuthChallenge.Captcha(
                sessionId = sessionId,
                image = decodeBitmap(bytes),
                allowWebFallback = false,
                message = "请输入新的图形验证码"
            )
        }

    override suspend fun submitAuthCaptcha(sessionId: String, code: String): GuetSmartClassListResult = authLock.withLock {
        val ctx = casContexts[sessionId]
            ?: return@withLock GuetSmartClassListResult(
                ok = false,
                message = "验证码会话已过期，请重新登录",
                needAuth = true,
                authChallenge = GuetNativeAuthChallenge.Credentials(initialUsername = savedUsername(), message = "验证码会话已过期，请重新登录")
            )
        var verifiedPassword: String? = null
        val outcome = withContext(Dispatchers.IO) {
            GuetCasAuthClient.submitCaptcha(sessionId, code) { pwd ->
                if (ctx.mode == LoginMode.MANUAL_SAVE) verifiedPassword = pwd
            }
        }
        if (outcome !is CasAuthOutcome.CaptchaRequired) casContexts.remove(sessionId)
        when (val step = handleCasOutcome(outcome, ctx.username, ctx.mode)) {
            is AuthStepResult.Ready -> {
                if (ctx.mode == LoginMode.MANUAL_SAVE && !verifiedPassword.isNullOrEmpty()) {
                    credentialStore.save(ctx.username, verifiedPassword)
                }
                GuetSmartClassListResult(ok = true, message = "验证通过")
            }
            is AuthStepResult.NeedAuth -> GuetSmartClassListResult(
                ok = false,
                message = step.message,
                needAuth = true,
                authChallenge = step.challenge
            )
        }
    }

    override suspend fun sendAuthDynamicCode(sessionId: String): GuetNativeAuthChallenge.DynamicCode? =
        withContext(Dispatchers.IO) {
            val res = GuetCasAuthClient.sendDynamicCode(sessionId)
            GuetNativeAuthChallenge.DynamicCode(
                sessionId = sessionId,
                mobileHint = res.mobile,
                cooldownSeconds = if (res.ok) res.cooldownSeconds else 0,
                allowWebFallback = false,
                message = res.message.ifBlank {
                    if (res.ok) "动态验证码已发送，请查收短信或邮箱" else "发送动态码失败，请重试"
                }
            )
        }

    override suspend fun submitAuthDynamicCode(sessionId: String, code: String): GuetSmartClassListResult = authLock.withLock {
        val ctx = casContexts[sessionId]
            ?: return@withLock GuetSmartClassListResult(
                ok = false,
                message = "动态码会话已过期，请重新登录",
                needAuth = true,
                authChallenge = GuetNativeAuthChallenge.Credentials(initialUsername = savedUsername(), message = "动态码会话已过期，请重新登录")
            )
        var verifiedPassword: String? = null
        val outcome = withContext(Dispatchers.IO) {
            GuetCasAuthClient.submitDynamicCode(sessionId, code) { pwd ->
                if (ctx.mode == LoginMode.MANUAL_SAVE) verifiedPassword = pwd
            }
        }
        if (outcome !is CasAuthOutcome.DynamicCodeRequired) casContexts.remove(sessionId)
        when (val step = handleCasOutcome(outcome, ctx.username, ctx.mode)) {
            is AuthStepResult.Ready -> {
                if (ctx.mode == LoginMode.MANUAL_SAVE && !verifiedPassword.isNullOrEmpty()) {
                    credentialStore.save(ctx.username, verifiedPassword)
                }
                GuetSmartClassListResult(ok = true, message = "验证通过")
            }
            is AuthStepResult.NeedAuth -> GuetSmartClassListResult(
                ok = false,
                message = step.message,
                needAuth = true,
                authChallenge = step.challenge
            )
        }
    }
}
