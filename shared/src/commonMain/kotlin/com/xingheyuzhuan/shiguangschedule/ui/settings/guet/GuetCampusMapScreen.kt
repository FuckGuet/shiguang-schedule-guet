package com.xingheyuzhuan.shiguangschedule.ui.settings.guet

import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.xingheyuzhuan.shiguangschedule.data.guet.GuetCampusMapViewport
import com.xingheyuzhuan.shiguangschedule.data.guet.GuetBuilding
import com.xingheyuzhuan.shiguangschedule.data.guet.GuetBuildings
import com.xingheyuzhuan.shiguangschedule.ui.schoolselection.web.PlatformBackHandler
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.vectorResource
import shiguangschedule.shared.generated.resources.*

/** guet.32: offline APK asset viewer, with no account, network, GPS or routing dependency. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GuetCampusMapScreen(onBack: () -> Unit, building: GuetBuilding? = null) {
    var viewport by remember { mutableStateOf(GuetCampusMapViewport()) }
    var size by remember { mutableStateOf(IntSize.Zero) }
    fun transform(zoom: Float, dx: Float = 0f, dy: Float = 0f) {
        viewport = viewport.transform(zoom, dx, dy, size.width.toFloat(), size.height.toFloat())
    }
    val gestures = rememberTransformableState { zoom, pan, _ -> transform(zoom, pan.x, pan.y) }
    PlatformBackHandler(true, onBack)
    Scaffold(topBar = {
        TopAppBar(title = { Text("花江校区示意图") }, navigationIcon = {
            IconButton(onClick = onBack) {
                Icon(vectorResource(Res.drawable.arrow_back_24px), contentDescription = "返回")
            }
        })
    }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            building?.let { Text("${it.name} · 图面大致位置，非 GPS 定位", Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.titleSmall) }
            Text("离线资料 · 图示数据截至 ${GuetCampusMapViewport.DATA_DATE} · 非实时导航",
                Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Box(Modifier.weight(1f).fillMaxWidth().clipToBounds()
                .onSizeChanged {
                    val firstSize = size == IntSize.Zero
                    size = it
                    viewport = if (firstSize && building != null) GuetBuildings.focus(building, it.width.toFloat(), it.height.toFloat())
                        else viewport.transform(1f, 0f, 0f, it.width.toFloat(), it.height.toFloat())
                }
                .transformable(gestures), contentAlignment = Alignment.Center) {
                Image(painterResource(Res.drawable.guet_huajiang_map),
                    contentDescription = "花江校区示意图，资料截至2023年7月1日，包含教学楼、宿舍、道路和校园设施",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize().graphicsLayer {
                        scaleX = viewport.scale
                        scaleY = viewport.scale
                        translationX = viewport.x
                        translationY = viewport.y
                    })
            }
            Row(Modifier.fillMaxWidth().padding(8.dp),
                horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { transform(1f / 1.5f) }, enabled = viewport.scale > 1f) {
                    Icon(vectorResource(Res.drawable.remove_24px), contentDescription = "缩小地图")
                }
                Text("${(viewport.scale * 100).toInt()}%", style = MaterialTheme.typography.labelLarge)
                IconButton(onClick = { transform(1.5f) }, enabled = viewport.scale < 6f) {
                    Icon(vectorResource(Res.drawable.add_24px), contentDescription = "放大地图")
                }
                IconButton(onClick = { viewport = GuetCampusMapViewport() }) {
                    Icon(vectorResource(Res.drawable.refresh_24px), contentDescription = "地图复位")
                }
            }
        }
    }
}
