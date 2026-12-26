package com.xingheyuzhuan.shiguangschedule.ui.settings.guet

import androidx.compose.foundation.Image
import androidx.compose.ui.graphics.Color
import kotlinx.datetime.*
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.xingheyuzhuan.shiguangschedule.data.guet.*
import com.xingheyuzhuan.shiguangschedule.ui.schoolselection.web.PlatformBackHandler
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GuetExerciseScreen(onBack: () -> Unit) {
    PlatformBackHandler(true, onBack)
    val service = GuetExerciseServiceRegistry.service
    val scope = rememberCoroutineScope()
    var selected by remember { mutableStateOf<GuetExerciseChannel?>(null) }
    var channel by remember { mutableStateOf<GuetExerciseChannel?>(null) }
    var date by remember { mutableStateOf(service?.today().orEmpty()) }
    var query by remember { mutableStateOf(ExerciseQuery(ExerciseSection.POINTS, date = date)) }
    var result by remember { mutableStateOf(ExerciseResult()) }
    var revision by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(false) }
    var authorizing by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf("") }
    var authChallenge by remember { mutableStateOf<GuetNativeAuthChallenge?>(null) }
    var authError by remember { mutableStateOf("") }
    var feedback by remember { mutableStateOf("") }
    var confirming by remember(query, selected, revision) { mutableStateOf(false) }
    fun photoAction(refresh: Boolean = true, action: suspend () -> String) {
        if (loading || authorizing) return
        authorizing = true
        scope.launch {
            try {
                feedback = action()
                if (refresh) revision++ else result = result.copy(face = null)
            } finally { authorizing = false }
        }
    }
    val face = result.face
    val activeChannel = channel
    val draftId = face?.draftId
    if (confirming && face != null && draftId != null && service != null && activeChannel != null) {
        var checked by remember { mutableStateOf(false) }
        AlertDialog(onDismissRequest = { confirming = false }, title = { Text("确认提交人脸照片？") },
            text = {
                Column {
                    face.draft?.let { Image(it, "即将提交的照片", Modifier.fillMaxWidth().height(140.dp)) }
                    if (face.existing) Text("校方已有照片，再次提交可能被拒绝。", color = MaterialTheme.colorScheme.error)
                    Text("仅可提交一次，错误需携身份证到体育部更正。")
                    if (activeChannel == GuetExerciseChannel.CAMPUS_DIRECT) Text("当前为 HTTP 明文传输，请确认网络可信。")
                    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        Checkbox(checked, { checked = it })
                        Text("我已核对本人照片并知晓上述规则")
                    }
                }
            }, confirmButton = {
                Button(onClick = {
                    confirming = false
                    photoAction { service.submitFace(activeChannel, draftId) }
                }, enabled = checked && !loading && !authorizing) { Text("确认提交") }
            }, dismissButton = { TextButton({ confirming = false }) { Text("取消") } })
    }

    LaunchedEffect(selected, query, revision) {
        if (service == null) return@LaunchedEffect
        if (query.section != ExerciseSection.FACE) feedback = ""
        loading = true
        notice = ""
        authError = ""
        result = ExerciseResult()
        val active = selected ?: service.detect()
        channel = active
        val fetched = service.query(active, query)
        result = fetched
        authChallenge = fetched.authChallenge
        loading = false
    }
    fun authorize(clear: Boolean) {
        val active = channel ?: return
        if (service == null || authorizing) return
        authorizing = true
        scope.launch {
            if (clear) {
                result = ExerciseResult()
                feedback = ""
                authChallenge = null
            }
            if (runCatching { service.authorize(active, clear) }.getOrDefault(false)) {
                authChallenge = null
                revision++
            } else {
                notice = "操作已取消或失败，独立授权需要 Android 9 或更高版本。"
            }
            authorizing = false
        }
    }
    val pendingAuth = authChallenge
    if (pendingAuth != null && service != null && activeChannel != null) {
        GuetNativeAuthDialog(
            title = "智慧体育 · 统一身份认证",
            challenge = pendingAuth,
            busy = authorizing,
            error = authError,
            onDismiss = {
                authChallenge = null
                authError = ""
            },
            onSubmitCredentials = { user, pass, save ->
                if (authorizing) return@GuetNativeAuthDialog
                authorizing = true
                authError = ""
                scope.launch {
                    try {
                        val reply = service.loginNative(activeChannel, user, pass, save)
                        if (!reply.needAuth) {
                            authChallenge = null
                            revision++
                        } else {
                            authChallenge = reply.authChallenge ?: pendingAuth
                            authError = reply.message
                        }
                    } finally {
                        authorizing = false
                    }
                }
            },
            onSubmitCaptcha = { sessionId, code ->
                if (authorizing) return@GuetNativeAuthDialog
                authorizing = true
                authError = ""
                scope.launch {
                    try {
                        val reply = service.submitAuthCaptcha(activeChannel, sessionId, code)
                        if (!reply.needAuth) {
                            authChallenge = null
                            revision++
                        } else {
                            authChallenge = reply.authChallenge ?: pendingAuth
                            authError = reply.message
                        }
                    } finally {
                        authorizing = false
                    }
                }
            },
            onRefreshCaptcha = { sessionId ->
                if (authorizing) return@GuetNativeAuthDialog
                authorizing = true
                authError = ""
                scope.launch {
                    try {
                        val refreshed = service.refreshAuthCaptcha(sessionId)
                        if (refreshed != null) authChallenge = refreshed
                        else authError = "刷新验证码失败，请重试"
                    } finally {
                        authorizing = false
                    }
                }
            },
            onSendDynamicCode = { sessionId ->
                if (authorizing) return@GuetNativeAuthDialog
                authorizing = true
                authError = ""
                scope.launch {
                    try {
                        val updated = service.sendAuthDynamicCode(sessionId)
                        if (updated != null) authChallenge = updated
                        else authError = "发送动态码失败，请重试"
                    } finally {
                        authorizing = false
                    }
                }
            },
            onSubmitDynamicCode = { sessionId, code ->
                if (authorizing) return@GuetNativeAuthDialog
                authorizing = true
                authError = ""
                scope.launch {
                    try {
                        val reply = service.submitAuthDynamicCode(activeChannel, sessionId, code)
                        if (!reply.needAuth) {
                            authChallenge = null
                            revision++
                        } else {
                            authChallenge = reply.authChallenge ?: pendingAuth
                            authError = reply.message
                        }
                    } finally {
                        authorizing = false
                    }
                }
            },
            onFallbackWeb = {
                authChallenge = null
                authorize(false)
            }
        )
    }
    Scaffold(topBar = {
        TopAppBar(title = { Text("智慧体育") },
            navigationIcon = { TextButton(onClick = onBack) { Text("返回") } },
            actions = {
                TextButton(onClick = { revision++ }, enabled = !loading && !authorizing) { Text("刷新") }
            })
    }) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 104.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (service == null) {
                item { Text("当前平台暂不支持智慧体育。") }
                return@LazyColumn
            }
            item {
                ExerciseChoices(listOf("自动", "校内直连", "WebVPN"), selected?.ordinal?.plus(1) ?: 0, !authorizing) {
                    selected = GuetExerciseChannel.entries.getOrNull(it - 1)
                }
                Text(when (channel) {
                    null -> "正在检测网络…"
                    GuetExerciseChannel.CAMPUS_DIRECT -> "当前为 HTTP 明文直连，请仅在可信校园网使用。"
                    GuetExerciseChannel.WEBVPN -> "当前经学校 WebVPN 访问。"
                }, style = MaterialTheme.typography.bodySmall)
            }
            item {
                ExerciseChoices(ExerciseSection.entries.map { it.title }, query.section.ordinal, !authorizing) {
                    query = query.copy(section = ExerciseSection.entries[it], page = 1)
                }
            }
            when (query.section) {
                ExerciseSection.RUN -> item {
                    result.summary?.let { summary ->
                        RunCard {
                            Text(summary.semesterName + "跑步统计", style = MaterialTheme.typography.titleMedium)
                            HorizontalDivider()
                            Metrics("已完成里程" to summary.completedDistance, "目标里程" to summary.targetDistance,
                                "合格次数" to summary.passCount, highlight = true)
                        }
                        Spacer(Modifier.height(8.dp))
                    }
                    val filters = listOf(null, true, false)
                    ExerciseChoices(listOf("全部", "合格", "不合格"), filters.indexOf(query.passed), !authorizing) {
                        query = query.copy(passed = filters[it], page = 1)
                    }
                }
                ExerciseSection.POINTS -> item {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                        listOf("前一天", "今天", "后一天").forEachIndexed { index, label ->
                            TextButton(onClick = {
                                val today = service.today()
                                date = if (index == 1) today else runCatching {
                                    LocalDate.parse(query.date).plus(index - 1, DateTimeUnit.DAY).toString()
                                }.getOrDefault(today)
                                query = query.copy(date = date)
                                revision++
                            }, enabled = !authorizing) { Text(label) }
                        }
                    }
                    OutlinedTextField(date, { date = it }, Modifier.fillMaxWidth(), singleLine = true,
                        label = { Text("日期 YYYY-MM-DD") }, trailingIcon = {
                            TextButton(onClick = { query = query.copy(date = date); revision++ }, enabled = !authorizing) { Text("查询") }
                        })
                    Text("查询日期：" + query.date)
                }
                ExerciseSection.FACE -> item {
                    Text("校方照片仅可提交一次，错误需携身份证到体育部更正。")
                    if (feedback.isNotBlank()) Text(feedback)
                    val enabled = !authorizing && !loading
                    face?.school?.let { Image(it, "校方照片", Modifier.fillMaxWidth().height(180.dp)) }
                    face?.draft?.let {
                        Text("待提交照片")
                        Image(it, "本地预览", Modifier.fillMaxWidth().height(180.dp))
                    }
                    Row {
                        OutlinedButton({ photoAction { service.pickFace() } }, enabled = enabled && face != null) { Text("选择照片") }
                        Spacer(Modifier.width(8.dp))
                        Button({ confirming = true }, enabled = enabled && draftId != null) { Text("提交人脸照片") }
                    }
                    TextButton({ photoAction(false) {
                        if (service.clearFaces()) "已清除本地加密照片，刷新可重新读取校方照片。" else "清除失败，请重试。"
                    } }, enabled = enabled) { Text("清除本地加密照片") }
                }
                ExerciseSection.SCORE -> Unit
            }
            if (loading || authorizing) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            if (notice.isNotEmpty()) item { Text(notice, color = MaterialTheme.colorScheme.error) }
            if (result.message.isNotEmpty()) item { Text(result.message) }
            if (result.needAuth) item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            authError = ""
                            authChallenge = result.authChallenge ?: GuetNativeAuthChallenge.Credentials(
                                initialUsername = service.savedUsername()
                            )
                        },
                        enabled = !authorizing
                    ) { Text("拾光原生登录") }
                    OutlinedButton(onClick = { authorize(false) }, enabled = !authorizing) { Text("网页授权兜底") }
                }
            }
            if (query.section == ExerciseSection.RUN) items(result.records) { RunDetails(it) }
            if (!loading && result.records.isEmpty() && result.rows.isEmpty() && result.message.isEmpty()) item { Text("暂无记录") }
            items(result.rows) { row ->
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(row.title, style = MaterialTheme.typography.titleMedium)
                        Text(row.detail, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
            if (query.section == ExerciseSection.RUN && (query.page > 1 || result.more)) item {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    TextButton({ query = query.copy(page = query.page - 1) }, enabled = query.page > 1 && !authorizing) { Text("上一页") }
                    Text("第 ${query.page} 页", Modifier.padding(top = 12.dp))
                    TextButton({ query = query.copy(page = query.page + 1) }, enabled = result.more && !authorizing) { Text("下一页") }
                }
            }
            item { TextButton({ authorize(true) }, enabled = !loading && !authorizing) { Text("清除智慧体育会话") } }
        }
    }
}

@Composable
private fun ExerciseChoices(labels: List<String>, selected: Int, enabled: Boolean, choose: (Int) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        labels.forEachIndexed { index, label ->
            FilterChip(selected = index == selected, onClick = { choose(index) }, enabled = enabled, label = { Text(label) })
        }
    }
}

@Composable
private fun RunCard(content: @Composable ColumnScope.() -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
    }
}

@Composable
private fun Metrics(vararg values: Pair<String, String>, highlight: Boolean = false) {
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
        values.forEachIndexed { index, (label, value) ->
            if (index > 0) VerticalDivider()
            Column(Modifier.weight(1f), horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally) {
                Text(label, style = MaterialTheme.typography.labelMedium)
                Text(value, style = MaterialTheme.typography.titleMedium, color = when {
                    highlight && index == 0 -> Color(0xFF3087EB)
                    highlight && index == 2 -> Color(0xFF169764)
                    else -> LocalContentColor.current
                })
            }
        }
    }
}

@Composable
private fun RunDetails(run: ExerciseRunRecord) = RunCard {
    Metrics("跑步距离" to run.distance, "跑步时间" to run.duration, "跑步速度" to run.speed)
    HorizontalDivider()
    listOf("学期" to run.semesterName, "开始时间" to run.start, "结束时间" to run.end,
        "总时间" to run.duration, "合格距离" to run.validDistance).forEach { (key, value) ->
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(key)
            Text(value)
        }
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text("是否合格")
        val color = when (run.passed) {
            true -> Color(0xFF087549)
            false -> Color(0xFFB3261E)
            null -> Color.DarkGray
        }
        Surface(shape = androidx.compose.foundation.shape.CircleShape, color = color) {
            Text(when (run.passed) { true -> "合格"; false -> "不合格"; null -> "待确认" },
                Modifier.padding(horizontal = 12.dp, vertical = 2.dp), color = Color.White)
        }
    }
}
