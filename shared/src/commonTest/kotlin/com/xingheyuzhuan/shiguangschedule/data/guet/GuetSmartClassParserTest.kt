package com.xingheyuzhuan.shiguangschedule.data.guet

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class GuetSmartClassParserTest {

    @Test
    fun extractsJwtFromYiiSerializedTokenCookie() {
        val jwt = "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJzdWIiOiIxMjM0NSJ9.signature_part_123"
        val encodedCookie = "a%3A2%3A%7Bi%3A0%3Bs%3A6%3A%22_token%22%3Bi%3A1%3Bs%3A74%3A%22$jwt%22%3B%7D"
        assertEquals(jwt, GuetSmartClassParser.extractJwtFromTokenCookie(encodedCookie))
        assertEquals(jwt, GuetSmartClassParser.extractJwtFromTokenCookie(jwt))
        assertNull(GuetSmartClassParser.extractJwtFromTokenCookie("not_a_token"))
    }

    @Test
    fun parsesMyCourseDayObjectAndArrayFormats() {
        val objJson = """
            {
              "code": 0,
              "list": {
                "1797955200": {
                  "course": [
                    {
                      "course_id": 1001,
                      "sub_id": 2001,
                      "title": "高等数学A1",
                      "lecturer_name": "刘老师",
                      "room_name": "06305",
                      "kkxy_name": "数学与计算科学学院",
                      "sub_status": 1,
                      "course_begin": 1797985500,
                      "course_over": 1797991200
                    }
                  ]
                }
              }
            }
        """.trimIndent()
        val parsed = GuetSmartClassParser.parseMyCourseDay(objJson, "2026-12-23")
        assertEquals(1, parsed.size)
        assertEquals("1001", parsed[0].courseId)
        assertEquals("2001", parsed[0].subId)
        assertEquals("高等数学A1", parsed[0].title)
        assertEquals(GuetSmartClassState.LIVE, parsed[0].state)
        assertEquals("直播中", parsed[0].statusLabel)

        val arrJson = """
            {
              "code": 0,
              "list": [
                {
                  "course": [
                    {"course_id": 1002, "sub_id": 2002, "title": "大学英语", "sub_status": 3},
                    {"course_id": 1003, "sub_id": 2003, "title": "线性代数", "sub_status": 3, "video_list": [{"preview_url": "https://classroom.guet.edu.cn/v.mp4"}]}
                  ]
                }
              ]
            }
        """.trimIndent()
        val arrParsed = GuetSmartClassParser.parseMyCourseDay(arrJson, "2026-12-23")
        assertEquals(2, arrParsed.size)
        assertEquals(GuetSmartClassState.GENERATING, arrParsed[0].state)
        assertFalse(arrParsed[0].replayReady)
        assertEquals(GuetSmartClassState.READY, arrParsed[1].state)
        assertTrue(arrParsed[1].replayReady)
    }

    @Test
    fun parsesQuantumsAndLiveCourseList() {
        val boot = """
            {"code":0,"data":{"list":[{"id":1,"name":"第1-2节","class_begin_time":"08:25:00","class_end_time":"10:00:00"}]}}
        """.trimIndent()
        val quantums = GuetSmartClassParser.parseQuantums(boot)
        assertEquals(1, quantums.size)
        assertEquals("1", quantums[0].id)
        assertEquals("08:25-10:00", quantums[0].timeRange)

        val detail = """
            {"code":0,"data":{"list":[{"id":1,"list":[{"course_id":55,"sub_id":88,"title":"数据结构","lecturer_name":"张老师","room_name":"11B202","sub_status":4}]}]}}
        """.trimIndent()
        val courses = GuetSmartClassParser.parseLiveCourseList(detail, "2026-12-23", "1", "第1-2节", "08:25-10:00")
        assertEquals(1, courses.size)
        assertEquals("第1-2节", courses[0].quantum)
        assertEquals("08:25-10:00", courses[0].quantumTime)
        assertEquals(GuetSmartClassState.READY, courses[0].state)
    }

    @Test
    fun parsesCamerasForLiveAndReplay() {
        val liveJson = """
            {
              "code": 0,
              "data": {
                "sub_status": 1,
                "live_url": {
                  "output": {"m3u8": "https://classroom.guet.edu.cn/pgc/t.m3u8"},
                  "output_student": {"m3u8_lhd": "https://classroom.guet.edu.cn/pgc/s.m3u8"},
                  "output_tts": {"m3u8": "https://classroom.guet.edu.cn/pgc/p.m3u8"}
                }
              }
            }
        """.trimIndent()
        val liveCams = GuetSmartClassParser.parseCamerasFromSubInfo(liveJson)
        assertEquals(3, liveCams.size)
        assertEquals("teacher", liveCams[0].key)
        assertTrue(liveCams[0].isHls)
        assertEquals("student", liveCams[1].key)
        assertEquals("screen", liveCams[2].key)

        val replayJson = """
            {
              "code": 0,
              "data": {
                "sub_status": 4,
                "video_list": [
                  {"type": 3, "preview_url": "https://classroom.guet.edu.cn/vod/teacher.mp4"},
                  {"type": 5, "preview_url": "https://classroom.guet.edu.cn/vod/screen.mp4"}
                ]
              }
            }
        """.trimIndent()
        val replayCams = GuetSmartClassParser.parseCamerasFromSubInfo(replayJson)
        assertEquals(2, replayCams.size)
        assertFalse(replayCams[0].isHls)
        assertEquals("主画面(教师)", replayCams[0].label)
        assertEquals("屏幕/板书", replayCams[1].label)
    }

    @Test
    fun parsesAsrAndFormatsTxt() {
        val asrJson = """
            {
              "code": 0,
              "list": [
                {
                  "trans_type": "ai",
                  "all_content": [
                    {"BeginSec": 125, "EndSec": 130, "Text": "今天讲解微积分基本定理", "TransText": ""},
                    {"BeginSec": 5, "EndSec": 10, "Text": "同学们好", "TransText": ""}
                  ]
                }
              ]
            }
        """.trimIndent()
        val segs = GuetSmartClassParser.parseAsrResult(asrJson)
        assertEquals(2, segs.size)
        assertEquals(5, segs[0].beginSec)
        assertEquals("00:05", GuetSmartClassParser.formatSeconds(segs[0].beginSec))
        assertEquals("02:05", GuetSmartClassParser.formatSeconds(segs[1].beginSec))
        val txt = GuetSmartClassParser.formatAsrTxt("高数", segs, withTimestamps = true)
        assertTrue(txt.contains("[00:05] 同学们好"))
        assertTrue(txt.contains("[02:05] 今天讲解微积分基本定理"))

        // 验证播放器内嵌 CC 字幕按播放秒数匹配
        assertNull(GuetSmartClassParser.findActiveSubtitle(segs, 2))
        assertEquals("同学们好", GuetSmartClassParser.findActiveSubtitle(segs, 7)?.text)
        assertNull(GuetSmartClassParser.findActiveSubtitle(segs, 30))
        assertEquals("今天讲解微积分基本定理", GuetSmartClassParser.findActiveSubtitle(segs, 128)?.text)
    }

    @Test
    fun parsesPptEmbeddedJsonContent() {
        val pptJson = """
            {
              "code": 0,
              "list": [
                {
                  "id": 901,
                  "content": "{\"pptimgurl\":\"https://classroom.guet.edu.cn/ppt/1.jpg\",\"pptthumb\":\"https://classroom.guet.edu.cn/ppt/s_1.jpg\",\"created\":\"1797647044000\"}"
                }
              ]
            }
        """.trimIndent()
        val slides = GuetSmartClassParser.parsePptList(pptJson)
        assertEquals(1, slides.size)
        assertEquals("https://classroom.guet.edu.cn/ppt/s_1.jpg", slides[0].thumbUrl)
        assertEquals("https://classroom.guet.edu.cn/ppt/1.jpg", slides[0].imageUrl)
        assertEquals(1797647044000L, slides[0].createdMs)
    }
}
