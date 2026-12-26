package com.xingheyuzhuan.shiguangschedule.data.guet

import org.junit.Assert.*
import org.junit.Test

class GuetExerciseClientTest {
    @Test(expected = ExerciseExpired::class)
    fun http200WithUnauthorizedCodeExpires() {
        GuetExerciseClient.parseEnvelope("""{"code":401}""", refreshing = false)
    }

    @Test(expected = ExerciseExpired::class)
    fun unsuccessfulRefreshExpires() {
        GuetExerciseClient.parseEnvelope("""{"code":403}""", refreshing = true)
    }

    @Test(expected = ExerciseExpired::class)
    fun htmlLoginPageExpires() {
        GuetExerciseClient.parseEnvelope("  \n<html></html>", refreshing = false)
    }

    @Test(expected = IllegalStateException::class)
    fun ordinaryBusinessFailureDoesNotExpire() {
        GuetExerciseClient.parseEnvelope("""{"code":403}""", refreshing = false)
    }

    @Test fun successfulRefreshReturnsData() {
        assertEquals("42", GuetExerciseClient.parseEnvelope("""{"code":0,"data":42}""", refreshing = true).toString())
    }
}
