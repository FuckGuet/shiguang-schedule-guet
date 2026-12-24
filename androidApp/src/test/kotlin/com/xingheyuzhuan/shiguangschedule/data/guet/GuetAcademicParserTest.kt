package com.xingheyuzhuan.shiguangschedule.data.guet

import org.junit.Assert.*
import org.junit.Test

/** 人工构造的本科新一代教务协议样例测试，不声称是真机响应回放。 */
class GuetAcademicParserTest {
    @Test fun labScheduleReadsNestedDatesAndCourseDetails() {
        val raw = """{"result":[{"weekNum":2,"dayVos":[{
            "schoolTime":"2026-03-10","weekDay":2,"scheduleItemList":[
                {"taskName":"电路实验","subjectName":"电路","lessonBegin":3,"lessonEnd":4,
                 "labNames":["甲室","乙室"],"teacherName":"示例教师","description":"带实验册"},
                {"taskName":" ","subjectName":"物理实验","labNames":"丙室"}
            ]}]}]}"""
        val rows = GuetAcademicParser.labSchedule(raw)
        assertEquals(listOf("电路实验", "物理实验"), rows.map { it.title })
        assertEquals("2026-03-10", rows.first().subtitle)
        assertEquals(mapOf(
            "周次" to "2", "星期" to "2", "节次" to "3-4", "实验室" to "甲室、乙室",
            "教师" to "示例教师", "说明" to "带实验册"
        ), rows.first().fields.toMap())
        assertEquals("丙室", rows.last().fields.toMap()["实验室"])
    }

    @Test fun labScheduleToleratesMissingArraysAndMalformedItems() {
        assertTrue(GuetAcademicParser.labSchedule("{}").isEmpty())
        assertTrue(GuetAcademicParser.labSchedule("""{"result":[]}""").isEmpty())
        val raw = """{"result":[null,{}, {"dayVos":[null,{},
            {"scheduleItemList":[null,{},42,{"taskName":"有效记录"}]}]}]}"""
        assertEquals("有效记录", GuetAcademicParser.labSchedule(raw).single().title)
    }

    @Test fun studentIdMustMatchCurrentAccount() {
        val html = """<script>var studentsList = [{"id":111,"code":"other"},{"id":222,"code":"test-user"}];</script>"""
        assertEquals("222", GuetAcademicParser.studentId(html, "test-user"))
    }

    @Test fun missingStudentMustNotUseAnotherAccountId() {
        assertFailure { GuetAcademicParser.studentId("<script>studentsList = [{\"id\":111,\"code\":\"other\"}];</script>", "self") }
    }

    @Test fun invalidStudentIdRejected() {
        assertFailure { GuetAcademicParser.studentId("<script>studentsList = [{\"id\":\"../other\",\"code\":\"self\"}];</script>", "self") }
    }

    @Test fun studentIdRedirectFallbackRequiresMatchingUsername() {
        assertEquals("23456", GuetAcademicParser.studentIdFromRedirect("/student/for-std/student-info/info/23456", "<p>学号: 230010101</p>", "230010101"))
        assertNull(GuetAcademicParser.studentIdFromRedirect("/student/for-std/student-info/info/23456", "<p>其他用户</p>", "230010101"))
        assertNull(GuetAcademicParser.studentIdFromRedirect("/student/for-std/student-info", "<p>230010101</p>", "230010101"))
    }

    @Test fun ssoTokenAndMultipleStudentsResolveCorrectly() {
        val token = GuetAcademicParser.ssoToken("""<script>location='https://bkjwtest.guet.edu.cn/course-selection/?token=abc.def-123';</script>""")
        assertEquals("abc.def-123", token)
        val raw = """{"result":0,"data":[{"id":999,"code":"other"},{"id":888,"code":"230010101","nameZh":"张三","department":{"nameZh":"计算机学院"},"major":{"nameZh":"软件工程"},"adminclass":{"nameZh":"23001"},"grade":"2023"}]}"""
        assertEquals("888", GuetAcademicParser.studentIdFromMultipleStudents(raw, "230010101"))
        val profile = GuetAcademicParser.studentProfileFromApi(raw, "230010101").single()
        assertEquals("张三", profile.title)
        assertEquals("计算机学院", profile.fields.toMap()["学院"])
        assertEquals("软件工程", profile.fields.toMap()["专业"])
    }

    @Test fun gradesKeepPublishedGradeAndDetails() {
        val rows = GuetAcademicParser.grades("""{"semesterId2studentGrades":{"321":[{"courseName":"高等数学","semesterName":"2026上","credits":4,"gaGrade":"88.5","fillAGrace":"","passed":true,"gradeDetail":"<b>平时30%</b>","courseCode":"M01"}]}}""")
        assertEquals(1, rows.size)
        assertEquals("高等数学", rows[0].title)
        assertEquals("88.5", rows[0].fields.toMap()["成绩"])
        assertEquals("已通过", rows[0].fields.toMap()["通过情况"])
        assertEquals("平时30%", rows[0].fields.toMap()["成绩明细"])
    }

    @Test fun gradesDoNotInventZeroForUnpublishedResult() {
        val row = GuetAcademicParser.grades("""{"semesterId2studentGrades":{"321":[{"courseName":"待公布"}]}}""").single()
        assertFalse(row.fields.toMap().containsKey("成绩"))
        assertEquals("未公布", row.fields.toMap()["通过情况"])
    }

    @Test fun gradeShapeMismatchIsNotEmptySuccess() {
        assertFailure { GuetAcademicParser.grades("""{"error":"登录失效"}""") }
        assertTrue(GuetAcademicParser.grades("""{"semesterId2studentGrades":{}}""").isEmpty())
    }

    @Test fun selectedCourseParametersComeFromPageOrValidatedFallback() {
        val path = GuetAcademicParser.selectedCoursePath("""<script>var dataId = 123; var bizTypeId = 2;</script>""", "321")
        assertEquals("student/for-std/course-table/get-data?dataId=123&bizTypeId=2&semesterId=321", path)

        val fallback = GuetAcademicParser.selectedCoursePath("<html></html>", "321", fallbackStudentId = "456")
        assertEquals("student/for-std/course-table/get-data?dataId=456&bizTypeId=2&semesterId=321", fallback)
    }

    @Test fun missingSelectedCourseParametersFailClosedWithoutFallback() {
        assertFailure { GuetAcademicParser.selectedCoursePath("<html></html>", "321") }
        assertFailure { GuetAcademicParser.selectedCoursePath("<script>dataId=123;bizTypeId=2;</script>", "../x") }
    }

    @Test fun selectedCoursesUseNestedCourseFields() {
        val row = GuetAcademicParser.selectedCourses("""{"lessons":[{"code":"L01","course":{"nameZh":"英语","code":"E01","credits":2},"semester":{"nameZh":"本学期"}}]}""").single()
        assertEquals("英语", row.title)
        assertEquals("E01", row.fields.toMap()["课程代码"])
        assertEquals("2", row.fields.toMap()["学分"])
    }

    @Test fun allSchoolCoursesParsesRowsAndTotalCount() {
        val raw = """{"data":[{"code":"CS101.01","course":{"nameZh":"数据结构","code":"CS101","credits":3.5},"teacherAssignmentList":[{"name":"李四"},{"name":"王五"}],"stdCount":45,"limitCount":60,"openDepartment":{"nameZh":"计算机学院"},"dateTimePlacePersonText":{"textZh":"周一 1-2节 花江11教"}}],"_page_":{"totalRows":4682}}"""
        val (entries, total) = GuetAcademicParser.allSchoolCourses(raw)
        assertEquals(4682, total)
        assertEquals(1, entries.size)
        val row = entries.single()
        assertEquals("数据结构", row.title)
        assertEquals("CS101.01 · 李四、王五", row.subtitle)
        assertEquals("45 / 60", row.fields.toMap()["人数/上限"])
        assertEquals("周一 1-2节 花江11教", row.fields.toMap()["时间地点"])
    }

    @Test fun semestersSupportsAllSemestersAndSelectSemester() {
        val html1 = """<select id="allSemesters"><option value="321">2026-2027 第一学期</option><option value="123">2025-2026 第二学期</option><option value="bad">异常</option></select>"""
        assertEquals(listOf(GuetAcademicSemester("321", "2026-2027 第一学期"), GuetAcademicSemester("123", "2025-2026 第二学期")), GuetAcademicParser.semesters(html1))

        val html2 = """<select id="semester"><option value="321">2026-2027 第一学期</option></select>"""
        assertEquals(listOf(GuetAcademicSemester("321", "2026-2027 第一学期")), GuetAcademicParser.semesters(html2))
    }

    @Test fun examTypeIdsAreNumericAndDeduplicated() {
        val ids = GuetAcademicParser.examTypeIds("""<button value="1">正考</button><button value="1">重复</button><button value="2">补考</button><button value="https://evil.test">外链</button>""")
        assertEquals(listOf("1", "2"), ids)
    }

    @Test fun examsParseUnfinishedRowsWithoutExecutingHtml() {
        val row = GuetAcademicParser.exams("""<table><tr class="unfinished"><td><div>闭卷</div><div>2026-12-01 08:30-10:30</div><div>教室101</div></td><td>数学 &amp; 应用</td></tr></table>""").single()
        assertEquals("数学 & 应用", row.title)
        assertEquals("2026-12-01 08:30-10:30", row.subtitle)
        assertEquals("教室101", row.fields.toMap()["地点"])
    }

    @Test fun malformedExamPageIsNotEmptySuccess() {
        assertFailure { GuetAcademicParser.exams("<html><h1>系统错误</h1></html>") }
        assertFailure { GuetAcademicParser.exams("<table><tr><th>系统错误</th></tr></table>") }
        assertTrue(GuetAcademicParser.exams("<p>暂无考试安排</p>").isEmpty())
        assertTrue(GuetAcademicParser.exams("<table><tr><th>考试时间</th><th>课程</th></tr></table>").isEmpty())
    }

    @Test fun trainingPlanWalksChildModules() {
        val rows = GuetAcademicParser.trainingPlan("""{"name":"根模块","children":[{"name":"基础课","planCourses":[{"course":{"nameZh":"数学","code":"M01","credits":4}}]}]}""")
        assertEquals(1, rows.size)
        assertEquals("数学", rows[0].title)
        assertEquals("根模块 / 基础课", rows[0].subtitle)
    }

    @Test fun currentSemesterUsesSelectedOptionNotFirstOption() {
        assertEquals("321", GuetAcademicParser.currentSemesterId("""<select id="semester"><option value="123">旧学期</option><option value="321" selected>当前学期</option></select>"""))
    }

    @Test fun currentSemesterRequiresUnambiguousEvidence() {
        assertFailure { GuetAcademicParser.currentSemesterId("<select id='semester'><option value='123'>旧学期</option></select>") }
        assertFailure { GuetAcademicParser.currentSemesterId("<script>semesterId=123; semesterId=321;</script>") }
        assertEquals("321", GuetAcademicParser.currentSemesterId("<script>semesterId=321;</script>"))
    }

    @Test fun singleQuotedStudentListMatchesAndroidJsonBehavior() {
        val html = """<script>var studentsList = [{'aboardCultivateMethodAssoc':null,'name':'O\'Brien; [test]','nested':{'items':[1,2]},'id':222,'code':'self'},];</script>"""
        assertEquals("222", GuetAcademicParser.studentId(html, "self"))
    }

    @Test fun studentLiteralDecodesEscapesAndDoesNotExecuteExpressions() {
        assertEquals("222", GuetAcademicParser.studentId("""<script>studentsList=[{id:222,code:'se\u006cf'}];</script>""", "self"))
        assertFailure { GuetAcademicParser.studentId("""<script>studentsList=[{id:222,code:run()}];</script>""", "self") }
        assertFailure { GuetAcademicParser.studentId("""<script>studentsList=[{id:222,code:'self'}].map(run);</script>""", "self") }
        assertFailure { GuetAcademicParser.studentId("""<script>studentsList=[{id:222,id:333,code:'self'}];</script>""", "self") }
    }

    @Test fun exceptionMessagesNeverExposeResponseFragments() {
        val secret = "JSON input: [{'code':'private-student','cookie':'private-cookie'}]"
        assertFalse(GuetAcademicErrors.message(IllegalArgumentException(secret)).contains("private"))
        assertFalse(GuetAcademicErrors.message(kotlinx.serialization.SerializationException(secret)).contains("private"))
        assertFalse(GuetAcademicErrors.message(java.io.IOException(secret)).contains("private"))
    }

    private fun assertFailure(block: () -> Unit) {
        try { block(); fail("预期拒绝异常结构或越权参数") } catch (_: IllegalArgumentException) { }
        catch (_: IllegalStateException) { }
    }
}
