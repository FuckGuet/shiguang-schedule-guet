package com.xingheyuzhuan.shiguangschedule

import android.annotation.SuppressLint
import android.app.Activity
import android.os.Bundle
import android.os.ResultReceiver
import android.webkit.*
import android.widget.Button
import android.widget.LinearLayout
import com.xingheyuzhuan.shiguangschedule.data.guet.*
import com.xingheyuzhuan.shiguangschedule.data.guet.GuetExerciseEndpoints as E
import com.xingheyuzhuan.shiguangschedule.data.guet.GuetExercisePolicy as Policy
import java.net.URI
import java.util.concurrent.Executors

class GuetExerciseAuthActivity : Activity() {
    private val worker = Executors.newSingleThreadExecutor()
    private var receiver: ResultReceiver? = null
    private lateinit var channel: GuetExerciseChannel
    private var web: WebView? = null
    private var busy = false
    private var retryPortal = false
    private var portalOpened = false
    private var expected: String? = null
    private var done = false

    private fun complete(status: Int, data: Bundle? = null) {
        if (done) return
        done = true
        receiver?.send(status, data)
        finish()
    }

    private fun client(): GuetExerciseClient {
        val cookie = if (channel == GuetExerciseChannel.WEBVPN)
            CookieManager.getInstance().getCookie(E.VPN + "/admin-api/system/auth/social-auth-redirect").orEmpty() else ""
        return GuetExerciseClient(channel, cookie)
    }

    private fun redirect() {
        if (done || expected != null) return
        if (busy) {
            retryPortal = true
            return
        }
        retryPortal = false
        busy = true
        val api = client()
        worker.execute {
            val result = runCatching { api.redirect() }
            runOnUiThread {
                if (done) return@runOnUiThread
                busy = false
                if (result.exceptionOrNull() is ExerciseExpired && channel == GuetExerciseChannel.WEBVPN) {
                    if (!portalOpened) {
                        portalOpened = true
                        web?.loadUrl("https://" + E.WEBVPN_HOST + "/")
                    } else if (retryPortal) {
                        redirect()
                    }
                    return@runOnUiThread
                }
                val url = result.getOrNull()
                if (url == null || !Policy.allowed(url, GuetExerciseChannel.CAMPUS_DIRECT)) {
                    complete(RESULT_CANCELED)
                    return@runOnUiThread
                }
                val query = URI(url).rawQuery
                if (Policy.parameter(query, "redirect_uri") != E.CALLBACK) {
                    complete(RESULT_CANCELED)
                    return@runOnUiThread
                }
                expected = Policy.parameter(query, "state")
                if (expected == null) complete(RESULT_CANCELED) else web?.loadUrl(url)
            }
        }
    }

    private fun intercept(url: String): Boolean {
        val callback = Policy.callback(url)
        if (callback == null) {
            if (channel == GuetExerciseChannel.WEBVPN && Policy.isVpnSite(url)) {
                redirect()
                return true
            }
            return !Policy.allowed(url, channel)
        }
        if (busy || done) return true
        if (callback.second != expected) {
            complete(RESULT_CANCELED)
            return true
        }
        busy = true
        val api = client()
        worker.execute {
            val session = runCatching { api.login(callback.first, callback.second) }.getOrNull()
            runOnUiThread {
                if (session == null) complete(RESULT_CANCELED) else complete(RESULT_OK, Bundle().apply {
                    putString("a", session.access)
                    putString("r", session.refresh)
                    putString("c", session.cookie)
                })
            }
        }
        return true
    }

    @SuppressLint("SetJavaScriptEnabled")
    @Suppress("DEPRECATION")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        receiver = intent.getParcelableExtra<ResultReceiver>("result")
        channel = GuetExerciseChannel.valueOf(requireNotNull(intent.getStringExtra("channel")))
        if (intent.getBooleanExtra("clear", false)) {
            WebStorage.getInstance().deleteAllData()
            CookieManager.getInstance().removeAllCookies {
                CookieManager.getInstance().flush()
                complete(RESULT_OK)
            }
            return
        }
        title = "智慧体育 · 学校授权"
        val layout = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val status = Button(this).apply {
            text = "正在连接学校认证服务…"
            isEnabled = false
            setOnClickListener { redirect() }
        }
        layout.addView(status)
        web = WebView(this).apply {
            setBackgroundColor(android.graphics.Color.WHITE)
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            settings.cacheMode = WebSettings.LOAD_NO_CACHE
            isSaveEnabled = false
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
                    if (request.isForMainFrame) intercept(request.url.toString())
                    else !Policy.allowed(request.url.toString(), channel)

                // POST 和部分重定向不会经过 shouldOverrideUrlLoading，禁止加载业务文档。
                override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                    val url = request.url.toString()
                    if (!Policy.allowed(url, channel) || Policy.isVpnSite(url)) {
                        if (request.isForMainFrame) view.post { intercept(url) }
                        return WebResourceResponse("text/plain", "UTF-8", 403, "Blocked", emptyMap(), null)
                    }
                    return null
                }

                override fun onReceivedError(
                    view: WebView,
                    request: WebResourceRequest,
                    error: WebResourceError
                ) {
                    if (request.isForMainFrame) {
                        status.text = "页面加载失败（${error.errorCode}），点击重试"
                        status.isEnabled = true
                    }
                }

                override fun onPageFinished(view: WebView, url: String) {
                    val onVpnHome = url.startsWith("https://" + E.WEBVPN_HOST + "/") &&
                        !url.contains("/authserver/", ignoreCase = true) &&
                        !url.contains("/login", ignoreCase = true)
                    if (portalOpened && expected == null && onVpnHome) {
                        status.text = "已登录 WebVPN？点击继续授权"
                        status.isEnabled = true
                        redirect()
                    } else {
                        status.text = "请在学校页面完成认证"
                        status.isEnabled = false
                    }
                }
            }
            layout.addView(this, LinearLayout.LayoutParams(-1, 0, 1f))
        }
        layout.setOnApplyWindowInsetsListener { view, insets ->
            view.setPadding(0, insets.systemWindowInsetTop, 0, insets.systemWindowInsetBottom)
            insets
        }
        setContentView(layout)
        redirect()
    }

    override fun onDestroy() {
        if (!done && !isChangingConfigurations) complete(RESULT_CANCELED)
        done = true
        worker.shutdownNow()
        web?.let {
            (it.parent as? android.view.ViewGroup)?.removeView(it)
            it.destroy()
        }
        super.onDestroy()
    }
}
