package com.xingheyuzhuan.shiguangschedule.data.guet

import org.junit.Assert.*
import org.junit.Test

class GuetPortalPolicyTest {
    @Test fun separatesEveryAuthenticationAndCoursesProfile() {
        val protected = GuetServicePortal.entries.filterNot { it == GuetServicePortal.ELECTRICITY_PAYMENT || it == GuetServicePortal.CLASSROOM }
            .map { it.hosts }
        assertEquals(GuetServicePortal.entries.size - 2, protected.size)
        assertFalse(GuetServicePortal.UNDERGRADUATE_LDAP.hosts.contains("courses.guet.edu.cn"))
        assertFalse(GuetServicePortal.COURSES.hosts.contains("bkjwtest.guet.edu.cn"))
        assertFalse(GuetServicePortal.POSTGRADUATE_DIRECT.hosts.contains("guetcob.com"))
    }

    @Test fun admitsOnlyHttpsExactHostsAndPorts() {
        assertTrue(GuetPortalPolicy.allows(GuetServicePortal.COURSES, "https://courses.guet.edu.cn/path"))
        assertTrue(GuetPortalPolicy.allows(GuetServicePortal.COURSES, "https://identity.guet.edu.cn/auth"))
        assertFalse(GuetPortalPolicy.allows(GuetServicePortal.COURSES, "http://courses.guet.edu.cn/path"))
        assertFalse(GuetPortalPolicy.allows(GuetServicePortal.COURSES, "https://courses.guet.edu.cn.evil.test/path"))
        assertFalse(GuetPortalPolicy.allows(GuetServicePortal.COURSES, "https://user@courses.guet.edu.cn/path"))
        assertFalse(GuetPortalPolicy.allows(GuetServicePortal.COURSES, "https://courses.guet.edu.cn:444/path"))
    }
}
