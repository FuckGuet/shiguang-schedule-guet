package com.xingheyuzhuan.shiguangschedule.ui.guet.courses

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import com.xingheyuzhuan.shiguangschedule.BuildConfig
import com.xingheyuzhuan.shiguangschedule.data.guet.*
import com.xingheyuzhuan.shiguangschedule.ui.guet.courses.TronTokens as T
import com.xingheyuzhuan.shiguangschedule.ui.guet.courses.CoursesAction as Action

private typealias Send = (Action) -> Unit
private val webHome = Action.Web()

@Composable
internal fun GuetCoursesScreens(s: CoursesState, send: Send) {
    val p = LocalTron.current
    val top = !s.checkIn && s.notice == null && s.course == null
    val title = when {
        s.checkIn -> "签到中心"
        s.notice != null -> "通知详情"
        else -> s.course?.name ?: s.page.label
    }
    Column(Modifier.fillMaxSize().background(p.bg)) {
        Row(Modifier.fillMaxWidth().padding(T.inset), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(T.gap)) {
            if (!top) TextButton(onClick = { send(Action.Back) }) { Text("‹ 返回", fontSize = T.body) }
            Text(title, Modifier.weight(1f), color = p.textPrimary, fontSize = T.title,
                fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (s.board.isDemoData) Label("演示数据")
            if (top && !s.loading && s.error == null) {
                if (!s.board.isDemoData) TextButton(onClick = { send(Action.Retry) }) { Text("刷新", fontSize = T.body) }
                Box(Modifier.size(T.avatar).clip(CircleShape).background(T.brand)
                    .clickable { send(Action.Navigate(Page.ME)) }, contentAlignment = Alignment.Center) {
                    Text(s.board.profile?.name?.take(1) ?: "我", fontSize = T.heading, color = T.light.textPrimary)
                }
            }
        }
        key(title, s.page, s.checkIn) {
            Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(horizontal = T.inset), verticalArrangement = Arrangement.spacedBy(T.gap)) {
                when (s.phase) {
                    Phase.Loading -> CircularProgressIndicator(Modifier.align(Alignment.CenterHorizontally))
                    Phase.Error -> {
                        EmptyArt(s.error.orEmpty(), true)
                        if (s.login) Primary("登录畅课") { send(webHome) }
                        else Primary("重试") { send(Action.Retry) }
                        if (BuildConfig.DEBUG && top) Primary("查看演示数据") { send(Action.Demo) }
                    }
                    else -> {
                        if (top) s.board.warning?.let { Text(it, color = p.danger, fontSize = T.caption) }
                        when {
                            s.checkIn -> CheckCenter(s, send)
                            s.notice != null -> {
                                Heading(s.notice.title)
                                Label(s.notice.sourceLabel + "  " + time(s.notice.timeIso))
                                Text(s.notice.summary, color = p.textPrimary, fontSize = T.item)
                            }
                            s.course != null -> Detail(s, s.course, send)
                            else -> MainPage(s, send)
                        }
                        if (s.phase == Phase.Empty) EmptyArt(when {
                            s.pending -> "待后端确认"
                            s.query.isNotBlank() -> "没有匹配的结果"
                            else -> "暂无内容"
                        })
                    }
                }
                Spacer(Modifier.height(T.gap))
            }
        }
        if (top && !s.loading && s.error == null) {
            HorizontalDivider(color = p.divider)
            Row(Modifier.fillMaxWidth().background(p.navBg)) {
                Page.entries.forEach { page ->
                    val selected = s.page == page
                    val tint = if (selected) p.accent else p.textSecondary
                    Column(Modifier.weight(1f).clickable { send(Action.Navigate(page)) }.padding(vertical = T.gap),
                        horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(listOf("⌂", "▦", "✓", "◇", "◎")[page.ordinal], color = tint, fontSize = T.symbol)
                        Text(page.label, color = tint, fontSize = T.caption,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal)
                    }
                }
            }
        }
    }
}

private fun time(iso: String) = GuetCoursesParser.formatUtcToBeijing(iso)

@Composable
private fun Heading(text: String) {
    Text(text, Modifier.padding(top = T.gap), color = LocalTron.current.textPrimary,
        fontWeight = FontWeight.SemiBold, fontSize = T.heading)
}

@Composable
private fun Label(text: String) {
    val p = LocalTron.current
    Text(text, Modifier.background(p.surfaceAlt, T.tiny).padding(T.gap), color = p.textSecondary, fontSize = T.caption)
}

@Composable
private fun Primary(text: String, enabled: Boolean = true, click: () -> Unit) {
    Button(onClick = click, enabled = enabled, shape = T.card, modifier = Modifier.fillMaxWidth(),
        colors = ButtonDefaults.buttonColors(containerColor = T.brand)) { Text(text, fontSize = T.item) }
}

@Composable
private fun Entry(icon: String, title: String, subtitle: String = "", click: (() -> Unit)? = null) {
    val p = LocalTron.current
    Row(Modifier.fillMaxWidth().clip(T.card).background(p.surface)
        .then(if (click == null) Modifier else Modifier.clickable(onClick = click)).padding(T.inset),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(T.inset)) {
        Box(Modifier.size(T.avatar).background(p.surfaceAlt, T.small), contentAlignment = Alignment.Center) {
            Text(icon, color = p.accent, fontSize = if (icon.length > 1) T.badge else T.heading)
        }
        Column(Modifier.weight(1f)) {
            Text(title, color = p.textPrimary, fontSize = T.item, fontWeight = FontWeight.Medium)
            if (subtitle.isNotBlank()) Text(subtitle, color = p.textSecondary, fontSize = T.body)
        }
        if (click != null) Text("›", color = p.textSecondary, fontSize = T.symbol)
    }
}

@Composable
private fun EmptyArt(message: String, error: Boolean = false) {
    val p = LocalTron.current
    Column(Modifier.fillMaxWidth().padding(T.inset), horizontalAlignment = Alignment.CenterHorizontally) {
        Canvas(Modifier.size(T.illustration)) {
            val w = size.width
            drawCircle(p.surfaceAlt, w * .46f)
            drawRect(p.surface, Offset(w * .25f, w * .18f), Size(w * .5f, w * .64f))
            repeat(3) { i ->
                drawRect(if (i == 0) p.accent else p.divider, Offset(w * .32f, w * (.32f + i * .13f)),
                    Size(w * (.36f - i * .05f), w * .045f))
            }
            drawCircle(T.brand, w * .08f, Offset(w * .74f, w * .72f))
        }
        Text(message, color = if (error) p.danger else p.textSecondary, fontSize = T.body)
    }
}

@Composable
private fun <E> Choices(values: List<E>, selected: E, label: (E) -> String, choose: (E) -> Unit) {
    val p = LocalTron.current
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(T.gap)) {
        values.forEach { value ->
            val active = value == selected
            Text(label(value), Modifier.clip(T.pill).background(if (active) T.brand else p.surfaceAlt)
                .clickable { choose(value) }.padding(T.inset, T.gap), fontSize = T.body,
                color = if (active) T.light.textPrimary else p.textSecondary)
        }
    }
}

@Composable
private fun Search(s: CoursesState, send: Send, hint: String) {
    OutlinedTextField(s.query, { send(Action.Search(it)) }, Modifier.fillMaxWidth(), singleLine = true,
        shape = T.card, textStyle = LocalTextStyle.current.copy(fontSize = T.item),
        placeholder = { Text(hint, fontSize = T.body) })
}

@Composable
private fun MainPage(s: CoursesState, send: Send) {
    val board = s.board
    when (s.page) {
        Page.HOME -> {
            Search(s, send, "搜索课程、课程号或公告")
            Primary("签到中心 · " + board.radarRollcalls.size) { send(Action.CheckIn) }
            val recent = board.recentCourses.map { it.id }
            if (s.courses.isNotEmpty()) Heading("我的课程")
            s.courses.sortedBy { recent.indexOf(it.id).takeIf { index -> index >= 0 } ?: Int.MAX_VALUE }.forEach {
                Entry("课", it.name, listOf(it.courseCode, it.instructors.joinToString()).joinToString("  ")) {
                    send(Action.Open(it))
                }
            }
            if (s.notices.isNotEmpty()) Heading("公告与通知")
            Notices(s, send)
        }
        Page.TABLE -> {
            board.slots.groupBy { it.week }.forEach { (week, slots) ->
                Heading(if (week.number > 0) "第 " + week.number + " 周  " + week.startDate else "我的课表")
                slots.forEach { slot ->
                    val course = board.courses.find { it.id == slot.courseId }
                    Entry("周" + "一二三四五六日"[slot.weekday - 1], slot.courseName.ifBlank { course?.name.orEmpty() },
                        slot.start + " – " + slot.end + "  " + slot.room,
                        course?.let { { send(Action.Open(it)) } })
                }
            }
        }
        Page.TODO -> {
            Choices(Filter.entries, s.filter, { it.label }) { send(Action.FilterBy(it)) }
            s.todos.forEach { todo ->
                val course = board.courses.find { it.id == todo.courseId }
                val status = GuetCoursesParser.deadlineSummary(todo.endTimeIso).first
                Entry(if (todo.isLocked) "锁定" else "✓", todo.title, todo.courseName + " · " + status + "  " + time(todo.endTimeIso),
                    if (board.isDemoData) course?.let { { send(Action.Open(it)) } } else ({
                        send(Action.Web(if (todo.type == "homework") GuetCoursesParser.homeworkUrl(todo.courseId, todo.id)
                            else GuetCoursesParser.courseUrl(todo.courseId)))
                    }))
            }
        }
        Page.NEWS -> {
            Search(s, send, "搜索公告与通知")
            Notices(s, send)
        }
        Page.ME -> {
            if (board.profile == null) Label("畅课档案 · 待后端确认")
            else Entry("我", board.profile.name, board.profile.department)
            Heading("外观")
            Choices(TronThemeMode.entries, s.prefs.theme, { it.label }) { send(Action.Appearance(s.prefs.copy(theme = it))) }
            Heading("字号")
            Choices(listOf(false, true), s.prefs.large, { if (it) "大号" else "标准" }) {
                send(Action.Appearance(s.prefs.copy(large = it)))
            }
            if (board.isDemoData) Primary("退出演示") { send(Action.Retry) }
            else {
                Entry("↗", "畅课网页版") { send(webHome) }
                if (BuildConfig.DEBUG) Entry("示", "演示数据") { send(Action.Demo) }
                var confirm by remember { mutableStateOf(false) }
                Entry("×", "退出登录") { confirm = true }
                if (confirm) {
                    Primary("确认退出并清空本地课程") { send(Action.Logout) }
                    Primary("取消") { confirm = false }
                }
            }
        }
    }
}

@Composable
private fun Notices(s: CoursesState, send: Send) {
    s.notices.forEach { item ->
        Entry(if (item.id in s.read) "已读" else "未读", item.title, item.sourceLabel + "  " + time(item.timeIso)) {
            send(Action.Read(item))
        }
    }
}

@Composable
private fun Detail(s: CoursesState, course: GuetCourseItem, send: Send) {
    val detail = s.detail ?: return
    val url = GuetCoursesParser.courseUrl(course.id)
    detail.warning?.let { warning ->
        Text(warning, color = LocalTron.current.danger, fontSize = T.caption)
        Primary("重试") { send(Action.Retry) }
    }
    if (!s.board.isDemoData) Entry("↗", "网页查看课程", course.courseCode) { send(Action.Web(url)) }
    Choices(Section.entries, s.section, { it.label }) { send(Action.Select(it)) }
    when (s.section) {
        Section.NEWS -> {
            Search(s, send, "搜索课程公告")
            s.announcements.forEach { Entry("告", it.title, time(it.createdAtIso) + "\n" + it.contentPlain) }
        }
        Section.WORK -> detail.homeworks.forEach { work ->
            val status = when {
                work.submitted -> "已提交"
                work.isClosed -> "已关闭"
                else -> "待提交"
            }
            Entry("作", work.title, status + "  " + time(work.deadlineIso) + "\n" + work.descriptionPlain,
                if (s.board.isDemoData) null else ({ send(Action.Web(GuetCoursesParser.homeworkUrl(course.id, work.id))) }))
        }
        Section.EXAM -> detail.exams.forEach { Entry("测", it.title, time(it.endTime)) }
        Section.CHECK -> {
            Primary("进入签到中心") { send(Action.CheckIn) }
            detail.rollcalls.forEach { Entry("签", it.title, it.status + "  " + time(it.rollcallTimeIso)) }
        }
        Section.TOPIC -> detail.topics.forEach { Entry("论", it.title, it.summary) }
        Section.SCORE -> detail.scores?.let { summary ->
            Heading("总成绩  " + (summary.total ?: "—"))
            summary.components.forEach {
                Entry("分", it.name, "占比 " + (it.weight?.let { weight -> "$weight%" } ?: "—") + "    得分 " + (it.score ?: "—"))
            }
        }
    }
}

@Composable
private fun CheckCenter(s: CoursesState, send: Send) {
    val modes = listOf("雷达", "数字", "二维码", "自助", "分组")
    var mode by remember { mutableStateOf(modes.first()) }
    Choices(modes, mode, { it }) { mode = it }
    val url = s.course?.let { GuetCoursesParser.courseUrl(it.id) }
    if (mode == "雷达") {
        val calls = s.board.radarRollcalls.filter { s.course == null || it.courseId == s.course.id }
        if (calls.isEmpty()) EmptyArt("暂无进行中的雷达点名")
        calls.forEach { Entry("签", it.courseTitle, it.title + "  " + it.status) }
    }
    if (mode == "数字") {
        // 只在当前组合中检查格式，不保存、拼接 URL、自动填表或发出签到请求。
        var code by remember { mutableStateOf("") }
        OutlinedTextField(code, { if (it.length <= 6 && it.all { c -> c in '0'..'9' }) code = it },
            Modifier.fillMaxWidth(), singleLine = true, shape = T.card,
            textStyle = LocalTextStyle.current.copy(fontSize = T.item),
            label = { Text("签到码（4–6 位数字）", fontSize = T.body) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
        Label("仅本地校验格式，请在网页重新输入并手动提交。")
        Primary("前往网页手动签到", !s.board.isDemoData && code.length in 4..6) { send(Action.Web(url)) }
    } else {
        Label(mode + "签到 · 原生提交待后端确认")
        Primary("前往网页查看", !s.board.isDemoData) { send(Action.Web(url)) }
    }
}

// 注解入口在 Debug 测试源码中，主模块 Release 不依赖 ui-tooling。
@Composable
internal fun TronPreviewContent(page: Page, dark: Boolean, detail: Boolean = false) {
    if (!BuildConfig.DEBUG) return
    val mock = GuetCoursesRepository.Mock
    val board = (mock.dashboard() as GuetCoursesResponse.Success).data
    val course = board.courses.firstOrNull()?.takeIf { detail }
    val state = CoursesState(board = board, page = page, course = course,
        detail = course?.let { (mock.detail(it.id) as GuetCoursesResponse.Success).data },
        section = Section.SCORE)
    TronTheme(if (dark) TronThemeMode.DARK else TronThemeMode.LIGHT, false) {
        GuetCoursesScreens(state) {}
    }
}
