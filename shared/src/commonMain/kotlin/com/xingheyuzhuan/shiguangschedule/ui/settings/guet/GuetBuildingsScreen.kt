package com.xingheyuzhuan.shiguangschedule.ui.settings.guet

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.xingheyuzhuan.shiguangschedule.data.guet.*
import com.xingheyuzhuan.shiguangschedule.ui.components.LocalScaffoldPadding
import com.xingheyuzhuan.shiguangschedule.ui.schoolselection.web.PlatformBackHandler

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GuetBuildingsScreen(onBack: () -> Unit) {
    var search by rememberSaveable { mutableStateOf("") }
    var selected by remember { mutableStateOf<GuetBuilding?>(null) }
    var external by remember { mutableStateOf<GuetBuilding?>(null) }
    var coordinates by rememberSaveable { mutableStateOf(false) }
    if (coordinates) {
        GuetCoordinateMapScreen(onBack = { coordinates = false })
        return
    }
    var message by remember { mutableStateOf("") }
    selected?.let { building ->
        GuetCampusMapScreen(onBack = { selected = null }, building = building)
        return
    }
    val bottomClearance = maxOf(LocalScaffoldPadding.current.calculateBottomPadding(), 88.dp) + 24.dp
    PlatformBackHandler(true, onBack)
    Scaffold(topBar = { TopAppBar(title = { Text("楼栋查找与地图导航") }, navigationIcon = {
        TextButton(onClick = onBack) { Text("返回") }
    }) }) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = bottomClearance),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item { Text("花江校区 · 示意图资料截至 ${GuetBuildings.SOURCE_DATE}。图面位置为人工核对的大致位置，不是经纬度；楼栋列表不含 GPS 坐标。地图搜索须自行核对校区与目的地。", style = MaterialTheme.typography.bodySmall) }
            item { OutlinedButton(onClick = { coordinates = true }, enabled = GuetCampusPlatformRegistry.service != null) { Text("已有坐标？跳转高德 / 百度标注") } }
            item { OutlinedTextField(value = search, onValueChange = { search = it }, label = { Text("楼栋名称 / 教学楼编号") }, singleLine = true, modifier = Modifier.fillMaxWidth()) }
            if (message.isNotBlank()) item { Text(message) }
            val buildings = GuetBuildings.search(search)
            if (buildings.isEmpty()) item { Text("此图面索引没有匹配项，不代表校园中不存在该楼栋。") }
            items(buildings, key = { it.name }) { building ->
                Text(building.name, style = MaterialTheme.typography.titleMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { selected = building }) { Text("在图上查看") }
                    TextButton(onClick = { external = building }, enabled = GuetCampusPlatformRegistry.service != null) { Text("用地图搜索") }
                }
                HorizontalDivider()
            }
        }
    }
    external?.let { building ->
        AlertDialog(onDismissRequest = { external = null }, title = { Text("用外部地图搜索") },
            text = { Text("将把“桂林电子科技大学 花江校区 ${building.name}”交给已安装的地图应用。没有可验证经纬度，不自动开始路线；请核对结果后自行导航。") },
            confirmButton = { TextButton(onClick = {
                external = null
                if (GuetCampusPlatformRegistry.service?.openBuildingSearch(building) != true) message = "未能打开地图搜索，请检查是否安装支持地图搜索的应用。"
            }) { Text("搜索目的地") } }, dismissButton = { TextButton(onClick = { external = null }) { Text("取消") } })
    }
}
