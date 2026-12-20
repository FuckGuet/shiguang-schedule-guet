package com.xingheyuzhuan.shiguangschedule.ui.settings.guet

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.xingheyuzhuan.shiguangschedule.data.guet.GuetCampusPlatformRegistry
import com.xingheyuzhuan.shiguangschedule.data.guet.GuetElectricityRequest
import com.xingheyuzhuan.shiguangschedule.data.guet.GuetServicePortal
import com.xingheyuzhuan.shiguangschedule.ui.schoolselection.web.PlatformBackHandler

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GuetElectricityScreen(onBack: () -> Unit) {
    var room by rememberSaveable { mutableStateOf("") }
    var paymentConfirmation by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf<String?>(null) }
    val platform = remember { GuetCampusPlatformRegistry.service }
    PlatformBackHandler(true, onBack)
    Scaffold(topBar = { TopAppBar(title = { Text("电费查询与充值") }, navigationIcon = {
        TextButton(onClick = onBack) { Text("返回") }
    }) }) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item { Text("学校用电记录", style = MaterialTheme.typography.titleLarge) }
            item { OutlinedTextField(value = room, onValueChange = { room = it.take(32); notice = null },
                label = { Text("完整房间编码") },
                supportingText = { Text("填写学校电表系统的完整编码（字母或数字，原样作为 roomno）。不自动拼接校区/单元。") },
                singleLine = true, modifier = Modifier.fillMaxWidth()) }
            item { Text("查询会先在应用的学校页面完成验证，再用原生 GET 读取学校返回的 XML；不发送教务账号或教务 Cookie。", style = MaterialTheme.typography.bodySmall) }
            item { Button(onClick = {
                notice = null
                val opened = platform?.openElectricityQuery(room.trim()) == true
                if (!opened) notice = "未能打开学校查询页，请重试"
            }, enabled = GuetElectricityRequest.validCode(room.trim()) && platform != null) { Text("查询电费") } }
            notice?.let { item { Text(it) } }
            item { HorizontalDivider() }
            item { Text("学校充值", style = MaterialTheme.typography.titleLarge) }
            item { Text("打开 pay.guet.edu.cn 官方电费页。登录、房间核对、金额及付款均由你在学校支付页面确认；本应用不代付，也不以跳转成功表示到账。", style = MaterialTheme.typography.bodyMedium) }
            item { OutlinedButton(onClick = { paymentConfirmation = true }, enabled = platform != null) { Text("前往学校充值页") } }
        }
    }
    if (paymentConfirmation) AlertDialog(onDismissRequest = { paymentConfirmation = false },
        title = { Text("打开学校支付平台") },
        text = { Text("将使用系统浏览器打开 pay.guet.edu.cn。请核对学校、房间、金额及收款方后自行付款。此操作不会从应用自动提交订单。") },
        confirmButton = { TextButton(onClick = {
            paymentConfirmation = false
            if (platform?.openPortal(GuetServicePortal.ELECTRICITY_PAYMENT) != true) notice = "无法打开学校充值页，请检查是否安装浏览器"
        }) { Text("打开学校页面") } }, dismissButton = { TextButton(onClick = { paymentConfirmation = false }) { Text("取消") } })
}
