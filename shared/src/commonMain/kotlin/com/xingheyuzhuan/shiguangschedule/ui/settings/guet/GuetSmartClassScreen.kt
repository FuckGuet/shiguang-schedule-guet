package com.xingheyuzhuan.shiguangschedule.ui.settings.guet

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.xingheyuzhuan.shiguangschedule.data.guet.GuetSmartClassAsrSegment
import com.xingheyuzhuan.shiguangschedule.data.guet.GuetSmartClassCamera
import com.xingheyuzhuan.shiguangschedule.data.guet.GuetSmartClassCourse
import com.xingheyuzhuan.shiguangschedule.data.guet.GuetSmartClassDetailResult
import com.xingheyuzhuan.shiguangschedule.data.guet.GuetSmartClassParser
import com.xingheyuzhuan.shiguangschedule.data.guet.GuetSmartClassPlayerController
import com.xingheyuzhuan.shiguangschedule.data.guet.GuetSmartClassPlayerSlotRegistry
import com.xingheyuzhuan.shiguangschedule.data.guet.GuetSmartClassPptSlide
import com.xingheyuzhuan.shiguangschedule.data.guet.GuetSmartClassService
import com.xingheyuzhuan.shiguangschedule.data.guet.GuetSmartClassServiceRegistry
import com.xingheyuzhuan.shiguangschedule.data.guet.GuetSmartClassState
import com.xingheyuzhuan.shiguangschedule.data.guet.GuetSmartClassTab
import com.xingheyuzhuan.shiguangschedule.ui.components.LocalScaffoldPadding
import com.xingheyuzhuan.shiguangschedule.ui.components.PlatformBackHandler
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.vectorResource
import shiguangschedule.shared.generated.resources.Res
import shiguangschedule.shared.generated.resources.arrow_back_24px

/**
 * 桂电智慧课堂原生界面（不含教室点播/电视墙）：
 * - 我的课程 / 全校今日 / 历史回放
 * - 课堂详情：Media3 多机位播放 + AI 语音识别全文（点击跳进度 / 分享 TXT）+ 课件 PPT 网格与大图灯箱
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GuetSmartClassScreen(onBack: () -> Unit) {
    val service = remember { GuetSmartClassServiceRegistry.service }
    val scope = rememberCoroutineScope()
    val scaffoldPadding = LocalScaffoldPadding.current

    if (service == null) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text("智慧课堂") },
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(vectorResource(Res.drawable.arrow_back_24px), contentDescription = "返回")
                        }
                    }
                )
            }
        ) { padding ->
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                Text("当前平台未提供智慧课堂原生服务", style = MaterialTheme.typography.bodyMedium)
            }
        }
        return
    }

    var selectedCourse by remember { mutableStateOf<GuetSmartClassCourse?>(null) }
    var tabIndex by rememberSaveable { mutableIntStateOf(0) }
    val currentTab = GuetSmartClassTab.entries[tabIndex]
    val today = remember { service.today() }
    var date by rememberSaveable { mutableStateOf(today) }
    var search by rememberSaveable { mutableStateOf("") }
    var historyStateFilter by rememberSaveable { mutableStateOf("ALL") }

    var loading by remember { mutableStateOf(false) }
    var courses by remember { mutableStateOf<List<GuetSmartClassCourse>>(emptyList()) }
    var message by remember { mutableStateOf("") }

    var authChallenge by remember { mutableStateOf<GuetNativeAuthChallenge?>(null) }
    var authBusy by remember { mutableStateOf(false) }
    var authError by remember { mutableStateOf("") }
    var pendingReloadAfterAuth by remember { mutableStateOf<(() -> Unit)?>(null) }

    fun loadList(targetTab: GuetSmartClassTab = currentTab, targetDate: String = date) {
        if (loading) return
        loading = true
        message = ""
        scope.launch {
            try {
                val res = when (targetTab) {
                    GuetSmartClassTab.MY_COURSES -> service.loadMyCourses(targetDate)
                    GuetSmartClassTab.ALL_TODAY,
                    GuetSmartClassTab.HISTORY -> service.loadAllCourses(targetDate)
                }
                if (res.ok) {
                    courses = res.courses
                    message = if (res.courses.isEmpty()) "当天暂无智慧课堂课程" else ""
                } else {
                    courses = emptyList()
                    message = res.message.ifBlank { "加载失败，请稍后重试" }
                    if (res.needAuth && res.authChallenge != null) {
                        authError = ""
                        pendingReloadAfterAuth = { loadList(targetTab, targetDate) }
                        authChallenge = res.authChallenge
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                message = "加载失败：${e.message ?: "未知错误"}"
            } finally {
                loading = false
            }
        }
    }

    LaunchedEffect(tabIndex, date) {
        if (selectedCourse == null) {
            loadList(GuetSmartClassTab.entries[tabIndex], date)
        }
    }

    authChallenge?.let { challenge ->
        GuetNativeAuthDialog(
            title = "智慧课堂 · 统一身份认证",
            challenge = challenge,
            busy = authBusy,
            error = authError,
            onDismiss = {
                authChallenge = null
                authError = ""
                pendingReloadAfterAuth = null
            },
            onSubmitCredentials = { user, pass, save ->
                if (authBusy) return@GuetNativeAuthDialog
                authBusy = true
                authError = ""
                scope.launch {
                    try {
                        val res = service.loginNative(user, pass, save)
                        if (res.ok) {
                            val next = pendingReloadAfterAuth
                            authChallenge = null
                            pendingReloadAfterAuth = null
                            next?.invoke()
                        } else {
                            authError = res.message
                            if (res.authChallenge != null) authChallenge = res.authChallenge
                        }
                    } finally {
                        authBusy = false
                    }
                }
            },
            onRefreshCaptcha = { sid ->
                if (authBusy) return@GuetNativeAuthDialog
                authBusy = true
                authError = ""
                scope.launch {
                    try {
                        val refreshed = service.refreshAuthCaptcha(sid)
                        if (refreshed != null) authChallenge = refreshed else authError = "刷新验证码失败"
                    } finally {
                        authBusy = false
                    }
                }
            },
            onSubmitCaptcha = { sid, code ->
                if (authBusy) return@GuetNativeAuthDialog
                authBusy = true
                authError = ""
                scope.launch {
                    try {
                        val res = service.submitAuthCaptcha(sid, code)
                        if (res.ok) {
                            val next = pendingReloadAfterAuth
                            authChallenge = null
                            pendingReloadAfterAuth = null
                            next?.invoke()
                        } else {
                            authError = res.message
                            if (res.authChallenge != null) authChallenge = res.authChallenge
                        }
                    } finally {
                        authBusy = false
                    }
                }
            },
            onSendDynamicCode = { sid ->
                if (authBusy) return@GuetNativeAuthDialog
                authBusy = true
                authError = ""
                scope.launch {
                    try {
                        val updated = service.sendAuthDynamicCode(sid)
                        if (updated != null) authChallenge = updated else authError = "发送动态码失败"
                    } finally {
                        authBusy = false
                    }
                }
            },
            onSubmitDynamicCode = { sid, code ->
                if (authBusy) return@GuetNativeAuthDialog
                authBusy = true
                authError = ""
                scope.launch {
                    try {
                        val res = service.submitAuthDynamicCode(sid, code)
                        if (res.ok) {
                            val next = pendingReloadAfterAuth
                            authChallenge = null
                            pendingReloadAfterAuth = null
                            next?.invoke()
                        } else {
                            authError = res.message
                            if (res.authChallenge != null) authChallenge = res.authChallenge
                        }
                    } finally {
                        authBusy = false
                    }
                }
            }
        )
    }

    selectedCourse?.let { course ->
        GuetSmartClassDetailView(
            course = course,
            service = service,
            onBack = { selectedCourse = null },
            onRequireAuth = { ch, retry ->
                authError = ""
                pendingReloadAfterAuth = retry
                authChallenge = ch
            }
        )
        return
    }

    val filtered = remember(courses, search, currentTab, historyStateFilter) {
        val kw = search.trim()
        courses.filter { c ->
            val stateMatch = if (currentTab == GuetSmartClassTab.HISTORY && historyStateFilter != "ALL") {
                c.state.name == historyStateFilter
            } else {
                true
            }
            val kwMatch = kw.isEmpty() ||
                c.title.contains(kw, ignoreCase = true) ||
                c.teacher.contains(kw, ignoreCase = true) ||
                c.room.contains(kw, ignoreCase = true) ||
                c.college.contains(kw, ignoreCase = true)
            stateMatch && kwMatch
        }
    }

    val bottomClearance = maxOf(scaffoldPadding.calculateBottomPadding(), 88.dp) + 24.dp

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("智慧课堂") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(vectorResource(Res.drawable.arrow_back_24px), contentDescription = "返回")
                    }
                },
                actions = {
                    TextButton(
                        onClick = { loadList() },
                        enabled = !loading
                    ) { Text("刷新") }
                    TextButton(
                        onClick = {
                            scope.launch {
                                service.clearSession()
                                courses = emptyList()
                                message = "已清除智慧课堂会话，点击刷新将重新鉴权"
                            }
                        },
                        enabled = !loading
                    ) { Text("重登") }
                }
            )
        }
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            PrimaryTabRow(selectedTabIndex = tabIndex) {
                GuetSmartClassTab.entries.forEachIndexed { index, tab ->
                    Tab(
                        selected = tabIndex == index,
                        onClick = {
                            tabIndex = index
                            if (tab == GuetSmartClassTab.HISTORY && date == today) {
                                date = service.shiftDate(today, -1)
                            } else if (tab != GuetSmartClassTab.HISTORY && date != today) {
                                date = today
                            }
                        },
                        text = {
                            Text(
                                text = tab.title,
                                maxLines = 1,
                                fontWeight = if (tabIndex == index) FontWeight.SemiBold else FontWeight.Normal
                            )
                        }
                    )
                }
            }

            // 日期切换条
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                OutlinedButton(
                    onClick = { date = service.shiftDate(date, -1) },
                    enabled = !loading
                ) { Text("前一天") }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = date,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    if (date != today) {
                        Text(
                            text = "回到今天",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.clickable { date = today }
                        )
                    }
                }
                OutlinedButton(
                    onClick = { date = service.shiftDate(date, 1) },
                    enabled = !loading
                ) { Text("后一天") }
            }

            // 搜索框
            OutlinedTextField(
                value = search,
                onValueChange = { search = it },
                placeholder = { Text("搜索课程名 / 教师 / 教室 / 学院") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
            )

            // 历史回放状态筛选
            if (currentTab == GuetSmartClassTab.HISTORY) {
                LazyRow(
                    modifier = Modifier.fillMaxWidth(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val options = listOf(
                        "ALL" to "全部",
                        GuetSmartClassState.READY.name to "可回放",
                        GuetSmartClassState.LIVE.name to "直播中",
                        GuetSmartClassState.GENERATING.name to "回放生成中"
                    )
                    items(options) { (key, label) ->
                        FilterChip(
                            selected = historyStateFilter == key,
                            onClick = { historyStateFilter = key },
                            label = { Text(label) }
                        )
                    }
                }
            } else {
                Spacer(Modifier.height(8.dp))
            }

            if (loading) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
            }

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = bottomClearance),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (message.isNotBlank()) {
                    item {
                        ElevatedCard(Modifier.fillMaxWidth()) {
                            Column(
                                Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(message, style = MaterialTheme.typography.bodyMedium)
                                TextButton(onClick = { loadList() }) { Text("重新加载") }
                            }
                        }
                    }
                }

                if (!loading && message.isBlank() && filtered.isEmpty()) {
                    item {
                        OutlinedCard(Modifier.fillMaxWidth()) {
                            Text(
                                text = if (search.isNotBlank()) "没有匹配「$search」的课程" else "暂无符合条件的课程",
                                modifier = Modifier.padding(16.dp),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                items(filtered, key = { "${it.courseId}-${it.subId}-${it.quantum}" }) { course ->
                    SmartClassCourseCard(
                        course = course,
                        onClick = { selectedCourse = course }
                    )
                }
            }
        }
    }
}

@Composable
private fun SmartClassCourseCard(
    course: GuetSmartClassCourse,
    onClick: () -> Unit
) {
    val (badgeBg, badgeFg) = when (course.state) {
        GuetSmartClassState.LIVE -> Color(0xFF1B5E20) to Color(0xFFE8F5E9)
        GuetSmartClassState.READY -> MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.onPrimaryContainer
        GuetSmartClassState.GENERATING -> Color(0xFF6D4C00) to Color(0xFFFFF8E1)
        GuetSmartClassState.UPCOMING -> MaterialTheme.colorScheme.surfaceVariant to MaterialTheme.colorScheme.onSurfaceVariant
        GuetSmartClassState.ENDED -> MaterialTheme.colorScheme.surfaceVariant to MaterialTheme.colorScheme.onSurfaceVariant
    }
    ElevatedCard(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(14.dp)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = course.title.ifBlank { "未命名课程" },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(8.dp))
                Surface(color = badgeBg, shape = RoundedCornerShape(999.dp)) {
                    Text(
                        text = course.statusLabel.ifBlank { course.state.label },
                        color = badgeFg,
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }
            val meta = listOfNotNull(
                course.teacher.takeIf { it.isNotBlank() }?.let { "主讲：$it" },
                course.room.takeIf { it.isNotBlank() }?.let { "教室：$it" },
                course.quantumTime.takeIf { it.isNotBlank() }
            ).joinToString(" · ")
            if (meta.isNotBlank()) {
                Text(
                    text = meta,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (course.college.isNotBlank() || course.quantum.isNotBlank()) {
                Text(
                    text = listOf(course.quantum, course.college).filter { it.isNotBlank() }.joinToString(" · "),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun GuetSmartClassDetailView(
    course: GuetSmartClassCourse,
    service: GuetSmartClassService,
    onBack: () -> Unit,
    onRequireAuth: (GuetNativeAuthChallenge, () -> Unit) -> Unit
) {
    val scope = rememberCoroutineScope()
    val playerController = remember { GuetSmartClassPlayerController() }

    var detailLoading by remember { mutableStateOf(true) }
    var detail by remember { mutableStateOf<GuetSmartClassDetailResult?>(null) }
    var selectedCameraUrl by remember { mutableStateOf("") }
    var playbackSpeed by remember { mutableFloatStateOf(1.0f) }
    var isFullscreen by remember { mutableStateOf(false) }

    var detailTab by rememberSaveable { mutableIntStateOf(0) } // 0 = AI 字幕, 1 = 课件 PPT
    var asrLoading by remember { mutableStateOf(false) }
    var asrSegments by remember { mutableStateOf<List<GuetSmartClassAsrSegment>>(emptyList()) }
    var asrMessage by remember { mutableStateOf("") }
    var asrSearch by rememberSaveable { mutableStateOf("") }

    var pptLoading by remember { mutableStateOf(false) }
    var pptSlides by remember { mutableStateOf<List<GuetSmartClassPptSlide>>(emptyList()) }
    var pptMessage by remember { mutableStateOf("") }
    var lightboxIndex by remember { mutableStateOf<Int?>(null) }

    fun loadAll() {
        detailLoading = true
        asrLoading = true
        pptLoading = true
        scope.launch {
            try {
                val res = service.loadCourseDetail(course.courseId, course.subId)
                detail = res
                if (res.ok) {
                    val firstValid = res.cameras.firstOrNull { it.available == true } ?: res.cameras.firstOrNull()
                    selectedCameraUrl = firstValid?.url.orEmpty()
                } else if (res.needAuth && res.authChallenge != null) {
                    onRequireAuth(res.authChallenge) { loadAll() }
                }
            } finally {
                detailLoading = false
            }
        }
        scope.launch {
            try {
                val res = service.loadAsr(course.subId)
                if (res.ok) {
                    asrSegments = res.segments
                    asrMessage = if (res.segments.isEmpty()) "该场次暂无平台 AI 语音识别全文" else ""
                } else {
                    asrMessage = res.message
                }
            } finally {
                asrLoading = false
            }
        }
        scope.launch {
            try {
                val res = service.loadPpt(course.courseId, course.subId)
                if (res.ok) {
                    pptSlides = res.slides
                    pptMessage = if (res.slides.isEmpty()) "该场次暂无课件 PPT 截图" else ""
                } else {
                    pptMessage = res.message
                }
            } finally {
                pptLoading = false
            }
        }
    }

    LaunchedEffect(course.courseId, course.subId) {
        loadAll()
    }

    val activeCamera = detail?.cameras?.firstOrNull { it.url == selectedCameraUrl }
    val playerSlot = GuetSmartClassPlayerSlotRegistry.playerSlot

    // 逐级系统返回：PPT 灯箱 -> 全屏播放 -> 课堂详情 -> 智慧课堂列表
    PlatformBackHandler(enabled = true) {
        when {
            lightboxIndex != null -> lightboxIndex = null
            isFullscreen -> isFullscreen = false
            else -> onBack()
        }
    }

    // 独立全屏窗口（彻底覆盖底部导航栏与系统栏）
    if (isFullscreen && selectedCameraUrl.isNotBlank() && playerSlot != null) {
        Dialog(
            onDismissRequest = { isFullscreen = false },
            properties = DialogProperties(
                usePlatformDefaultWidth = false,
                dismissOnBackPress = true,
                dismissOnClickOutside = false
            )
        ) {
            Box(Modifier.fillMaxSize().background(Color.Black)) {
                playerSlot(
                    selectedCameraUrl,
                    activeCamera?.isHls == true || course.state == GuetSmartClassState.LIVE,
                    course.title,
                    playerController,
                    true,
                    { isFullscreen = false },
                    Modifier.fillMaxSize()
                )
            }
        }
        return
    }

    // 课件 PPT 全屏大图灯箱
    lightboxIndex?.let { idx ->
        val slide = pptSlides.getOrNull(idx)
        if (slide != null) {
            PptLightboxDialog(
                slides = pptSlides,
                initialIndex = idx,
                service = service,
                onDismiss = { lightboxIndex = null }
            )
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = course.title.ifBlank { "课堂详情" },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(vectorResource(Res.drawable.arrow_back_24px), contentDescription = "返回")
                    }
                },
                actions = {
                    if (selectedCameraUrl.isNotBlank()) {
                        TextButton(onClick = { service.openExternalPlayer(selectedCameraUrl, course.title) }) {
                            Text("外部播放")
                        }
                    }
                }
            )
        }
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            // 顶部 16:9 播放器区域
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f)
                    .background(Color.Black),
                contentAlignment = Alignment.Center
            ) {
                when {
                    detailLoading -> {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            CircularProgressIndicator(color = Color.White, modifier = Modifier.size(28.dp))
                            Text("正在探测机位流地址…", color = Color.White, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    selectedCameraUrl.isNotBlank() && playerSlot != null -> {
                        playerSlot(
                            selectedCameraUrl,
                            activeCamera?.isHls == true || course.state == GuetSmartClassState.LIVE,
                            course.title,
                            playerController,
                            false,
                            { isFullscreen = true },
                            Modifier.fillMaxSize()
                        )
                    }
                    else -> {
                        val tip = when (detail?.state ?: course.state) {
                            GuetSmartClassState.GENERATING -> "该场次回放正在转码生成中，请稍后再试"
                            GuetSmartClassState.UPCOMING -> "课程尚未开播，暂无可用推流机位"
                            else -> detail?.message?.ifBlank { "当前场次暂无可播放视频流" } ?: "暂无可播放视频流"
                        }
                        Text(tip, color = Color.White.copy(alpha = 0.85f), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }

            // 机位切换 + 倍速栏
            val cameras = detail?.cameras.orEmpty()
            if (cameras.isNotEmpty()) {
                LazyRow(
                    modifier = Modifier.fillMaxWidth(),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(cameras) { cam ->
                        val online = cam.available != false
                        FilterChip(
                            selected = cam.url == selectedCameraUrl,
                            enabled = online,
                            onClick = { selectedCameraUrl = cam.url },
                            label = {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Box(
                                        Modifier
                                            .size(7.dp)
                                            .clip(CircleShape)
                                            .background(if (online) Color(0xFF4CAF50) else Color(0xFF9E9E9E))
                                    )
                                    Text(if (online) cam.label else "${cam.label}(未推流)")
                                }
                            }
                        )
                    }
                }
            }

            // 倍速控制（仅回放或非直播流常用）
            if (selectedCameraUrl.isNotBlank() && activeCamera?.isHls != true) {
                LazyRow(
                    modifier = Modifier.fillMaxWidth(),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    val speeds = listOf(0.75f, 1.0f, 1.25f, 1.5f, 2.0f)
                    items(speeds) { s ->
                        FilterChip(
                            selected = playbackSpeed == s,
                            onClick = {
                                playbackSpeed = s
                                playerController.setPlaybackSpeed(s)
                            },
                            label = { Text("${s}x") }
                        )
                    }
                }
            }

            // 详情下分区 Tab：AI 语音全文 / 课件 PPT
            PrimaryTabRow(selectedTabIndex = detailTab) {
                Tab(
                    selected = detailTab == 0,
                    onClick = { detailTab = 0 },
                    text = { Text("AI 字幕 (${asrSegments.size})") }
                )
                Tab(
                    selected = detailTab == 1,
                    onClick = { detailTab = 1 },
                    text = { Text("课件 PPT (${pptSlides.size})") }
                )
            }

            when (detailTab) {
                0 -> {
                    val filteredSegs = remember(asrSegments, asrSearch) {
                        val kw = asrSearch.trim()
                        if (kw.isEmpty()) asrSegments
                        else asrSegments.filter { it.text.contains(kw, ignoreCase = true) }
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = asrSearch,
                            onValueChange = { asrSearch = it },
                            placeholder = { Text("搜索课堂语音内容") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedButton(
                            enabled = asrSegments.isNotEmpty(),
                            onClick = {
                                val txt = GuetSmartClassParser.formatAsrTxt(course.title, asrSegments, withTimestamps = true)
                                service.shareText("${course.title} - 课堂字幕", txt)
                            }
                        ) { Text("导出") }
                    }
                    if (asrLoading) {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                    }
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        if (!asrLoading && filteredSegs.isEmpty()) {
                            item {
                                Text(
                                    text = asrMessage.ifBlank { "暂无匹配的字幕内容" },
                                    modifier = Modifier.padding(12.dp),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        items(filteredSegs) { seg ->
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        playerController.seekToMs(seg.beginSec * 1000L)
                                    }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalAlignment = Alignment.Top
                                ) {
                                    Text(
                                        text = GuetSmartClassParser.formatSeconds(seg.beginSec),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.primary,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        text = seg.text,
                                        style = MaterialTheme.typography.bodyMedium,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                        }
                    }
                }

                1 -> {
                    if (pptLoading) {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                    }
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        if (!pptLoading && pptSlides.isEmpty()) {
                            item {
                                Text(
                                    text = pptMessage.ifBlank { "暂无课件 PPT" },
                                    modifier = Modifier.padding(12.dp),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        val rows = pptSlides.chunked(2)
                        items(rows) { pair ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                pair.forEach { slide ->
                                    PptThumbnailCard(
                                        slide = slide,
                                        service = service,
                                        modifier = Modifier.weight(1f),
                                        onClick = { lightboxIndex = slide.index - 1 }
                                    )
                                }
                                if (pair.size == 1) Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PptThumbnailCard(
    slide: GuetSmartClassPptSlide,
    service: GuetSmartClassService,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    var bitmap by remember(slide.thumbUrl) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(slide.thumbUrl) {
        bitmap = service.loadImage(slide.thumbUrl)
    }
    Card(
        modifier = modifier.clickable(onClick = onClick),
        shape = RoundedCornerShape(10.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f)
                    .background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center
            ) {
                val bmp = bitmap
                if (bmp != null) {
                    Image(
                        bitmap = bmp,
                        contentDescription = "PPT 第 ${slide.index} 页",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                }
            }
            Text(
                text = "第 ${slide.index} 页",
                style = MaterialTheme.typography.labelSmall,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)
            )
        }
    }
}

@Composable
private fun PptLightboxDialog(
    slides: List<GuetSmartClassPptSlide>,
    initialIndex: Int,
    service: GuetSmartClassService,
    onDismiss: () -> Unit
) {
    var current by remember(initialIndex) { mutableIntStateOf(initialIndex.coerceIn(0, (slides.size - 1).coerceAtLeast(0))) }
    val slide = slides.getOrNull(current) ?: return
    var fullBitmap by remember(slide.imageUrl) { mutableStateOf<ImageBitmap?>(null) }

    LaunchedEffect(slide.imageUrl) {
        fullBitmap = null
        fullBitmap = service.loadImage(slide.imageUrl) ?: service.loadImage(slide.thumbUrl)
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = Color.Black
        ) {
            Column(Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "课件 PPT · ${current + 1} / ${slides.size}",
                        color = Color.White,
                        style = MaterialTheme.typography.titleMedium
                    )
                    TextButton(onClick = onDismiss) {
                        Text("关闭", color = Color.White)
                    }
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    val bmp = fullBitmap
                    if (bmp != null) {
                        Image(
                            bitmap = bmp,
                            contentDescription = "PPT 原图",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        CircularProgressIndicator(color = Color.White)
                    }
                }
                HorizontalDivider(color = Color.White.copy(alpha = 0.15f))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    OutlinedButton(
                        enabled = current > 0,
                        onClick = { current -= 1 }
                    ) { Text("上一页") }
                    OutlinedButton(
                        enabled = current < slides.lastIndex,
                        onClick = { current += 1 }
                    ) { Text("下一页") }
                }
            }
        }
    }
}
