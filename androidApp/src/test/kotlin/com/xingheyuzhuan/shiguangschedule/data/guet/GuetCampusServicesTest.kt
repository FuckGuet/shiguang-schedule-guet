package com.xingheyuzhuan.shiguangschedule.data.guet

import org.junit.Assert.*
import org.junit.Test

class GuetCampusServicesTest {
    @Test fun inventoriesExactlyTheScreenshotCampusServices() {
        val expected = setOf("成绩单", "导出日历", "培养方案", "楼栋导航", "畅课", "考试安排", "等级考试", "教学评价", "教材评价", "实验选课", "空教室", "校园地图", "课程表", "常用网站", "电费查询")
        assertEquals(expected, GuetCampusServices.entries.map { it.title }.toSet())
        assertEquals(expected.size, GuetCampusServices.entries.size)
    }

    @Test fun onlyImplementedReadOnlyAndOfficialPageEntrancesAreExecutable() {
        val entries = GuetCampusServices.entries.associateBy { it.title }
        assertEquals(GuetCampusAction.ELECTRICITY, entries.getValue("电费查询").action)
        assertEquals(GuetCampusAction.COURSES, entries.getValue("畅课").action)
        assertEquals(GuetCampusAction.BUILDING_NAVIGATION, entries.getValue("楼栋导航").action)
        assertEquals(GuetCampusAction.COMMON_WEBSITES, entries.getValue("常用网站").action)
        listOf("教学评价", "教材评价", "实验选课").forEach {
            assertEquals(it, GuetCampusAction.PENDING, entries.getValue(it).action)
        }
    }

    @Test fun existingAcademicQueriesAndCampusServiceLimitsAreDescribedAccurately() {
        val services = GuetCampusServices.entries.associateBy { it.title }
        assertTrue(services.getValue("成绩单").status.contains("原生只读查询"))
        assertTrue(services.getValue("培养方案").status.contains("原生只读查询"))
        assertTrue(services.getValue("考试安排").status.contains("原生只读查询"))
        assertTrue(services.getValue("畅课").detail.contains("物理隔离"))
        assertTrue(services.getValue("畅课").detail.contains("不自动签到"))
        assertTrue(services.getValue("楼栋导航").detail.contains("缺少实时建筑数据接入"))
        assertTrue(services.getValue("电费查询").status.contains("只读查询"))
        assertTrue(services.getValue("电费查询").detail.contains("不发送教务凭据"))
    }

    @Test fun calendarAndTimetableReuseExistingDestinations() {
        val services = GuetCampusServices.entries.associateBy { it.title }
        assertEquals(GuetCampusAction.CALENDAR, services.getValue("导出日历").action)
        assertEquals(GuetCampusAction.TIMETABLE, services.getValue("课程表").action)
        assertTrue(services.getValue("等级考试").detail.contains("不是同一功能"))
    }
}
