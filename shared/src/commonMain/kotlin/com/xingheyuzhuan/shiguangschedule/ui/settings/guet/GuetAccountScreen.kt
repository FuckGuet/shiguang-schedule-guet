package com.xingheyuzhuan.shiguangschedule.ui.settings.guet

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.xingheyuzhuan.shiguangschedule.data.guet.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.vectorResource
import shiguangschedule.shared.generated.resources.Res
import shiguangschedule.shared.generated.resources.arrow_back_24px
import shiguangschedule.shared.generated.resources.calendar_today_24px
import shiguangschedule.shared.generated.resources.school_24px
import shiguangschedule.shared.generated.resources.location_on_24px

/** 专版教务中心。查询由用户主动触发，不混入后台课表同步。 */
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
    // guet.31: open on the service directory; legacy account and query tabs remain available.
    var tab by rememberSaveable { mutableStateOf(3) }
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
    // guet.32: map uses a local-only screen and never prepares an academic session.
    var campusMap by rememberSaveable { mutableStateOf(false) }
    var buildings by rememberSaveable { mutableStateOf(false) }
    if (buildings) {
        GuetBuildingsScreen(onBack = { buildings = false })
        return
    }
    var electricity by rememberSaveable { mutableStateOf(false) }
    if (electricity) {
        GuetElectricityScreen(onBack = { electricity = false })
        return
    }
    var websites by rememberSaveable { mutableStateOf(false) }
    if (websites) {
        GuetWebsitesScreen(onBack = { websites = false })
        return
    }
    var library by rememberSaveable { mutableStateOf(false) }
    if (library) {
        GuetLibraryScreen(onBack = { library = false })
        return
    }
    if (campusMap) {
        GuetCampusMapScreen(onBack = { campusMap = false })
        return
    }
    var result by remember { mutableStateOf<GuetAcademicResult?>(null) }
    var search by rememberSaveable { mutableStateOf("") }
    var slotDerived by remember { mutableStateOf(service?.slotMode() == "derived") }
    var logEnabled by remember { mutableStateOf(service?.isGuetLogEnabled() ?: false) }
    var logStatus by remember { mutableStateOf(service?.guetLogStatus().orEmpty()) }
    var logDirInput by rememberSaveable { mutableStateOf("") }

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

    campusInfo?.let { info ->
        AlertDialog(onDismissRequest = { campusInfo = null },
            title = { Text(info.title) }, text = { Text("${info.status}\n\n${info.detail}") },
            confirmButton = { TextButton(onClick = { campusInfo = null }) { Text("关闭") } })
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
                    status = "已清除本机账号"
                    clearConfirmation = false
                }) { Text("清除账号") }
            },
            dismissButton = { TextButton(onClick = { clearConfirmation = false }) { Text("取消") } }
        )
    }

    Scaffold(topBar = {
        TopAppBar(
            title = { Text("GUET 专版功能") },
            navigationIcon = {
                if (showBackButton) {
                    IconButton(onClick = onBack) {
                        Icon(vectorResource(Res.drawable.arrow_back_24px), contentDescription = "返回")
                    }
                }
            }
        )
    }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            ScrollableTabRow(selectedTabIndex = listOf(3, 1, 0, 2).indexOf(tab).coerceAtLeast(0)) {
                listOf(3 to "服务目录", 1 to "查询", 0 to "教务账号", 2 to "偏好").forEach { (index, title) ->
                    Tab(selected = tab == index, onClick = { tab = index }, text = { Text(title, maxLines = 1) })
                }
            }
            if (busy) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
                Text(operation, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    style = MaterialTheme.typography.bodySmall)
            }
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 104.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (service == null) {
                    item { Text("当前平台未提供 GUET 原生服务。") }
                }
                when (tab) {
                    3 -> {
                        item {
                            Text("校园服务", style = MaterialTheme.typography.headlineSmall)
                            Text(savedUsername?.let { "教务账号已保存 · $it" } ?: "尚未登录教务账号",
                                style = MaterialTheme.typography.bodyMedium)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(onClick = { tab = 0 }, enabled = !busy) { Text("教务账号") }
                                OutlinedButton(onClick = { tab = 1 }, enabled = !busy) { Text("本人查询") }
                                OutlinedButton(onClick = { library = true }, enabled = !busy) { Text("图书馆") }
                            }
                        }
                        GuetCampusServices.entries.groupBy { it.group }.forEach { (group, services) ->
                            item { Text(group, style = MaterialTheme.typography.titleLarge) }
                            items(services) { campus ->
                                OutlinedCard(onClick = {
                                    when (campus.action) {
                                                GuetCampusAction.CALENDAR -> onCalendar()
                                                GuetCampusAction.TIMETABLE -> onTimetable()
                                                GuetCampusAction.CAMPUS_MAP -> campusMap = true
                                                GuetCampusAction.ELECTRICITY -> electricity = true
                                                GuetCampusAction.BUILDING_NAVIGATION -> buildings = true
                                                GuetCampusAction.COMMON_WEBSITES -> websites = true
                                                 GuetCampusAction.COURSES -> {
                                                     if (GuetCampusPlatformRegistry.service?.openPortal(GuetServicePortal.COURSES) != true)
                                                         campusInfo = campus.copy(detail = "无法打开畅课页面；请检查设备 WebView/Chrome 是否可用。")
                                                 }
                                                GuetCampusAction.PENDING -> campusInfo = campus
                                                GuetCampusAction.CLASSROOM -> {
                                                    if (savedUsername.isNullOrBlank() || service == null) tab = 0
                                                    else runTask("准备空教室会话") {
                                                        val reply = service.prepareClassroom()
                                                        status = reply.message
                                                        failed = !reply.ok
                                                        if (!reply.ok) campusInfo = campus.copy(detail = reply.message)
                                                    }
                                                }
                                                else -> {
                                                    if (savedUsername.isNullOrBlank() || service == null) tab = 0
                                                    else {
                                                        tab = 1
                                                        search = ""
                                                        result = null
                                                        val feature = when (campus.action) {
                                                            GuetCampusAction.GRADES -> GuetAcademicFeature.GRADES
                                                            GuetCampusAction.TRAINING_PLAN -> GuetAcademicFeature.TRAINING_PLAN
                                                            GuetCampusAction.EXAMS -> GuetAcademicFeature.EXAMS
                                                            else -> GuetAcademicFeature.LEVEL_SCORES
                                                        }
                                                        runTask("正在查询${campus.title}") { result = service.queryAcademic(feature) }
                                                    }
                                                }
                                            }
                                }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                                    Row(Modifier.fillMaxWidth().padding(14.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                        Icon(vectorResource(when (campus.group) {
                                            "教务查询" -> Res.drawable.school_24px
                                            "课表工具" -> Res.drawable.calendar_today_24px
                                            else -> Res.drawable.location_on_24px
                                        }), contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary)
                                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                            Text(campus.title, style = MaterialTheme.typography.titleMedium)
                                            Text(campus.status, style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                    }
                                }
                            }
                        }
                        item {
                            GuetSection("教务认证范围") {
                                Text("现有原生链对应本科独立 LDAP。各入口的学校页面使用独立浏览器配置，不互相复制凭据；页面登录不等于原生课表导入。", 
                    style = MaterialTheme.typography.bodySmall)
                                GuetAuthenticationMode.entries.forEach { mode ->
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Text(if (mode.supported) "●" else "○", color = if (mode.supported)
                                            MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                                        Column(Modifier.weight(1f)) {
                                            Text(mode.title, style = MaterialTheme.typography.titleSmall)
                                            TextButton(onClick = {
                                                if (GuetCampusPlatformRegistry.service?.openPortal(mode.portal) != true)
                                                    campusInfo = GuetCampusService(mode.title, "认证", "入口不可用", "当前平台无法建立独立学校页面，请使用 Android 9 或更新版本。")
                                            }, enabled = !busy && GuetCampusPlatformRegistry.service != null) { Text("打开学校认证页") }
                                            Text(mode.status, style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                    }
                                }
                            }
                            Text("未接通的服务仅展示核验状态，不会发起请求；不需要 GUETHUB 账号。",
                                style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    0 -> {
                        item {
                            GuetSection("教务账号") {
                                Text(savedUsername?.let { "已保存账号：$it" } ?: "尚未保存教务账号",
                                    style = MaterialTheme.typography.titleMedium)
                                Text("账号和密码使用系统 Keystore 加密保存在本机。登录后将课表导入当前选中的本地课表。",
                                    style = MaterialTheme.typography.bodySmall)
                                if (!editing) {
                                    Button(onClick = {
                                        runTask("正在登录并同步课表") {
                                            val reply = service!!.syncNow()
                                            status = reply.message
                                            failed = !reply.ok
                                        }
                                    }, enabled = !busy && service != null, modifier = Modifier.fillMaxWidth()) {
                                        Text("立即同步课表")
                                    }
                                    TextButton(onClick = { editing = true }, enabled = !busy) { Text("修改登录账号") }
                                } else {
                                    OutlinedTextField(value = username, onValueChange = { username = it },
                                        label = { Text("学号") }, singleLine = true, enabled = !busy,
                                        modifier = Modifier.fillMaxWidth())
                                    OutlinedTextField(value = password, onValueChange = { password = it },
                                        label = { Text("教务密码") }, singleLine = true, enabled = !busy,
                                        visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                                        trailingIcon = { TextButton(onClick = { showPassword = !showPassword }) {
                                            Text(if (showPassword) "隐藏" else "显示")
                                        } }, modifier = Modifier.fillMaxWidth())
                                    Button(onClick = {
                                        runTask("正在登录并导入课表") {
                                            val reply = service!!.signInAndImport(username.trim(), password)
                                            status = reply.message
                                            failed = !reply.ok
                                            savedUsername = service.savedUsername()
                                            if (reply.ok) { password = ""; editing = false }
                                        }
                                    }, enabled = !busy && service != null && username.isNotBlank() && password.isNotBlank(),
                                        modifier = Modifier.fillMaxWidth()) { Text("保存账号并导入课表") }
                                    if (!savedUsername.isNullOrBlank()) {
                                        TextButton(onClick = { editing = false; password = "" }, enabled = !busy) { Text("取消修改") }
                                    }
                                }
                            }
                        }
                        item {
                            GuetSection("操作结果") {
                                Text(status.ifBlank { "尚未执行同步" },
                                    color = if (failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
                                Text("验证码或网络校验无法自动完成时，请使用原来的页面导入入口。查询成绩等信息请切换到“教务查询”。",
                                    style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                    1 -> {
                        item {
                            Text("查询本人的教务信息", style = MaterialTheme.typography.titleMedium)
                            Text("各项查询单独发起，不修改学校记录、不覆盖课表。新查询接口已按 APK 静态证据接入，仍需当前账号真机核验。",
                                style = MaterialTheme.typography.bodySmall)
                        }
                        items(GuetAcademicFeature.entries.toList()) { feature ->
                            OutlinedCard(Modifier.fillMaxWidth()) {
                                Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text(feature.title, style = MaterialTheme.typography.titleSmall)
                                        Text(feature.description, style = MaterialTheme.typography.bodySmall)
                                    }
                                    TextButton(onClick = {
                                        search = ""
                                        result = null
                                        runTask("正在查询${feature.title}") {
                                            result = service!!.queryAcademic(feature)
                                        }
                                    }, enabled = !busy && service != null && !savedUsername.isNullOrBlank()) { Text("查询") }
                                }
                            }
                        }
                        item {
                            OutlinedButton(onClick = {
                                runTask("准备空教室会话") {
                                    val prepared = service!!.prepareClassroom()
                                    status = prepared.message
                                    failed = !prepared.ok
                                    // prepareClassroom opens the main-process portal; do not also open the obsolete script-disabled preview.
                                }
                            }, enabled = !busy && service != null && !savedUsername.isNullOrBlank(),
                                modifier = Modifier.fillMaxWidth()) { Text("打开教务空教室入口") }
                            Text("优先验证已有本科教务会话的学号；未验证通过才尝试原生登录。如学校要求单独 CAS 授权，仍须学校页面验证。动态筛选和校外 WebVPN 尚未实测。", 
                                style = MaterialTheme.typography.bodySmall)
                        }
                        if (savedUsername.isNullOrBlank()) item { Text("请先在“课表同步”中保存并登录账号。") }
                        val current = result
                        if (current != null) {
                            item {
                                Text(current.feature.title, style = MaterialTheme.typography.titleLarge)
                                Text(current.message, color = if (current.ok) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.error)
                            }
                            items(current.semesters) { semester ->
                                OutlinedButton(onClick = {
                                    runTask("正在查询${semester.label}已选课程") {
                                        search = ""
                                        result = service!!.queryAcademic(GuetAcademicFeature.SELECTED_COURSES, semester.id)
                                    }
                                }, enabled = !busy, modifier = Modifier.fillMaxWidth()) { Text(semester.label) }
                            }
                            if (current.entries.isNotEmpty()) {
                                item { OutlinedTextField(value = search, onValueChange = { search = it },
                                    label = { Text("搜索课程、学期或地点") }, singleLine = true, modifier = Modifier.fillMaxWidth()) }
                                val filtered = current.entries.filter {
                                    search.isBlank() || (it.title + it.subtitle + it.fields.joinToString()).contains(search, ignoreCase = true)
                                }
                                if (current.feature == GuetAcademicFeature.GRADES) {
                                    GuetGpaCalculator.summarize(filtered)?.let { gpa ->
                                        item {
                                            Card(
                                                colors = CardDefaults.cardColors(
                                                    containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
                                                ),
                                                modifier = Modifier.fillMaxWidth()
                                            ) {
                                                Column(
                                                    modifier = Modifier.padding(14.dp),
                                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                                ) {
                                                    Text(
                                                        text = "本地 GPA 估算：${gpa.gpaFivePoint}（加权分 ${gpa.weightedScore}）",
                                                        style = MaterialTheme.typography.titleMedium,
                                                        color = MaterialTheme.colorScheme.onPrimaryContainer
                                                    )
                                                    Text(
                                                        text = "已统计 ${gpa.countedCourses} 门课程 / ${gpa.totalCredits} 学分" +
                                                            if (gpa.skippedCourses > 0) "（跳过 ${gpa.skippedCourses} 门未公布或无学分记录）" else "",
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = MaterialTheme.colorScheme.onPrimaryContainer
                                                    )
                                                    Text(
                                                        text = "仅供参考，官方学分绩请以教务系统公布为准。",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                                items(filtered) { entry ->
                                    GuetSection(entry.title) {
                                        if (entry.subtitle.isNotBlank()) Text(entry.subtitle, style = MaterialTheme.typography.bodySmall)
                                        entry.fields.forEach { (label, value) -> Text("$label：$value", style = MaterialTheme.typography.bodyMedium) }
                                    }
                                }
                            }
                        }
                        if (failed) item { Text(status, color = MaterialTheme.colorScheme.error) }
                    }
                    2 -> {
                        item {
                            GuetSection("作息时间来源") {
                                Text("默认使用花江校区 2025 官方作息表。开关开启后使用以官方小节编号为基准的教务推导时间。下一次课表同步生效。",
                                    style = MaterialTheme.typography.bodySmall)
                                GuetSwitch("使用教务推导时间", slotDerived, !busy) {
                                    service?.setSlotMode(if (it) "derived" else "standard")
                                    slotDerived = it
                                }
                            }
                        }
                        item {
                            GuetSection("问题排查") {
                                Text("日志默认关闭。只在需要排查时打开；分享日志前请检查个人信息。新增教务查询仅记录请求路径、状态码和记录数量，不记录成绩正文或 Cookie。",
                                    style = MaterialTheme.typography.bodySmall)
                                GuetSwitch("GUET 专项日志", logEnabled, !busy) {
                                    service?.setGuetLogEnabled(it)
                                    logEnabled = it
                                    logStatus = service?.guetLogStatus().orEmpty()
                                }
                                if (logEnabled) {
                                    Text(logStatus, style = MaterialTheme.typography.bodySmall)
                                    OutlinedTextField(value = logDirInput, onValueChange = { logDirInput = it },
                                        label = { Text("日志目录（留空恢复默认）") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                                    TextButton(onClick = {
                                        service?.setGuetLogDirectory(logDirInput.trim().ifBlank { null })
                                        logStatus = service?.guetLogStatus().orEmpty()
                                    }) { Text("应用日志目录") }
                                }
                            }
                        }
                        item {
                            GuetSection("账号管理") {
                                Text("清除账号不会删除已导入课表。", style = MaterialTheme.typography.bodySmall)
                                OutlinedButton(onClick = { clearConfirmation = true },
                                    enabled = !busy && !savedUsername.isNullOrBlank()) { Text("清除已保存账号") }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun GuetSection(title: String, content: @Composable ColumnScope.() -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            content()
        }
    }
}

@Composable
private fun GuetSwitch(title: String, checked: Boolean, enabled: Boolean, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = change, enabled = enabled)
    }
}
