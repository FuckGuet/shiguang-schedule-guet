package com.xingheyuzhuan.shiguangschedule

import androidx.navigation3.runtime.NavKey
import kotlinx.serialization.PolymorphicSerializer
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals

class GuetNavigationSerializerTest {
    @Test
    fun guetAccountSurvivesNavigationSavedStateRoundTrip() {
        val json = Json { serializersModule = navSerializersModule }
        val serializer = PolymorphicSerializer(NavKey::class)
        val encoded = json.encodeToString(serializer, Destination.GuetAccount)
        assertEquals(Destination.GuetAccount, json.decodeFromString(serializer, encoded))
    }
}
