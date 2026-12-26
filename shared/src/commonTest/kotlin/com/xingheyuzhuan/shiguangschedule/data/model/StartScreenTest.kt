package com.xingheyuzhuan.shiguangschedule.data.model

import kotlin.test.Test
import kotlin.test.assertEquals

class StartScreenTest {
    @Test
    fun parsesAllSupportedStartScreensWithSafeFallback() {
        assertEquals(StartScreen.COURSE_SCHEDULE, StartScreen.fromString("COURSE_SCHEDULE"))
        assertEquals(StartScreen.TODAY_SCHEDULE, StartScreen.fromString("TODAY_SCHEDULE"))
        assertEquals(StartScreen.GUET_ACCOUNT, StartScreen.fromString("GUET_ACCOUNT"))
        assertEquals(StartScreen.SETTINGS, StartScreen.fromString("SETTINGS"))
        assertEquals(StartScreen.COURSE_SCHEDULE, StartScreen.fromString(null))
        assertEquals(StartScreen.COURSE_SCHEDULE, StartScreen.fromString("UNKNOWN"))
    }
}
