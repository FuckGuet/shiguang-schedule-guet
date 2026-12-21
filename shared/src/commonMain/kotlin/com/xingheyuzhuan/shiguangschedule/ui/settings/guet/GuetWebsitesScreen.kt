package com.xingheyuzhuan.shiguangschedule.ui.settings.guet

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.xingheyuzhuan.shiguangschedule.data.guet.GuetCampusPlatformRegistry
import com.xingheyuzhuan.shiguangschedule.data.guet.GuetCommonWebsites
import com.xingheyuzhuan.shiguangschedule.ui.schoolselection.web.PlatformBackHandler

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GuetWebsitesScreen(onBack: () -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    val platform = remember { GuetCampusPlatformRegistry.service }

    val filtered = remember(query) {
        val kw = query.trim()
        if (kw.isEmpty()) GuetCommonWebsites.entries
        else GuetCommonWebsites.entries.filter {
            it.title.contains(kw, ignoreCase = true) ||
                it.description.contains(kw, ignoreCase = true) ||
                it.url.contains(kw, ignoreCase = true)
        }
    }

    PlatformBackHandler(true, onBack)
    Scaffold(topBar = {
        TopAppBar(
            title = { Text("常用官方站点") },
            navigationIcon = { TextButton(onClick = onBack) { Text("返回") } }
        )
    }) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 104.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it; errorMsg = null },
                    label = { Text("搜索站点名称或网址") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
            item {
                Text(
                    "所有站点均使用系统浏览器直接打开学校官方 HTTPS 页面，不携带或外发教务凭据。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            errorMsg?.let { msg ->
                item { Text(msg, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            }
            filtered.groupBy { it.group }.forEach { (group, sites) ->
                item {
                    Text(
                        text = group,
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.padding(top = 6.dp)
                    )
                }
                items(sites, key = { it.url }) { site ->
                    OutlinedCard(
                        onClick = {
                            errorMsg = null
                            if (platform?.openExternalUrl(site.url) != true) {
                                errorMsg = "无法打开 ${site.title}，请检查设备是否安装浏览器。"
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(site.title, style = MaterialTheme.typography.titleSmall)
                                Text(
                                    site.description,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    site.url,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            TextButton(onClick = {
                                errorMsg = null
                                if (platform?.openExternalUrl(site.url) != true) {
                                    errorMsg = "无法打开 ${site.title}，请检查设备是否安装浏览器。"
                                }
                            }) { Text("打开") }
                        }
                    }
                }
            }
        }
    }
}
