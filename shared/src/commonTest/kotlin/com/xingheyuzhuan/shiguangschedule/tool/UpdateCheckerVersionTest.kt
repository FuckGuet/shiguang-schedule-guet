package com.xingheyuzhuan.shiguangschedule.tool

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class UpdateCheckerVersionTest {
    @Test
    fun targetsGuetForkRepository() {
        assertEquals("FuckGuet/shiguang-schedule-guet", UpdateChecker.GITHUB_REPO)
        assertEquals(listOf(UpdatePlatform.GITHUB), UpdatePlatform.entries)
    }

    @Test
    fun comparesGuetVersionTagsCorrectly() {
        assertTrue(UpdateChecker.isNewerVersion("v2.2.0-guet.44", "2.1.0-guet.43"))
        assertTrue(UpdateChecker.isNewerVersion("v2.2.0-guet.45", "2.2.0-guet.44"))
        assertFalse(UpdateChecker.isNewerVersion("v2.2.0-guet.44", "2.2.0-guet.44"))
        assertFalse(UpdateChecker.isNewerVersion("v2.1.0-guet.43", "2.2.0-guet.44"))
    }
}
