package com.xingheyuzhuan.shiguangschedule.ui.settings.guet

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.xingheyuzhuan.shiguangschedule.data.guet.GuetLibraryBook
import com.xingheyuzhuan.shiguangschedule.data.guet.GuetLibraryHolding
import com.xingheyuzhuan.shiguangschedule.data.guet.GuetLibraryServiceRegistry
import com.xingheyuzhuan.shiguangschedule.ui.schoolselection.web.PlatformBackHandler
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GuetLibraryScreen(onBack: () -> Unit) {
    val service = remember { GuetLibraryServiceRegistry.service }
    val scope = rememberCoroutineScope()

    var keyword by rememberSaveable { mutableStateOf("") }
    var page by rememberSaveable { mutableIntStateOf(1) }
    var loading by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var books by remember { mutableStateOf<List<GuetLibraryBook>>(emptyList()) }
    var hasSearched by remember { mutableStateOf(false) }

    var expandedRecno by remember { mutableStateOf<String?>(null) }
    var holdingsMap by remember { mutableStateOf<Map<String, List<GuetLibraryHolding>>>(emptyMap()) }
    var holdingsLoading by remember { mutableStateOf<String?>(null) }
    var positionMap by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var positionLoading by remember { mutableStateOf<String?>(null) }

    fun runSearch(targetPage: Int) {
        val kw = keyword.trim()
        if (kw.isEmpty() || service == null || loading) return
        loading = true
        errorMsg = null
        expandedRecno = null
        scope.launch {
            service.search(kw, targetPage).onSuccess { list ->
                page = targetPage
                books = list
                hasSearched = true
            }.onFailure { err ->
                errorMsg = err.message ?: "检索失败，请检查校园网络后重试"
            }
            loading = false
        }
    }

    fun loadHoldings(book: GuetLibraryBook) {
        if (book.recno.isBlank() || service == null) return
        if (expandedRecno == book.recno) {
            expandedRecno = null
            return
        }
        expandedRecno = book.recno
        if (holdingsMap.containsKey(book.recno)) return
        holdingsLoading = book.recno
        scope.launch {
            service.holdings(book.recno).onSuccess { list ->
                holdingsMap = holdingsMap + (book.recno to list)
            }.onFailure { err ->
                errorMsg = err.message ?: "获取馆藏失败"
            }
            holdingsLoading = null
        }
    }

    fun loadPosition(barcode: String) {
        if (barcode.isBlank() || service == null || positionLoading != null) return
        positionLoading = barcode
        scope.launch {
            service.shelfPosition(barcode).onSuccess { pos ->
                positionMap = positionMap + (barcode to pos)
            }.onFailure { err ->
                positionMap = positionMap + (barcode to "定位失败：${err.message ?: "网络异常"}")
            }
            positionLoading = null
        }
    }

    PlatformBackHandler(true, onBack)
    Scaffold(topBar = {
        TopAppBar(
            title = { Text("图书馆馆藏检索") },
            navigationIcon = { TextButton(onClick = onBack) { Text("返回") } }
        )
    }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 104.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = keyword,
                            onValueChange = { keyword = it },
                            label = { Text("书名 / 作者 / ISBN") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(onSearch = { runSearch(1) }),
                            modifier = Modifier.weight(1f)
                        )
                        Button(
                            onClick = { runSearch(1) },
                            enabled = keyword.isNotBlank() && !loading && service != null
                        ) { Text("检索") }
                    }
                }
                item {
                    Text(
                        "免登录公开检索桂电图书馆（opac.guet.edu.cn），点击书目可展开馆藏状态与书架定位。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                errorMsg?.let { msg ->
                    item { Text(msg, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
                }
                if (hasSearched && books.isEmpty() && !loading && errorMsg == null) {
                    item { Text("未检索到相关图书，请尝试更换关键词。") }
                }
                items(books, key = { it.recno.ifBlank { it.title } }) { book ->
                    val isExpanded = expandedRecno == book.recno
                    OutlinedCard(
                        onClick = { loadHoldings(book) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(book.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                            book.meta.forEach { (k, v) ->
                                Text(
                                    "$k：$v",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            if (isExpanded) {
                                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                                when {
                                    holdingsLoading == book.recno -> {
                                        Text("正在查询馆藏状态…", style = MaterialTheme.typography.bodySmall)
                                    }
                                    holdingsMap[book.recno].isNullOrEmpty() -> {
                                        Text("暂无馆藏复本信息", style = MaterialTheme.typography.bodySmall)
                                    }
                                    else -> {
                                        holdingsMap[book.recno]!!.forEach { holding ->
                                            Surface(
                                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                                                shape = MaterialTheme.shapes.small,
                                                modifier = Modifier.fillMaxWidth()
                                            ) {
                                                Column(
                                                    modifier = Modifier.padding(10.dp),
                                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                                ) {
                                                    Row(
                                                        modifier = Modifier.fillMaxWidth(),
                                                        horizontalArrangement = Arrangement.SpaceBetween,
                                                        verticalAlignment = Alignment.CenterVertically
                                                    ) {
                                                        Text(
                                                            text = "${holding.location.ifBlank { "未知馆藏地" }} · ${holding.status.ifBlank { "状态未知" }}",
                                                            style = MaterialTheme.typography.labelLarge,
                                                            color = MaterialTheme.colorScheme.primary
                                                        )
                                                        if (holding.barcode.isNotBlank()) {
                                                            TextButton(
                                                                onClick = { loadPosition(holding.barcode) },
                                                                enabled = positionLoading == null
                                                            ) {
                                                                Text(if (positionLoading == holding.barcode) "定位中…" else "查架位")
                                                            }
                                                        }
                                                    }
                                                    if (holding.callNo.isNotBlank()) {
                                                        Text("索书号：${holding.callNo}", style = MaterialTheme.typography.bodySmall)
                                                    }
                                                    if (holding.barcode.isNotBlank()) {
                                                        Text("条码号：${holding.barcode}", style = MaterialTheme.typography.bodySmall)
                                                    }
                                                    positionMap[holding.barcode]?.let { pos ->
                                                        Text(
                                                            "架位：$pos",
                                                            style = MaterialTheme.typography.bodySmall,
                                                            fontWeight = FontWeight.Medium
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                if (hasSearched && (page > 1 || books.size >= 10)) {
                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            OutlinedButton(
                                onClick = { runSearch(page - 1) },
                                enabled = page > 1 && !loading
                            ) { Text("上一页") }
                            Text("第 $page 页", modifier = Modifier.align(Alignment.CenterVertically))
                            OutlinedButton(
                                onClick = { runSearch(page + 1) },
                                enabled = books.size >= 10 && !loading
                            ) { Text("下一页") }
                        }
                    }
                }
            }
        }
    }
}
