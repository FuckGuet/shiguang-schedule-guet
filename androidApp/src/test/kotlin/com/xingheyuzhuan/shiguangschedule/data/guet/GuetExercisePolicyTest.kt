package com.xingheyuzhuan.shiguangschedule.data.guet

import org.junit.Assert.*
import org.junit.Test
import com.xingheyuzhuan.shiguangschedule.data.guet.GuetExercisePolicy as Policy
import com.xingheyuzhuan.shiguangschedule.data.guet.GuetExerciseEndpoints as E

class GuetExercisePolicyTest {
    @Test fun photoOriginsAndHeaders() {
        val path = "/admin-api/infra/file/1/demo.jpg?sign=sample"
        for (channel in GuetExerciseChannel.entries) {
            val base = E.base(channel)
            assertEquals(base + path, Policy.allowedFacePhotoUrl(path, channel))
            assertEquals(base + path, Policy.allowedFacePhotoUrl(base + path, channel))
            for (bad in listOf("https://example.invalid$path", "/other", path.replace("1", ".."),
                path.replace("1", "%2e%2e"), "$path#fragment")) assertNull(Policy.allowedFacePhotoUrl(bad, channel))
            val headers = Policy.uploadHeaders("sample", channel, "demo=value")
            assertFalse(headers.containsKey("tenant-id"))
            assertEquals(channel == GuetExerciseChannel.WEBVPN, headers.containsKey("Cookie"))
            assertEquals(channel == GuetExerciseChannel.CAMPUS_DIRECT, headers.containsKey("x-kl-kfa-ajax-request"))
        }
        assertTrue(Policy.isPhoto("RIFF0000WEBP".encodeToByteArray()))
        assertFalse(Policy.isPhoto("<html>error</html>".encodeToByteArray()))
    }

    @Test fun restrictsWebViewOrigins() {
        val vpn = GuetExerciseChannel.WEBVPN
        val direct = GuetExerciseChannel.CAMPUS_DIRECT
        assertTrue(Policy.allowed("https://cas.guet.edu.cn/authserver/login", direct))
        assertFalse(Policy.allowed(E.VPN, direct))
        assertTrue(Policy.allowed("https://v.guet.edu.cn/", vpn))
        for (url in listOf("https://cas.guet.edu.cn.invalid/", "https://x@cas.guet.edu.cn/",
            "http://v.guet.edu.cn/", "https://v.guet.edu.cn:81/", E.CALLBACK, "javascript:void(0)")) {
            assertFalse(Policy.allowed(url, vpn))
        }
    }

    @Test fun rewritesOnlySelfPrefixAndRedirect() {
        val self = "https://v.guet.edu.cn/https/" + E.VPN_SELF_HEX
        assertTrue(Policy.isVpnSite(E.VPN + "#/"))
        assertFalse(Policy.isVpnSite(E.VPN + "other/"))
        for (suffix in listOf("/static/js/x.js", "/admin-api/test?a=b")) {
            assertEquals(E.VPN + suffix, Policy.rewrite(self + suffix))
            assertEquals(E.VPN + suffix, Policy.rewrite(E.VPN + suffix))
        }
        assertEquals("type=50&redirectUri=http%3A%2F%2F10.60.58.102%3A81%2F%23%2Fpages%2Foauth%2Fcallback&clientTag=admin-h5",
            Policy.redirectQuery("type=50&redirectUri=placeholder&clientTag=admin-h5"))
    }

    @Test fun exactCallbackOnly() {
        assertEquals("demo+" to "example", Policy.callback(E.CALLBACK + "?state=example&code=demo%2B"))
        assertNull(Policy.callback(E.CALLBACK + "?state=example"))
        assertNull(Policy.callback(E.CALLBACK + "?code=x&state=y&state=z"))
        assertNull(Policy.callback(E.CALLBACK + "?code=%ZZ&state=x"))
        assertNull(Policy.callback("https://invalid.example/?code=x&state=y"))
    }

    @Test fun uploadAndPhotoBoundariesForBothChannels() {
        for (channel in GuetExerciseChannel.entries) {
            val headers = Policy.uploadHeaders("sample", channel, "demo=value")
            assertFalse(headers.keys.any { it.equals("tenant-id", ignoreCase = true) })
            val base = E.base(channel)
            val path = "/admin-api/infra/file/demo.jpg"
            assertNull(Policy.allowedFacePhotoUrl(base.replace(java.net.URI(base).host, "other.invalid") + path, channel))
            assertNull(Policy.allowedFacePhotoUrl("$base/admin-api/infra/files/demo.jpg", channel))
            assertNull(Policy.allowedFacePhotoUrl("$base/other?next=$path", channel))
        }
    }
}
