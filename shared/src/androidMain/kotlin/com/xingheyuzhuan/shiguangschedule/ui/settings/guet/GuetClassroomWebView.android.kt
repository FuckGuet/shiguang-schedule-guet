package com.xingheyuzhuan.shiguangschedule.ui.settings.guet

import android.annotation.SuppressLint
import android.net.http.SslError
import android.webkit.*
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import java.io.ByteArrayInputStream
import com.xingheyuzhuan.shiguangschedule.data.guet.GuetClassroomPolicy

/** Independent of the import WebView: no JavaScript bridge or global cookie deletion. */
@SuppressLint("SetJavaScriptEnabled")
@Composable
actual fun GuetClassroomWebView(modifier: Modifier) {
    var message by remember { mutableStateOf("") }
    var instance by remember { mutableStateOf<WebView?>(null) }
    Column(modifier) {
        if (message.isNotBlank()) Text(message)
        AndroidView(modifier = Modifier.weight(1f), factory = { context ->
            WebView(context).apply {
                instance = this
                // Unknown page scripts can issue WebSocket or other requests outside interception.
                settings.javaScriptEnabled = false
                settings.blockNetworkImage = true
                settings.domStorageEnabled = true
                settings.allowFileAccess = false
                settings.allowContentAccess = false
                settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                settings.javaScriptCanOpenWindowsAutomatically = false
                settings.setSupportMultipleWindows(false)
                settings.userAgentString = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
                CookieManager.getInstance().setAcceptThirdPartyCookies(this, false)
                webViewClient = object : WebViewClient() {
                    private fun allowed(url: String, method: String, main: Boolean) =
                        GuetClassroomPolicy.allows(url, method, main)
                    override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest): Boolean {
                        val blocked = !allowed(request.url.toString(), request.method, request.isForMainFrame)
                        if (blocked) message = "已阻止未验证的导航；不会自动登录其他站点或提交表单。"
                        return blocked
                    }
                    @Deprecated("Legacy WebView callback")
                    override fun shouldOverrideUrlLoading(view: WebView?, url: String): Boolean =
                        !allowed(url, "GET", true)
                    override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest): WebResourceResponse? {
                        if (allowed(request.url.toString(), request.method, request.isForMainFrame)) return null
                        view?.post { message = "部分请求未验证，已阻止。当前入口可能无法完成筛选，不能当作无空闲教室。" }
                        return WebResourceResponse("text/plain", "UTF-8", 403, "Blocked", emptyMap(), ByteArrayInputStream(ByteArray(0)))
                    }
                    override fun onReceivedSslError(view: WebView?, handler: SslErrorHandler?, error: SslError?) {
                        handler?.cancel()
                        message = "证书校验失败，已停止加载。"
                    }
                    override fun onReceivedError(view: WebView?, request: WebResourceRequest?, error: WebResourceError?) {
                        if (request?.isForMainFrame == true) message = "空教室页面加载失败，请检查校园网络与登录状态。"
                    }
                }
                loadUrl(GuetClassroomPolicy.URL)
            }
        })
    }
    DisposableEffect(Unit) {
        onDispose {
            instance?.apply { stopLoading(); webViewClient = WebViewClient(); clearHistory(); destroy() }
            instance = null
        }
    }
}
