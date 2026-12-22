package com.xingheyuzhuan.shiguangschedule.data.guet

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class GuetCoursesParserTest {
    @Test
    fun parseTodosSortsByDeadlineAscendingAndPreservesFields() {
        val raw = """
            {
              "todo_list": [
                {
                  "id": 2002,
                  "course_id": 29097,
                  "course_code": "2613251",
                  "course_name": "机械CAD及应用-2613251",
                  "title": "实验三",
                  "type": "homework",
                  "end_time": "2026-12-25T15:59:00Z",
                  "is_locked": false
                },
                {
                  "id": 2001,
                  "course_id": 29600,
                  "course_code": "2614225",
                  "course_name": "工程制图C-2614225",
                  "title": "作业5",
                  "type": "homework",
                  "end_time": "2026-12-23T15:59:00Z",
                  "is_locked": false
                }
              ]
            }
        """.trimIndent()

        val todos = GuetCoursesParser.parseTodos(raw)
        assertEquals(2, todos.size)
        assertEquals(2001L, todos[0].id)
        assertEquals("工程制图C-2614225", todos[0].courseName)
        assertEquals("作业5", todos[0].title)
        assertEquals(2002L, todos[1].id)
    }

    @Test
    fun parseCoursesExtractsDisplayNameInstructorsAndCompleteness() {
        val raw = """
            {
              "courses": [
                {
                  "id": 29815,
                  "course_code": "2611026",
                  "display_name": "中共党史-2611026",
                  "name": "中共党史",
                  "instructors": [{"id": 1, "name": "张老师"}],
                  "study_completeness": 84.6,
                  "is_started": true,
                  "is_closed": false
                }
              ]
            }
        """.trimIndent()

        val courses = GuetCoursesParser.parseCourses(raw)
        assertEquals(1, courses.size)
        assertEquals(29815L, courses[0].id)
        assertEquals("中共党史-2611026", courses[0].name)
        assertEquals(listOf("张老师"), courses[0].instructors)
        assertEquals(84.6, courses[0].studyCompleteness ?: 0.0, 0.01)
    }

    @Test
    fun parseHomeworksCleansHtmlDescriptionAndReadsSubmitStatus() {
        val raw = """
            {
              "homework_activities": [
                {
                  "id": 119324,
                  "title": "工程制图作业5",
                  "deadline": "2026-12-23T15:59:00Z",
                  "submitted": false,
                  "user_submit_count": 0,
                  "score": null,
                  "is_closed": false,
                  "data": {
                    "description": "<p>3-6（10）<br>3-9</p>"
                  }
                }
              ]
            }
        """.trimIndent()

        val hws = GuetCoursesParser.parseHomeworks(raw)
        assertEquals(1, hws.size)
        assertFalse(hws[0].submitted)
        assertEquals("3-6（10） 3-9", hws[0].descriptionPlain)
    }

    @Test
    fun parseBulletinsAndRollcallsHandleMixedFormats() {
        val bulletinRaw = """
            {
              "bulletins": [
                {
                  "id": 91,
                  "title": "停课通知",
                  "content": "<p>本周五实验调整至下周。</p>",
                  "created_at": "2026-12-20T08:00:00Z"
                }
              ]
            }
        """.trimIndent()
        val bulletins = GuetCoursesParser.parseBulletins(bulletinRaw)
        assertEquals(1, bulletins.size)
        assertEquals("本周五实验调整至下周。", bulletins[0].contentPlain)

        val rollcallRaw = """
            {
              "rollcalls": [
                {
                  "id": 54134,
                  "course_id": 29600,
                  "title": "2026.11.09 10:05",
                  "type": "qr_rollcall",
                  "status": "finished",
                  "source": "qr",
                  "rollcall_time": "2026-11-09T02:05:45Z",
                  "end_time": "2026-11-09T03:35:45Z",
                  "is_radar": false,
                  "is_number": false
                }
              ]
            }
        """.trimIndent()
        val rollcalls = GuetCoursesParser.parseRollcalls(rollcallRaw)
        assertEquals(1, rollcalls.size)
        assertEquals("二维码点名", GuetCoursesParser.rollcallTypeLabel(rollcalls[0].type, rollcalls[0].isRadar, rollcalls[0].isNumber))
    }

    @Test
    fun formatsUtcToBeijingAndComputesDeadlineUrgency() {
        assertEquals("12-23 23:59", GuetCoursesParser.formatUtcToBeijing("2026-12-23T15:59:00Z"))

        val target = "2026-12-23T15:59:00Z"
        val tTarget = Instant.parse(target).toEpochMilli()

        val (overdueLabel, overdueUrgency) = GuetCoursesParser.deadlineSummary(target, tTarget + 60_000L)
        assertEquals("已截止", overdueLabel)
        assertEquals(GuetDeadlineUrgency.OVERDUE, overdueUrgency)

        val (urgentLabel, urgentUrgency) = GuetCoursesParser.deadlineSummary(target, tTarget - 5 * 3600_000L)
        assertTrue(urgentLabel.contains("5 小时"))
        assertEquals(GuetDeadlineUrgency.URGENT_24H, urgentUrgency)

        val (soonLabel, soonUrgency) = GuetCoursesParser.deadlineSummary(target, tTarget - 48 * 3600_000L)
        assertTrue(soonLabel.contains("2 天"))
        assertEquals(GuetDeadlineUrgency.SOON_72H, soonUrgency)

        val (_, normalUrgency) = GuetCoursesParser.deadlineSummary(target, tTarget - 96 * 3600_000L)
        assertEquals(GuetDeadlineUrgency.NORMAL, normalUrgency)
    }

    @Test
    fun parseRecentCoursesExtractsDepartmentAndCode() {
        val raw = """
            {
              "visited_courses": [
                {
                  "id": 29600,
                  "name": "工程制图C-2614225",
                  "course_code": "2614225",
                  "department": { "name": "机电工程学院" }
                },
                {
                  "id": 29097,
                  "name": "机械CAD及应用-2613251",
                  "course_code": "2613251",
                  "department": { "name": "电子工程与自动化学院" }
                }
              ]
            }
        """.trimIndent()

        val recent = GuetCoursesParser.parseRecentCourses(raw)
        assertEquals(2, recent.size)
        assertEquals("机电工程学院", recent[0].departmentName)
        assertEquals("2613251", recent[1].courseCode)
    }

    @Test
    fun parseLatestBulletinsAndAlertMessages() {
        val bulletinRaw = """
            {
              "bulletins": [
                {
                  "id": 12,
                  "title": "期末答疑通知",
                  "content": "<p>周四下午 3 点在线答疑</p>",
                  "created_at": "2026-12-21T07:00:00Z"
                }
              ]
            }
        """.trimIndent()
        val bulletins = GuetCoursesParser.parseLatestBulletins(bulletinRaw, "课程公告")
        assertEquals(1, bulletins.size)
        assertEquals("课程公告", bulletins[0].sourceLabel)
        assertEquals("周四下午 3 点在线答疑", bulletins[0].summary)

        val alertRaw = """
            {
              "data": [
                {
                  "id": 88,
                  "title": "作业即将截止",
                  "message": "工程制图作业5 将于明天截止",
                  "created_at": "2026-12-21T10:00:00Z"
                }
              ]
            }
        """.trimIndent()
        val alerts = GuetCoursesParser.parseAlertMessages(alertRaw)
        assertEquals(1, alerts.size)
        assertEquals("系统提醒", alerts[0].sourceLabel)
        assertEquals("工程制图作业5 将于明天截止", alerts[0].summary)
    }

    @Test
    fun formatUtcToFullBeijingAndGreetingForHour() {
        assertEquals("2026.12.23 23:59", GuetCoursesParser.formatUtcToFullBeijing("2026-12-23T15:59:00Z"))
        assertEquals("早上好", GuetCoursesParser.greetingForHour(8))
        assertEquals("中午好", GuetCoursesParser.greetingForHour(12))
        assertEquals("下午好", GuetCoursesParser.greetingForHour(15))
        assertEquals("晚上好", GuetCoursesParser.greetingForHour(20))
        assertEquals("夜深了，请注意休息", GuetCoursesParser.greetingForHour(23))
        assertEquals("夜深了，请注意休息", GuetCoursesParser.greetingForHour(2))
    }

    @Test
    fun handlesMalformedAndEmptyPayloadsGracefully() {
        assertTrue(GuetCoursesParser.parseTodos("not-json").isEmpty())
        assertTrue(GuetCoursesParser.parseCourses("{}").isEmpty())
        assertTrue(GuetCoursesParser.parseHomeworks("{}").isEmpty())
        assertTrue(GuetCoursesParser.parseBulletins("{}").isEmpty())
        assertTrue(GuetCoursesParser.parseRollcalls("{}").isEmpty())
    }
}
