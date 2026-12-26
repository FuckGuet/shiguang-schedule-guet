package com.xingheyuzhuan.shiguangschedule.data.guet

import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import com.xingheyuzhuan.shiguangschedule.data.guet.GuetExerciseEndpoints as E

internal object GuetExercisePolicy {
    fun encode(text: String): String = URLEncoder.encode(text, "UTF-8")
    private fun decode(text: String): String = URLDecoder.decode(text, "UTF-8")
    fun allowed(url: String, channel: GuetExerciseChannel): Boolean = runCatching {
        val uri = URI(url)
        uri.scheme == "https" && uri.rawAuthority == uri.host &&
            (uri.host == E.CAS_HOST || channel == GuetExerciseChannel.WEBVPN && uri.host == E.WEBVPN_HOST)
    }.getOrDefault(false)

    fun rewrite(url: String): String {
        val prefix = "https://${E.WEBVPN_HOST}/https/${E.VPN_SELF_HEX}/"
        return if (url.startsWith(prefix)) E.VPN + "/" + url.removePrefix(prefix) else url
    }

    fun isVpnSite(url: String): Boolean {
        val path = rewrite(url).substringBefore('?').substringBefore('#')
        return path == E.VPN || path.startsWith(E.VPN + "/")
    }

    fun redirectQuery(query: String) = query.split('&').joinToString("&") {
        if (it.startsWith("redirectUri=")) "redirectUri=" + encode(E.CALLBACK) else it
    }

    fun parameter(query: String?, key: String): String? = runCatching {
        query?.split('&')?.singleOrNull { it.startsWith("$key=") }
            ?.substringAfter('=')?.let(::decode)?.takeIf { it.isNotBlank() }
    }.getOrNull()

    fun callback(url: String): Pair<String, String>? {
        if (!url.startsWith(E.CALLBACK + "?")) return null
        val query = url.substringAfter('?')
        return Pair(parameter(query, "code") ?: return null, parameter(query, "state") ?: return null)
    }
}
