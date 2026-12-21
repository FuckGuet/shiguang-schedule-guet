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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.xingheyuzhuan.shiguangschedule.data.guet.GuetCourseDetail
import com.xingheyuzhuan.shiguangschedule.data.guet.GuetCourseItem
import com.xingheyuzhuan.shiguangschedule.data.guet.GuetCourseRollcall
import com.xingheyuzhuan.shiguangschedule.data.guet.GuetCourseTodo
import com.xingheyuzhuan.shiguangschedule.data.guet.GuetCoursesClient
import com.xingheyuzhuan.shiguangschedule.data.guet.GuetCoursesDashboard
import com.xingheyuzhuan.shiguangschedule.data.guet.GuetCoursesParser
import com.xingheyuzhuan.shiguangschedule.data.guet.GuetCoursesResponse
import com.xingheyuzhuan.shiguangschedule.data.guet.GuetDeadlineUrgency
import com.xingheyuzhuan.shiguangschedule.data.guet.GuetPortalPolicy
import com.xingheyuzhuan.shiguangschedule.data.guet.GuetServicePortal
import java.io.ByteArrayInputStream
import java.net.URI
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

/**
 * 畅课（TronClass）独立进程原生中心 + 增强隔离 WebView。
 * 运行于 `:guet_courses` 进程，与本科教务 Cookie 物理隔离，支持安全独立登出。
 */
class GuetCoursesActivity : ComponentActivity() {
    private sealed interface UiState {
        data class Checking(val message: String) : UiState
        data class NeedLogin(val hint: String) : UiState
        data class NativeDashboard(val dashboard: GuetCoursesDashboard) : UiState
        data class Error(val message: String) : UiState
    }

    private var uiState by mutableStateOf<UiState>(UiState.Checking("正在检查畅课登录状态…"))
    private var selectedTab by mutableIntStateOf(0)
    private var webTargetUrl by mutableStateOf(GuetServicePortal.COURSES.url)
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
                CoursesTheme {
                    UnsupportedCoursesScreen(onBack = { finish() })
                }
            }
            return
        }

        setContent {
            CoursesTheme {
                BackHandler {
                    when {
                        selectedCourse != null -> {
                            selectedCourse = null
                            courseDetail = null
                            courseDetailError = null
                        }
                        uiState is UiState.NativeDashboard && selectedTab == 3 && activeWebView?.canGoBack() == true -> {
                            activeWebView?.goBack()
                        }
                        uiState is UiState.NeedLogin && activeWebView?.canGoBack() == true -> {
                            activeWebView?.goBack()
                        }
                        else -> finish()
                    }
                }

                CoursesRootScreen()
            }
        }

        refreshDashboard()
    }

    private fun currentCookie(): String =
        runCatching { CookieManager.getInstance().getCookie(GuetCoursesClient.BASE).orEmpty() }.getOrDefault("")

    private fun refreshDashboard() {
        val gen = loadGeneration.incrementAndGet()
        uiState = UiState.Checking("正在读取畅课待办与课程…")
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

            val radarRes = GuetCoursesClient.fetchRadarRollcalls(cookie)
            val todos = (todosRes as GuetCoursesResponse.Success).data
            val courses = (coursesRes as? GuetCoursesResponse.Success)?.data.orEmpty()
            val radar = (radarRes as? GuetCoursesResponse.Success)?.data.orEmpty()

            runOnUiThread {
                if (!destroyed && gen == loadGeneration.get()) {
                    uiState = UiState.NativeDashboard(
                        GuetCoursesDashboard(
                            todos = todos,
                            courses = courses,
                            radarRollcalls = radar
                        )
                    )
                }
            }
        }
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

    private fun openInWebTab(url: String) {
        selectedCourse = null
        webTargetUrl = url
        selectedTab = 3
        activeWebView?.loadUrl(url)
    }

    private fun logoutCourses() {
        loadGeneration.incrementAndGet()
        detailGeneration.incrementAndGet()
        selectedCourse = null
        courseDetail = null
        selectedTab = 0
        webTargetUrl = GuetServicePortal.COURSES.url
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
    private fun CoursesRootScreen() {
        val state = uiState
        val currentCourse = selectedCourse

        if (showLogoutConfirm) {
            AlertDialog(
                onDismissRequest = { showLogoutConfirm = false },
                title = { Text("退出畅课账号") },
                text = { Text("仅清除独立畅课进程内的登录会话与网页缓存，不影响本科教务登录和本地课表。确认退出？") },
                confirmButton = {
                    TextButton(onClick = {
                        showLogoutConfirm = false
                        logoutCourses()
                    }) { Text("确认退出") }
                },
                dismissButton = {
                    TextButton(onClick = { showLogoutConfirm = false }) { Text("取消") }
                }
            )
        }

        Scaffold(
            topBar = {
                TopAppBar(
                    title = {
                        Text(
                            text = currentCourse?.name ?: "桂电畅课",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    navigationIcon = {
                        TextButton(onClick = {
                            if (currentCourse != null) {
                                selectedCourse = null
                                courseDetail = null
                                courseDetailError = null
                            } else {
                                finish()
                            }
                        }) {
                            Text("返回")
                        }
                    },
                    actions = {
                        if (currentCourse != null) {
                            TextButton(onClick = { openInWebTab(GuetCoursesParser.courseUrl(currentCourse.id)) }) {
                                Text("网页打开")
                            }
                        } else if (state is UiState.NativeDashboard) {
                            TextButton(onClick = { refreshDashboard() }) { Text("刷新") }
                            TextButton(onClick = { showLogoutConfirm = true }) { Text("退出") }
                        } else if (state is UiState.NeedLogin) {
                            TextButton(onClick = { refreshDashboard() }) { Text("我已登录") }
                        }
                    }
                )
            }
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                when {
                    currentCourse != null -> CourseDetailView(currentCourse)
                    state is UiState.Checking -> LoadingView(state.message)
                    state is UiState.NeedLogin -> LoginWebViewScreen(state.hint)
                    state is UiState.Error -> ErrorView(state.message)
                    state is UiState.NativeDashboard -> DashboardView(state.dashboard)
                }
            }
        }
    }

    @Composable
    private fun LoadingView(message: String) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            CircularProgressIndicator()
            Spacer(Modifier.height(16.dp))
            Text(message, style = MaterialTheme.typography.bodyMedium)
        }
    }

    @Composable
    private fun ErrorView(message: String) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text("畅课加载失败", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(8.dp))
            Text(message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(onClick = { refreshDashboard() }) { Text("重试") }
                OutlinedButton(onClick = {
                    uiState = UiState.NeedLogin("请在下方网页重新登录畅课")
                }) { Text("打开登录页") }
            }
        }
    }

    @Composable
    private fun LoginWebViewScreen(hint: String) {
        Column(modifier = Modifier.fillMaxSize()) {
            Surface(
                color = MaterialTheme.colorScheme.secondaryContainer,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "$hint（与教务 Cookie 物理隔离，登录完成会自动切换原生视图）",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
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
    private fun DashboardView(dashboard: GuetCoursesDashboard) {
        val tabs = listOf("待办 DDL", "我的课程", "点名雷达", "网页端")
        Column(modifier = Modifier.fillMaxSize()) {
            TabRow(selectedTabIndex = selectedTab) {
                tabs.forEachIndexed { index, title ->
                    val badgeText = when (index) {
                        0 -> if (dashboard.todos.isNotEmpty()) "$title (${dashboard.todos.size})" else title
                        2 -> if (dashboard.radarRollcalls.isNotEmpty()) "$title (${dashboard.radarRollcalls.size})" else title
                        else -> title
                    }
                    Tab(
                        selected = selectedTab == index,
                        onClick = { selectedTab = index },
                        text = { Text(badgeText, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    )
                }
            }
            when (selectedTab) {
                0 -> TodosTab(dashboard.todos)
                1 -> CoursesTab(dashboard.courses)
                2 -> RadarTab(dashboard.radarRollcalls)
                else -> CoursesIsolatedWebView(
                    initialUrl = webTargetUrl,
                    enableTransfers = true,
                    onCoursesLoggedIn = null,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                )
            }
        }
    }

    @Composable
    private fun TodosTab(todos: List<GuetCourseTodo>) {
        if (todos.isEmpty()) {
            EmptyStateBox("当前没有待办作业或测验", "点击右上角「刷新」可重新同步畅课待办")
            return
        }
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            items(todos, key = { it.id }) { todo ->
                val (remainLabel, urgency) = GuetCoursesParser.deadlineSummary(todo.endTimeIso)
                val beijingTime = GuetCoursesParser.formatUtcToBeijing(todo.endTimeIso)
                val badgeBg = when (urgency) {
                    GuetDeadlineUrgency.OVERDUE, GuetDeadlineUrgency.URGENT_24H -> MaterialTheme.colorScheme.errorContainer
                    GuetDeadlineUrgency.SOON_72H -> MaterialTheme.colorScheme.tertiaryContainer
                    else -> MaterialTheme.colorScheme.secondaryContainer
                }
                val badgeFg = when (urgency) {
                    GuetDeadlineUrgency.OVERDUE, GuetDeadlineUrgency.URGENT_24H -> MaterialTheme.colorScheme.onErrorContainer
                    GuetDeadlineUrgency.SOON_72H -> MaterialTheme.colorScheme.onTertiaryContainer
                    else -> MaterialTheme.colorScheme.onSecondaryContainer
                }
                ElevatedCard(
                    onClick = { openInWebTab(GuetCoursesParser.homeworkUrl(todo.courseId, todo.id)) },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = todo.courseName.ifBlank { "课程 #${todo.courseId}" },
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.weight(1f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Surface(color = badgeBg, shape = RoundedCornerShape(8.dp)) {
                                Text(
                                    text = remainLabel,
                                    color = badgeFg,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Medium,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(todo.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = if (beijingTime.isNotBlank()) "截止时间（北京时间）：$beijingTime · 点击前往提交" else "点击前往畅课查看",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }

    @Composable
    private fun CoursesTab(courses: List<GuetCourseItem>) {
        if (courses.isEmpty()) {
            EmptyStateBox("暂无本学期在修课程", "可切换至「网页端」查看全部历史课程")
            return
        }
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            items(courses, key = { it.id }) { course ->
                ElevatedCard(
                    onClick = { openCourseDetail(course) },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(course.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.height(4.dp))
                        val meta = buildList {
                            if (course.courseCode.isNotBlank()) add("课号 ${course.courseCode}")
                            if (course.instructors.isNotEmpty()) add(course.instructors.joinToString("、"))
                        }.joinToString(" · ")
                        if (meta.isNotBlank()) {
                            Text(meta, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        val completeness = course.studyCompleteness
                        if (completeness != null) {
                            Spacer(Modifier.height(10.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text("学习进度", style = MaterialTheme.typography.labelSmall)
                                Text("${completeness.toInt()}%", style = MaterialTheme.typography.labelSmall)
                            }
                            Spacer(Modifier.height(4.dp))
                            LinearProgressIndicator(
                                progress = { (completeness / 100.0).toFloat().coerceIn(0f, 1f) },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun RadarTab(rollcalls: List<GuetCourseRollcall>) {
        if (rollcalls.isEmpty()) {
            EmptyStateBox(
                "当前没有进行中的点名",
                "老师发起雷达/数字/二维码点名时，点击右上角「刷新」可在此检测并跳转畅课网页手动签到（不自动代签）"
            )
            return
        }
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            items(rollcalls, key = { it.id }) { item ->
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(
                            text = item.courseTitle.ifBlank { "课程 #${item.courseId}" },
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "${GuetCoursesParser.rollcallTypeLabel(item.type, item.isRadar, item.isNumber)} · ${item.title}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                        Spacer(Modifier.height(10.dp))
                        Button(onClick = { openInWebTab(GuetCoursesParser.courseUrl(item.courseId)) }) {
                            Text("前往畅课手动签到")
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun CourseDetailView(course: GuetCourseItem) {
        when {
            courseDetailLoading -> LoadingView("正在读取《${course.name}》作业、公告与点名…")
            courseDetailError != null -> ErrorView(courseDetailError ?: "课程详情加载失败")
            else -> {
                val detail = courseDetail ?: GuetCourseDetail(emptyList(), emptyList(), emptyList())
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    item {
                        Text("课程作业（${detail.homeworks.size}）", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    }
                    if (detail.homeworks.isEmpty()) {
                        item { Text("暂无作业", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    } else {
                        items(detail.homeworks, key = { "hw_${it.id}" }) { hw ->
                            ElevatedCard(
                                onClick = { openInWebTab(GuetCoursesParser.homeworkUrl(course.id, hw.id)) },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(14.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(
                                            hw.title,
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            modifier = Modifier.weight(1f)
                                        )
                                        Text(
                                            text = if (hw.submitted) "已提交(${hw.submitCount})" else "未提交",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (hw.submitted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                                        )
                                    }
                                    val deadline = GuetCoursesParser.formatUtcToBeijing(hw.deadlineIso)
                                    if (deadline.isNotBlank()) {
                                        Spacer(Modifier.height(4.dp))
                                        Text("截止：$deadline", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    if (hw.descriptionPlain.isNotBlank()) {
                                        Spacer(Modifier.height(4.dp))
                                        Text(
                                            hw.descriptionPlain,
                                            style = MaterialTheme.typography.bodySmall,
                                            maxLines = 3,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }
                    }

                    item {
                        Spacer(Modifier.height(6.dp))
                        Text("课程公告（${detail.bulletins.size}）", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    }
                    if (detail.bulletins.isEmpty()) {
                        item { Text("暂无公告", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    } else {
                        items(detail.bulletins, key = { "bl_${it.id}" }) { bl ->
                            Card(modifier = Modifier.fillMaxWidth()) {
                                Column(modifier = Modifier.padding(14.dp)) {
                                    Text(bl.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                    if (bl.contentPlain.isNotBlank()) {
                                        Spacer(Modifier.height(4.dp))
                                        Text(bl.contentPlain, style = MaterialTheme.typography.bodySmall)
                                    }
                                }
                            }
                        }
                    }

                    item {
                        Spacer(Modifier.height(6.dp))
                        Text("点名记录（${detail.rollcalls.size}）", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    }
                    if (detail.rollcalls.isEmpty()) {
                        item { Text("暂无点名记录", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    } else {
                        items(detail.rollcalls, key = { "rc_${it.id}" }) { rc ->
                            Card(modifier = Modifier.fillMaxWidth()) {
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
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        val time = GuetCoursesParser.formatUtcToBeijing(rc.rollcallTimeIso)
                                        Text(
                                            text = if (time.isNotBlank()) "$time · ${rc.title}" else rc.title,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Text(
                                        text = if (rc.status == "finished") "已结束" else rc.status,
                                        style = MaterialTheme.typography.labelSmall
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
    private fun EmptyStateBox(title: String, subtitle: String) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(8.dp))
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
                            Toast.makeText(context, "登录完成后可在「网页端」下载课件", Toast.LENGTH_SHORT).show()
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
            },
            update = { view ->
                if (enableTransfers && view.url != initialUrl && initialUrl.startsWith("https://courses.guet.edu.cn/")) {
                    // Only reload when caller explicitly switched webTargetUrl
                    if (view.tag != initialUrl) {
                        view.tag = initialUrl
                        view.loadUrl(initialUrl)
                    }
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
private fun CoursesTheme(content: @Composable () -> Unit) {
    val darkTheme = isSystemInDarkTheme()
    val context = LocalContext.current
    val colorScheme = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> darkColorScheme(primary = Color(0xFF8FB4FF))
        else -> lightColorScheme(primary = Color(0xFF2B59C3))
    }
    MaterialTheme(colorScheme = colorScheme, content = content)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun UnsupportedCoursesScreen(onBack: () -> Unit) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("桂电畅课") },
                navigationIcon = { TextButton(onClick = onBack) { Text("返回") } }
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
            Text("当前系统版本低于 Android 9，无法建立隔离畅课浏览器进程。")
        }
    }
}
