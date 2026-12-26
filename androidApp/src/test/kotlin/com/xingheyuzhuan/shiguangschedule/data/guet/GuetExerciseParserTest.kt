package com.xingheyuzhuan.shiguangschedule.data.guet

import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test
import com.xingheyuzhuan.shiguangschedule.data.guet.GuetExerciseParser as Parser

class GuetExerciseParserTest {
    private fun obj(text: String) = Json.parseToJsonElement(text).jsonObject
    private fun array(text: String) = Json.parseToJsonElement(text).jsonArray

    @Test fun ignoresStudentFieldsAndHandlesMissingTarget() {
        val result = Parser.runs(obj("""{"targetDistance":0,"passCount":2}"""),
            obj("""{"total":11,"list":[{"name":"PRIVATE","student":{"number":"PRIVATE"},"isPass":false}]}"""), 1)
        assertTrue(result.more)
        assertTrue(result.rows.first().detail.contains("待配置"))
        assertTrue(result.rows.last().title.contains("不合格"))
        assertFalse(result.toString().contains("PRIVATE"))
    }

    @Test fun sortsPointTimesAndKeepsDistanceStrings() {
        val rows = Parser.points(array("""[{"timestamp":1},{"timestamp":2,"pointName":"示例点","effectiveDistance":"20"}]"""))
        assertEquals("示例点", rows.first().title)
        assertTrue(rows.first().detail.contains("20 米"))
        assertTrue(Parser.points(array("[]")).isEmpty())
    }

    @Test fun mapsGradesAndHonorsVisibility() {
        val rows = Parser.scores(obj("{}"), array("""[{"id":2,"gradeId":3}]"""),
            array("""[{"id":3,"name":"示例年级"}]""")) { id, grade ->
            assertEquals(2L, id)
            assertEquals(3L, grade)
            obj("""{"showItemPoints":true,"showItemGrades":false,"items":[{"score":8,"grades":"PRIVATE"}]}""")
        }
        assertTrue(rows[1].title.contains("示例年级"))
        assertEquals("8 分", rows.last().detail)
    }

    @Test fun neverReturnsPhotoOrFullNickname() {
        val row = Parser.face(obj("""{"user":{"nickname":"示例用户","photo":"PRIVATE"},"permissions":[]}"""))
        assertTrue(row.title.contains("已有照片"))
        assertFalse(row.toString().contains("示例用户"))
        assertFalse(row.toString().contains("PRIVATE"))
        assertTrue(Parser.face(obj("""{"user":{"photo":null}}""")).title.contains("暂无"))
    }
}
