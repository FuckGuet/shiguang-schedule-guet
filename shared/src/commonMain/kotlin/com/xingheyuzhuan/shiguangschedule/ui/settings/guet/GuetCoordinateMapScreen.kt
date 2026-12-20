package com.xingheyuzhuan.shiguangschedule.ui.settings.guet

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.xingheyuzhuan.shiguangschedule.data.guet.*
import com.xingheyuzhuan.shiguangschedule.ui.schoolselection.web.PlatformBackHandler

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GuetCoordinateMapScreen(onBack: () -> Unit) {
    var latitude by rememberSaveable { mutableStateOf("") }
    var longitude by rememberSaveable { mutableStateOf("") }
    var title by rememberSaveable { mutableStateOf("地图标注") }
    // A default CRS could silently shift a valid point: the user must identify the source.
    var system by rememberSaveable { mutableStateOf<GuetCoordinateSystem?>(null) }
    var provider by rememberSaveable { mutableStateOf(GuetMapProvider.AMAP) }
    var message by remember { mutableStateOf("") }
    val platform = remember { GuetCampusPlatformRegistry.service }
    val coordinate = system?.let { GuetMapCoordinate.parse(latitude, longitude, it) }
    PlatformBackHandler(true, onBack)

    Scaffold(topBar = { TopAppBar(title = { Text("坐标跳转地图") }, navigationIcon = {
        TextButton(onClick = onBack) { Text("返回") }
    }) }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("只打开外部地图中的坐标标注，不在应用内规划路线或自动开始导航。坐标由你提供；楼栋图面位置不会转换成 GPS。", style = MaterialTheme.typography.bodySmall)
            OutlinedTextField(latitude, { latitude = it.take(20); message = "" }, label = { Text("纬度") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(longitude, { longitude = it.take(20); message = "" }, label = { Text("经度") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(title, { title = it.take(100) }, label = { Text("标注名称") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Text("坐标系（必须按数据来源确认；不确定时不要跳转）", style = MaterialTheme.typography.titleSmall)
            GuetCoordinateSystem.entries.forEach { option ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    RadioButton(selected = system == option, onClick = { system = option })
                    Text(option.label)
                }
            }
            Text("地图", style = MaterialTheme.typography.titleSmall)
            GuetMapProvider.entries.forEach { option ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    RadioButton(selected = provider == option, onClick = { provider = option })
                    Text(option.label)
                }
            }
            if (provider == GuetMapProvider.AMAP && system == GuetCoordinateSystem.BD09LL) {
                Text("高德标注不接受 BD-09LL。请提供 WGS84 或 GCJ-02 坐标；应用不会擅自转换。", color = MaterialTheme.colorScheme.error)
            }
            if (message.isNotBlank()) Text(message, color = MaterialTheme.colorScheme.error)
            Button(onClick = {
                val point = coordinate
                if (system == null) message = "请先核实并选择坐标来源的坐标系；不能默认当作 GPS。"
                else if (point == null) message = "坐标格式或范围无效，请填写有效纬度与经度。"
                else if (title.isBlank()) message = "请填写标注名称。"
                else if (!GuetMapHandoff.supported(provider, point.system)) message = "所选地图不支持该坐标系，未进行转换。"
                else if (platform?.openCoordinateMarker(provider, point, title.trim()) != true) message = "无法打开所选地图应用，或地图未安装。"
                else message = "已请求打开外部地图标注；请核对标注位置。"
            }, enabled = platform != null, modifier = Modifier.fillMaxWidth()) { Text("打开坐标标注") }
        }
    }
}
