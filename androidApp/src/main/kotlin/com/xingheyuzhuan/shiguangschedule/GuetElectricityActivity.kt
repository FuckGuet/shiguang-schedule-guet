package com.xingheyuzhuan.shiguangschedule

import android.annotation.SuppressLint
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.xingheyuzhuan.shiguangschedule.data.guet.GuetElectricityParser
import com.xingheyuzhuan.shiguangschedule.data.guet.GuetElectricityRecord
import com.xingheyuzhuan.shiguangschedule.data.guet.GuetElectricityRequest
import java.net.HttpURLConnection
import java.net.URI
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import kotlin.math.abs

/**
 * guet.36+ electricity flow, verified against the live school service:
 * 1. a WebView runs the school's own human-verification page, which issues the ticket cookie;
 * 2. the same URL is then requested natively with that cookie and the school answers text/xml;
 * 3. only parsed DataTable/diffgram/NewDataSet/ds rdate+remain rows are shown.
 * The readings always come from a native HTTP response body, never from rendered page markup.
 */
class GuetElectricityActivity : ComponentActivity() {
    private sealed interface UiState {
        data class Loading(val attempt: Int, val message: String) : UiState
        data class Success(val records: List<GuetElectricityRecord>) : UiState
        data class Failure(val message: String) : UiState
    }

    private var webView: WebView? = null
    private var query = ""
    private var roomCode = ""
    @Volatile private var attempts = 0
    @Volatile private var finished = false
    private val generation = AtomicInteger(0)
    private val handler = Handler(Looper.getMainLooper())
    private var activePoll: Runnable? = null

    private var uiState by mutableStateOf<UiState>(
        UiState.Loading(0, "正在通过学校验证页获取查询凭证…")
    )

    private fun schedulePoll(gen: Int, delayMs: Long) {
        activePoll?.let { handler.removeCallbacks(it) }
        val runnable = Runnable {
            if (finished || isFinishing || gen != generation.get()) return@Runnable
            attempts++
            uiState = UiState.Loading(attempts, "正在向学校电表系统读取数据…（第 $attempts/$MAX_ATTEMPTS 次）")
            fetchNative(gen)
        }
        activePoll = runnable
        handler.postDelayed(runnable, delayMs)
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        if (Build.VERSION.SDK_INT < 28) {
            setContent {
                ElectricityTheme {
                    UnsupportedSystemScreen(onBack = { finish() })
                }
            }
            return
        }

        val code = intent.getStringExtra(ROOM_CODE)?.trim().orEmpty()
        if (!GuetElectricityRequest.validCode(code)) {
            finish()
            return
        }
        roomCode = code
        query = GuetElectricityRequest.queryUrl(code)

        setContent {
            ElectricityTheme {
                ElectricityScreen(
                    roomCode = roomCode,
                    state = uiState,
                    onBack = { finish() },
                    onRetry = { restart() },
                    verifierHost = {
                        // Kept as a one-pixel visible view: Chromium throttles timers of hidden WebViews,
                        // and the school challenge waits five seconds before returning to its root page.
                        AndroidView(
                            modifier = Modifier.size(1.dp),
                            factory = { ctx ->
                                WebView(ctx).apply {
                                    settings.javaScriptEnabled = true
                                    settings.domStorageEnabled = true
                                    settings.allowFileAccess = false
                                    settings.allowContentAccess = false
                                    settings.javaScriptCanOpenWindowsAutomatically = false
                                    CookieManager.getInstance().setAcceptThirdPartyCookies(this, false)
                                    webViewClient = object : WebViewClient() {
                                        @Deprecated("Deprecated in Java")
                                        override fun shouldOverrideUrlLoading(view: WebView, url: String): Boolean = !sameHost(url)
                                    }
                                    webView = this
                                    startQuery()
                                }
                            }
                        )
                    }
                )
            }
        }
    }

    private fun startQuery() {
        val gen = generation.incrementAndGet()
        finished = false
        attempts = 0
        uiState = UiState.Loading(0, "正在通过学校验证页获取查询凭证…")
        webView?.loadUrl(query)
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
        webView?.stopLoading()
        webView?.loadUrl("about:blank")
        uiState = UiState.Success(records)
    }

    private fun showFailure(message: String) {
        finished = true
        activePoll?.let { handler.removeCallbacks(it) }
        uiState = UiState.Failure(message)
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
        webView?.let { wv ->
            (wv.parent as? ViewGroup)?.removeView(wv)
            wv.stopLoading()
            wv.destroy()
        }
        webView = null
        super.onDestroy()
    }

    @Composable
    private fun ElectricityTheme(content: @Composable () -> Unit) {
        val dark = isSystemInDarkTheme()
        MaterialTheme(
            colorScheme = if (dark) darkColorScheme() else lightColorScheme(),
            content = content
        )
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    private fun UnsupportedSystemScreen(onBack: () -> Unit) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text("宿舍电费查询") },
                    navigationIcon = { TextButton(onClick = onBack) { Text("返回") } }
                )
            }
        ) { padding ->
            Box(
                modifier = Modifier.fillMaxSize().padding(padding).padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                Card(shape = RoundedCornerShape(20.dp)) {
                    Column(
                        modifier = Modifier.padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text("系统版本过低", style = MaterialTheme.typography.titleMedium)
                        Text("当前系统无法建立隔离电费浏览器配置，请使用 Android 9 或更新版本。")
                        Button(onClick = onBack) { Text("返回") }
                    }
                }
            }
        }
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    private fun ElectricityScreen(
        roomCode: String,
        state: UiState,
        onBack: () -> Unit,
        onRetry: () -> Unit,
        verifierHost: @Composable () -> Unit
    ) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text("宿舍电费 · $roomCode") },
                    navigationIcon = {
                        TextButton(onClick = onBack) { Text("返回") }
                    },
                    actions = {
                        TextButton(onClick = onRetry) { Text("刷新") }
                    }
                )
            }
        ) { padding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
            ) {
                verifierHost()

                when (state) {
                    is UiState.Loading -> {
                        Column(
                            modifier = Modifier.fillMaxSize().padding(24.dp),
                            verticalArrangement = Arrangement.Center,
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            CircularProgressIndicator()
                            Spacer(Modifier.height(16.dp))
                            Text(
                                text = state.message,
                                style = MaterialTheme.typography.bodyLarge
                            )
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = "首次查询需等待学校安全验证（约 5 秒）",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    is UiState.Failure -> {
                        Box(
                            modifier = Modifier.fillMaxSize().padding(20.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            ElevatedCard(
                                shape = RoundedCornerShape(20.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(20.dp),
                                    verticalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Text(
                                        text = "未获取到电费记录",
                                        style = MaterialTheme.typography.titleMedium,
                                        color = MaterialTheme.colorScheme.error
                                    )
                                    Text(
                                        text = state.message,
                                        style = MaterialTheme.typography.bodyMedium
                                    )
                                    Button(
                                        onClick = onRetry,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text("重新查询")
                                    }
                                }
                            }
                        }
                    }

                    is UiState.Success -> {
                        val latest = state.records.first()
                        val latestNumeric = latest.remaining.toDoubleOrNull()
                        val isLowBalance = latestNumeric != null && latestNumeric < 20.0

                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            item {
                                Card(
                                    shape = RoundedCornerShape(20.dp),
                                    colors = CardDefaults.cardColors(
                                        containerColor = if (isLowBalance) {
                                            MaterialTheme.colorScheme.errorContainer
                                        } else {
                                            MaterialTheme.colorScheme.primaryContainer
                                        }
                                    ),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(
                                        modifier = Modifier.padding(20.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        val heroTextColor = if (isLowBalance) {
                                            MaterialTheme.colorScheme.onErrorContainer
                                        } else {
                                            MaterialTheme.colorScheme.onPrimaryContainer
                                        }
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = "当前剩余电费",
                                                style = MaterialTheme.typography.labelLarge,
                                                color = heroTextColor.copy(alpha = 0.8f)
                                            )
                                            if (latestNumeric != null) {
                                                Surface(
                                                    shape = RoundedCornerShape(999.dp),
                                                    color = heroTextColor.copy(alpha = 0.14f)
                                                ) {
                                                    Text(
                                                        text = if (isLowBalance) "余额偏低" else "余额充足",
                                                        style = MaterialTheme.typography.labelMedium,
                                                        color = heroTextColor,
                                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                                    )
                                                }
                                            }
                                        }
                                        Text(
                                            text = latest.remaining,
                                            style = MaterialTheme.typography.displayMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = heroTextColor
                                        )
                                        Text(
                                            text = "最新抄表：${latest.date}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = heroTextColor.copy(alpha = 0.8f)
                                        )
                                    }
                                }
                            }

                            item {
                                Text(
                                    text = "近期抄表记录（共 ${state.records.size} 条）",
                                    style = MaterialTheme.typography.titleMedium,
                                    modifier = Modifier.padding(top = 4.dp)
                                )
                            }

                            itemsIndexed(state.records) { index, record ->
                                val prevNumeric = state.records.getOrNull(index + 1)?.remaining?.toDoubleOrNull()
                                val currNumeric = record.remaining.toDoubleOrNull()
                                val delta = if (currNumeric != null && prevNumeric != null) currNumeric - prevNumeric else null

                                ElevatedCard(
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 16.dp, vertical = 14.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                            Text(
                                                text = record.date,
                                                style = MaterialTheme.typography.bodyMedium,
                                                fontWeight = FontWeight.Medium
                                            )
                                            if (index == 0) {
                                                Text(
                                                    text = "最新记录",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.primary
                                                )
                                            }
                                        }
                                        Column(horizontalAlignment = Alignment.End) {
                                            Text(
                                                text = record.remaining,
                                                style = MaterialTheme.typography.titleMedium,
                                                fontWeight = FontWeight.Bold
                                            )
                                            if (delta != null && abs(delta) >= 0.005) {
                                                val sign = if (delta > 0) "+" else "-"
                                                val deltaStr = "$sign${String.format(Locale.US, "%.2f", abs(delta))}"
                                                Text(
                                                    text = if (delta > 0) "较前次 $deltaStr（疑似充值）" else "较前次 $deltaStr",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = if (delta > 0) {
                                                        MaterialTheme.colorScheme.primary
                                                    } else {
                                                        MaterialTheme.colorScheme.onSurfaceVariant
                                                    }
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            item {
                                Text(
                                    text = "按学校接口原始顺序展示，单位以学校电表系统为准。",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(top = 4.dp, bottom = 16.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    companion object {
        const val ROOM_CODE = "guet.electricity.room"
        private const val MAX_ATTEMPTS = 12
    }
}
