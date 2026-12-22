package com.xingheyuzhuan.shiguangschedule

import androidx.navigation3.runtime.NavBackStack
import kotlinx.serialization.json.Json
import kotlinx.serialization.serializer
import kotlin.test.Test
import kotlin.test.assertEquals

class GuetNavigationSerializerTest {
    @Test
    fun guetAccountSurvivesNavigationSavedStateRoundTrip() {
        val json = Json
        val destSerializer = serializer<Destination>()
        val encoded = json.encodeToString(destSerializer, Destination.GuetAccount)
        assertEquals(Destination.GuetAccount, json.decodeFromString(destSerializer, encoded))

        val stackSerializer = serializer<NavBackStack<Destination>>()
        val stack = NavBackStack<Destination>(Destination.GuetAccount)
        val encodedStack = json.encodeToString(stackSerializer, stack)
        assertEquals(listOf<Destination>(Destination.GuetAccount), json.decodeFromString(stackSerializer, encodedStack).toList())
    }
}
