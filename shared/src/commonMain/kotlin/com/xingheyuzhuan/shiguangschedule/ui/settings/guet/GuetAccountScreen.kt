package com.xingheyuzhuan.shiguangschedule.ui.settings.guet

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.xingheyuzhuan.shiguangschedule.data.guet.*
import com.xingheyuzhuan.shiguangschedule.ui.components.LocalScaffoldPadding
import com.xingheyuzhuan.shiguangschedule.ui.components.PlatformBackHandler
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.vectorResource
import shiguangschedule.shared.generated.resources.*

/** GUET 专版功能中心：精简为「校园服务 / 教务查询 / 账号与设置」三个职责清晰、零重复的 Tab。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GuetAccountScreen(
    onBack: () -> Unit,
    onCalendar: () -> Unit,
    onTimetable: () -> Unit,
    showBackButton: Boolean = false
) {
    val service = remember { GuetAccountServiceRegistry.service }
    val scope = rememberCoroutineScope()
    val scaffoldPadding = LocalScaffoldPadding.current

    // 0 = 校园服务, 1 = 教务查询, 2 = 账号与设置
    var tab by rememberSaveable { mutableStateOf(0) }
    var campusInfo by remember { mutableStateOf<GuetCampusService?>(null) }
    var savedUsername by remember { mutableStateOf(service?.savedUsername()) }
    var username by rememberSaveable { mutableStateOf(savedUsername.orEmpty()) }
    var password by remember { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf(savedUsername.isNullOrBlank()) }
    var busy by remember { mutableStateOf(false) }
    var operation by remember { mutableStateOf("") }
    var status by remember { mutableStateOf(service?.statusText().orEmpty()) }
    var failed by remember { mutableStateOf(false) }
    var clearConfirmation by remember { mutableStateOf(false) }

    var exercise by rememberSaveable { mutableStateOf(false) }
    var smartClass by rememberSaveable { mutableStateOf(false) }
    var campusMap by rememberSaveable { mutableStateOf(false) }
    var buildings by rememberSaveable { mutableStateOf(false) }
    var electricity by rememberSaveable { mutableStateOf(false) }
    var websites by rememberSaveable { mutableStateOf(false) }
    var library by rememberSaveable { mutableStateOf(false) }
    var classroom by rememberSaveable { mutableStateOf(false) }

    if (buildings) {
        PlatformBackHandler { buildings = false }
        GuetBuildingsScreen(onBack = { buildings = false })
        return
    }
    if (electricity) {
        PlatformBackHandler { electricity = false }
        GuetElectricityScreen(onBack = { electricity = false })
        return
    }
    if (websites) {
        PlatformBackHandler { websites = false }
        GuetWebsitesScreen(onBack = { websites = false })
        return
    }
    if (library) {
        PlatformBackHandler { library = false }
        GuetLibraryScreen(onBack = { library = false })
        return
    }
    if (classroom) {
        PlatformBackHandler { classroom = false }
        GuetClassroomScreen(onBack = { classroom = false })
        return
    }
    if (exercise) {
        PlatformBackHandler { exercise = false }
        GuetExerciseScreen(onBack = { exercise = false })
        return
    }
    if (smartClass) {
        PlatformBackHandler { smartClass = false }
        GuetSmartClassScreen(onBack = { smartClass = false })
        return
    }
    if (campusMap) {
        PlatformBackHandler { campusMap = false }
        GuetCampusMapScreen(onBack = { campusMap = false })
        return
    }

    var selectedFeature by rememberSaveable { mutableStateOf<String?>(null) }
    var selectedSemesterId by rememberSaveable { mutableStateOf<String?>(null) }
    var result by remember { mutableStateOf<GuetAcademicResult?>(null) }
    var pageFailed by remember { mutableStateOf(false) }
    var search by rememberSaveable { mutableStateOf("") }
    var slotDerived by remember { mutableStateOf(service?.slotMode() == "derived") }
    var logEnabled by remember { mutableStateOf(service?.isGuetLogEnabled() ?: false) }
    var logStatus by remember { mutableStateOf(service?.guetLogStatus().orEmpty()) }
    var logDirInput by rememberSaveable { mutableStateOf("") }
    var academicCaptcha by remember { mutableStateOf<GuetNativeAuthChallenge.Captcha?>(null) }
    var captchaBusy by remember { mutableStateOf(false) }
    var captchaError by remember { mutableStateOf("") }
    var pendingAfterCaptcha by remember { mutableStateOf<(() -> Unit)?>(null) }

    fun triggerAcademicCaptcha(onVerified: () -> Unit) {
        if (service == null || captchaBusy) return
        pendingAfterCaptcha = onVerified
        captchaBusy = true
        captchaError = ""
        scope.launch {
            try {
                val challenge = service.startAcademicCaptcha()
                if (challenge != null) {
                    academicCaptcha = challenge
                } else {
                    failed = true
                    status = "拉取教务验证码失败，请检查校园网后重试"
                    pendingAfterCaptcha = null
                }
            } finally {
                captchaBusy = false
            }
        }
    }

    fun runTask(label: String, block: suspend () -> Unit) {
        if (busy || service == null) return
        busy = true
        operation = label
        failed = false
        scope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failed = true
                status = "$label 失败：${e.message ?: "未知错误"}"
            } finally {
                busy = false
                operation = ""
            }
        }
    }

    fun executeAcademicQuery(feature: GuetAcademicFeature, semesterId: String? = null) {
        if (service == null || savedUsername.isNullOrBlank()) {
            tab = 2
            return
        }
        pageFailed = false
        selectedFeature = feature.name
        selectedSemesterId = semesterId
        search = ""
        result = null
        runTask("正在查询${feature.title}") {
            val reply = service.queryAcademic(feature, semesterId)
            result = reply
            if (reply.needCaptcha) {
                triggerAcademicCaptcha { executeAcademicQuery(feature, semesterId) }
            }
        }
    }

    fun loadMore(current: GuetAcademicResult) {
        if (service == null || busy || !current.hasMore) return
        val semesterId = selectedSemesterId
        runTask("正在加载更多开课记录") {
            pageFailed = false
            val next = service.queryAcademic(current.feature, semesterId, current.page + 1)
            if (result === current && semesterId == selectedSemesterId) {
                pageFailed = !next.ok || next.page != current.page + 1
                if (!pageFailed) result = next.copy(entries = current.entries + next.entries)
            }
        }
    }

    campusInfo?.let { info ->
        AlertDialog(
            onDismissRequest = { campusInfo = null },
            title = { Text(info.title) },
            text = { Text("${info.status}\n\n${info.detail}") },
            confirmButton = { TextButton(onClick = { campusInfo = null }) { Text("关闭") } }
        )
    }

    academicCaptcha?.let { challenge ->
        GuetNativeAuthDialog(
            title = "教务登录 · 图形验证码",
            challenge = challenge,
            busy = captchaBusy,
            error = captchaError,
            onDismiss = {
                academicCaptcha = null
                captchaError = ""
                pendingAfterCaptcha = null
            },
            onRefreshCaptcha = { sid ->
                if (service == null || captchaBusy) return@GuetNativeAuthDialog
                captchaBusy = true
                captchaError = ""
                scope.launch {
                    try {
                        val refreshed = service.refreshAcademicCaptcha(sid)
                        if (refreshed != null) academicCaptcha = refreshed
                        else captchaError = "刷新验证码失败，请重试"
                    } finally {
                        captchaBusy = false
                    }
                }
            },
            onSubmitCaptcha = { sid, code ->
                if (service == null || captchaBusy) return@GuetNativeAuthDialog
                captchaBusy = true
                captchaError = ""
                scope.launch {
                    try {
                        val reply = service.submitAcademicCaptcha(sid, code)
                        if (reply.ok) {
                            val next = pendingAfterCaptcha
                            academicCaptcha = null
                            pendingAfterCaptcha = null
                            next?.invoke()
                        } else if (reply.needCaptcha) {
                            captchaError = reply.message
                            service.refreshAcademicCaptcha(sid)?.let { academicCaptcha = it }
                        } else {
                            academicCaptcha = null
                            pendingAfterCaptcha = null
                            failed = true
                            status = reply.message
                        }
                    } finally {
                        captchaBusy = false
                    }
                }
            }
        )
    }

    if (clearConfirmation) {
        AlertDialog(
            onDismissRequest = { clearConfirmation = false },
            title = { Text("清除教务账号？") },
            text = { Text("只删除本机保存的登录凭据，不删除已导入的课表。之后需要重新输入学号和密码。") },
            confirmButton = {
                TextButton(onClick = {
                    service?.signOut()
                    savedUsername = null
                    username = ""
                    password = ""
                    editing = true
                    result = null
                    selectedFeature = null
                    selectedSemesterId = null
                    status = "已清除本机账号"
                    clearConfirmation = false
                }) { Text("清除账号") }
            },
            dismissButton = { TextButton(onClick = { clearConfirmation = false }) { Text("取消") } }
        )
    }

    val bottomClearance = maxOf(scaffoldPadding.calculateBottomPadding(), 88.dp) + 24.dp

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("桂电校园中心") },
                navigationIcon = {
                    if (showBackButton) {
                        IconButton(onClick = onBack) {
                            Icon(vectorResource(Res.drawable.arrow_back_24px), contentDescription = "返回")
                        }
                    }
                }
            )
        }
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            PrimaryTabRow(selectedTabIndex = tab) {
                listOf("校园服务", "教务查询", "账号与设置").forEachIndexed { index, title ->
                    Tab(
                        selected = tab == index,
                        onClick = { tab = index },
                        text = {
                            Text(
                                text = title,
                                maxLines = 1,
                                fontWeight = if (tab == index) FontWeight.SemiBold else FontWeight.Normal
                            )
                        }
                    )
                }
            }

            if (busy) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
                if (operation.isNotBlank()) {
                    Text(
                        text = operation,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = bottomClearance),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (service == null) {
                    item {
                        ElevatedCard(Modifier.fillMaxWidth()) {
                            Text(
                                "当前平台未提供 GUET 原生教务服务，校园地图、楼栋导航、图书馆检索与常用网站仍可使用。",
                                modifier = Modifier.padding(16.dp),
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                    }
                }

                when (tab) {
                    // ==================== Tab 0: 校园服务 ====================
                    0 -> {
                        item {
                            AccountStatusBanner(
                                savedUsername = savedUsername,
                                lastStatus = status,
                                failed = failed,
                                enabled = !busy && service != null,
                                onSync = {
                                    fun doSync() {
                                        runTask("正在登录并同步课表") {
                                            val reply = service!!.syncNow()
                                            status = reply.message
                                            failed = !reply.ok
                                            if (reply.needCaptcha) triggerAcademicCaptcha { doSync() }
                                        }
                                    }
                                    doSync()
                                },
                                onGoLogin = { tab = 2 }
                            )
                        }

                        item {
                            Text(
                                text = "校园生活工具",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(top = 4.dp)
                            )
                        }

                        val rows = GuetCampusServices.entries.chunked(2)
                        items(rows) { pair ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                pair.forEach { campus ->
                                    CampusToolCard(
                                        campus = campus,
                                        icon = vectorResource(campusIconRes(campus.action)),
                                        enabled = !busy,
                                        modifier = Modifier.weight(1f),
                                        onClick = {
                                            when (campus.action) {
                                                GuetCampusAction.ELECTRICITY -> electricity = true
                                                GuetCampusAction.LIBRARY -> library = true
                                                GuetCampusAction.CAMPUS_RUN -> exercise = true
                                                GuetCampusAction.SMART_CLASS -> smartClass = true
                                                GuetCampusAction.CAMPUS_MAP -> campusMap = true
                                                GuetCampusAction.BUILDING_NAVIGATION -> buildings = true
                                                GuetCampusAction.COMMON_WEBSITES -> websites = true
                                                GuetCampusAction.CLASSROOM -> {
                                                    if (savedUsername.isNullOrBlank() || service == null) {
                                                        tab = 2
                                                    } else {
                                                        classroom = true
                                                    }
                                                }
                                            }
                                        }
                                    )
                                }
                                if (pair.size == 1) {
                                    Spacer(Modifier.weight(1f))
                                }
                            }
                        }

                        item {
                            GuetSectionCard(title = "本科教务认证入口") {
                                Text(
                                    text = "仅面向桂电本科教务系统。各入口使用独立浏览器配置，互不串用 Cookie；浏览器登录不等同于原生课表导入。",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                GuetAuthenticationMode.entries.forEach { mode ->
                                    Surface(
                                        shape = RoundedCornerShape(12.dp),
                                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(10.dp)
                                                    .clip(CircleShape)
                                                    .background(
                                                        if (mode.supported) MaterialTheme.colorScheme.primary
                                                        else MaterialTheme.colorScheme.outlineVariant
                                                    )
                                            )
                                            Column(Modifier.weight(1f)) {
                                                Text(
                                                    text = mode.title,
                                                    style = MaterialTheme.typography.titleSmall,
                                                    fontWeight = FontWeight.Medium
                                                )
                                                Text(
                                                    text = mode.status,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                            TextButton(
                                                onClick = {
                                                    if (GuetCampusPlatformRegistry.service?.openPortal(mode.portal) != true) {
                                                        campusInfo = GuetCampusService(
                                                            mode.title,
                                                            "认证入口不可用",
                                                            "当前平台无法建立独立学校页面，请使用 Android 9 或更新版本。",
                                                            GuetCampusAction.COMMON_WEBSITES
                                                        )
                                                    }
                                                },
                                                enabled = !busy && GuetCampusPlatformRegistry.service != null
                                            ) {
                                                Text("打开")
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // ==================== Tab 1: 教务查询 ====================
                    1 -> {
                        if (savedUsername.isNullOrBlank()) {
                            item {
                                Card(
                                    colors = CardDefaults.cardColors(
                                        containerColor = MaterialTheme.colorScheme.secondaryContainer
                                    ),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(16.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                            Text(
                                                text = "尚未登录本科教务账号",
                                                style = MaterialTheme.typography.titleSmall,
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.onSecondaryContainer
                                            )
                                            Text(
                                                text = "登录后即可使用成绩、课表、实验课表、考试、培养方案、全校开课与学籍只读查询。",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.85f)
                                            )
                                        }
                                        FilledTonalButton(onClick = { tab = 2 }) {
                                            Text("去登录")
                                        }
                                    }
                                }
                            }
                        }

                        item {
                            Text(
                                text = "本科教务只读查询",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                        }

                        val featureRows = GuetAcademicFeature.entries.chunked(2)
                        items(featureRows) { pair ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                pair.forEach { feature ->
                                    val isSelected = selectedFeature == feature.name
                                    AcademicFeatureCard(
                                        feature = feature,
                                        icon = vectorResource(academicIconRes(feature)),
                                        selected = isSelected,
                                        enabled = !busy && service != null && !savedUsername.isNullOrBlank(),
                                        modifier = Modifier.weight(1f),
                                        onClick = { executeAcademicQuery(feature) }
                                    )
                                }
                                if (pair.size == 1) {
                                    Spacer(Modifier.weight(1f))
                                }
                            }
                        }

                        val current = result
                        if (current != null) {
                            item {
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = if (current.ok) MaterialTheme.colorScheme.surfaceContainerLow
                                    else MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.5f),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(
                                        modifier = Modifier.padding(14.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Text(
                                            text = current.feature.title,
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        Text(
                                            text = current.message,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = if (current.ok) MaterialTheme.colorScheme.onSurfaceVariant
                                            else MaterialTheme.colorScheme.error
                                        )
                                    }
                                }
                            }

                            if (current.semesters.isNotEmpty()) {
                                item {
                                    LazyRow(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        items(current.semesters) { semester ->
                                            FilterChip(
                                                selected = selectedSemesterId == semester.id,
                                                onClick = {
                                                    executeAcademicQuery(current.feature, semester.id)
                                                },
                                                enabled = !busy,
                                                label = { Text(semester.label, maxLines = 1) }
                                            )
                                        }
                                    }
                                }
                            }

                            if (current.feature == GuetAcademicFeature.GRADES && current.ok) {
                                item { GpaEstimateCard(current.entries) }
                            }

                            if (current.entries.isNotEmpty()) {
                                item {
                                    OutlinedTextField(
                                        value = search,
                                        onValueChange = { search = it },
                                        label = { Text("过滤课程、教师、代码或地点") },
                                        leadingIcon = {
                                            Icon(vectorResource(Res.drawable.search_24px), contentDescription = null)
                                        },
                                        singleLine = true,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }

                                val filtered = current.entries.filter {
                                    search.isBlank() || (it.title + it.subtitle + it.fields.joinToString()).contains(search, ignoreCase = true)
                                }

                                items(filtered) { entry ->
                                    AcademicResultCard(entry)
                                }
                            }
                            if (current.feature == GuetAcademicFeature.ALL_SCHOOL_COURSES && current.hasMore) {
                                if (pageFailed || failed) {
                                    item { Text("加载失败，已保留之前的开课记录，请重试", color = MaterialTheme.colorScheme.error) }
                                }
                                item {
                                    OutlinedButton(
                                        onClick = { loadMore(current) },
                                        enabled = !busy,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text("加载更多（已显示 ${current.entries.size} / 共 ${current.totalCount} 条）")
                                    }
                                }
                            }
                        }

                        if (failed && current == null) {
                            item {
                                Text(status, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }

                    // ==================== Tab 2: 账号与设置 ====================
                    2 -> {
                        item {
                            GuetSectionCard(title = "本科教务账号") {
                                Text(
                                    text = savedUsername?.let { "已保存账号：$it" } ?: "尚未保存教务账号",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Medium
                                )
                                Text(
                                    text = "凭据使用 Android Keystore 加密保存在本机，仅直连桂电本科教务官方域名。登录后自动导入当前本地课表。",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                if (!editing) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Button(
                                            onClick = {
                                                fun doSync() {
                                                    runTask("正在登录并同步课表") {
                                                        val reply = service!!.syncNow()
                                                        status = reply.message
                                                        failed = !reply.ok
                                                        if (reply.needCaptcha) triggerAcademicCaptcha { doSync() }
                                                    }
                                                }
                                                doSync()
                                            },
                                            enabled = !busy && service != null,
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            Text("立即同步课表")
                                        }
                                        OutlinedButton(
                                            onClick = { editing = true },
                                            enabled = !busy
                                        ) {
                                            Text("修改账号")
                                        }
                                    }
                                } else {
                                    OutlinedTextField(
                                        value = username,
                                        onValueChange = { username = it },
                                        label = { Text("学号") },
                                        singleLine = true,
                                        enabled = !busy,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    OutlinedTextField(
                                        value = password,
                                        onValueChange = { password = it },
                                        label = { Text("教务密码") },
                                        singleLine = true,
                                        enabled = !busy,
                                        visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                                        trailingIcon = {
                                            TextButton(onClick = { showPassword = !showPassword }) {
                                                Text(if (showPassword) "隐藏" else "显示")
                                            }
                                        },
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    Button(
                                        onClick = {
                                            runTask("正在登录并导入课表") {
                                                val reply = service!!.signInAndImport(username.trim(), password)
                                                status = reply.message
                                                failed = !reply.ok
                                                savedUsername = service.savedUsername()
                                                if (reply.ok) {
                                                    password = ""
                                                    editing = false
                                                } else if (reply.needCaptcha) {
                                                    triggerAcademicCaptcha {
                                                        runTask("正在继续同步课表") {
                                                            val retry = service.syncNow()
                                                            status = retry.message
                                                            failed = !retry.ok
                                                            if (retry.ok) {
                                                                password = ""
                                                                editing = false
                                                            }
                                                        }
                                                    }
                                                }
                                            }
                                        },
                                        enabled = !busy && service != null && username.isNotBlank() && password.isNotBlank(),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text("保存账号并导入课表")
                                    }
                                    if (!savedUsername.isNullOrBlank()) {
                                        TextButton(
                                            onClick = { editing = false; password = "" },
                                            enabled = !busy
                                        ) {
                                            Text("取消修改")
                                        }
                                    }
                                }
                                HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))
                                Text(
                                    text = "最近结果：${status.ifBlank { "尚未执行同步" }}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        item {
                            GuetSectionCard(title = "作息时间来源") {
                                Text(
                                    text = "默认使用花江校区 2025 官方作息表；开启后使用基于官方小节编号的教务推导时间，下一次同步生效。",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                GuetSwitchRow("使用教务推导时间", slotDerived, !busy) {
                                    service?.setSlotMode(if (it) "derived" else "standard")
                                    slotDerived = it
                                }
                            }
                        }

                        item {
                            GuetSectionCard(title = "问题排查与专项日志") {
                                Text(
                                    text = "日志默认关闭，仅记录请求路径、状态码和数量，不记录学号、成绩正文或 Cookie。",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                GuetSwitchRow("GUET 专项日志", logEnabled, !busy) {
                                    service?.setGuetLogEnabled(it)
                                    logEnabled = it
                                    logStatus = service?.guetLogStatus().orEmpty()
                                }
                                if (logEnabled) {
                                    Text(
                                        text = logStatus,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    OutlinedTextField(
                                        value = logDirInput,
                                        onValueChange = { logDirInput = it },
                                        label = { Text("日志目录（留空恢复默认）") },
                                        singleLine = true,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    TextButton(onClick = {
                                        service?.setGuetLogDirectory(logDirInput.trim().ifBlank { null })
                                        logStatus = service?.guetLogStatus().orEmpty()
                                    }) {
                                        Text("应用日志目录")
                                    }
                                }
                            }
                        }

                        item {
                            GuetSectionCard(title = "账号管理") {
                                Text(
                                    text = "清除账号仅删除本机加密凭据，不影响已导入的本地课表。",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                OutlinedButton(
                                    onClick = { clearConfirmation = true },
                                    enabled = !busy && !savedUsername.isNullOrBlank(),
                                    colors = ButtonDefaults.outlinedButtonColors(
                                        contentColor = MaterialTheme.colorScheme.error
                                    )
                                ) {
                                    Text("清除已保存账号")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AccountStatusBanner(
    savedUsername: String?,
    lastStatus: String,
    failed: Boolean,
    enabled: Boolean,
    onSync: () -> Unit,
    onGoLogin: () -> Unit
) {
    ElevatedCard(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.elevatedCardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
        )
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = vectorResource(Res.drawable.school_24px),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = savedUsername?.let { "本科教务 · $it" } ?: "未登录本科教务",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = if (savedUsername != null) lastStatus.ifBlank { "可点击右侧一键同步课表" }
                    else "登录后支持同步课表与教务查询",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (savedUsername != null) {
                FilledTonalButton(onClick = onSync, enabled = enabled) {
                    Text("同步")
                }
            } else {
                Button(onClick = onGoLogin) {
                    Text("登录")
                }
            }
        }
    }
}

@Composable
private fun CampusToolCard(
    campus: GuetCampusService,
    icon: ImageVector,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.size(20.dp)
                )
            }
            Text(
                text = campus.title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = campus.status,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun AcademicFeatureCard(
    feature: GuetAcademicFeature,
    icon: ImageVector,
    selected: Boolean,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val bgColor = if (selected) MaterialTheme.colorScheme.primaryContainer
    else MaterialTheme.colorScheme.surfaceContainerLow
    val contentColor = if (selected) MaterialTheme.colorScheme.onPrimaryContainer
    else MaterialTheme.colorScheme.onSurface
    val borderColor = if (selected) MaterialTheme.colorScheme.primary
    else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)

    Surface(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        color = bgColor,
        border = BorderStroke(1.dp, borderColor)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp)
            )
            Column(Modifier.weight(1f)) {
                Text(
                    text = feature.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = contentColor,
                    maxLines = 1
                )
                Text(
                    text = feature.description,
                    style = MaterialTheme.typography.labelSmall,
                    color = contentColor.copy(alpha = 0.72f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun GpaEstimateCard(entries: List<GuetAcademicEntry>) {
    val summary = remember(entries) { GuetGpaCalculator.summarize(entries) }
    fun display(value: Double): String {
        val scaled = kotlin.math.round(value * 100).toInt()
        return "${scaled / 100}.${(scaled % 100).toString().padStart(2, '0')}"
    }
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.primaryContainer,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("本地估算仅供参考", style = MaterialTheme.typography.titleSmall)
            if (summary == null) {
                Text("暂无可识别的成绩和学分", style = MaterialTheme.typography.bodySmall)
            } else {
                Text("加权均分 ${display(summary.weightedAverage)}　五分制 GPA ${display(summary.gpa)}")
                Text(
                    "计入 ${summary.courseCount} 条成绩，共 ${display(summary.totalCredits)} 学分。未按重修规则去重，以教务成绩单为准。",
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }
    }
}

@Composable
private fun AcademicResultCard(entry: GuetAcademicEntry) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = entry.title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold
            )
            if (entry.subtitle.isNotBlank()) {
                Text(
                    text = entry.subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            if (entry.fields.isNotEmpty()) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                entry.fields.forEach { (label, value) ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.widthIn(min = 68.dp).padding(end = 8.dp)
                        )
                        Text(
                            text = value,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun GuetSectionCard(title: String, content: @Composable ColumnScope.() -> Unit) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            content()
        }
    }
}

@Composable
private fun GuetSwitchRow(title: String, checked: Boolean, enabled: Boolean, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Switch(checked = checked, onCheckedChange = change, enabled = enabled)
    }
}

private fun campusIconRes(action: GuetCampusAction) = when (action) {
    GuetCampusAction.ELECTRICITY -> Res.drawable.home_24px
    GuetCampusAction.CLASSROOM -> Res.drawable.class_24px
    GuetCampusAction.LIBRARY -> Res.drawable.search_24px
    GuetCampusAction.CAMPUS_RUN -> Res.drawable.directions_run_24px
    GuetCampusAction.SMART_CLASS -> Res.drawable.school_24px
    GuetCampusAction.CAMPUS_MAP -> Res.drawable.location_on_24px
    GuetCampusAction.BUILDING_NAVIGATION -> Res.drawable.file_map_stack_24px
    GuetCampusAction.COMMON_WEBSITES -> Res.drawable.link_24px
}

private fun academicIconRes(feature: GuetAcademicFeature) = when (feature) {
    GuetAcademicFeature.GRADES -> Res.drawable.award_star_24px
    GuetAcademicFeature.LAB_SCHEDULE,
    GuetAcademicFeature.EXAMS -> Res.drawable.schedule_24px
    GuetAcademicFeature.SELECTED_COURSES -> Res.drawable.list_alt_24px
    GuetAcademicFeature.TRAINING_PLAN -> Res.drawable.school_24px
    GuetAcademicFeature.ALL_SCHOOL_COURSES -> Res.drawable.search_24px
    GuetAcademicFeature.STUDENT_PROFILE -> Res.drawable.person_24px
}
