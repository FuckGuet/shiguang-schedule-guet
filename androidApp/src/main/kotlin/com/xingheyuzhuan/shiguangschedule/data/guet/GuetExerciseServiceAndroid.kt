package com.xingheyuzhuan.shiguangschedule.data.guet

import android.graphics.BitmapFactory
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.xingheyuzhuan.shiguangschedule.GuetExerciseFacePickerActivity
import com.xingheyuzhuan.shiguangschedule.data.guet.GuetExerciseFaceCryptoStore.Slot
import com.xingheyuzhuan.shiguangschedule.ui.settings.guet.GuetNativeAuthChallenge
import java.net.URI
import java.util.concurrent.ConcurrentHashMap
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.*
import com.xingheyuzhuan.shiguangschedule.GuetExerciseAuthActivity
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.koin.core.annotation.Single
import java.time.LocalDate
import java.time.ZoneId

@Single(createdAtStart = true)
class GuetExerciseServiceAndroid(
    private val context: Context,
    private val credentialStore: GuetCredentialStore,
    private val casCookieStore: GuetCasCookieStore
) : GuetExerciseService {
    private val store = GuetExerciseTokenStore(context)
    private val lock = Mutex()
    private val sessionScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    @Volatile private var pending: CompletableDeferred<Boolean>? = null

    private enum class LoginMode { SILENT, MANUAL, MANUAL_SAVE }

    private data class PendingCasContext(
        val channel: GuetExerciseChannel,
        val expectedState: String?,
        val vpnCookie: String,
        val stage: Stage,
        val username: String,
        val mode: LoginMode,
        val createdAt: Long = System.currentTimeMillis()
    ) {
        enum class Stage { WEBVPN_PORTAL, EXERCISE_CAS }
    }

    private val casContexts = ConcurrentHashMap<String, PendingCasContext>()
    private val bfpPrefs by lazy { context.getSharedPreferences("guet_cas_bfp", Context.MODE_PRIVATE) }

    private fun getOrCreateBfp(username: String): String {
        val key = "bfp_${username.trim()}"
        val existing = bfpPrefs.getString(key, null)
        if (!existing.isNullOrBlank()) return existing
        val created = GuetCasAuthClient.generateBfp()
        bfpPrefs.edit().putString(key, created).apply()
        return created
    }

    private fun pruneContexts() {
        GuetCasAuthClient.pruneExpiredSessions()
        GuetCasAuthClient.pruneExpired(casContexts) { it.createdAt }
    }

    private fun pausedLogin(username: String): ExerciseResult {
        val message = "已暂停自动登录，请重新输入密码"
        return ExerciseResult(
            message = message,
            needAuth = true,
            authChallenge = GuetNativeAuthChallenge.Credentials(initialUsername = username, message = message)
        )
    }

    private fun wrongCredentials(mode: LoginMode, username: String, message: String): ExerciseResult {
        if (mode == LoginMode.SILENT) credentialStore.setAutoLoginPaused(true)
        return ExerciseResult(
            message = message,
            needAuth = true,
            authChallenge = GuetNativeAuthChallenge.Credentials(initialUsername = username, message = message)
        )
    }

    init { GuetExerciseServiceRegistry.service = this }

    override fun savedUsername(): String = credentialStore.load()?.first.orEmpty()

    private fun decodeCaptchaBitmap(bytes: ByteArray?): ImageBitmap? =
        bytes?.let { runCatching { BitmapFactory.decodeByteArray(it, 0, it.size)?.asImageBitmap() }.getOrNull() }

    private fun performNativeAuthLocked(
        channel: GuetExerciseChannel,
        username: String,
        password: String,
        mode: LoginMode
    ): ExerciseResult? {
        return try {
            if (channel == GuetExerciseChannel.WEBVPN) {
                val vpnOutcome = GuetCasAuthClient.startAuth(
                    entryUrl = "https://${GuetExerciseEndpoints.WEBVPN_HOST}/",
                    username = username,
                    password = password,
                    allowedHosts = setOf(GuetExerciseEndpoints.WEBVPN_HOST, GuetExerciseEndpoints.CAS_HOST),
                    initialCookies = casCookieStore.load(username),
                    bfpProvider = ::getOrCreateBfp,
                    followCallbackTarget = true
                ) { url, cookies ->
                    val uri = runCatching { URI(url) }.getOrNull()
                    val vpnCookies = cookies[GuetExerciseEndpoints.WEBVPN_HOST].orEmpty()
                    val hasTicket = vpnCookies.entries.any { (k, v) ->
                        k.contains("wengine_vpn_ticket", ignoreCase = true) && v.isNotBlank()
                    }
                    hasTicket &&
                        uri?.host.equals(GuetExerciseEndpoints.WEBVPN_HOST, ignoreCase = true) &&
                        !url.contains("/login", ignoreCase = true) &&
                        !url.contains("/token-login", ignoreCase = true) &&
                        !url.contains("/authserver/", ignoreCase = true)
                }
                when (vpnOutcome) {
                    is CasAuthOutcome.Success -> {
                        casCookieStore.saveMerged(username, vpnOutcome.cookies)
                        val vpnCookie = vpnOutcome.cookieHeaderFor(GuetExerciseEndpoints.WEBVPN_HOST)
                        if (vpnCookie.isBlank()) {
                            return ExerciseResult(
                                message = "WebVPN 会话未就绪，请重试或改用网页兜底。",
                                needAuth = true,
                                authChallenge = GuetNativeAuthChallenge.Credentials(
                                    initialUsername = username,
                                    message = "WebVPN 会话未就绪，请重新验证统一认证账号。"
                                )
                            )
                        }
                        finishExerciseOAuthLocked(channel, vpnCookie, username, password, mode, vpnOutcome.cookies)
                    }
                    is CasAuthOutcome.CaptchaRequired -> {
                        pruneContexts()
                        casContexts[vpnOutcome.sessionId] = PendingCasContext(
                            channel, null, "", PendingCasContext.Stage.WEBVPN_PORTAL, username, mode
                        )
                        ExerciseResult(
                            message = vpnOutcome.message,
                            needAuth = true,
                            authChallenge = GuetNativeAuthChallenge.Captcha(
                                sessionId = vpnOutcome.sessionId,
                                image = decodeCaptchaBitmap(vpnOutcome.imageBytes),
                                allowWebFallback = true,
                                message = vpnOutcome.message
                            )
                        )
                    }
                    is CasAuthOutcome.DynamicCodeRequired -> {
                        pruneContexts()
                        casContexts[vpnOutcome.sessionId] = PendingCasContext(
                            channel, null, "", PendingCasContext.Stage.WEBVPN_PORTAL, username, mode
                        )
                        ExerciseResult(
                            message = vpnOutcome.message,
                            needAuth = true,
                            authChallenge = GuetNativeAuthChallenge.DynamicCode(
                                sessionId = vpnOutcome.sessionId,
                                allowWebFallback = true,
                                message = vpnOutcome.message
                            )
                        )
                    }
                    is CasAuthOutcome.SliderRequired -> ExerciseResult(
                        message = vpnOutcome.message,
                        needAuth = true,
                        authChallenge = GuetNativeAuthChallenge.SliderFallback(vpnOutcome.message)
                    )
                    is CasAuthOutcome.WrongCredentials ->
                        wrongCredentials(mode, username, vpnOutcome.message)
                    is CasAuthOutcome.Failed -> ExerciseResult(
                        message = vpnOutcome.message,
                        needAuth = true,
                        authChallenge = GuetNativeAuthChallenge.Credentials(
                            initialUsername = username,
                            message = vpnOutcome.message
                        )
                    )
                }
            } else {
                finishExerciseOAuthLocked(channel, "", username, password, mode, emptyMap())
            }
        } catch (e: Exception) {
            val tag = e.javaClass.simpleName
            ExerciseResult(
                message = "自动鉴权失败（阶段:认证入口/$tag），请确认账号或切换通道后重试。",
                needAuth = true,
                authChallenge = GuetNativeAuthChallenge.Credentials(
                    initialUsername = username,
                    message = "自动鉴权失败（阶段:认证入口/$tag），请使用桂电统一认证账号登录。"
                )
            )
        }
    }

    private fun finishExerciseOAuthLocked(
        channel: GuetExerciseChannel,
        vpnCookie: String,
        username: String,
        password: String,
        mode: LoginMode,
        initialCookies: Map<String, Map<String, String>>
    ): ExerciseResult? {
        val api = GuetExerciseClient(channel, vpnCookie)
        val authorizeUrl = try {
            api.redirect()
        } catch (e: Exception) {
            val tag = (e as? ExerciseExpired)?.stageReason ?: e.javaClass.simpleName
            return ExerciseResult(
                message = "获取体育授权地址失败（阶段:redirect/$tag），请重试或切换通道。",
                needAuth = true,
                authChallenge = GuetNativeAuthChallenge.Credentials(
                    initialUsername = username,
                    message = "获取体育授权地址失败（阶段:redirect/$tag），请重试。"
                )
            )
        }
        val rawQuery = runCatching { URI(authorizeUrl).rawQuery }.getOrNull()
        val expectedState = GuetExercisePolicy.parameter(rawQuery, "state")
            ?: return ExerciseResult(message = "学校授权参数异常，请重试。", needAuth = true)
        if (GuetExercisePolicy.parameter(rawQuery, "redirect_uri") != GuetExerciseEndpoints.CALLBACK) {
            return ExerciseResult(message = "学校回调地址校验未通过。", needAuth = true)
        }
        val mergedCookies = GuetCasCookieStore.mergeCookies(casCookieStore.load(username), initialCookies)
        val outcome = try {
            GuetCasAuthClient.startAuth(
                entryUrl = authorizeUrl,
                username = username,
                password = password,
                allowedHosts = setOf(GuetExerciseEndpoints.CAS_HOST, GuetExerciseEndpoints.WEBVPN_HOST),
                initialCookies = mergedCookies,
                bfpProvider = ::getOrCreateBfp
            ) { url, _ -> GuetExercisePolicy.callback(url) != null }
        } catch (e: Exception) {
            val tag = e.javaClass.simpleName
            return ExerciseResult(
                message = "体育统一认证失败（阶段:oauth-cas/$tag），请重试。",
                needAuth = true,
                authChallenge = GuetNativeAuthChallenge.Credentials(
                    initialUsername = username,
                    message = "体育统一认证失败（阶段:oauth-cas/$tag），请重试。"
                )
            )
        }

        return handleCasOAuthOutcomeLocked(outcome, channel, expectedState, vpnCookie, username, password, mode)
    }

    private fun handleCasOAuthOutcomeLocked(
        outcome: CasAuthOutcome,
        channel: GuetExerciseChannel,
        expectedState: String,
        vpnCookie: String,
        username: String,
        password: String?,
        mode: LoginMode
    ): ExerciseResult? = when (outcome) {
        is CasAuthOutcome.Success -> {
            casCookieStore.saveMerged(username, outcome.cookies)
            val cb = GuetExercisePolicy.callback(outcome.finalUrl)
            if (cb == null || cb.second != expectedState) {
                ExerciseResult(message = "授权状态校验失败，请重试。", needAuth = true)
            } else {
                try {
                    val session = GuetExerciseClient(channel, vpnCookie).login(cb.first, cb.second)
                    clearLocal()
                    store.save(session)
                    if (mode == LoginMode.MANUAL_SAVE && !password.isNullOrBlank()) {
                        credentialStore.save(username, password)
                    }
                    null // 认证成功
                } catch (e: Exception) {
                    val tag = (e as? ExerciseExpired)?.stageReason ?: e.javaClass.simpleName
                    ExerciseResult(
                        message = "体育令牌换取失败（阶段:social-login/$tag），请重试。",
                        needAuth = true,
                        authChallenge = GuetNativeAuthChallenge.Credentials(
                            initialUsername = username,
                            message = "体育令牌换取失败（阶段:social-login/$tag），请重试。"
                        )
                    )
                }
            }
        }
        is CasAuthOutcome.CaptchaRequired -> {
            pruneContexts()
            casContexts[outcome.sessionId] = PendingCasContext(
                channel, expectedState, vpnCookie, PendingCasContext.Stage.EXERCISE_CAS, username, mode
            )
            ExerciseResult(
                message = outcome.message,
                needAuth = true,
                authChallenge = GuetNativeAuthChallenge.Captcha(
                    sessionId = outcome.sessionId,
                    image = decodeCaptchaBitmap(outcome.imageBytes),
                    allowWebFallback = true,
                    message = outcome.message
                )
            )
        }
        is CasAuthOutcome.DynamicCodeRequired -> {
            pruneContexts()
            casContexts[outcome.sessionId] = PendingCasContext(
                channel, expectedState, vpnCookie, PendingCasContext.Stage.EXERCISE_CAS, username, mode
            )
            ExerciseResult(
                message = outcome.message,
                needAuth = true,
                authChallenge = GuetNativeAuthChallenge.DynamicCode(
                    sessionId = outcome.sessionId,
                    allowWebFallback = true,
                    message = outcome.message
                )
            )
        }
        is CasAuthOutcome.SliderRequired -> ExerciseResult(
            message = outcome.message,
            needAuth = true,
            authChallenge = GuetNativeAuthChallenge.SliderFallback(outcome.message)
        )
        is CasAuthOutcome.WrongCredentials ->
            wrongCredentials(mode, username, outcome.message)
        is CasAuthOutcome.Failed -> ExerciseResult(
            message = outcome.message,
            needAuth = true,
            authChallenge = GuetNativeAuthChallenge.Credentials(
                initialUsername = username,
                message = outcome.message
            )
        )
    }

    override suspend fun loginNative(
        channel: GuetExerciseChannel,
        username: String,
        password: String,
        saveAccount: Boolean
    ): ExerciseResult = withContext(Dispatchers.IO) {
        lock.withLock {
            val mode = if (saveAccount) LoginMode.MANUAL_SAVE else LoginMode.MANUAL
            performNativeAuthLocked(channel, username.trim(), password, mode)
                ?: ExerciseResult(message = "认证成功")
        }
    }

    override suspend fun refreshAuthCaptcha(sessionId: String): GuetNativeAuthChallenge.Captcha? =
        withContext(Dispatchers.IO) {
            val bytes = GuetCasAuthClient.refreshCaptcha(sessionId) ?: return@withContext null
            GuetNativeAuthChallenge.Captcha(
                sessionId = sessionId,
                image = decodeCaptchaBitmap(bytes),
                allowWebFallback = true,
                message = "请输入新的图形验证码"
            )
        }

    override suspend fun submitAuthCaptcha(
        channel: GuetExerciseChannel,
        sessionId: String,
        code: String
    ): ExerciseResult = withContext(Dispatchers.IO) {
        lock.withLock {
            pruneContexts()
            val ctx = casContexts[sessionId]
                ?: return@withLock ExerciseResult(
                    message = "验证码会话已过期，请重新登录。",
                    needAuth = true,
                    authChallenge = GuetNativeAuthChallenge.Credentials(initialUsername = savedUsername())
                )
            if (ctx.mode == LoginMode.SILENT && credentialStore.isAutoLoginPaused()) {
                return@withLock pausedLogin(ctx.username)
            }
            var manualPassword: String? = null
            val outcome = try {
                GuetCasAuthClient.submitCaptcha(sessionId, code) {
                    if (ctx.mode != LoginMode.SILENT) manualPassword = it
                }
            } catch (e: Exception) {
                return@withLock ExerciseResult(
                    message = "提交验证码失败（${e.javaClass.simpleName}），请重试。",
                    needAuth = true,
                    authChallenge = GuetNativeAuthChallenge.Credentials(initialUsername = ctx.username)
                )
            }
            if (outcome !is CasAuthOutcome.CaptchaRequired && outcome !is CasAuthOutcome.DynamicCodeRequired) {
                casContexts.remove(sessionId)
            }
            try {
                handlePendingOutcomeLocked(ctx, outcome, manualPassword)
            } catch (e: Exception) {
                ExerciseResult(
                    message = "验证后续流程失败（${e.javaClass.simpleName}），请重试。",
                    needAuth = true,
                    authChallenge = GuetNativeAuthChallenge.Credentials(initialUsername = ctx.username)
                )
            }
        }
    }

    override suspend fun sendAuthDynamicCode(sessionId: String): GuetNativeAuthChallenge.DynamicCode? =
        withContext(Dispatchers.IO) {
            pruneContexts()
            val result = GuetCasAuthClient.sendDynamicCode(sessionId)
            GuetNativeAuthChallenge.DynamicCode(
                sessionId = sessionId,
                mobileHint = result.mobile,
                cooldownSeconds = if (result.ok) result.cooldownSeconds else 0,
                allowWebFallback = true,
                message = result.message
            )
        }

    override suspend fun submitAuthDynamicCode(
        channel: GuetExerciseChannel,
        sessionId: String,
        code: String
    ): ExerciseResult = withContext(Dispatchers.IO) {
        lock.withLock {
            pruneContexts()
            val ctx = casContexts[sessionId]
                ?: return@withLock ExerciseResult(
                    message = "验证会话已过期，请重新登录。",
                    needAuth = true,
                    authChallenge = GuetNativeAuthChallenge.Credentials(initialUsername = savedUsername())
                )
            if (ctx.mode == LoginMode.SILENT && credentialStore.isAutoLoginPaused()) {
                return@withLock pausedLogin(ctx.username)
            }
            var manualPassword: String? = null
            val outcome = try {
                GuetCasAuthClient.submitDynamicCode(sessionId, code) {
                    if (ctx.mode != LoginMode.SILENT) manualPassword = it
                }
            } catch (e: Exception) {
                return@withLock ExerciseResult(
                    message = "提交动态码失败（${e.javaClass.simpleName}），请重试。",
                    needAuth = true,
                    authChallenge = GuetNativeAuthChallenge.Credentials(initialUsername = ctx.username)
                )
            }
            if (outcome !is CasAuthOutcome.DynamicCodeRequired) casContexts.remove(sessionId)
            try {
                handlePendingOutcomeLocked(ctx, outcome, manualPassword)
            } catch (e: Exception) {
                ExerciseResult(
                    message = "动态码后续流程失败（${e.javaClass.simpleName}），请重试。",
                    needAuth = true,
                    authChallenge = GuetNativeAuthChallenge.Credentials(initialUsername = ctx.username)
                )
            }
        }
    }

    private fun handlePendingOutcomeLocked(
        ctx: PendingCasContext,
        outcome: CasAuthOutcome,
        manualPassword: String?
    ): ExerciseResult = when (ctx.stage) {
        PendingCasContext.Stage.WEBVPN_PORTAL -> when (outcome) {
            is CasAuthOutcome.Success -> {
                casCookieStore.saveMerged(ctx.username, outcome.cookies)
                val vpnCookie = outcome.cookieHeaderFor(GuetExerciseEndpoints.WEBVPN_HOST)
                if (vpnCookie.isBlank()) {
                    ExerciseResult(message = "WebVPN 会话获取失败，请重试。", needAuth = true)
                } else {
                    val password = if (ctx.mode == LoginMode.SILENT) {
                        if (credentialStore.isAutoLoginPaused()) return pausedLogin(ctx.username)
                        credentialStore.load()?.takeIf { it.first == ctx.username }?.second
                    } else manualPassword
                    if (password == null) return ExerciseResult(
                        message = "验证会话已过期，请重新登录。",
                        needAuth = true,
                        authChallenge = GuetNativeAuthChallenge.Credentials(initialUsername = ctx.username)
                    )
                    finishExerciseOAuthLocked(
                        ctx.channel, vpnCookie, ctx.username, password, ctx.mode, outcome.cookies
                    ) ?: ExerciseResult(message = "认证成功")
                }
            }
            is CasAuthOutcome.CaptchaRequired -> {
                pruneContexts()
                casContexts[outcome.sessionId] = ctx
                ExerciseResult(
                    message = outcome.message,
                    needAuth = true,
                    authChallenge = GuetNativeAuthChallenge.Captcha(
                        sessionId = outcome.sessionId,
                        image = decodeCaptchaBitmap(outcome.imageBytes),
                        allowWebFallback = true,
                        message = outcome.message
                    )
                )
            }
            is CasAuthOutcome.DynamicCodeRequired -> {
                pruneContexts()
                casContexts[outcome.sessionId] = ctx
                ExerciseResult(
                    message = outcome.message,
                    needAuth = true,
                    authChallenge = GuetNativeAuthChallenge.DynamicCode(
                        sessionId = outcome.sessionId,
                        allowWebFallback = true,
                        message = outcome.message
                    )
                )
            }
            is CasAuthOutcome.SliderRequired -> ExerciseResult(
                message = outcome.message,
                needAuth = true,
                authChallenge = GuetNativeAuthChallenge.SliderFallback(outcome.message)
            )
            is CasAuthOutcome.WrongCredentials ->
                wrongCredentials(ctx.mode, ctx.username, outcome.message)
            is CasAuthOutcome.Failed -> ExerciseResult(
                message = outcome.message,
                needAuth = true,
                authChallenge = GuetNativeAuthChallenge.Credentials(initialUsername = ctx.username, message = outcome.message)
            )
        }
        PendingCasContext.Stage.EXERCISE_CAS -> {
            val state = ctx.expectedState
                ?: return ExerciseResult(message = "授权参数丢失，请重试。", needAuth = true)
            handleCasOAuthOutcomeLocked(
                outcome, ctx.channel, state, ctx.vpnCookie, ctx.username, manualPassword, ctx.mode
            ) ?: ExerciseResult(message = "认证成功")
        }
    }

    private val faceCryptoStore = GuetExerciseFaceCryptoStore(context)
    private var draftId: String? = null
    private var generation = 0L

    private fun clearLocal() {
        generation++
        draftId = null
        faceCryptoStore.clearAll()
    }

    override suspend fun clearFaces() = withContext(Dispatchers.IO) {
        lock.withLock { runCatching { clearLocal() }.isSuccess }
    }

    override suspend fun pickFace(): String = withContext(Dispatchers.IO) {
        val epoch = lock.withLock { generation }
        val id = java.util.UUID.randomUUID().toString()
        val reply = CompletableDeferred<ByteArray?>()
        GuetExerciseFacePickerActivity.replies[id] = reply
        try {
            context.startActivity(Intent(context, GuetExerciseFacePickerActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra("request", id))
            val bytes = withTimeoutOrNull(300000L) { reply.await() }
                ?: return@withContext "未选择照片、格式无效或压缩后仍超过 2 MB。"
            lock.withLock {
                check(epoch == generation)
                faceCryptoStore.save(Slot.DRAFT, bytes)
                draftId = id
            }
            "照片已加密暂存，尚未提交。"
        } catch (_: Exception) { "选图或加密失败。" }
        finally { GuetExerciseFacePickerActivity.replies.remove(id) }
    }

    private fun preview(bytes: ByteArray?, existing: Boolean): ExerciseFace {
        val school = runCatching {
            if (bytes == null) faceCryptoStore.clear(Slot.SCHOOL) else faceCryptoStore.save(Slot.SCHOOL, bytes)
            faceCryptoStore.load(Slot.SCHOOL)?.let { decodeFace(it).asImageBitmap() }
        }.getOrNull()
        val draft = runCatching { faceCryptoStore.load(Slot.DRAFT)?.let { decodeFace(it).asImageBitmap() } }.getOrNull()
        if (draft != null && draftId == null) draftId = java.util.UUID.randomUUID().toString()
        return ExerciseFace(school, draft, existing, draftId?.takeIf { draft != null })
    }

    override suspend fun submitFace(channel: GuetExerciseChannel, draftId: String) = withContext(Dispatchers.IO) {
        lock.withLock {
            try {
                check(this@GuetExerciseServiceAndroid.draftId == draftId)
                val session = requireNotNull(store.load())
                val bytes = requireNotNull(faceCryptoStore.load(Slot.DRAFT))
                GuetExerciseClient(channel, session.cookie).submit(store, session, bytes)
                this@GuetExerciseServiceAndroid.draftId = null
                if (runCatching { faceCryptoStore.clear(Slot.DRAFT) }.isSuccess) "提交成功，已清除暂存照片。"
                else "提交成功，请手动清除本地加密照片。"
            } catch (_: Exception) { "无法确认提交结果，请先核对校方状态，不要重复提交。" }
        }
    }

    override fun today() = LocalDate.now(ZoneId.of("Asia/Shanghai")).toString()
    override suspend fun detect() = withContext(Dispatchers.IO) { GuetExerciseNetProbe.detect(context) }

    override suspend fun query(channel: GuetExerciseChannel, query: ExerciseQuery) = withContext(Dispatchers.IO) {
        pending?.await()
        lock.withLock {
            fun runWithSession(session: ExerciseSession): ExerciseResult {
                if (channel == GuetExerciseChannel.WEBVPN && session.cookie.isBlank()) throw ExerciseExpired()
                val client = GuetExerciseClient(channel, session.cookie)
                return if (query.section == ExerciseSection.FACE) client.face(store, session, ::preview)
                else client.query(store, session, query)
            }
            try {
                val existing = store.load() ?: throw ExerciseExpired()
                runWithSession(existing)
            } catch (_: ExerciseExpired) {
                // 优先直接复用当前课表已保存的统一认证账号静默鉴权，无需跳转外部网页。
                if (credentialStore.isAutoLoginPaused()) {
                    return@withLock pausedLogin(savedUsername())
                }
                val saved = credentialStore.load()
                if (saved != null) {
                    val authFailure = performNativeAuthLocked(channel, saved.first, saved.second, LoginMode.SILENT)
                    if (authFailure != null) return@withLock authFailure
                    val fresh = store.load()
                    if (fresh != null) {
                        return@withLock runCatching { runWithSession(fresh) }.getOrElse {
                            ExerciseResult(message = "认证已更新，但数据查询失败，请点击刷新重试。")
                        }
                    }
                }
                ExerciseResult(
                    message = "请使用桂电统一身份认证账号登录智慧体育。",
                    needAuth = true,
                    authChallenge = GuetNativeAuthChallenge.Credentials(
                        initialUsername = saved?.first.orEmpty(),
                        message = if (saved == null) "尚未保存课表账号，请直接在此输入桂电统一认证账号登录。" else "请核对统一认证账号并登录。"
                    )
                )
            } catch (_: java.time.format.DateTimeParseException) {
                ExerciseResult(message = "请填写有效日期，例如 2026-09-01。")
            } catch (_: Exception) {
                ExerciseResult(message = "查询失败，请检查网络或切换通道后重试。")
            }
        }
    }

    override suspend fun authorize(channel: GuetExerciseChannel, clear: Boolean): Boolean {
        if (clear) withContext(Dispatchers.IO) {
            lock.withLock {
                try {
                    store.clear()
                    casCookieStore.clear()
                } finally {
                    clearLocal()
                }
            }
        }
        if (Build.VERSION.SDK_INT < 28) return false
        // 回传绑定到进程而非页面，旋转屏幕后新页面也能等到同一次授权完成。
        val reply = CompletableDeferred<Boolean>()
        synchronized(this) {
            if (pending != null) return false
            pending = reply
        }
        reply.invokeOnCompletion { synchronized(this) { pending = null } }
        sessionScope.launch {
            delay(300000L)
            reply.complete(false)
        }
        val receiver = object : ResultReceiver(Handler(Looper.getMainLooper())) {
            override fun onReceiveResult(resultCode: Int, resultData: Bundle?) {
                if (resultCode != Activity.RESULT_OK) {
                    reply.complete(false)
                    return
                }
                sessionScope.launch {
                    val saved = runCatching {
                        lock.withLock {
                            if (!reply.isActive) return@launch
                            if (!clear) {
                                clearLocal()
                                val bundle = requireNotNull(resultData)
                                store.save(ExerciseSession(bundle.getString("a").orEmpty(),
                                    bundle.getString("r").orEmpty(), bundle.getString("c").orEmpty()))
                            }
                        }
                    }.isSuccess
                    reply.complete(saved)
                }
            }
        }
        try {
            context.startActivity(Intent(context, GuetExerciseAuthActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                .putExtra("result", receiver).putExtra("channel", channel.name).putExtra("clear", clear))
        } catch (_: Exception) {
            reply.complete(false)
        }
        return reply.await()
    }
}
