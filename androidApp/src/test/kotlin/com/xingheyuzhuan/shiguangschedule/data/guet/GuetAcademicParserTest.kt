package com.xingheyuzhuan.shiguangschedule.data.guet

import org.junit.Assert.*
import org.junit.Test

/** 人工构造的协议样例测试，不声称是真机响应回放。 */
class GuetAcademicParserTest {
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

    @Test fun selectedCourseParametersComeFromPage() {
        val path = GuetAcademicParser.selectedCoursePath("""<script>var dataId = 123; var bizTypeId = 2;</script>""", "321")
        assertEquals("student/for-std/course-table/get-data?dataId=123&bizTypeId=2&semesterId=321", path)
        assertFalse(path.contains("67651"))
    }

    @Test fun missingSelectedCourseParametersFailClosed() {
        assertFailure { GuetAcademicParser.selectedCoursePath("<html></html>", "321") }
        assertFailure { GuetAcademicParser.selectedCoursePath("<script>dataId=123;bizTypeId=2;</script>", "../x") }
    }

    @Test fun selectedCoursesUseNestedCourseFields() {
        val row = GuetAcademicParser.selectedCourses("""{"lessons":[{"code":"L01","course":{"nameZh":"英语","code":"E01","credits":2},"semester":{"nameZh":"本学期"}}]}""").single()
        assertEquals("英语", row.title)
        assertEquals("E01", row.fields.toMap()["课程代码"])
        assertEquals("2", row.fields.toMap()["学分"])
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

    @Test fun allSemestersMatchesApkMergeInsteadOfGuessingCurrentTerm() {
        val html = """<select id="allSemesters"><option value="321">2026-2027 第一学期</option><option value="123">2025-2026 第二学期</option><option value="bad">异常</option></select>"""
        assertEquals(listOf(GuetAcademicSemester("321", "2026-2027 第一学期"), GuetAcademicSemester("123", "2025-2026 第二学期")), GuetAcademicParser.semesters(html))
        assertFailure { GuetAcademicParser.currentSemesterId(html) }
    }

    @Test fun exceptionMessagesNeverExposeResponseFragments() {
        val secret = "JSON input: [{'code':'private-student','cookie':'private-cookie'}]"
        assertFalse(GuetAcademicErrors.message(IllegalArgumentException(secret)).contains("private"))
        assertFalse(GuetAcademicErrors.message(kotlinx.serialization.SerializationException(secret)).contains("private"))
        assertFalse(GuetAcademicErrors.message(java.io.IOException(secret)).contains("private"))
    }

    @Test fun levelScoresMatchApkFieldMeaning() {
        val row = GuetAcademicParser.levelScores("""{"success":true,"total":1,"data":[{"term":"20261","code":"CET4","stage":510,"score":82,"card":"sample"}]}""").single()
        assertEquals("510", row.fields.toMap()["考试成绩"])
        assertEquals("82", row.fields.toMap()["折算成绩"])
    }

    @Test fun legacyResponsesFailClosed() {
        assertFailure { GuetAcademicParser.levelScores("""{"data":[]}""") }
        assertFailure { GuetAcademicParser.levelScores("""{"success":false,"data":[]}""") }
        assertFailure { GuetAcademicParser.levelScores("""{"success":true,"data":[{}]}""") }
        assertFailure { GuetAcademicParser.makeupExams("""{"success":true,"data":[42]}""") }
        assertTrue(GuetAcademicParser.levelScores("""{"success":true,"data":[]}""").isEmpty())
    }

    @Test fun makeupKeepsPublishedFieldsWithoutInventingTime() {
        val row = GuetAcademicParser.makeupExams("""{"success":true,"data":[{"term":"20261","cname":"数学","courseno":"M1","examdate":"2026-12-01","kssj":"08:30","croomno":"101","lb":"补考"}]}""").single()
        assertEquals("数学", row.title)
        assertEquals("08:30", row.fields.toMap()["时间"])
        val pending = GuetAcademicParser.makeupExams("""{"success":true,"data":[{"term":"20261","cname":"待安排"}]}""").single()
        assertFalse(pending.fields.toMap().containsKey("时间"))
    }

    @Test fun classroomPolicyRejectsUnverifiedRequests() {
        val policy = GuetClassroomPolicy
        assertTrue(policy.allows(policy.URL, "GET", true))
        assertTrue(policy.allows("https://bkjwtest.guet.edu.cn/static/main.js", "GET", false))
        listOf("http://bkjwtest.guet.edu.cn/student/for-std/room-free",
            "https://bkjwtest.guet.edu.cn.evil.test/student/for-std/room-free",
            "https://bkjwtest.guet.edu.cn/student/GenCXCY",
            "https://bkjwtest.guet.edu.cn/static/../student/getbk",
            "https://bkjwtest.guet.edu.cn/static/%2e%2e/main.js").forEach {
            assertFalse(policy.allows(it, "GET", false))
        }
        assertFalse(policy.allows(policy.URL, "POST", true))
        assertFalse(policy.allows(policy.URL, "DELETE", false))
        assertFalse(policy.allows("https://bkjwtest.guet.edu.cn/static/main.js", "GET", true))
    }

    private fun assertFailure(block: () -> Unit) {
        try { block(); fail("预期拒绝异常结构或越权参数") } catch (_: IllegalArgumentException) { }
        catch (_: IllegalStateException) { }
    }
}
