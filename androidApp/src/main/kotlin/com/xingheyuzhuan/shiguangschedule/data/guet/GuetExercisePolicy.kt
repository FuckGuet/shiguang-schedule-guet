package com.xingheyuzhuan.shiguangschedule.data.guet

import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import com.xingheyuzhuan.shiguangschedule.data.guet.GuetExerciseEndpoints as E

internal object GuetExercisePolicy {
    fun allowedFacePhotoUrl(url: String, channel: GuetExerciseChannel): String? {
        val prefix = "/admin-api/infra/file/"
        val base = E.base(channel)
        val full = if (url.startsWith(prefix)) base + url else url
        if (!full.startsWith(base + prefix)) return null
        val uri = runCatching { URI(full) }.getOrNull() ?: return null
        if (uri.rawFragment != null || uri.rawUserInfo != null) return null
        val suffix = uri.rawPath.removePrefix(URI(base).rawPath + prefix)
        if (suffix.split('/').any { it.isBlank() || it == "." || it == ".." || '%' in it || ';' in it }) return null
        return full
    }

    fun isPhoto(bytes: ByteArray): Boolean {
        fun starts(vararg signature: Int) = signature.indices.all { (bytes[it].toInt() and 255) == signature[it] }
        return bytes.size >= 12 && (starts(255, 216, 255) || starts(137, 80, 78, 71, 13, 10, 26, 10) ||
            starts(82, 73, 70, 70) && bytes.decodeToString(8, 12) == "WEBP")
    }

    fun uploadHeaders(access: String, channel: GuetExerciseChannel, cookie: String) = buildMap {
        put("Authorization", "Bearer $access")
        put("Referer", E.base(channel) + "/")
        if (channel == GuetExerciseChannel.WEBVPN) {
            require(cookie.isNotBlank())
            put("Cookie", cookie)
        } else put("x-kl-kfa-ajax-request", "Ajax_Request")
    }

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
