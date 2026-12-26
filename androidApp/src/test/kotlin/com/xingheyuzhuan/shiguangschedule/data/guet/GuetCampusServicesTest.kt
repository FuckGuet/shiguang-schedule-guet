package com.xingheyuzhuan.shiguangschedule.data.guet

import org.junit.Assert.*
import org.junit.Test

class GuetCampusServicesTest {
    @Test fun containsOnlyNonDuplicateCampusLifeTools() {
        val expected = setOf("智慧体育", "智慧课堂", "电费查询", "空教室", "图书馆检索", "校园地图", "楼栋导航", "常用网站")
        assertEquals(expected, GuetCampusServices.entries.map { it.title }.toSet())
        assertEquals(expected.size, GuetCampusServices.entries.size)
    }

    @Test fun removesTronClassPendingStubsAndDuplicateEntries() {
        val titles = GuetCampusServices.entries.map { it.title }.toSet()
        listOf("畅课", "教学评价", "教材评价", "实验选课", "成绩单", "培养方案", "考试安排", "等级考试", "导出日历", "课程表").forEach {
            assertFalse("不应包含重复或已移除条目: $it", it in titles)
        }
        GuetCampusServices.entries.forEach {
            assertFalse(it.detail.contains("GUETHUB", ignoreCase = true))
        }
    }

    @Test fun actionsMapCorrectly() {
        val entries = GuetCampusServices.entries.associateBy { it.title }
        assertEquals(GuetCampusAction.CAMPUS_RUN, entries.getValue("智慧体育").action)
        assertEquals(GuetCampusAction.SMART_CLASS, entries.getValue("智慧课堂").action)
        assertEquals(GuetCampusAction.ELECTRICITY, entries.getValue("电费查询").action)
        assertEquals(GuetCampusAction.CLASSROOM, entries.getValue("空教室").action)
        assertEquals(GuetCampusAction.LIBRARY, entries.getValue("图书馆检索").action)
        assertEquals(GuetCampusAction.CAMPUS_MAP, entries.getValue("校园地图").action)
        assertEquals(GuetCampusAction.BUILDING_NAVIGATION, entries.getValue("楼栋导航").action)
        assertEquals(GuetCampusAction.COMMON_WEBSITES, entries.getValue("常用网站").action)
    }
}
