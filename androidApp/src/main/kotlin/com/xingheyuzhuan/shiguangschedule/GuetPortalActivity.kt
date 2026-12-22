package com.xingheyuzhuan.shiguangschedule

import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.content.res.Configuration
import android.graphics.Color
import android.net.Uri
import android.net.http.SslError
import android.os.Build
import android.os.Bundle
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.*
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.xingheyuzhuan.shiguangschedule.data.guet.GuetPortalPolicy
import com.xingheyuzhuan.shiguangschedule.data.guet.GuetServicePortal
import java.io.ByteArrayInputStream

/** Each concrete Activity has its own manifest process + WebView data directory. */
abstract class GuetPortalActivity : Activity() {
    abstract val portal: GuetServicePortal
    private var web: WebView? = null
    private lateinit var status: TextView
    private var backCallback: OnBackInvokedCallback? = null

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val isDark = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        val bgColor = if (isDark) Color.parseColor("#121212") else Color.WHITE
        val textColor = if (isDark) Color.parseColor("#D0D0D0") else Color.DKGRAY
        if (Build.VERSION.SDK_INT < 28 || !MyApplication.portalProfileReady) {
            val unsupported = TextView(this).apply {
                text = "当前系统无法建立隔离浏览器配置，请使用 Android 9 或更新版本。"
                setTextColor(textColor)
                setBackgroundColor(bgColor)
                setPadding(48, 48, 48, 48)
            }
            ViewCompat.setOnApplyWindowInsetsListener(unsupported) { view, insets ->
                val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
                view.setPadding(bars.left + 48, bars.top + 48, bars.right + 48, bars.bottom + 48)
                insets
            }
            setContentView(unsupported)
            return
        }
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(bgColor) }
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
        val toolbar = LinearLayout(this)
        toolbar.addView(Button(this).apply { text = "返回"; setOnClickListener { if (web?.canGoBack() == true) web?.goBack() else finish() } })
        toolbar.addView(Button(this).apply { text = "重新载入"; setOnClickListener { web?.reload() } })
        toolbar.addView(Button(this).apply { text = "退出此账号"; setOnClickListener {
            val warning = "清除此入口的登录和站点数据？不影响其他认证入口和本地课表。"
            AlertDialog.Builder(this@GuetPortalActivity).setMessage(warning)
                .setNegativeButton("取消", null).setPositiveButton("退出") { _, _ ->
                    web?.stopLoading()
                    CookieManager.getInstance().removeAllCookies {
                        CookieManager.getInstance().flush()
                        WebStorage.getInstance().deleteAllData()
                        web?.clearCache(true)
                        web?.clearHistory()
                        web?.loadUrl(portal.url)
                    }
                }.show()
        } })
        root.addView(toolbar)
        status = TextView(this).apply {
            setTextColor(textColor)
            text = "${portal.title} · 独立学校页面\n仅页面登录，不代表原生导入成功。"
            setPadding(16, 12, 16, 12)
        }
        root.addView(status)
        val browser = try { WebView(this) } catch (error: Throwable) {
            status.text = "${portal.title}浏览器初始化失败：${error.javaClass.simpleName}。请更新 Android System WebView/Chrome 后重试。"
            return
        }
        web = browser
        browser.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            javaScriptCanOpenWindowsAutomatically = false
            setSupportMultipleWindows(false)
            setGeolocationEnabled(false)
            mediaPlaybackRequiresUserGesture = true
        }
        CookieManager.getInstance().setAcceptThirdPartyCookies(browser, false)
        browser.webChromeClient = object : WebChromeClient() {
            override fun onPermissionRequest(request: PermissionRequest) { request.deny() }
            override fun onShowFileChooser(view: WebView?, callback: android.webkit.ValueCallback<Array<Uri>>?, params: FileChooserParams?): Boolean {
                callback?.onReceiveValue(null)
                return true
            }
        }
        browser.setDownloadListener { _, _, _, _, _ -> status.text = "此隔离页面不下载文件，请使用学校提供的官方客户端。" }
        browser.webViewClient = object : WebViewClient() {
            private fun allowed(url: String): Boolean = GuetPortalPolicy.allows(portal, url)

            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest): Boolean {
                if (allowed(request.url.toString())) return false
                if (request.isForMainFrame) status.text = "已阻止未列入本入口的跳转。跨站登录尚需核验，不会降低证书或域名限制。"
                return true
            }
            @Deprecated("Legacy callback")
            override fun shouldOverrideUrlLoading(view: WebView?, url: String): Boolean = !allowed(url)
            override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest): WebResourceResponse? {
                if (allowed(request.url.toString())) return null
                return WebResourceResponse("text/plain", "UTF-8", 403, "Blocked", emptyMap(), ByteArrayInputStream(byteArrayOf()))
            }
            override fun onReceivedSslError(view: WebView?, handler: SslErrorHandler?, error: SslError?) {
                handler?.cancel()
                status.text = "证书校验失败，已停止连接。"
            }
            override fun onPageFinished(view: WebView?, url: String?) {
                if (url != null && allowed(url)) {
                    status.text = "${portal.title} · ${Uri.parse(url).host}\n学校页面自行处理登录验证；未自动导入课表。"
                }
            }
            override fun onReceivedError(view: WebView?, request: WebResourceRequest?, error: WebResourceError?) {
                if (request?.isForMainFrame == true) status.text = "页面加载失败，请检查校园网络。不会将失败当作登录成功。"
            }
        }
        root.addView(browser, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
        if (Build.VERSION.SDK_INT >= 33) {
            val callback = OnBackInvokedCallback {
                if (web?.canGoBack() == true) web?.goBack() else finish()
            }
            backCallback = callback
            onBackInvokedDispatcher.registerOnBackInvokedCallback(
                OnBackInvokedDispatcher.PRIORITY_DEFAULT,
                callback
            )
        }
        browser.loadUrl(portal.url)
    }

    @Deprecated("Platform back callback for standalone browser Activity")
    override fun onBackPressed() { if (web?.canGoBack() == true) web?.goBack() else finish() }
    override fun onDestroy() {
        if (Build.VERSION.SDK_INT >= 33) {
            backCallback?.let { runCatching { onBackInvokedDispatcher.unregisterOnBackInvokedCallback(it) } }
            backCallback = null
        }
        web?.apply {
            stopLoading()
            webViewClient = WebViewClient()
            (parent as? ViewGroup)?.removeView(this)
            destroy()
        }
        web = null
        super.onDestroy()
    }
    companion object { const val PORTAL = "guet.portal" }
}
class GuetUndergraduateCasActivity : GuetPortalActivity() { override val portal = GuetServicePortal.UNDERGRADUATE_CAS }
class GuetUndergraduateLdapActivity : GuetPortalActivity() { override val portal = GuetServicePortal.UNDERGRADUATE_LDAP }
