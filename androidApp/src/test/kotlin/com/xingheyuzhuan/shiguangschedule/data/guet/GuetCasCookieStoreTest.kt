package com.xingheyuzhuan.shiguangschedule.data.guet

import org.junit.Assert.*
import org.junit.Test

class GuetCasCookieStoreTest {

    @Test
    fun filtersOnlyPersistableTrustAndTgtCookies() {
        val raw = mapOf(
            "CAS.GUET.EDU.CN" to mapOf(
                "CASTGC" to "TGT-sample-123",
                "MULTIFACTOR_BROWSER_FINGERPRINT" to "fp-sample-456",
                "JSESSIONID" to "ephemeral-session",
                "route" to "node-a",
                "wengine_vpn_ticket" to "vpn-should-not-persist"
            ),
            "v.guet.edu.cn" to mapOf(
                "JSESSIONID" to "only-ephemeral"
            )
        )
        val filtered = GuetCasCookieStore.filterPersistableCookies(raw)
        assertEquals(setOf("cas.guet.edu.cn"), filtered.keys)
        assertEquals(
            mapOf(
                "CASTGC" to "TGT-sample-123",
                "MULTIFACTOR_BROWSER_FINGERPRINT" to "fp-sample-456"
            ),
            filtered["cas.guet.edu.cn"]
        )
    }

    @Test
    fun serializesAndIsolatesByUsername() {
        val cookies = mapOf(
            "cas.guet.edu.cn" to mapOf(
                "CASTGC" to "TGT-user-a",
                "MULTIFACTOR_BROWSER_FINGERPRINT" to "fp-user-a",
                "JSESSIONID" to "drop-me"
            )
        )
        val payload = GuetCasCookieStore.serialize("20260001", cookies)
        assertFalse(payload.contains("drop-me"))
        assertEquals(
            mapOf("cas.guet.edu.cn" to mapOf("CASTGC" to "TGT-user-a", "MULTIFACTOR_BROWSER_FINGERPRINT" to "fp-user-a")),
            GuetCasCookieStore.deserialize(payload, "20260001")
        )
        // 不同学号必须隔离，不得读取上一账号的票据
        assertTrue(GuetCasCookieStore.deserialize(payload, "20260002").isEmpty())
    }

    @Test
    fun mergesExistingAndUpdatedCookiesPerHost() {
        val existing = mapOf(
            "cas.guet.edu.cn" to mapOf("MULTIFACTOR_BROWSER_FINGERPRINT" to "fp-old"),
            "v.guet.edu.cn" to mapOf("CASTGC" to "tgt-vpn")
        )
        val updates = mapOf(
            "cas.guet.edu.cn" to mapOf("CASTGC" to "tgt-new")
        )
        val merged = GuetCasCookieStore.mergeCookies(existing, updates)
        assertEquals(
            mapOf("MULTIFACTOR_BROWSER_FINGERPRINT" to "fp-old", "CASTGC" to "tgt-new"),
            merged["cas.guet.edu.cn"]
        )
        assertEquals(mapOf("CASTGC" to "tgt-vpn"), merged["v.guet.edu.cn"])
    }
}
