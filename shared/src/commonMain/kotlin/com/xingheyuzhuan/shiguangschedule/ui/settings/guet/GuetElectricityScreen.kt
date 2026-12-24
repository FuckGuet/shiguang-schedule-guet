package com.xingheyuzhuan.shiguangschedule.ui.settings.guet

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.xingheyuzhuan.shiguangschedule.data.guet.GuetCampusPlatformRegistry
import com.xingheyuzhuan.shiguangschedule.data.guet.GuetElectricityRequest
import com.xingheyuzhuan.shiguangschedule.data.guet.GuetElectricitySavedRoom
import com.xingheyuzhuan.shiguangschedule.data.guet.GuetServicePortal
import com.xingheyuzhuan.shiguangschedule.ui.schoolselection.web.PlatformBackHandler

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GuetElectricityScreen(onBack: () -> Unit) {
    val platform = remember { GuetCampusPlatformRegistry.service }
    val saved = remember(platform) { platform?.loadSavedElectricityRoom() ?: GuetElectricitySavedRoom() }
    var rawMode by rememberSaveable { mutableStateOf(saved.rawMode) }
    var building by rememberSaveable { mutableStateOf(saved.building) }
    var dorm by rememberSaveable { mutableStateOf(saved.dorm) }
    var rawRoom by rememberSaveable { mutableStateOf(saved.rawRoom) }
    var paymentConfirmation by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf<String?>(null) }

    val cleanBuilding = building.trim()
    val cleanDorm = dorm.trim()
    val resolvedRoomCode = if (rawMode) {
        rawRoom.trim()
    } else if (cleanBuilding.isNotEmpty() && cleanDorm.isNotEmpty()) {
        "y$cleanBuilding$cleanDorm"
    } else {
        ""
    }
    val canQuery = GuetElectricityRequest.validCode(resolvedRoomCode) && platform != null

    PlatformBackHandler(true, onBack)
    Scaffold(topBar = {
        TopAppBar(
            title = { Text("电费查询与充值") },
            navigationIcon = { TextButton(onClick = onBack) { Text("返回") } }
        )
    }) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 104.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("学校用电记录", style = MaterialTheme.typography.titleLarge)
                    TextButton(onClick = {
                        rawMode = !rawMode
                        notice = null
                    }) {
                        Text(if (rawMode) "切回楼栋+宿舍" else "直接输入完整编码")
                    }
                }
            }

            if (!rawMode) {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        OutlinedTextField(
                            value = building,
                            onValueChange = {
                                building = it.filter { ch -> ch.isLetterOrDigit() }.take(8)
                                notice = null
                            },
                            label = { Text("楼栋号") },
                            placeholder = { Text("如 22") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii),
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = dorm,
                            onValueChange = {
                                dorm = it.filter { ch -> ch.isLetterOrDigit() }.take(12)
                                notice = null
                            },
                            label = { Text("宿舍号") },
                            placeholder = { Text("如 205") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii),
                            modifier = Modifier.weight(1.4f)
                        )
                    }
                }
                item {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = if (resolvedRoomCode.isNotEmpty()) "将查询房间编码：$resolvedRoomCode" else "规则：y + 楼栋号 + 宿舍号（例：22 栋 205 → y22205）",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = if (resolvedRoomCode.isNotEmpty()) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (resolvedRoomCode.isNotEmpty()) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            } else {
                item {
                    OutlinedTextField(
                        value = rawRoom,
                        onValueChange = { rawRoom = it.take(32); notice = null },
                        label = { Text("完整房间编码") },
                        placeholder = { Text("例如 y22205") },
                        supportingText = { Text("原样作为 roomno 查询学校电表系统（如 y22205）。") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            item {
                Text(
                    "查询会先在应用的学校页面完成验证，再用原生 GET 读取学校返回的 XML；不发送教务账号或教务 Cookie。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            item {
                Button(
                    onClick = {
                        notice = null
                        platform?.saveElectricityRoom(
                            GuetElectricitySavedRoom(
                                rawMode = rawMode,
                                building = cleanBuilding,
                                dorm = cleanDorm,
                                rawRoom = rawRoom.trim()
                            )
                        )
                        val opened = platform?.openElectricityQuery(resolvedRoomCode) == true
                        if (!opened) notice = "未能打开学校查询页，请重试"
                    },
                    enabled = canQuery,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(if (resolvedRoomCode.isNotEmpty()) "查询 $resolvedRoomCode 电费" else "查询电费")
                }
            }
            if (building.isNotEmpty() || dorm.isNotEmpty() || rawRoom.isNotEmpty()) {
                item {
                    Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
                        TextButton(onClick = {
                            rawMode = false
                            building = ""
                            dorm = ""
                            rawRoom = ""
                            notice = null
                            platform?.saveElectricityRoom(GuetElectricitySavedRoom())
                        }) {
                            Text("清除已记住的宿舍")
                        }
                    }
                }
            }
            notice?.let { item { Text(it, color = MaterialTheme.colorScheme.error) } }
            item { HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp)) }
            item { Text("学校充值", style = MaterialTheme.typography.titleLarge) }
            item {
                Text(
                    "打开 pay.guet.edu.cn 官方电费页。登录、房间核对、金额及付款均由你在学校支付页面确认；本应用不代付，也不以跳转成功表示到账。",
                    style = MaterialTheme.typography.bodyMedium
                )
            }
            item {
                OutlinedButton(
                    onClick = { paymentConfirmation = true },
                    enabled = platform != null
                ) { Text("前往学校充值页") }
            }
        }
    }
    if (paymentConfirmation) AlertDialog(
        onDismissRequest = { paymentConfirmation = false },
        title = { Text("打开学校支付平台") },
        text = { Text("将使用系统浏览器打开 pay.guet.edu.cn。请核对学校、房间、金额及收款方后自行付款。此操作不会从应用自动提交订单。") },
        confirmButton = {
            TextButton(onClick = {
                paymentConfirmation = false
                if (platform?.openPortal(GuetServicePortal.ELECTRICITY_PAYMENT) != true) {
                    notice = "无法打开学校充值页，请检查是否安装浏览器"
                }
            }) { Text("打开学校页面") }
        },
        dismissButton = { TextButton(onClick = { paymentConfirmation = false }) { Text("取消") } }
    )
}
