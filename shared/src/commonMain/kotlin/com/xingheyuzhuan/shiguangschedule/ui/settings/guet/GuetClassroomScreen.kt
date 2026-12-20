package com.xingheyuzhuan.shiguangschedule.ui.settings.guet

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GuetClassroomScreen(onBack: () -> Unit) {
    com.xingheyuzhuan.shiguangschedule.ui.schoolselection.web.PlatformBackHandler(true, onBack)
    Scaffold(topBar = {
        TopAppBar(title = { Text("空教室查询") }, navigationIcon = {
            TextButton(onClick = onBack) { Text("返回") }
        })
    }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            Text("空教室页面需要本科独立 CAS 会话。当前原生 LDAP 登录凭据不是该 CAS 令牌；未做令牌交换，页面会按学校登录要求处理。未登录页面会跳到本站登录页。动态筛选协议尚未验证，未知请求仍会被阻止，不自动提交表单。", 
                modifier = Modifier.padding(12.dp), style = MaterialTheme.typography.bodySmall)
            GuetClassroomWebView(Modifier.weight(1f).fillMaxWidth())
        }
    }
}

@Composable
expect fun GuetClassroomWebView(modifier: Modifier)
