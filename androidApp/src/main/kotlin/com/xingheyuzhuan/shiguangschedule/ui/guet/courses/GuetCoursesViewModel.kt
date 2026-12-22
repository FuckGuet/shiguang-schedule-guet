package com.xingheyuzhuan.shiguangschedule.ui.guet.courses

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.xingheyuzhuan.shiguangschedule.BuildConfig
import com.xingheyuzhuan.shiguangschedule.data.guet.*
import com.xingheyuzhuan.shiguangschedule.data.guet.GuetCoursesRepository as Repo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal enum class Page(val label: String) { HOME("首页"), TABLE("课表"), TODO("待办"), NEWS("通知"), ME("我的") }
internal enum class Section(val label: String) {
    NEWS("公告"), WORK("作业"), EXAM("测验"), CHECK("签到"), TOPIC("讨论"), SCORE("成绩构成")
}
internal enum class Phase { Loading, Content, Empty, Error }
internal enum class Filter(val label: String) { ALL("全部"), LATE("逾期"), OPEN("待提交") }

internal data class CoursesState(
    val board: GuetCoursesDashboard = GuetCoursesDashboard(emptyList(), emptyList(), emptyList()),
    val prefs: GuetCoursesPrefs = GuetCoursesPrefs(),
    val page: Page = Page.HOME,
    val course: GuetCourseItem? = null,
    val detail: GuetCourseDetail? = null,
    val section: Section = Section.NEWS,
    val checkIn: Boolean = false,
    val notice: GuetCourseDynamicItem? = null,
    val read: Set<String> = emptySet(),
    val query: String = "",
    val filter: Filter = Filter.ALL,
    val loading: Boolean = false,
    val error: String? = null,
    val login: Boolean = false
) {
    private fun matches(text: String) = text.contains(query.trim(), ignoreCase = true)
    val courses get() = board.courses.filter { matches(it.name + it.courseCode) }
    val notices get() = board.dynamics.filter { matches(it.title + it.summary) }
    val announcements get() = detail?.bulletins.orEmpty().filter { matches(it.title + it.contentPlain) }
    val todos get() = board.todos.filter {
        val late = GuetCoursesParser.deadlineSummary(it.endTimeIso).second == GuetDeadlineUrgency.OVERDUE
        when (filter) {
            Filter.ALL -> true
            Filter.LATE -> late
            Filter.OPEN -> !late && !it.isLocked
        }
    }
    val pending get() = !board.isDemoData && when {
        checkIn || notice != null -> false
        course != null -> section in listOf(Section.EXAM, Section.TOPIC, Section.SCORE)
        else -> page == Page.TABLE && board.slots.isEmpty()
    }
    val phase: Phase get() {
        if (loading) return Phase.Loading
        if (error != null) return Phase.Error
        if (checkIn || notice != null) return Phase.Content
        val empty = if (course != null) when (section) {
            Section.NEWS -> announcements.isEmpty()
            Section.WORK -> detail?.homeworks.isNullOrEmpty()
            Section.EXAM -> detail?.exams.isNullOrEmpty()
            Section.CHECK -> false
            Section.TOPIC -> detail?.topics.isNullOrEmpty()
            Section.SCORE -> detail?.scores == null
        } else when (page) {
            Page.HOME -> courses.isEmpty() && notices.isEmpty() && board.radarRollcalls.isEmpty()
            Page.TABLE -> board.slots.isEmpty()
            Page.TODO -> todos.isEmpty()
            Page.NEWS -> notices.isEmpty()
            Page.ME -> false
        }
        return if (empty) Phase.Empty else Phase.Content
    }
}

internal sealed interface CoursesAction {
    data class Navigate(val page: Page) : CoursesAction
    data class Open(val course: GuetCourseItem) : CoursesAction
    data class Select(val section: Section) : CoursesAction
    data class Search(val query: String) : CoursesAction
    data class FilterBy(val filter: Filter) : CoursesAction
    data class Read(val item: GuetCourseDynamicItem) : CoursesAction
    data class Appearance(val prefs: GuetCoursesPrefs) : CoursesAction
    data object CheckIn : CoursesAction
    data object Back : CoursesAction
    data object Retry : CoursesAction
    data object Demo : CoursesAction
    data object Logout : CoursesAction
    data class Web(val url: String? = null) : CoursesAction
}

internal class GuetCoursesViewModel(app: Application) : AndroidViewModel(app) {
    private val storage = app.getSharedPreferences("tron-native", 0)
    private var cache = Repo.Cache(storage, "")
    private val mutable = MutableStateFlow(CoursesState(prefs = cache.prefs(), loading = true))
    val state = mutable.asStateFlow()
    private var current: CoursesState
        get() = mutable.value
        set(value) { mutable.value = value }
    private var job: Job? = null
    private var source: Repo = cache
    private var initialized = false

    fun start(cookie: String) {
        if (!initialized) refresh(cookie)
    }

    fun reset() {
        job?.cancel()
        cache.clear()
        source = cache
        current = CoursesState(prefs = current.prefs, login = true, error = "请登录畅课")
    }

    fun refresh(cookie: String, demo: Boolean = false) {
        initialized = true
        job?.cancel()
        val mock = demo && BuildConfig.DEBUG
        if (!mock && cookie.isBlank()) return reset()
        cache = Repo.Cache(storage, cookie)
        val repo = if (mock) Repo.Mock else Repo.Remote(cookie)
        source = repo
        current = CoursesState(prefs = current.prefs, loading = true)
        job = viewModelScope.launch {
            val response = withContext(Dispatchers.IO) { repo.dashboard() }
            when (response) {
                GuetCoursesResponse.Unauthorized -> reset()
                is GuetCoursesResponse.Success -> {
                    if (!mock) cache.save(response.data)
                    current = current.copy(board = response.data, loading = false,
                        read = if (mock) emptySet() else cache.readIds())
                }
                is GuetCoursesResponse.Error -> {
                    val local = cache.dashboard() as? GuetCoursesResponse.Success
                    if (local != null) source = cache
                    current = current.copy(board = local?.data ?: current.board, loading = false,
                        read = cache.readIds(), error = if (local == null) response.message else null)
                }
            }
        }
    }

    private fun open(course: GuetCourseItem) {
        job?.cancel()
        val repo = source
        current = current.copy(course = course, section = Section.NEWS, detail = null,
            loading = true, error = null, query = "")
        job = viewModelScope.launch {
            when (val result = withContext(Dispatchers.IO) { repo.detail(course.id) }) {
                GuetCoursesResponse.Unauthorized -> reset()
                is GuetCoursesResponse.Success -> current = current.copy(detail = result.data, loading = false)
                is GuetCoursesResponse.Error -> current = current.copy(error = result.message, loading = false)
            }
        }
    }

    fun handle(action: CoursesAction, cookie: String) {
        val s = current
        when (action) {
            is CoursesAction.Navigate -> current = s.copy(page = action.page, query = "")
            is CoursesAction.Open -> open(action.course)
            is CoursesAction.Select -> current = s.copy(section = action.section, query = "")
            is CoursesAction.FilterBy -> current = s.copy(filter = action.filter)
            is CoursesAction.Search -> current = s.copy(query = action.query)
            is CoursesAction.Appearance -> {
                cache.savePrefs(action.prefs)
                current = s.copy(prefs = action.prefs)
            }
            is CoursesAction.Read -> {
                val ids = s.read + action.item.id
                if (!s.board.isDemoData) cache.mark(ids)
                current = s.copy(notice = action.item, read = ids)
            }
            CoursesAction.CheckIn -> current = s.copy(checkIn = true)
            CoursesAction.Back -> current = when {
                s.checkIn -> s.copy(checkIn = false)
                s.notice != null -> s.copy(notice = null)
                else -> {
                    job?.cancel()
                    s.copy(course = null, detail = null, query = "", loading = false, error = null)
                }
            }
            CoursesAction.Retry -> s.course?.let { open(it) } ?: refresh(cookie)
            CoursesAction.Demo -> if (BuildConfig.DEBUG) refresh("", true)
            CoursesAction.Logout -> reset()
            is CoursesAction.Web -> Unit // 宿主处理
        }
    }
}
