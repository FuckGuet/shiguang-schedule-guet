package com.xingheyuzhuan.shiguangschedule.data.guet

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import java.net.InetSocketAddress
import java.net.Socket

internal object GuetExerciseNetProbe {
    fun detect(context: Context): GuetExerciseChannel {
        val cellular = runCatching {
            val manager = context.getSystemService(ConnectivityManager::class.java)
            val caps = manager.getNetworkCapabilities(manager.activeNetwork)
            caps != null && caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) &&
                !caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
        }.getOrDefault(false)
        val reachable = !cellular && runCatching {
            Socket().use {
                it.connect(InetSocketAddress(GuetExerciseEndpoints.DIRECT_HOST, GuetExerciseEndpoints.DIRECT_PORT), 1500)
            }
        }.isSuccess
        return GuetExerciseEndpoints.decideChannel(cellular, reachable)
    }
}
