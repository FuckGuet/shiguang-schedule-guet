package com.xingheyuzhuan.shiguangschedule.data.guet

import kotlin.test.Test
import kotlin.test.assertEquals

class GuetExerciseEndpointsTest {
    @Test fun sectionOrder() {
        assertEquals(listOf("实时查询", "历史记录", "体测成绩", "人脸采集"), ExerciseSection.entries.map { it.title })
    }

    @Test fun channelSelection() {
        for (mobile in listOf(true, false)) for (reachable in listOf(true, false)) {
            val expected = if (!mobile && reachable) GuetExerciseChannel.CAMPUS_DIRECT else GuetExerciseChannel.WEBVPN
            assertEquals(expected, GuetExerciseEndpoints.decideChannel(mobile, reachable))
        }
    }

    @Test fun exactOrigins() {
        assertEquals("http://10.60.58.102:81", GuetExerciseEndpoints.base(GuetExerciseChannel.CAMPUS_DIRECT))
        assertEquals("https://v.guet.edu.cn/http-81/77726476706e69737468656265737421a1a70fca777e3d083059d9fe",
            GuetExerciseEndpoints.base(GuetExerciseChannel.WEBVPN))
        assertEquals("547", GuetExerciseEndpoints.TENANT_ID)
    }
}
