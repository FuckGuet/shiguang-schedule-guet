package com.xingheyuzhuan.shiguangschedule.data.guet

import org.junit.Assert.*
import org.junit.Test

class GuetAuthenticationModesTest {
    @Test fun exposesDistinctFirstPartyAuthenticationFamilies() {
        assertEquals(5, GuetAuthenticationMode.entries.size)
        assertEquals(setOf("本科统一认证", "本科独立认证", "专升本（旧版教务）", "研究生统一认证", "研究生独立认证"),
            GuetAuthenticationMode.entries.map { it.title }.toSet())
    }

    @Test fun onlyExistingLdapModeClaimsNativeLoginAndImport() {
        assertEquals(listOf(GuetAuthenticationMode.UNDERGRADUATE_INDEPENDENT),
            GuetAuthenticationMode.entries.filter { it.supported })
        assertTrue(GuetAuthenticationMode.UNDERGRADUATE_INDEPENDENT.evidence.contains("GuetAutoLogin"))
        GuetAuthenticationMode.entries.filterNot { it.supported }.forEach {
            assertFalse(it.status, it.status.contains("已实现原生登录"))
        }
    }

    @Test fun portalModesAreSeparateAndFirstPartyOnly() {
        assertNotEquals(GuetAuthenticationMode.UNDERGRADUATE_UNIFIED.portal,
            GuetAuthenticationMode.UNDERGRADUATE_INDEPENDENT.portal)
        assertFalse(GuetAuthenticationMode.POSTGRADUATE_INDEPENDENT.portal.hosts.contains("guetcob.com"))
    }
}
