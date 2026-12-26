package com.xingheyuzhuan.shiguangschedule.ui.settings.guet

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.xingheyuzhuan.shiguangschedule.data.guet.*
import com.xingheyuzhuan.shiguangschedule.ui.components.LocalScaffoldPadding
import com.xingheyuzhuan.shiguangschedule.ui.schoolselection.web.PlatformBackHandler
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import org.jetbrains.compose.resources.vectorResource
import shiguangschedule.shared.generated.resources.Res
import shiguangschedule.shared.generated.resources.arrow_back_24px
import shiguangschedule.shared.generated.resources.refresh_24px
import shiguangschedule.shared.generated.resources.search_24px
import kotlin.time.Clock

private val UNIT_PRESETS = listOf(
    "1-2 节" to listOf(1, 2),
    "3-4 节" to listOf(3, 4),
    "5-6 节" to listOf(5, 6),
    "7-8 节" to listOf(7, 8),
    "9-11 节" to listOf(9, 10, 11)
)

/** 纯原生空教室查询页面：直接调用本科教务同源只读接口，不再依赖 WebView。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GuetClassroomScreen(onBack: () -> Unit) {
    val service = remember { GuetAccountServiceRegistry.service }
    val scope = rememberCoroutineScope()

    val dateOptions = remember {
        val today = Clock.System.now().toLocalDateTime(TimeZone.currentSystemDefault()).date
        listOf(
            "今天" to today.toString(),
            "明天" to LocalDate.fromEpochDays(today.toEpochDays() + 1).toString(),
            "后天" to LocalDate.fromEpochDays(today.toEpochDays() + 2).toString()
        )
    }

    var campuses by remember { mutableStateOf<List<GuetCampusOption>>(emptyList()) }
    var buildings by remember { mutableStateOf<List<GuetBuildingOption>>(emptyList()) }
    var roomTypes by remember { mutableStateOf<List<GuetRoomTypeOption>>(emptyList()) }

    var selectedCampusId by rememberSaveable { mutableStateOf<String?>(null) }
    var selectedBuildingId by rememberSaveable { mutableStateOf<String?>(null) }
    var selectedRoomTypeId by rememberSaveable { mutableStateOf<String?>(null) }
    var selectedDate by rememberSaveable { mutableStateOf(dateOptions.first().second) }
    var selectedUnits by remember { mutableStateOf(setOf(1, 2)) }
    var filterKeyword by rememberSaveable { mutableStateOf("") }

    var loadingOptions by remember { mutableStateOf(false) }
    var querying by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    var failed by remember { mutableStateOf(false) }
    var rooms by remember { mutableStateOf<List<GuetFreeClassroom>>(emptyList()) }
    var hasQueried by remember { mutableStateOf(false) }
    var captchaChallenge by remember { mutableStateOf<GuetNativeAuthChallenge.Captcha?>(null) }
    var captchaBusy by remember { mutableStateOf(false) }
    var captchaError by remember { mutableStateOf("") }
    var pendingAfterCaptcha by remember { mutableStateOf<(() -> Unit)?>(null) }

    fun triggerCaptcha(onVerified: () -> Unit) {
        if (service == null || captchaBusy) return
        pendingAfterCaptcha = onVerified
        captchaBusy = true
        captchaError = ""
        scope.launch {
            try {
                val c = service.startAcademicCaptcha()
                if (c != null) captchaChallenge = c
                else {
                    failed = true
                    status = "拉取教务验证码失败，请重试"
                    pendingAfterCaptcha = null
                }
            } finally {
                captchaBusy = false
            }
        }
    }

    fun fetchOptions() {
        if (service == null) {
            failed = true
            status = "当前平台未提供原生空教室查询"
            return
        }
        loadingOptions = true
        failed = false
        status = "正在加载校区与教学楼..."
        scope.launch {
            try {
                val res = service.loadClassroomOptions()
                campuses = res.campuses
                buildings = res.buildings
                roomTypes = res.roomTypes
                if (selectedCampusId == null && campuses.isNotEmpty()) {
                    selectedCampusId = campuses.first().id
                }
                failed = !res.ok
                status = res.message
                if (res.needCaptcha) triggerCaptcha { fetchOptions() }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failed = true
                status = "加载筛选项失败：${e.message ?: "未知错误"}"
            } finally {
                loadingOptions = false
            }
        }
    }

    fun selectCampus(campusId: String?) {
        selectedCampusId = campusId
        selectedBuildingId = null
        if (service == null || campusId.isNullOrBlank()) return
        scope.launch {
            val loaded = runCatching { service.loadClassroomBuildings(campusId) }.getOrDefault(emptyList())
            if (loaded.isNotEmpty()) buildings = loaded
        }
    }

    fun executeQuery() {
        if (service == null || querying) return
        if (selectedUnits.isEmpty()) {
            failed = true
            status = "请至少选择一个节次"
            return
        }
        querying = true
        failed = false
        hasQueried = true
        status = "正在查询空闲教室..."
        scope.launch {
            try {
                val res = service.queryFreeClassrooms(
                    GuetClassroomQueryRequest(
                        campusId = selectedCampusId,
                        buildingId = selectedBuildingId,
                        roomTypeId = selectedRoomTypeId,
                        date = selectedDate,
                        units = selectedUnits.sorted()
                    )
                )
                rooms = res.rooms
                failed = !res.ok
                status = res.message
                if (res.needCaptcha) triggerCaptcha { executeQuery() }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failed = true
                status = "空教室查询失败：${e.message ?: "未知错误"}"
            } finally {
                querying = false
            }
        }
    }

    LaunchedEffect(Unit) { fetchOptions() }

    PlatformBackHandler(true, onBack)
    captchaChallenge?.let { challenge ->
        GuetNativeAuthDialog(
            title = "教务登录 · 图形验证码",
            challenge = challenge,
            busy = captchaBusy,
            error = captchaError,
            onDismiss = {
                captchaChallenge = null
                captchaError = ""
                pendingAfterCaptcha = null
            },
            onRefreshCaptcha = { sid ->
                if (service == null || captchaBusy) return@GuetNativeAuthDialog
                captchaBusy = true
                captchaError = ""
                scope.launch {
                    try {
                        service.refreshAcademicCaptcha(sid)?.let { captchaChallenge = it }
                            ?: run { captchaError = "刷新验证码失败，请重试" }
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
                            captchaChallenge = null
                            pendingAfterCaptcha = null
                            next?.invoke()
                        } else if (reply.needCaptcha) {
                            captchaError = reply.message
                            service.refreshAcademicCaptcha(sid)?.let { captchaChallenge = it }
                        } else {
                            captchaChallenge = null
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
    val bottomClearance = maxOf(LocalScaffoldPadding.current.calculateBottomPadding(), 88.dp) + 24.dp

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("空教室查询") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(vectorResource(Res.drawable.arrow_back_24px), contentDescription = "返回")
                    }
                },
                actions = {
                    IconButton(onClick = ::fetchOptions, enabled = !loadingOptions && !querying) {
                        Icon(vectorResource(Res.drawable.refresh_24px), contentDescription = "刷新筛选项")
                    }
                }
            )
        }
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            if (loadingOptions || querying) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
            }
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = bottomClearance),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("查询条件", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                if (campuses.size == 1) {
                                    Surface(
                                        shape = RoundedCornerShape(8.dp),
                                        color = MaterialTheme.colorScheme.secondaryContainer
                                    ) {
                                        Text(
                                            text = campuses.first().name,
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                        )
                                    }
                                }
                            }

                            Text("日期", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(dateOptions) { (label, isoDate) ->
                                    FilterChip(
                                        selected = selectedDate == isoDate,
                                        onClick = { selectedDate = isoDate },
                                        label = { Text("$label (${isoDate.takeLast(5)})") }
                                    )
                                }
                            }

                            Text("快捷节次", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(UNIT_PRESETS) { (label, preset) ->
                                    FilterChip(
                                        selected = selectedUnits == preset.toSet(),
                                        onClick = { selectedUnits = preset.toSet() },
                                        label = { Text(label) }
                                    )
                                }
                            }

                            Text("自定义节次（可多选）", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                items((1..11).toList()) { unit ->
                                    FilterChip(
                                        selected = unit in selectedUnits,
                                        onClick = {
                                            selectedUnits = if (unit in selectedUnits) selectedUnits - unit else selectedUnits + unit
                                        },
                                        label = { Text("第${unit}节") }
                                    )
                                }
                            }

                            if (campuses.size > 1) {
                                Text("校区", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    items(campuses) { campus ->
                                        FilterChip(
                                            selected = selectedCampusId == campus.id,
                                            onClick = { selectCampus(campus.id) },
                                            label = { Text(campus.name) }
                                        )
                                    }
                                }
                            }

                            if (buildings.isNotEmpty()) {
                                Text("教学楼", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    item {
                                        FilterChip(
                                            selected = selectedBuildingId == null,
                                            onClick = { selectedBuildingId = null },
                                            label = { Text("全部教学楼") }
                                        )
                                    }
                                    items(buildings) { building ->
                                        FilterChip(
                                            selected = selectedBuildingId == building.id,
                                            onClick = { selectedBuildingId = building.id },
                                            label = { Text(building.name) }
                                        )
                                    }
                                }
                            }

                            if (roomTypes.isNotEmpty()) {
                                Text("教室类型", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    item {
                                        FilterChip(
                                            selected = selectedRoomTypeId == null,
                                            onClick = { selectedRoomTypeId = null },
                                            label = { Text("全部类型") }
                                        )
                                    }
                                    items(roomTypes) { type ->
                                        FilterChip(
                                            selected = selectedRoomTypeId == type.id,
                                            onClick = { selectedRoomTypeId = type.id },
                                            label = { Text(type.name) }
                                        )
                                    }
                                }
                            }

                            Button(
                                onClick = ::executeQuery,
                                enabled = !querying && service != null && selectedUnits.isNotEmpty(),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(if (querying) "正在查询..." else "查询空教室")
                            }
                        }
                    }
                }

                if (status.isNotBlank()) {
                    item {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = if (failed) MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f)
                            else MaterialTheme.colorScheme.surfaceContainerLow,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = status,
                                modifier = Modifier.padding(14.dp),
                                style = MaterialTheme.typography.bodySmall,
                                color = if (failed) MaterialTheme.colorScheme.error
                                else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                if (rooms.isNotEmpty()) {
                    item {
                        OutlinedTextField(
                            value = filterKeyword,
                            onValueChange = { filterKeyword = it },
                            label = { Text("按教室名或教学楼过滤") },
                            leadingIcon = { Icon(vectorResource(Res.drawable.search_24px), contentDescription = null) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    val filtered = rooms.filter { r ->
                        filterKeyword.isBlank() ||
                            "${r.name} ${r.code} ${r.building} ${r.roomType}".contains(filterKeyword, ignoreCase = true)
                    }
                    if (filterKeyword.isNotBlank()) {
                        item {
                            Text(
                                text = "匹配 ${filtered.size} / ${rooms.size} 间",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    if (filtered.isEmpty()) {
                        item {
                            Text(
                                text = "未找到匹配“$filterKeyword”的空闲教室",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    items(filtered) { room ->
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(room.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                    val sub = listOf(room.building, room.floor.takeIf { it.isNotBlank() }?.let { "${it}层" }, room.roomType)
                                        .filterNotNull()
                                        .filter { it.isNotBlank() }
                                        .joinToString(" · ")
                                    if (sub.isNotBlank()) {
                                        Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                                if (room.seats.isNotBlank()) {
                                    AssistChip(
                                        onClick = {},
                                        enabled = false,
                                        label = { Text("${room.seats} 座") }
                                    )
                                }
                            }
                        }
                    }
                } else if (hasQueried && !querying && !failed) {
                    item {
                        Text(
                            "暂无符合条件的空闲教室，可切换日期、节次或教学楼重试。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}
