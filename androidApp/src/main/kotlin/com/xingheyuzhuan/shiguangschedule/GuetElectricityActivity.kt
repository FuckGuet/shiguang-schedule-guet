package com.xingheyuzhuan.shiguangschedule

import android.annotation.SuppressLint
import android.app.Activity
import android.content.res.Configuration
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.xingheyuzhuan.shiguangschedule.data.guet.GuetElectricityParser
import com.xingheyuzhuan.shiguangschedule.data.guet.GuetElectricityRecord
import com.xingheyuzhuan.shiguangschedule.data.guet.GuetElectricityRequest
import java.net.HttpURLConnection
import java.net.URI
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

/**
 * guet.36 electricity flow, verified against the live school service:
 * 1. a WebView runs the school's own human-verification page, which issues the ticket cookie;
 * 2. the same URL is then requested natively with that cookie and the school answers text/xml;
 * 3. only parsed DataTable/diffgram/NewDataSet/ds rdate+remain rows are shown.
 * The readings always come from a native HTTP response body, never from rendered page markup.
 */
class GuetElectricityActivity : Activity() {
    private lateinit var browser: WebView
    private lateinit var status: TextView
    private lateinit var rows: TextView
    private var query = ""
    @Volatile private var attempts = 0
    @Volatile private var finished = false
    private val generation = AtomicInteger(0)
    private val handler = Handler(Looper.getMainLooper())
    private var activePoll: Runnable? = null

    private fun schedulePoll(gen: Int, delayMs: Long) {
        activePoll?.let { handler.removeCallbacks(it) }
        val runnable = Runnable {
            if (finished || isFinishing || gen != generation.get()) return@Runnable
            attempts++
            fetchNative(gen)
        }
        activePoll = runnable
        handler.postDelayed(runnable, delayMs)
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val isDark = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        val bgColor = if (isDark) Color.parseColor("#121212") else Color.WHITE
        val textColor = if (isDark) Color.parseColor("#E6E6E6") else Color.parseColor("#222222")
        if (Build.VERSION.SDK_INT < 28) {
            val unsupported = TextView(this).apply {
                text = "当前系统无法建立隔离电费浏览器配置，请使用 Android 9 或更新版本。"
                textSize = 16f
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
        val code = intent.getStringExtra(ROOM_CODE)?.trim().orEmpty()
        if (!GuetElectricityRequest.validCode(code)) { finish(); return }
        query = GuetElectricityRequest.queryUrl(code)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(bgColor)
        }
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
        val actions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        actions.addView(Button(this).apply {
            text = "重新查询"
            setOnClickListener { restart() }
        })
        actions.addView(Button(this).apply {
            text = "返回"
            setOnClickListener { finish() }
        })
        root.addView(actions)
        status = TextView(this).apply {
            text = "正在通过学校验证页获取查询凭证…"
            textSize = 16f
            setTextColor(textColor)
            setPadding(32, 32, 32, 16)
        }
        root.addView(status)
        rows = TextView(this).apply {
            textSize = 16f
            setTextColor(textColor)
            setPadding(32, 16, 32, 32)
        }
        root.addView(ScrollView(this).apply { addView(rows) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        browser = WebView(this).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            settings.javaScriptCanOpenWindowsAutomatically = false
            // The verification script only needs its own first-party cookie.
            CookieManager.getInstance().setAcceptThirdPartyCookies(this, false)
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView, url: String): Boolean = !sameHost(url)
            }
        }
        // Kept as a one-pixel visible view: Chromium throttles timers of hidden WebViews,
        // and the school challenge waits five seconds before returning to its root page.
        root.addView(browser, LinearLayout.LayoutParams(1, 1))
        setContentView(root)
        startQuery()
    }

    private fun startQuery() {
        val gen = generation.incrementAndGet()
        finished = false
        attempts = 0
        rows.text = ""
        status.text = "正在通过学校验证页获取查询凭证…"
        browser.loadUrl(query)
        schedulePoll(gen, 2_500L)
    }

    private fun restart() {
        activePoll?.let { handler.removeCallbacks(it) }
        startQuery()
    }

    /** Native GET with the WebView-verified cookie; the body is the real ASMX response. */
    private fun fetchNative(gen: Int) {
        thread(isDaemon = true) {
            if (gen != generation.get() || finished || isFinishing) return@thread
            val cookie = runCatching { CookieManager.getInstance().getCookie(query) }.getOrNull()
            var connection: HttpURLConnection? = null
            val body = try {
                val active = URI.create(query).toURL().openConnection() as HttpURLConnection
                connection = active
                active.requestMethod = "GET"
                active.setRequestProperty("Accept", "text/xml, application/xml, */*")
                if (!cookie.isNullOrBlank()) active.setRequestProperty("Cookie", cookie)
                active.instanceFollowRedirects = false
                active.connectTimeout = 12_000
                active.readTimeout = 15_000
                active.useCaches = false
                if (active.responseCode != 200) {
                    return@thread retryOrFail(gen, "学校查询服务返回 HTTP ${active.responseCode}")
                }
                active.inputStream.use { input ->
                    val output = java.io.ByteArrayOutputStream()
                    val buffer = ByteArray(8192)
                    while (output.size() <= 262_144) {
                        val count = input.read(buffer, 0, minOf(buffer.size, 262_145 - output.size()))
                        if (count < 0) break
                        output.write(buffer, 0, count)
                    }
                    output.toByteArray().toString(Charsets.UTF_8)
                }
            } catch (_: Exception) {
                return@thread retryOrFail(gen, "查询失败，请检查校园网络后重试")
            } finally {
                connection?.disconnect()
            }
            val trimmed = body.trimStart('\uFEFF', ' ', '\t', '\r', '\n')
            if (trimmed.startsWith("<?xml", ignoreCase = true) || trimmed.startsWith("<DataTable", ignoreCase = true)) {
                val records = runCatching { GuetElectricityParser.parse(body) }.getOrNull()
                onMain {
                    if (gen != generation.get() || finished || isFinishing) return@onMain
                    when {
                        records == null -> showFailure("学校返回的 XML 无法识别，未显示任何电费数据")
                        records.isEmpty() -> showFailure("学校未返回电费记录，请核对房间编码（不能据此认定余额为零）")
                        else -> showRecords(records)
                    }
                }
            } else {
                // Still the verification page: keep polling briefly, then report what the school said.
                val page = runCatching { GuetElectricityParser.parsePage(body) }.getOrNull()
                onMain {
                    if (gen != generation.get() || finished || isFinishing) return@onMain
                    if (attempts >= MAX_ATTEMPTS) showFailure(page?.message ?: "学校未返回电费 XML，请稍后重试")
                    else schedulePoll(gen, 1_500L)
                }
            }
        }
    }

    private fun retryOrFail(gen: Int, message: String) {
        onMain {
            if (gen != generation.get() || finished || isFinishing) return@onMain
            if (attempts >= MAX_ATTEMPTS) showFailure(message) else schedulePoll(gen, 1_500L)
        }
    }

    private fun showRecords(records: List<GuetElectricityRecord>) {
        finished = true
        activePoll?.let { handler.removeCallbacks(it) }
        browser.stopLoading()
        browser.loadUrl("about:blank")
        status.text = "学校电表记录（按学校返回顺序，单位以学校系统为准）"
        rows.text = records.joinToString("\n\n") { record ->
            "记录时间  ${record.date}\n剩余值    ${record.remaining}"
        }
    }

    private fun showFailure(message: String) {
        finished = true
        activePoll?.let { handler.removeCallbacks(it) }
        status.text = message
        rows.text = ""
    }

    private fun onMain(block: () -> Unit) {
        handler.post(block)
    }

    private fun sameHost(url: String): Boolean = runCatching {
        val uri = URI(url)
        uri.scheme == "http" && uri.host == GuetElectricityRequest.HOST && uri.port == -1 && uri.userInfo == null
    }.getOrDefault(false)

    override fun onDestroy() {
        generation.incrementAndGet()
        finished = true
        activePoll?.let { handler.removeCallbacks(it) }
        if (::browser.isInitialized) {
            (browser.parent as? ViewGroup)?.removeView(browser)
            browser.stopLoading()
            browser.destroy()
        }
        super.onDestroy()
    }

    companion object {
        const val ROOM_CODE = "guet.electricity.room"
        private const val MAX_ATTEMPTS = 12
    }
}
