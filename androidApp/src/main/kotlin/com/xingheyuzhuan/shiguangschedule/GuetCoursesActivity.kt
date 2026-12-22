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
import android.view.WindowManager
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
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.xingheyuzhuan.shiguangschedule.data.guet.GuetCourseDetail
import com.xingheyuzhuan.shiguangschedule.data.guet.GuetCourseDynamicItem
import com.xingheyuzhuan.shiguangschedule.data.guet.GuetCourseItem
import com.xingheyuzhuan.shiguangschedule.data.guet.GuetCourseRollcall
import com.xingheyuzhuan.shiguangschedule.data.guet.GuetCourseTodo
import com.xingheyuzhuan.shiguangschedule.data.guet.GuetCoursesClient
import com.xingheyuzhuan.shiguangschedule.data.guet.GuetCoursesDashboard
import com.xingheyuzhuan.shiguangschedule.data.guet.GuetCoursesParser
import com.xingheyuzhuan.shiguangschedule.data.guet.GuetCoursesResponse
import com.xingheyuzhuan.shiguangschedule.data.guet.GuetDeadlineUrgency
import com.xingheyuzhuan.shiguangschedule.data.guet.GuetPortalPolicy
import com.xingheyuzhuan.shiguangschedule.data.guet.GuetRecentCourse
import com.xingheyuzhuan.shiguangschedule.data.guet.GuetServicePortal
import java.io.ByteArrayInputStream
import java.net.URI
import java.time.LocalTime
import java.time.ZoneId
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

@Immutable
private data class TronPalette(
    val bg: Color,
    val surface: Color,
    val surfaceAlt: Color,
    val divider: Color,
    val accent: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val danger: Color,
    val navBg: Color
)

private val DarkTronPalette = TronPalette(
    bg = Color(0xFF14191F),
    surface = Color(0xFF1E252D),
    surfaceAlt = Color(0xFF252E38),
    divider = Color(0xFF2D3743),
    accent = Color(0xFF22C6C6),
    textPrimary = Color(0xFFF2F5F8),
    textSecondary = Color(0xFF9AA4B0),
    danger = Color(0xFFFF6B6B),
    navBg = Color(0xFF1A2027)
)

private val LightTronPalette = TronPalette(
    bg = Color(0xFFF4F7FA),
    surface = Color(0xFFFFFFFF),
    surfaceAlt = Color(0xFFEAF0F5),
    divider = Color(0xFFDCE3EB),
    accent = Color(0xFF00A8A8),
    textPrimary = Color(0xFF1A222C),
    textSecondary = Color(0xFF607080),
    danger = Color(0xFFD93838),
    navBg = Color(0xFFFFFFFF)
)

/**
 * 畅课（TronClass）独立进程手机端中心 + 增强隔离 WebView。
 * 运行于 `:guet_courses` 进程，与本科教务 Cookie 物理隔离，支持安全独立登出。
 */
class GuetCoursesActivity : ComponentActivity() {
    private sealed interface UiState {
        data class Checking(val message: String) : UiState
        data class NeedLogin(val hint: String) : UiState
        data class NativeDashboard(val dashboard: GuetCoursesDashboard) : UiState
        data class Error(val message: String) : UiState
    }

    private var uiState by mutableStateOf<UiState>(UiState.Checking("正在连接畅课…"))
    private var selectedTab by mutableIntStateOf(0)
    private var searchQuery by mutableStateOf("")
    private var showAllTodos by mutableStateOf(false)
    private var showRadarDialog by mutableStateOf(false)
    private var radarChecking by mutableStateOf(false)
    private var radarResultList by mutableStateOf<List<GuetCourseRollcall>>(emptyList())

    private var webOverlayUrl by mutableStateOf<String?>(null)
    private var selectedCourse by mutableStateOf<GuetCourseItem?>(null)
    private var courseDetail by mutableStateOf<GuetCourseDetail?>(null)
    private var courseDetailLoading by mutableStateOf(false)
    private var courseDetailError by mutableStateOf<String?>(null)
    private var showLogoutConfirm by mutableStateOf(false)

    private var activeWebView: WebView? = null
    private var fileChooserCallback: ValueCallback<Array<Uri>>? = null
    private val loadGeneration = AtomicInteger(0)
    private val detailGeneration = AtomicInteger(0)
    @Volatile private var destroyed = false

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
        window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        enableEdgeToEdge()

        if (Build.VERSION.SDK_INT < 28) {
            setContent {
                val palette = if (isSystemInDarkTheme()) DarkTronPalette else LightTronPalette
                TronTheme(palette) {
                    UnsupportedCoursesScreen(palette = palette, onBack = { finish() })
                }
            }
            return
        }

        setContent {
            val palette = if (isSystemInDarkTheme()) DarkTronPalette else LightTronPalette
            TronTheme(palette) {
                BackHandler {
                    when {
                        webOverlayUrl != null -> {
                            if (activeWebView?.canGoBack() == true) {
                                activeWebView?.goBack()
                            } else {
                                webOverlayUrl = null
                            }
                        }
                        selectedCourse != null -> {
                            selectedCourse = null
                            courseDetail = null
                            courseDetailError = null
                        }
                        uiState is UiState.NeedLogin && activeWebView?.canGoBack() == true -> {
                            activeWebView?.goBack()
                        }
                        else -> finish()
                    }
                }

                CoursesRootScreen(palette)
            }
        }

        refreshDashboard()
    }

    private fun currentCookie(): String =
        runCatching { CookieManager.getInstance().getCookie(GuetCoursesClient.BASE).orEmpty() }.getOrDefault("")

    private fun refreshDashboard() {
        val gen = loadGeneration.incrementAndGet()
        uiState = UiState.Checking("正在同步畅课课程、待办与动态…")
        thread(name = "guet-courses-dashboard") {
            val cookie = currentCookie()
            if (cookie.isBlank()) {
                runOnUiThread {
                    if (!destroyed && gen == loadGeneration.get()) {
                        uiState = UiState.NeedLogin("请先使用桂电统一身份认证登录畅课")
                    }
                }
                return@thread
            }

            val todosRes = GuetCoursesClient.fetchTodos(cookie)
            if (todosRes is GuetCoursesResponse.Unauthorized) {
                runOnUiThread {
                    if (!destroyed && gen == loadGeneration.get()) {
                        uiState = UiState.NeedLogin("畅课会话已过期，请重新登录")
                    }
                }
                return@thread
            }
            if (todosRes is GuetCoursesResponse.Error) {
                runOnUiThread {
                    if (!destroyed && gen == loadGeneration.get()) {
                        uiState = UiState.Error(todosRes.message)
                    }
                }
                return@thread
            }

            val coursesRes = GuetCoursesClient.fetchMyCourses(cookie)
            if (coursesRes is GuetCoursesResponse.Unauthorized) {
                runOnUiThread {
                    if (!destroyed && gen == loadGeneration.get()) {
                        uiState = UiState.NeedLogin("畅课会话已过期，请重新登录")
                    }
                }
                return@thread
            }

            val recentRes = GuetCoursesClient.fetchRecentCourses(cookie)
            val dynamicsRes = GuetCoursesClient.fetchLatestBulletins(cookie)
            val radarRes = GuetCoursesClient.fetchRadarRollcalls(cookie)

            val todos = (todosRes as GuetCoursesResponse.Success).data
            val courses = (coursesRes as? GuetCoursesResponse.Success)?.data.orEmpty()
            val recent = (recentRes as? GuetCoursesResponse.Success)?.data.orEmpty()
            val dynamics = (dynamicsRes as? GuetCoursesResponse.Success)?.data.orEmpty()
            val radar = (radarRes as? GuetCoursesResponse.Success)?.data.orEmpty()

            runOnUiThread {
                if (!destroyed && gen == loadGeneration.get()) {
                    radarResultList = radar
                    uiState = UiState.NativeDashboard(
                        GuetCoursesDashboard(
                            todos = todos,
                            courses = courses,
                            radarRollcalls = radar,
                            recentCourses = recent,
                            dynamics = dynamics
                        )
                    )
                }
            }
        }
    }

    private fun triggerRollcallCheck() {
        showRadarDialog = true
        radarChecking = true
        thread(name = "guet-courses-radar") {
            val cookie = currentCookie()
            val res = GuetCoursesClient.fetchRadarRollcalls(cookie)
            runOnUiThread {
                if (destroyed) return@runOnUiThread
                radarChecking = false
                when (res) {
                    is GuetCoursesResponse.Success -> radarResultList = res.data
                    is GuetCoursesResponse.Unauthorized -> {
                        showRadarDialog = false
                        uiState = UiState.NeedLogin("畅课会话已过期，请重新登录")
                    }
                    is GuetCoursesResponse.Error -> {
                        Toast.makeText(this, res.message, Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }
    }

    private fun openCourseDetailById(courseId: Long, fallbackTitle: String, fallbackCode: String) {
        val existing = (uiState as? UiState.NativeDashboard)?.dashboard?.courses?.firstOrNull { it.id == courseId }
            ?: GuetCourseItem(
                id = courseId,
                name = fallbackTitle,
                courseCode = fallbackCode,
                instructors = emptyList(),
                studyCompleteness = null,
                isStarted = true,
                isClosed = false
            )
        openCourseDetail(existing)
    }

    private fun openCourseDetail(course: GuetCourseItem) {
        selectedCourse = course
        courseDetail = null
        courseDetailError = null
        courseDetailLoading = true
        val gen = detailGeneration.incrementAndGet()

        thread(name = "guet-course-detail") {
            val cookie = currentCookie()
            val res = GuetCoursesClient.fetchCourseDetail(cookie, course.id)
            runOnUiThread {
                if (destroyed || gen != detailGeneration.get() || selectedCourse?.id != course.id) return@runOnUiThread
                courseDetailLoading = false
                when (res) {
                    is GuetCoursesResponse.Success -> courseDetail = res.data
                    is GuetCoursesResponse.Unauthorized -> {
                        selectedCourse = null
                        uiState = UiState.NeedLogin("畅课会话已过期，请重新登录")
                    }
                    is GuetCoursesResponse.Error -> courseDetailError = res.message
                }
            }
        }
    }

    private fun openWebOverlay(url: String) {
        webOverlayUrl = url
    }

    private fun logoutCourses() {
        loadGeneration.incrementAndGet()
        detailGeneration.incrementAndGet()
        webOverlayUrl = null
        selectedCourse = null
        courseDetail = null
        selectedTab = 0
        searchQuery = ""
        activeWebView?.stopLoading()
        CookieManager.getInstance().removeAllCookies {
            CookieManager.getInstance().flush()
            runCatching { WebStorage.getInstance().deleteAllData() }
            runOnUiThread {
                if (!destroyed) {
                    activeWebView?.clearCache(true)
                    activeWebView?.clearHistory()
                    uiState = UiState.NeedLogin("已退出畅课账号，可重新登录")
                }
            }
        }
    }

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

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    private fun CoursesRootScreen(palette: TronPalette) {
        val state = uiState
        val currentCourse = selectedCourse
        val overlayUrl = webOverlayUrl

        if (showLogoutConfirm) {
            AlertDialog(
                onDismissRequest = { showLogoutConfirm = false },
                containerColor = palette.surface,
                title = { Text("退出畅课账号", color = palette.textPrimary) },
                text = { Text("仅清除独立畅课进程内的登录会话与网页缓存，不影响本科教务登录和本地课表。", color = palette.textSecondary) },
                confirmButton = {
                    TextButton(onClick = {
                        showLogoutConfirm = false
                        logoutCourses()
                    }) { Text("确认退出", color = palette.danger) }
                },
                dismissButton = {
                    TextButton(onClick = { showLogoutConfirm = false }) { Text("取消", color = palette.textSecondary) }
                }
            )
        }

        if (showRadarDialog) {
            RollcallRadarDialog(palette)
        }

        when {
            overlayUrl != null -> {
                Scaffold(
                    containerColor = palette.bg,
                    topBar = {
                        TopAppBar(
                            colors = TopAppBarDefaults.topAppBarColors(
                                containerColor = palette.surface,
                                titleContentColor = palette.textPrimary
                            ),
                            title = { Text("畅课网页端", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            navigationIcon = {
                                TextButton(onClick = { webOverlayUrl = null }) {
                                    Text("返回", color = palette.accent)
                                }
                            },
                            actions = {
                                TextButton(onClick = { activeWebView?.reload() }) {
                                    Text("刷新", color = palette.accent)
                                }
                            }
                        )
                    }
                ) { padding ->
                    CoursesIsolatedWebView(
                        initialUrl = overlayUrl,
                        enableTransfers = true,
                        onCoursesLoggedIn = null,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(padding)
                    )
                }
            }
            currentCourse != null -> {
                Scaffold(
                    containerColor = palette.bg,
                    topBar = {
                        TopAppBar(
                            colors = TopAppBarDefaults.topAppBarColors(
                                containerColor = palette.surface,
                                titleContentColor = palette.textPrimary
                            ),
                            title = { Text(currentCourse.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            navigationIcon = {
                                TextButton(onClick = {
                                    selectedCourse = null
                                    courseDetail = null
                                    courseDetailError = null
                                }) {
                                    Text("返回", color = palette.accent)
                                }
                            },
                            actions = {
                                TextButton(onClick = { openWebOverlay(GuetCoursesParser.courseUrl(currentCourse.id)) }) {
                                    Text("网页打开", color = palette.accent)
                                }
                            }
                        )
                    }
                ) { padding ->
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(padding)
                    ) {
                        CourseDetailView(palette, currentCourse)
                    }
                }
            }
            state is UiState.Checking -> {
                Scaffold(containerColor = palette.bg) { padding ->
                    LoadingView(palette, state.message, Modifier.padding(padding))
                }
            }
            state is UiState.Error -> {
                Scaffold(containerColor = palette.bg) { padding ->
                    ErrorView(palette, state.message, Modifier.padding(padding))
                }
            }
            state is UiState.NeedLogin -> {
                Scaffold(
                    containerColor = palette.bg,
                    topBar = {
                        TopAppBar(
                            colors = TopAppBarDefaults.topAppBarColors(
                                containerColor = palette.surface,
                                titleContentColor = palette.textPrimary
                            ),
                            title = { Text("登录畅课") },
                            navigationIcon = {
                                TextButton(onClick = { finish() }) { Text("返回", color = palette.accent) }
                            },
                            actions = {
                                TextButton(onClick = { refreshDashboard() }) { Text("我已登录", color = palette.accent) }
                            }
                        )
                    }
                ) { padding ->
                    LoginWebViewScreen(palette, state.hint, Modifier.padding(padding))
                }
            }
            state is UiState.NativeDashboard -> {
                Scaffold(
                    containerColor = palette.bg,
                    bottomBar = {
                        TronBottomNav(
                            palette = palette,
                            selectedTab = selectedTab,
                            dynamicCount = state.dashboard.dynamics.size,
                            onSelect = { selectedTab = it }
                        )
                    }
                ) { padding ->
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(padding)
                    ) {
                        when (selectedTab) {
                            0 -> HomeTab(palette, state.dashboard)
                            1 -> CoursesTab(palette, state.dashboard.courses)
                            2 -> DynamicsTab(palette, state.dashboard.dynamics)
                            else -> ProfileTab(palette, state.dashboard)
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun TronBottomNav(
        palette: TronPalette,
        selectedTab: Int,
        dynamicCount: Int,
        onSelect: (Int) -> Unit
    ) {
        val labels = listOf("首页", "课程", "动态", "我的")
        NavigationBar(
            containerColor = palette.navBg,
            tonalElevation = 0.dp
        ) {
            labels.forEachIndexed { idx, label ->
                NavigationBarItem(
                    selected = selectedTab == idx,
                    onClick = { onSelect(idx) },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = palette.accent,
                        selectedTextColor = palette.accent,
                        unselectedIconColor = palette.textSecondary,
                        unselectedTextColor = palette.textSecondary,
                        indicatorColor = palette.accent.copy(alpha = 0.14f)
                    ),
                    icon = {
                        Box(contentAlignment = Alignment.TopEnd) {
                            TronNavIcon(index = idx, tint = if (selectedTab == idx) palette.accent else palette.textSecondary)
                            if (idx == 2 && dynamicCount > 0) {
                                Box(
                                    modifier = Modifier
                                        .padding(start = 14.dp)
                                        .size(16.dp)
                                        .clip(CircleShape)
                                        .background(Color(0xFFE53935)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = if (dynamicCount > 99) "99" else "$dynamicCount",
                                        color = Color.White,
                                        fontSize = 9.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    },
                    label = { Text(label, fontSize = 11.sp) }
                )
            }
        }
    }

    @Composable
    private fun TronNavIcon(index: Int, tint: Color) {
        Canvas(modifier = Modifier.size(22.dp)) {
            val stroke = Stroke(width = 2.dp.toPx())
            when (index) {
                0 -> {
                    // Home house
                    drawRoundRect(
                        color = tint,
                        topLeft = Offset(size.width * 0.18f, size.height * 0.42f),
                        size = Size(size.width * 0.64f, size.height * 0.46f),
                        cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx()),
                        style = stroke
                    )
                    drawLine(tint, Offset(size.width * 0.1f, size.height * 0.45f), Offset(size.width * 0.5f, size.height * 0.14f), strokeWidth = 2.dp.toPx())
                    drawLine(tint, Offset(size.width * 0.5f, size.height * 0.14f), Offset(size.width * 0.9f, size.height * 0.45f), strokeWidth = 2.dp.toPx())
                }
                1 -> {
                    // Course book
                    drawRoundRect(
                        color = tint,
                        topLeft = Offset(size.width * 0.2f, size.height * 0.14f),
                        size = Size(size.width * 0.6f, size.height * 0.72f),
                        cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx()),
                        style = stroke
                    )
                    drawLine(tint, Offset(size.width * 0.38f, size.height * 0.14f), Offset(size.width * 0.38f, size.height * 0.86f), strokeWidth = 1.6.dp.toPx())
                }
                2 -> {
                    // Bell
                    drawCircle(color = tint, radius = size.width * 0.26f, center = Offset(size.width * 0.5f, size.height * 0.48f), style = stroke)
                    drawLine(tint, Offset(size.width * 0.2f, size.height * 0.74f), Offset(size.width * 0.8f, size.height * 0.74f), strokeWidth = 2.dp.toPx())
                }
                else -> {
                    // Person
                    drawCircle(color = tint, radius = size.width * 0.18f, center = Offset(size.width * 0.5f, size.height * 0.34f), style = stroke)
                    drawArc(
                        color = tint,
                        startAngle = 180f,
                        sweepAngle = 180f,
                        useCenter = false,
                        topLeft = Offset(size.width * 0.2f, size.height * 0.56f),
                        size = Size(size.width * 0.6f, size.height * 0.4f),
                        style = stroke
                    )
                }
            }
        }
    }

    @Composable
    private fun HomeTab(palette: TronPalette, dashboard: GuetCoursesDashboard) {
        val hour = remember { LocalTime.now(ZoneId.of("Asia/Shanghai")).hour }
        val greeting = remember(hour) { GuetCoursesParser.greetingForHour(hour) }

        val recentCards: List<GuetRecentCourse> = remember(dashboard.recentCourses, dashboard.courses) {
            if (dashboard.recentCourses.isNotEmpty()) {
                dashboard.recentCourses
            } else {
                dashboard.courses.take(6).map { GuetRecentCourse(it.id, it.name, it.courseCode, "") }
            }
        }
        val filteredCourses = remember(searchQuery, dashboard.courses) {
            val q = searchQuery.trim()
            if (q.isEmpty()) emptyList()
            else dashboard.courses.filter {
                it.name.contains(q, ignoreCase = true) || it.courseCode.contains(q, ignoreCase = true)
            }
        }
        val visibleTodos = if (showAllTodos) dashboard.todos else dashboard.todos.take(5)

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Top bar: Back + Search pill + Scan button
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Surface(
                        color = palette.surfaceAlt,
                        shape = CircleShape,
                        modifier = Modifier
                            .height(38.dp)
                            .clickable { finish() }
                    ) {
                        Box(
                            modifier = Modifier.padding(horizontal = 12.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text("返回", color = palette.textPrimary, fontSize = 13.sp)
                        }
                    }

                    Surface(
                        color = palette.surfaceAlt,
                        shape = RoundedCornerShape(20.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(38.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(modifier = Modifier.weight(1f)) {
                                if (searchQuery.isEmpty()) {
                                    Text(
                                        text = "输入课程名称或访问码",
                                        color = palette.textSecondary,
                                        fontSize = 13.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                BasicTextField(
                                    value = searchQuery,
                                    onValueChange = { searchQuery = it },
                                    singleLine = true,
                                    textStyle = TextStyle(color = palette.textPrimary, fontSize = 13.sp),
                                    cursorBrush = SolidColor(palette.accent),
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                            if (searchQuery.isNotEmpty()) {
                                Text(
                                    text = "清除",
                                    color = palette.accent,
                                    fontSize = 12.sp,
                                    modifier = Modifier.clickable { searchQuery = "" }
                                )
                            }
                        }
                    }

                    Surface(
                        color = palette.surfaceAlt,
                        shape = CircleShape,
                        modifier = Modifier
                            .size(38.dp)
                            .clickable { openWebOverlay(GuetServicePortal.COURSES.url) }
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text("网页", color = palette.accent, fontSize = 11.sp, fontWeight = FontWeight.Medium)
                        }
                    }
                }
            }

            if (searchQuery.isNotBlank()) {
                item {
                    Column(
                        modifier = Modifier.padding(horizontal = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text("搜索结果（${filteredCourses.size}）", color = palette.textSecondary, fontSize = 13.sp)
                        if (filteredCourses.isEmpty()) {
                            Text("未找到匹配的课程", color = palette.textSecondary, fontSize = 14.sp)
                        } else {
                            filteredCourses.forEach { course ->
                                Card(
                                    colors = CardDefaults.cardColors(containerColor = palette.surface),
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { openCourseDetail(course) }
                                ) {
                                    Column(modifier = Modifier.padding(14.dp)) {
                                        Text(course.name, color = palette.textPrimary, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                                        if (course.courseCode.isNotBlank()) {
                                            Text("课程代码：${course.courseCode}", color = palette.textSecondary, fontSize = 12.sp)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Greeting
            item {
                Text(
                    text = greeting,
                    color = palette.textPrimary,
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 16.dp)
                )
            }

            // Dual gradient action card: Scan + Check-in
            item {
                Surface(
                    color = palette.surface,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(68.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(
                                    Brush.horizontalGradient(
                                        listOf(Color(0xFF00ACC1), Color(0xFF1CE0E0))
                                    )
                                )
                                .clickable { openWebOverlay(GuetServicePortal.COURSES.url) },
                            contentAlignment = Alignment.Center
                        ) {
                            Text("扫码 / 网页", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                        }
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(68.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(
                                    Brush.horizontalGradient(
                                        listOf(Color(0xFF43A047), Color(0xFF6CD638))
                                    )
                                )
                                .clickable { triggerRollcallCheck() },
                            contentAlignment = Alignment.Center
                        ) {
                            val radarCount = dashboard.radarRollcalls.size
                            Text(
                                text = if (radarCount > 0) "签到 ($radarCount)" else "签到",
                                color = Color.White,
                                fontSize = 17.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }

            // Recently Visited section
            item {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        text = "最近访问",
                        color = palette.textPrimary,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 16.dp)
                    )
                    if (recentCards.isEmpty()) {
                        Text(
                            text = "暂无最近访问课程",
                            color = palette.textSecondary,
                            fontSize = 13.sp,
                            modifier = Modifier.padding(horizontal = 16.dp)
                        )
                    } else {
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            items(recentCards, key = { it.id }) { item ->
                                RecentCourseCard(
                                    palette = palette,
                                    course = item,
                                    onClick = { openCourseDetailById(item.id, item.name, item.courseCode) }
                                )
                            }
                        }
                    }
                }
            }

            // Todos section header
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "待办事项",
                        color = palette.textPrimary,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Surface(
                        color = Color.Transparent,
                        shape = RoundedCornerShape(18.dp),
                        border = BorderStroke(1.dp, palette.divider),
                        modifier = Modifier.clickable { showAllTodos = !showAllTodos }
                    ) {
                        Text(
                            text = if (showAllTodos) "收起" else "查看全部",
                            color = palette.textPrimary,
                            fontSize = 12.sp,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                        )
                    }
                }
            }

            if (visibleTodos.isEmpty()) {
                item {
                    Surface(
                        color = palette.surface,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp)
                    ) {
                        Text(
                            text = "当前没有待提交的作业或测验",
                            color = palette.textSecondary,
                            fontSize = 14.sp,
                            modifier = Modifier.padding(20.dp)
                        )
                    }
                }
            } else {
                items(visibleTodos, key = { it.id }) { todo ->
                    TodoCard(
                        palette = palette,
                        todo = todo,
                        onClick = { openWebOverlay(GuetCoursesParser.homeworkUrl(todo.courseId, todo.id)) },
                        modifier = Modifier.padding(horizontal = 16.dp)
                    )
                }
            }
        }
    }

    @Composable
    private fun RecentCourseCard(
        palette: TronPalette,
        course: GuetRecentCourse,
        onClick: () -> Unit
    ) {
        Surface(
            color = palette.surface,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
                .width(166.dp)
                .clickable(onClick = onClick)
        ) {
            Column {
                // Stylized course cover banner matching TronClass default artwork tone
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(92.dp)
                        .background(
                            Brush.verticalGradient(
                                listOf(Color(0xFF283747), Color(0xFF1F2B38))
                            )
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Canvas(modifier = Modifier.size(width = 86.dp, height = 56.dp)) {
                        drawRoundRect(
                            color = Color(0xFF4F6275),
                            topLeft = Offset(size.width * 0.12f, size.height * 0.1f),
                            size = Size(size.width * 0.76f, size.height * 0.65f),
                            cornerRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx())
                        )
                        drawRoundRect(
                            color = Color(0xFFCED8E2),
                            topLeft = Offset(size.width * 0.18f, size.height * 0.18f),
                            size = Size(size.width * 0.64f, size.height * 0.48f),
                            cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx())
                        )
                        drawRoundRect(
                            color = Color(0xFF60768C),
                            topLeft = Offset(0f, size.height * 0.78f),
                            size = Size(size.width, size.height * 0.14f),
                            cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx())
                        )
                    }
                }
                Column(modifier = Modifier.padding(12.dp)) {
                    Text(
                        text = course.name,
                        color = palette.textPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = course.courseCode.ifBlank { "课程 #${course.id}" },
                        color = palette.textSecondary,
                        fontSize = 12.sp,
                        maxLines = 1
                    )
                    Spacer(Modifier.height(14.dp))
                    Text(
                        text = course.departmentName.ifBlank { "桂林电子科技大学" },
                        color = palette.textSecondary,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }

    @Composable
    private fun TodoCard(
        palette: TronPalette,
        todo: GuetCourseTodo,
        onClick: () -> Unit,
        modifier: Modifier = Modifier
    ) {
        val fullTime = GuetCoursesParser.formatUtcToFullBeijing(todo.endTimeIso)
        val (_, urgency) = GuetCoursesParser.deadlineSummary(todo.endTimeIso)
        Surface(
            color = palette.surface,
            shape = RoundedCornerShape(14.dp),
            modifier = modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
        ) {
            Column {
                Row(
                    modifier = Modifier.padding(16.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Surface(
                        color = palette.surfaceAlt,
                        shape = CircleShape,
                        modifier = Modifier.size(44.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                text = if (todo.type == "homework") "作" else "待",
                                color = Color(0xFFFFB300),
                                fontSize = 17.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                    Spacer(Modifier.width(14.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = todo.title,
                            color = palette.textPrimary,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(Modifier.height(6.dp))
                        if (todo.courseName.isNotBlank()) {
                            Text(
                                text = "课程名称：${todo.courseName}",
                                color = palette.textSecondary,
                                fontSize = 13.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (todo.courseCode.isNotBlank()) {
                            Text(
                                text = "课程代码：${todo.courseCode}",
                                color = palette.textSecondary,
                                fontSize = 13.sp,
                                maxLines = 1
                            )
                        }
                    }
                }
                HorizontalDivider(color = palette.divider, thickness = 0.7.dp)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text("截止日期", color = palette.textSecondary, fontSize = 12.sp)
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = fullTime.ifBlank { "见课程详情" },
                            color = palette.textPrimary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                    Text(
                        text = if (urgency == GuetDeadlineUrgency.OVERDUE) "已截止" else "待提交",
                        color = if (urgency == GuetDeadlineUrgency.OVERDUE) palette.danger else palette.textPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        }
    }

    @Composable
    private fun CoursesTab(palette: TronPalette, courses: List<GuetCourseItem>) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("我的课程（${courses.size}）", color = palette.textPrimary, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    TextButton(onClick = { refreshDashboard() }) { Text("刷新", color = palette.accent) }
                }
            }
            if (courses.isEmpty()) {
                item {
                    EmptyStateBox(palette, "暂无在修课程", "点击「刷新」同步最新课程")
                }
            } else {
                items(courses, key = { it.id }) { course ->
                    Surface(
                        color = palette.surface,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { openCourseDetail(course) }
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Text(course.name, color = palette.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                            Spacer(Modifier.height(4.dp))
                            val meta = buildList {
                                if (course.courseCode.isNotBlank()) add("课号 ${course.courseCode}")
                                if (course.instructors.isNotEmpty()) add(course.instructors.joinToString("、"))
                            }.joinToString(" · ")
                            if (meta.isNotBlank()) {
                                Text(meta, color = palette.textSecondary, fontSize = 12.sp)
                            }
                            val completeness = course.studyCompleteness
                            if (completeness != null) {
                                Spacer(Modifier.height(10.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text("学习进度", color = palette.textSecondary, fontSize = 12.sp)
                                    Text("${completeness.toInt()}%", color = palette.accent, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                                }
                                Spacer(Modifier.height(4.dp))
                                LinearProgressIndicator(
                                    progress = { (completeness / 100.0).toFloat().coerceIn(0f, 1f) },
                                    color = palette.accent,
                                    trackColor = palette.surfaceAlt,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun DynamicsTab(palette: TronPalette, dynamics: List<GuetCourseDynamicItem>) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("动态与公告", color = palette.textPrimary, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    TextButton(onClick = { refreshDashboard() }) { Text("刷新", color = palette.accent) }
                }
            }
            if (dynamics.isEmpty()) {
                item {
                    EmptyStateBox(palette, "暂无最新动态或公告", "学校公告、课程公告与系统提醒会集中展示在这里")
                }
            } else {
                items(dynamics, key = { it.id }) { item ->
                    Surface(
                        color = palette.surface,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(item.sourceLabel, color = palette.accent, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                                val time = GuetCoursesParser.formatUtcToFullBeijing(item.timeIso)
                                if (time.isNotBlank()) {
                                    Text(time, color = palette.textSecondary, fontSize = 11.sp)
                                }
                            }
                            Spacer(Modifier.height(6.dp))
                            Text(item.title, color = palette.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                            if (item.summary.isNotBlank()) {
                                Spacer(Modifier.height(4.dp))
                                Text(item.summary, color = palette.textSecondary, fontSize = 13.sp, maxLines = 4, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun ProfileTab(palette: TronPalette, dashboard: GuetCoursesDashboard) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Text("我的畅课", color = palette.textPrimary, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            }
            item {
                Surface(
                    color = palette.surface,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("独立隔离会话已连接", color = palette.accent, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                        Text(
                            text = "在修课程 ${dashboard.courses.size} 门 · 待办 ${dashboard.todos.size} 项 · 动态 ${dashboard.dynamics.size} 条",
                            color = palette.textSecondary,
                            fontSize = 13.sp
                        )
                        Text(
                            text = "运行于独立进程 `:guet_courses`，与本科教务 Cookie 物理隔离。",
                            color = palette.textSecondary,
                            fontSize = 12.sp
                        )
                    }
                }
            }
            item {
                Surface(
                    color = palette.surface,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { openWebOverlay(GuetServicePortal.COURSES.url) }
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text("打开畅课完整网页端", color = palette.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                        Spacer(Modifier.height(2.dp))
                        Text("支持下载课程 PPT/PDF 课件与上传作业附件", color = palette.textSecondary, fontSize = 12.sp)
                    }
                }
            }
            item {
                Surface(
                    color = palette.surface,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { triggerRollcallCheck() }
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text("检测正在进行的点名", color = palette.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                        Spacer(Modifier.height(2.dp))
                        Text("手动检测雷达/数字/二维码点名并跳转畅课网页手动签到", color = palette.textSecondary, fontSize = 12.sp)
                    }
                }
            }
            item {
                Surface(
                    color = palette.surface,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { refreshDashboard() }
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text("立即同步全部数据", color = palette.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                        Spacer(Modifier.height(2.dp))
                        Text("重新拉取最近访问、待办事项、课程与动态", color = palette.textSecondary, fontSize = 12.sp)
                    }
                }
            }
            item {
                OutlinedButton(
                    onClick = { showLogoutConfirm = true },
                    border = BorderStroke(1.dp, palette.danger),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = palette.danger),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("安全退出畅课账号")
                }
            }
        }
    }

    @Composable
    private fun RollcallRadarDialog(palette: TronPalette) {
        AlertDialog(
            onDismissRequest = { showRadarDialog = false },
            containerColor = palette.surface,
            title = { Text("点名雷达", color = palette.textPrimary) },
            text = {
                when {
                    radarChecking -> {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            CircularProgressIndicator(modifier = Modifier.size(22.dp), color = palette.accent)
                            Text("正在检测当前是否有进行中的点名…", color = palette.textSecondary)
                        }
                    }
                    radarResultList.isEmpty() -> {
                        Text("当前没有进行中的点名。老师发起二维码、数字或雷达点名后，点击此按钮即可直达签到。", color = palette.textSecondary)
                    }
                    else -> {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            radarResultList.forEach { rc ->
                                Surface(
                                    color = palette.surfaceAlt,
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            showRadarDialog = false
                                            openWebOverlay(GuetCoursesParser.courseUrl(rc.courseId))
                                        }
                                ) {
                                    Column(modifier = Modifier.padding(12.dp)) {
                                        Text(
                                            text = rc.courseTitle.ifBlank { "课程 #${rc.courseId}" },
                                            color = palette.textPrimary,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        Text(
                                            text = "${GuetCoursesParser.rollcallTypeLabel(rc.type, rc.isRadar, rc.isNumber)} · 点击前往手动签到",
                                            color = palette.accent,
                                            fontSize = 12.sp
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showRadarDialog = false }) {
                    Text("关闭", color = palette.accent)
                }
            }
        )
    }

    @Composable
    private fun CourseDetailView(palette: TronPalette, course: GuetCourseItem) {
        when {
            courseDetailLoading -> LoadingView(palette, "正在读取《${course.name}》作业、公告与点名…")
            courseDetailError != null -> ErrorView(palette, courseDetailError ?: "课程详情加载失败")
            else -> {
                val detail = courseDetail ?: GuetCourseDetail(emptyList(), emptyList(), emptyList())
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    item {
                        Text("课程作业（${detail.homeworks.size}）", color = palette.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    }
                    if (detail.homeworks.isEmpty()) {
                        item { Text("暂无作业", color = palette.textSecondary, fontSize = 13.sp) }
                    } else {
                        items(detail.homeworks, key = { "hw_${it.id}" }) { hw ->
                            Surface(
                                color = palette.surface,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { openWebOverlay(GuetCoursesParser.homeworkUrl(course.id, hw.id)) }
                            ) {
                                Column(modifier = Modifier.padding(14.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(hw.title, color = palette.textPrimary, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                                        Text(
                                            text = if (hw.submitted) "已提交(${hw.submitCount})" else "未提交",
                                            fontSize = 12.sp,
                                            color = if (hw.submitted) palette.accent else palette.danger
                                        )
                                    }
                                    val deadline = GuetCoursesParser.formatUtcToFullBeijing(hw.deadlineIso)
                                    if (deadline.isNotBlank()) {
                                        Spacer(Modifier.height(4.dp))
                                        Text("截止：$deadline", color = palette.textSecondary, fontSize = 12.sp)
                                    }
                                    if (hw.descriptionPlain.isNotBlank()) {
                                        Spacer(Modifier.height(4.dp))
                                        Text(hw.descriptionPlain, color = palette.textSecondary, fontSize = 13.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                            }
                        }
                    }

                    item {
                        Spacer(Modifier.height(6.dp))
                        Text("课程公告（${detail.bulletins.size}）", color = palette.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    }
                    if (detail.bulletins.isEmpty()) {
                        item { Text("暂无公告", color = palette.textSecondary, fontSize = 13.sp) }
                    } else {
                        items(detail.bulletins, key = { "bl_${it.id}" }) { bl ->
                            Surface(color = palette.surface, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                                Column(modifier = Modifier.padding(14.dp)) {
                                    Text(bl.title, color = palette.textPrimary, fontWeight = FontWeight.SemiBold)
                                    if (bl.contentPlain.isNotBlank()) {
                                        Spacer(Modifier.height(4.dp))
                                        Text(bl.contentPlain, color = palette.textSecondary, fontSize = 13.sp)
                                    }
                                }
                            }
                        }
                    }

                    item {
                        Spacer(Modifier.height(6.dp))
                        Text("点名记录（${detail.rollcalls.size}）", color = palette.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    }
                    if (detail.rollcalls.isEmpty()) {
                        item { Text("暂无点名记录", color = palette.textSecondary, fontSize = 13.sp) }
                    } else {
                        items(detail.rollcalls, key = { "rc_${it.id}" }) { rc ->
                            Surface(color = palette.surface, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(14.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = GuetCoursesParser.rollcallTypeLabel(rc.type, rc.isRadar, rc.isNumber),
                                            color = palette.textPrimary,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        val time = GuetCoursesParser.formatUtcToFullBeijing(rc.rollcallTimeIso)
                                        Text(
                                            text = if (time.isNotBlank()) "$time · ${rc.title}" else rc.title,
                                            color = palette.textSecondary,
                                            fontSize = 12.sp
                                        )
                                    }
                                    Text(
                                        text = if (rc.status == "finished") "已结束" else rc.status,
                                        color = palette.textSecondary,
                                        fontSize = 12.sp
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun LoadingView(palette: TronPalette, message: String, modifier: Modifier = Modifier) {
        Column(
            modifier = modifier
                .fillMaxSize()
                .padding(24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            CircularProgressIndicator(color = palette.accent)
            Spacer(Modifier.height(16.dp))
            Text(message, color = palette.textSecondary, fontSize = 14.sp)
        }
    }

    @Composable
    private fun ErrorView(palette: TronPalette, message: String, modifier: Modifier = Modifier) {
        Column(
            modifier = modifier
                .fillMaxSize()
                .padding(24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text("畅课加载失败", color = palette.textPrimary, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(8.dp))
            Text(message, color = palette.textSecondary, fontSize = 13.sp)
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(
                    onClick = { refreshDashboard() },
                    colors = ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = Color.White)
                ) { Text("重试") }
                OutlinedButton(
                    onClick = { uiState = UiState.NeedLogin("请在下方网页重新登录畅课") },
                    border = BorderStroke(1.dp, palette.divider)
                ) { Text("打开登录页", color = palette.textPrimary) }
            }
        }
    }

    @Composable
    private fun LoginWebViewScreen(palette: TronPalette, hint: String, modifier: Modifier = Modifier) {
        Column(modifier = modifier.fillMaxSize()) {
            Surface(color = palette.surfaceAlt, modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = "$hint（独立进程隔离，登录完成自动切回手机端首页）",
                    color = palette.textSecondary,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                )
            }
            CoursesIsolatedWebView(
                initialUrl = GuetServicePortal.COURSES.url,
                enableTransfers = false,
                onCoursesLoggedIn = { refreshDashboard() },
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            )
        }
    }

    @Composable
    private fun EmptyStateBox(palette: TronPalette, title: String, subtitle: String) {
        Surface(color = palette.surface, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(title, color = palette.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(6.dp))
                Text(subtitle, color = palette.textSecondary, fontSize = 12.sp)
            }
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
                            if (onCoursesLoggedIn != null && !autoTriggered && url != null &&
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
        destroyed = true
        loadGeneration.incrementAndGet()
        detailGeneration.incrementAndGet()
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

@Composable
private fun TronTheme(palette: TronPalette, content: @Composable () -> Unit) {
    val isDark = palette == DarkTronPalette
    val scheme = if (isDark) {
        darkColorScheme(
            primary = palette.accent,
            background = palette.bg,
            surface = palette.surface,
            onPrimary = Color.White,
            onBackground = palette.textPrimary,
            onSurface = palette.textPrimary
        )
    } else {
        lightColorScheme(
            primary = palette.accent,
            background = palette.bg,
            surface = palette.surface,
            onPrimary = Color.White,
            onBackground = palette.textPrimary,
            onSurface = palette.textPrimary
        )
    }
    MaterialTheme(colorScheme = scheme, content = content)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun UnsupportedCoursesScreen(palette: TronPalette, onBack: () -> Unit) {
    Scaffold(
        containerColor = palette.bg,
        topBar = {
            TopAppBar(
                title = { Text("桂电畅课", color = palette.textPrimary) },
                navigationIcon = { TextButton(onClick = onBack) { Text("返回", color = palette.accent) } }
            )
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(24.dp),
            contentAlignment = Alignment.Center
        ) {
            Text("当前系统版本低于 Android 9，无法建立隔离畅课浏览器进程。", color = palette.textSecondary)
        }
    }
}
