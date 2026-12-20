package com.xingheyuzhuan.shiguangschedule.data.guet

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Verified GET routes only; the classroom browser remains read-only and host-bound. */
class GuetClassroomPolicyTest {
    @Test fun allowsObservedClassroomPagesAndQueryStrings() {
        val paths = listOf(
            "/student/for-std/room-free",
            "/student/ws/room/get-buildings",
            "/student/ws/room/get-rooms",
            "/student/ws/room-borrow/free-list"
        )
        paths.forEach { path ->
            assertTrue(path, GuetClassroomPolicy.allows("https://bkjwtest.guet.edu.cn$path?campusId=1", "GET", true))
        }
    }

    @Test fun blocksUnverifiedMethodsHostsAndPathForms() {
        assertFalse(GuetClassroomPolicy.allows(GuetClassroomPolicy.URL, "POST", true))
        assertFalse(GuetClassroomPolicy.allows("http://bkjwtest.guet.edu.cn/student/for-std/room-free", "GET", true))
        assertFalse(GuetClassroomPolicy.allows("https://other.guet.edu.cn/student/for-std/room-free", "GET", true))
        assertFalse(GuetClassroomPolicy.allows("https://bkjwtest.guet.edu.cn.evil.test/student/for-std/room-free", "GET", true))
        assertFalse(GuetClassroomPolicy.allows("https://bkjwtest.guet.edu.cn/student/%66or-std/room-free", "GET", true))
        assertFalse(GuetClassroomPolicy.allows("https://bkjwtest.guet.edu.cn/student/for-std/room-free/../grades", "GET", true))
    }

    @Test fun permitsSameHostCasNavigationWithoutAllowingUnrelatedHosts() {
        assertTrue(GuetClassroomPolicy.allows("https://bkjwtest.guet.edu.cn/student/login?refer=https://bkjwtest.guet.edu.cn/student/for-std/room-free", "GET", true))
        assertTrue(GuetClassroomPolicy.allows("https://bkjwtest.guet.edu.cn/authserver/login?service=room-free", "GET", true))
        assertTrue(GuetClassroomPolicy.allows("https://bkjwtest.guet.edu.cn/authserver/selfcust1/static/common/encrypt.js", "GET", false))
        assertFalse(GuetClassroomPolicy.allows("https://authserver.guet.edu.cn/login", "GET", true))
    }
}
