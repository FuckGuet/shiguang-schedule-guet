package com.xingheyuzhuan.shiguangschedule.data.guet

import android.content.SharedPreferences
import com.xingheyuzhuan.shiguangschedule.BuildConfig
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.security.MessageDigest

internal interface GuetCoursesRepository {
    fun dashboard(): GuetCoursesResponse<GuetCoursesDashboard>
    fun detail(id: Long): GuetCoursesResponse<GuetCourseDetail>

    class Remote(private val cookie: String) : GuetCoursesRepository {
        override fun dashboard(): GuetCoursesResponse<GuetCoursesDashboard> {
            val client = GuetCoursesClient
            val courses = client.fetchMyCourses(cookie)
            if (courses is GuetCoursesResponse.Error) return courses
            if (courses !is GuetCoursesResponse.Success) return GuetCoursesResponse.Unauthorized
            val todos = client.fetchTodos(cookie)
            if (todos is GuetCoursesResponse.Unauthorized) return GuetCoursesResponse.Unauthorized
            val radar = client.fetchRadarRollcalls(cookie)
            if (radar is GuetCoursesResponse.Unauthorized) return GuetCoursesResponse.Unauthorized
            val news = client.fetchLatestBulletins(cookie)
            if (news is GuetCoursesResponse.Unauthorized) return GuetCoursesResponse.Unauthorized
            val recent = client.fetchRecentCourses(cookie)
            val results = listOf(todos, radar, news, recent)
            if (recent is GuetCoursesResponse.Unauthorized) return GuetCoursesResponse.Unauthorized
            return GuetCoursesResponse.Success(GuetCoursesDashboard(
                (todos as? GuetCoursesResponse.Success)?.data.orEmpty(), courses.data,
                (radar as? GuetCoursesResponse.Success)?.data.orEmpty(),
                (recent as? GuetCoursesResponse.Success)?.data.orEmpty(),
                (news as? GuetCoursesResponse.Success)?.data.orEmpty(),
                warning = results.filterIsInstance<GuetCoursesResponse.Error>().firstOrNull()?.message
            ))
        }

        override fun detail(id: Long) = GuetCoursesClient.fetchCourseDetail(cookie, id)
    }

    @Serializable
    data class Snapshot(val courses: List<GuetCourseItem>, val slots: List<GuetTimetableSlot>)

    class Cache(private val storage: SharedPreferences, cookie: String) : GuetCoursesRepository {
        // 会话变更时宁可放弃旧快照，不持久化 Cookie，也不跨会话展示课程。
        private val session = MessageDigest.getInstance("SHA-256").digest(cookie.toByteArray()).joinToString(":")
        private fun current() = session == storage.getString("session", null)
        private inline fun <reified T> load(key: String): T? = runCatching {
            Json.decodeFromString<T>(storage.getString(key, null) ?: return null)
        }.getOrNull()

        fun prefs() = load<GuetCoursesPrefs>("appearance") ?: GuetCoursesPrefs()
        fun savePrefs(value: GuetCoursesPrefs) = storage.edit().putString("appearance", Json.encodeToString(value)).apply()
        fun readIds() = if (current()) load<Set<String>>("read").orEmpty() else emptySet()
        fun mark(ids: Set<String>) {
            if (current()) storage.edit().putString("read", Json.encodeToString(ids)).apply()
        }

        fun save(value: GuetCoursesDashboard) {
            if (value.isDemoData) return
            val edit = storage.edit()
            if (!current()) edit.remove("read")
            edit.putString("session", session).putString("snapshot",
                Json.encodeToString(Snapshot(value.courses, value.slots))).apply()
        }

        fun clear() = storage.edit().remove("session").remove("snapshot").remove("read").apply()

        override fun dashboard(): GuetCoursesResponse<GuetCoursesDashboard> {
            val snapshot = if (current()) load<Snapshot>("snapshot") else null
            return snapshot?.let {
                GuetCoursesResponse.Success(GuetCoursesDashboard(emptyList(), it.courses, emptyList(),
                    slots = it.slots, warning = "离线快照 · 仅课程和课表可用"))
            } ?: GuetCoursesResponse.Error("暂无本地快照")
        }

        override fun detail(id: Long) = GuetCoursesResponse.Error("课程详情需要联网")
    }

    object Mock : GuetCoursesRepository {
        override fun dashboard(): GuetCoursesResponse<GuetCoursesDashboard> {
            check(BuildConfig.DEBUG)
            val course = GuetCourseItem(1, "数字电路", "EE101", listOf("李老师"), 0.6, true, false)
            return GuetCoursesResponse.Success(GuetCoursesDashboard(
                listOf(GuetCourseTodo(2, 1, course.name, course.courseCode, "组合逻辑练习", "homework", "2030-05-01T08:00:00Z", false)),
                listOf(course), emptyList(), dynamics = listOf(GuetCourseDynamicItem("demo", "实验安排", "请携带实验手册。", "", "课程公告")),
                slots = listOf(GuetTimetableSlot(1, course.name, GuetTeachingWeek(3), 2, "08:00", "09:40", "东楼 302")),
                profile = GuetCourseProfile(1, "陈同学", "电子工程学院"), isDemoData = true
            ))
        }

        override fun detail(id: Long): GuetCoursesResponse<GuetCourseDetail> {
            check(BuildConfig.DEBUG)
            return GuetCoursesResponse.Success(GuetCourseDetail(
                listOf(GuetCourseHomework(2, "组合逻辑练习", "2030-05-01T08:00:00Z", false, 0, "", "绘制真值表", false)),
                listOf(GuetCourseBulletin(1, "实验安排", "请携带实验手册。", "")),
                listOf(GuetCourseRollcall(1, id, "数字电路", "随堂签到", "number_rollcall", "已结束", "", "", "", false, true)),
                listOf(GuetCourseExam(1, "单元测验", "2030-05-02T08:00:00Z")),
                listOf(GuetCourseTopic(1, "如何化简逻辑函数？", "分享你的思路")),
                GuetCourseScoreSummary(86.0, listOf(GuetScoreComponent("平时", 40.0, 95.0), GuetScoreComponent("期末", 60.0, 80.0)))
            ))
        }
    }
}
