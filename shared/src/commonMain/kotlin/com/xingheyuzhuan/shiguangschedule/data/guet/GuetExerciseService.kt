package com.xingheyuzhuan.shiguangschedule.data.guet

interface GuetExerciseService {
    fun today(): String
    suspend fun detect(): GuetExerciseChannel
    suspend fun query(channel: GuetExerciseChannel, query: ExerciseQuery): ExerciseResult
    suspend fun authorize(channel: GuetExerciseChannel, clear: Boolean = false): Boolean
}

object GuetExerciseServiceRegistry {
    var service: GuetExerciseService? = null
}
