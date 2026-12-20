package com.xingheyuzhuan.shiguangschedule.data.guet

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Session rejection fixtures are local and never contact a school server. */
class GuetAcademicSessionTest {
    private val client = GuetAcademicQueryClient()

    @Test fun missingCookieNeverCountsAsAuthorized() = runBlocking {
        assertFalse(client.matchesStudent("https://bkjwtest.guet.edu.cn", "", "student"))
        assertFalse(client.matchesStudent("https://bkjwtest.guet.edu.cn", "SESSION=x", ""))
    }

    @Test fun differentOrMalformedOriginsNeverReceiveAcademicCookie() = runBlocking {
        listOf(
            "http://bkjwtest.guet.edu.cn", "https://courses.guet.edu.cn",
            "https://bkjwtest.guet.edu.cn.evil.test", "https://bkjwtest.guet.edu.cn:444",
            "https://bkjwtest.guet.edu.cn@evil.test",
            "https://user@bkjwtest.guet.edu.cn", "https://bkjwtest.guet.edu.cn/student/",
            "https://bkjwtest.guet.edu.cn/?next=/", "https://bkjwtest.guet.edu.cn/#fragment",
            "https://bkjwtest.guet.edu.cn/%2f%2fevil.test"
        ).forEach { host ->
            assertFalse(client.matchesStudent(host, "SESSION=synthetic", "student"))
        }
    }

    @Test fun emptyCookieQueryFailsWithoutNetworkAccess() = runBlocking {
        val result = client.query(GuetAcademicFeature.GRADES,
            "https://bkjwtest.guet.edu.cn", "", "student")
        assertFalse(result.ok)
    }

    @Test fun malformedOriginIsRejectedBeforeAnyReadOnlyFeatureRequest() = runBlocking {
        val result = client.query(GuetAcademicFeature.GRADES,
            "https://bkjwtest.guet.edu.cn/student/", "SESSION=synthetic", "student")
        assertFalse(result.ok)
        assertTrue(result.message.contains("安全校验"))
    }
}
