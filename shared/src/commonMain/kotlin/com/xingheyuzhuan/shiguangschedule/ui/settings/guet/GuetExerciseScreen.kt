package com.xingheyuzhuan.shiguangschedule.ui.settings.guet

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
    var query by remember { mutableStateOf(ExerciseQuery(ExerciseSection.RUN, date = date)) }
    var result by remember { mutableStateOf(ExerciseResult()) }
    var revision by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(false) }
    var authorizing by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf("") }

    LaunchedEffect(selected, query, revision) {
        if (service == null) return@LaunchedEffect
        loading = true
        notice = ""
        result = ExerciseResult()
        val active = selected ?: service.detect()
        channel = active
        result = service.query(active, query)
        loading = false
    }
    fun authorize(clear: Boolean) {
        val active = channel ?: return
        if (service == null || authorizing) return
        authorizing = true
        scope.launch {
            if (service.authorize(active, clear)) revision++
            else notice = "操作已取消或失败，独立授权需要 Android 9 或更高版本。"
            authorizing = false
        }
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
                    val filters = listOf(null, true, false)
                    ExerciseChoices(listOf("全部", "合格", "不合格"), filters.indexOf(query.passed), !authorizing) {
                        query = query.copy(passed = filters[it], page = 1)
                    }
                }
                ExerciseSection.POINTS -> item {
                    OutlinedTextField(date, { date = it }, Modifier.fillMaxWidth(), singleLine = true,
                        label = { Text("日期 YYYY-MM-DD") }, trailingIcon = {
                            TextButton(onClick = { query = query.copy(date = date); revision++ }, enabled = !authorizing) { Text("查询") }
                        })
                    Text("查询日期：" + query.date)
                }
                ExerciseSection.FACE -> item {
                    Text("本页仅显示状态，不读取图片或上传照片。校方照片仅可提交一次，上传错误或核验失败需本人携带身份证到体育部更正。")
                }
                ExerciseSection.SCORE -> Unit
            }
            if (loading || authorizing) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            if (notice.isNotEmpty()) item { Text(notice, color = MaterialTheme.colorScheme.error) }
            if (result.message.isNotEmpty()) item { Text(result.message) }
            if (result.needAuth) item {
                Button(onClick = { authorize(false) }, enabled = !authorizing) { Text("前往学校授权") }
            }
            if (!loading && result.rows.isEmpty() && result.message.isEmpty()) item { Text("暂无记录") }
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
