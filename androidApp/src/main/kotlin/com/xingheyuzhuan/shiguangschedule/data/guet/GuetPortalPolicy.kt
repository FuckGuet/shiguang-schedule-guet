package com.xingheyuzhuan.shiguangschedule.data.guet

import java.net.URI

/** Per-family exact HTTPS hosts; never includes GUETHUB/social/key services. */
object GuetPortalPolicy {
    fun allows(portal: GuetServicePortal, value: String): Boolean = runCatching {
        val uri = URI(value)
        uri.scheme.equals("https", true) && uri.userInfo == null && uri.port in listOf(-1, 443) &&
            uri.host?.lowercase() in portal.hosts
    }.getOrDefault(false)
}
