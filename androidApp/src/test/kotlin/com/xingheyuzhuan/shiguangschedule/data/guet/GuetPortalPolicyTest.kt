package com.xingheyuzhuan.shiguangschedule.data.guet

import org.junit.Assert.*
import org.junit.Test

class GuetPortalPolicyTest {
    @Test fun exposesOnlyUndergraduateAndElectricityPortals() {
        assertEquals(
            setOf(
                GuetServicePortal.UNDERGRADUATE_CAS,
                GuetServicePortal.UNDERGRADUATE_LDAP,
                GuetServicePortal.ELECTRICITY_PAYMENT
            ),
            GuetServicePortal.entries.toSet()
        )
        assertFalse(GuetServicePortal.UNDERGRADUATE_LDAP.hosts.contains("courses.guet.edu.cn"))
        assertFalse(GuetServicePortal.UNDERGRADUATE_LDAP.hosts.contains("yjsjy.guet.edu.cn"))
    }

    @Test fun admitsOnlyHttpsExactHostsAndPorts() {
        assertTrue(GuetPortalPolicy.allows(GuetServicePortal.UNDERGRADUATE_LDAP, "https://bkjwtest.guet.edu.cn/student/ldap/login"))
        assertTrue(GuetPortalPolicy.allows(GuetServicePortal.UNDERGRADUATE_CAS, "https://identity.guet.edu.cn/auth"))
        assertFalse(GuetPortalPolicy.allows(GuetServicePortal.UNDERGRADUATE_LDAP, "http://bkjwtest.guet.edu.cn/student/ldap/login"))
        assertFalse(GuetPortalPolicy.allows(GuetServicePortal.UNDERGRADUATE_LDAP, "https://bkjwtest.guet.edu.cn.evil.test/path"))
        assertFalse(GuetPortalPolicy.allows(GuetServicePortal.UNDERGRADUATE_LDAP, "https://user@bkjwtest.guet.edu.cn/path"))
        assertFalse(GuetPortalPolicy.allows(GuetServicePortal.UNDERGRADUATE_LDAP, "https://bkjwtest.guet.edu.cn:444/path"))
    }
}
