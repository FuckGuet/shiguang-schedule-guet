package com.xingheyuzhuan.shiguangschedule

import android.annotation.SuppressLint
import android.app.Activity
import android.app.DownloadManager
import android.content.Intent
import android.net.Uri
import android.net.http.SslError
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.PermissionRequest
import android.webkit.SslErrorHandler
import android.webkit.URLUtil
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.SystemBarStyle
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.ViewModelProvider
import com.xingheyuzhuan.shiguangschedule.data.guet.*
import com.xingheyuzhuan.shiguangschedule.ui.guet.courses.*
import java.io.ByteArrayInputStream
import java.net.URI

class GuetCoursesActivity : ComponentActivity() {
    private val model by lazy { ViewModelProvider(this)[GuetCoursesViewModel::class.java] }
    private var overlay by mutableStateOf<String?>(null)
    private var activeWebView: WebView? = null
    private var fileChooserCallback: ValueCallback<Array<Uri>>? = null

    private val fileChooserLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val uris = if (result.resultCode == Activity.RESULT_OK) {
            val data = result.data
            val clip = data?.clipData
            when {
                clip != null && clip.itemCount > 0 ->
                    Array(clip.itemCount) { index -> clip.getItemAt(index).uri }
                data?.data != null -> arrayOf(data.data!!)
                else -> null
            }
        } else {
            null
        }
        fileChooserCallback?.onReceiveValue(uris)
        fileChooserCallback = null
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT < 28) {
            Toast.makeText(this, "隔离登录需要 Android 9 或更高版本", Toast.LENGTH_LONG).show()
            finish()
            return
        }
        model.start(currentCookie())
        setContent {
            val state by model.state.collectAsState()
            TronTheme(state.prefs.theme, state.prefs.large) {
                val palette = LocalTron.current
                LaunchedEffect(palette) {
                    fun style(color: Int) = if (palette == TronTokens.dark) SystemBarStyle.dark(color)
                        else SystemBarStyle.light(color, color)
                    enableEdgeToEdge(style(palette.bg.toArgb()), style(palette.navBg.toArgb()))
                }
                BackHandler {
                    when {
                        overlay != null -> if (activeWebView?.canGoBack() == true) activeWebView?.goBack() else overlay = null
                        state.course != null || state.notice != null || state.checkIn -> dispatch(CoursesAction.Back)
                        else -> finish()
                    }
                }
                Column(Modifier.fillMaxSize().background(palette.navBg).navigationBarsPadding()
                    .background(palette.bg).statusBarsPadding().imePadding()) {
                    val url = overlay
                    if (url == null) {
                        GuetCoursesScreens(state, ::dispatch)
                    } else {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            TextButton(onClick = { overlay = null }) { Text("关闭", fontSize = TronTokens.body) }
                            Text("畅课网页版", color = palette.textPrimary, fontSize = TronTokens.item,
                                modifier = Modifier.weight(1f))
                            TextButton(onClick = ::syncFromWeb) { Text("同步", fontSize = TronTokens.body) }
                        }
                        CoursesIsolatedWebView(url, !state.login, if (state.login) ::syncFromWeb else null,
                            Modifier.fillMaxSize())
                    }
                }
            }
        }
    }

    private fun dispatch(action: CoursesAction) {
        when (action) {
            is CoursesAction.Web -> {
                val url = action.url ?: GuetServicePortal.COURSES.url
                if (!model.state.value.board.isDemoData && GuetPortalPolicy.allows(GuetServicePortal.COURSES, url)) {
                    overlay = url
                }
            }
            CoursesAction.Logout -> {
                model.reset()
                CookieManager.getInstance().removeAllCookies {
                    CookieManager.getInstance().flush()
                    WebStorage.getInstance().deleteAllData()
                }
            }
            else -> model.handle(action, if (action == CoursesAction.Retry) currentCookie() else "")
        }
    }

    private fun syncFromWeb() {
        overlay = null
        model.refresh(currentCookie())
    }

    private fun currentCookie(): String =
        runCatching { CookieManager.getInstance().getCookie(GuetCoursesClient.BASE).orEmpty() }.getOrDefault("")

    private fun handleCourseDownload(url: String, userAgent: String, contentDisposition: String, mimeType: String) {
        val parsed = runCatching { URI(url) }.getOrNull()
        val host = parsed?.host?.lowercase().orEmpty()
        if (!parsed?.scheme.equals("https", ignoreCase = true) || host != "courses.guet.edu.cn") {
            Toast.makeText(this, "已拦截非畅课域名的下载请求", Toast.LENGTH_SHORT).show()
            return
        }
        val cookie = CookieManager.getInstance().getCookie(url).orEmpty()
        val fileName = URLUtil.guessFileName(url, contentDisposition, mimeType)
        runCatching {
            val request = DownloadManager.Request(Uri.parse(url)).apply {
                setTitle(fileName)
                setDescription("畅课课件下载")
                setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, fileName)
                if (cookie.isNotBlank()) addRequestHeader("Cookie", cookie)
                if (userAgent.isNotBlank()) addRequestHeader("User-Agent", userAgent)
            }
            val dm = getSystemService(DOWNLOAD_SERVICE) as DownloadManager
            dm.enqueue(request)
            Toast.makeText(this, "已开始下载：$fileName", Toast.LENGTH_SHORT).show()
        }.onFailure {
            Toast.makeText(this, "下载启动失败：${it.message ?: it.javaClass.simpleName}", Toast.LENGTH_SHORT).show()
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    @Composable
    private fun CoursesIsolatedWebView(
        initialUrl: String,
        enableTransfers: Boolean,
        onCoursesLoggedIn: (() -> Unit)?,
        modifier: Modifier = Modifier
    ) {
        val context = LocalContext.current
        var autoTriggered by remember(initialUrl) { mutableStateOf(false) }

        DisposableEffect(Unit) {
            onDispose {
                fileChooserCallback?.onReceiveValue(null)
                fileChooserCallback = null
                activeWebView?.apply {
                    stopLoading()
                    webViewClient = WebViewClient()
                    (parent as? ViewGroup)?.removeView(this)
                    destroy()
                }
                activeWebView = null
            }
        }

        AndroidView(
            modifier = modifier,
            factory = { ctx ->
                WebView(ctx).apply {
                    activeWebView = this
                    settings.apply {
                        javaScriptEnabled = true
                        domStorageEnabled = true
                        allowFileAccess = false
                        allowContentAccess = enableTransfers
                        mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                        javaScriptCanOpenWindowsAutomatically = false
                        setSupportMultipleWindows(false)
                        setGeolocationEnabled(false)
                        mediaPlaybackRequiresUserGesture = true
                    }
                    CookieManager.getInstance().setAcceptThirdPartyCookies(this, false)
                    webChromeClient = object : WebChromeClient() {
                        override fun onPermissionRequest(request: PermissionRequest) {
                            request.deny()
                        }

                        override fun onShowFileChooser(
                            webView: WebView?,
                            filePathCallback: ValueCallback<Array<Uri>>?,
                            fileChooserParams: FileChooserParams?
                        ): Boolean {
                            if (!enableTransfers) {
                                filePathCallback?.onReceiveValue(null)
                                return true
                            }
                            val currentUrl = webView?.url.orEmpty()
                            val currentHost = runCatching { URI(currentUrl).host?.lowercase() }.getOrNull()
                            if (currentHost != "courses.guet.edu.cn") {
                                filePathCallback?.onReceiveValue(null)
                                Toast.makeText(context, "仅允许在畅课页面选择作业附件", Toast.LENGTH_SHORT).show()
                                return true
                            }
                            fileChooserCallback?.onReceiveValue(null)
                            fileChooserCallback = filePathCallback
                            val chooserIntent = runCatching {
                                fileChooserParams?.createIntent()
                            }.getOrNull() ?: Intent(Intent.ACTION_GET_CONTENT).apply {
                                addCategory(Intent.CATEGORY_OPENABLE)
                                type = "*/*"
                            }
                            runCatching {
                                fileChooserLauncher.launch(chooserIntent)
                            }.onFailure {
                                fileChooserCallback?.onReceiveValue(null)
                                fileChooserCallback = null
                                Toast.makeText(context, "无法打开文件选择器", Toast.LENGTH_SHORT).show()
                            }
                            return true
                        }
                    }
                    setDownloadListener { url, userAgent, contentDisposition, mimeType, _ ->
                        if (!enableTransfers) {
                            Toast.makeText(context, "登录完成后可在畅课网页端下载课件", Toast.LENGTH_SHORT).show()
                        } else {
                            handleCourseDownload(url, userAgent, contentDisposition, mimeType)
                        }
                    }
                    webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest): Boolean {
                            val target = request.url.toString()
                            if (GuetPortalPolicy.allows(GuetServicePortal.COURSES, target)) return false
                            if (request.isForMainFrame) {
                                Toast.makeText(context, "已阻止非畅课认证域名跳转", Toast.LENGTH_SHORT).show()
                            }
                            return true
                        }

                        @Deprecated("Legacy callback")
                        override fun shouldOverrideUrlLoading(view: WebView?, url: String): Boolean =
                            !GuetPortalPolicy.allows(GuetServicePortal.COURSES, url)

                        override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest): WebResourceResponse? {
                            if (GuetPortalPolicy.allows(GuetServicePortal.COURSES, request.url.toString())) return null
                            return WebResourceResponse("text/plain", "UTF-8", 403, "Blocked", emptyMap(), ByteArrayInputStream(byteArrayOf()))
                        }

                        override fun onReceivedSslError(view: WebView?, handler: SslErrorHandler?, error: SslError?) {
                            handler?.cancel()
                            Toast.makeText(context, "证书校验失败，已停止连接", Toast.LENGTH_SHORT).show()
                        }

                        override fun onReceivedError(view: WebView?, request: WebResourceRequest?, error: WebResourceError?) {
                            if (request?.isForMainFrame == true) {
                                Toast.makeText(context, "畅课页面加载失败，请检查网络", Toast.LENGTH_SHORT).show()
                            }
                        }

                        override fun onPageFinished(view: WebView?, url: String?) {
                            if (view === activeWebView && onCoursesLoggedIn != null && !autoTriggered && url != null &&
                                url.startsWith("https://courses.guet.edu.cn/user/index")
                            ) {
                                autoTriggered = true
                                onCoursesLoggedIn.invoke()
                            }
                        }
                    }
                    loadUrl(initialUrl)
                }
            }
        )
    }

    override fun onDestroy() {
        fileChooserCallback?.onReceiveValue(null)
        fileChooserCallback = null
        activeWebView?.apply {
            stopLoading()
            webViewClient = WebViewClient()
            (parent as? ViewGroup)?.removeView(this)
            destroy()
        }
        activeWebView = null
        super.onDestroy()
    }
}
