package com.xingheyuzhuan.shiguangschedule.data.guet

import org.junit.Assert.*
import org.junit.Test
import java.net.URI
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

class GuetCasAuthClientTest {

    @Test
    fun encryptsCasPasswordWithAesCbc64BytePrefix() {
        val salt = "1234567890abcdef"
        val prefix = "A".repeat(64)
        val iv = "fedcba0987654321"
        val cipherB64 = GuetCasAuthClient.encryptCasPassword("SecretPass#1", salt, prefix, iv)

        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(
            Cipher.DECRYPT_MODE,
            SecretKeySpec(salt.toByteArray(Charsets.UTF_8), "AES"),
            IvParameterSpec(iv.toByteArray(Charsets.UTF_8))
        )
        val decrypted = cipher.doFinal(Base64.getDecoder().decode(cipherB64)).toString(Charsets.UTF_8)
        assertEquals(prefix + "SecretPass#1", decrypted)
    }

    @Test
    fun parsesCasFormWithoutFalsePositiveSliderFromStaticTemplate() {
        val templateHtml = """
            <form id="loginFromId_fido" action="/https/hex/authserver/login">
                <input type="hidden" id="cllt-fido" name="cllt" value="fidoLogin" />
                <input type="hidden" id="execution" name="execution" value="e1s1" />
            </form>
            <form id="loginFromId" action="/https/hex/authserver/login">
                <input type="hidden" id="cllt" name="cllt" value="dynamicLogin" />
            </form>
            <form id="loginFromId" action="/https/hex/authserver/login">
                <input type="hidden" id="cllt" name="cllt" value="userNameLogin" />
                <input type="hidden" id="pwdEncryptSalt" value="abcdef0123456789" />
                <script src="/authserver/js/sliderCaptcha.js"></script>
                <div class="sliderCaptcha" style="display:none">请滑动滑块验证</div>
            </form>
        """.trimIndent()
        val form = GuetCasAuthClient.parseLoginForm(templateHtml)
        assertNotNull(form)
        assertEquals("e1s1", form!!.execution)
        assertEquals("abcdef0123456789", form.salt)
        assertEquals("userNameLogin", form.cllt)
        assertEquals("generalLogin", form.dllt)
        assertEquals("submit", form.eventId)
        assertFalse(form.hasSlider)
        assertFalse(form.hasGraphicCaptcha)
    }

    @Test
    fun enforcesHttpsHostAllowlistOnRedirect() {
        val hosts = setOf("cas.guet.edu.cn", "v.guet.edu.cn")
        assertTrue(GuetCasAuthClient.isAllowedRedirect(URI("https://cas.guet.edu.cn/authserver/login"), hosts))
        assertFalse(GuetCasAuthClient.isAllowedRedirect(URI("http://cas.guet.edu.cn/authserver/login"), hosts))
        assertFalse(GuetCasAuthClient.isAllowedRedirect(URI("https://evil.example.com/authserver/login"), hosts))
        assertFalse(GuetCasAuthClient.isAllowedRedirect(URI("https://user@cas.guet.edu.cn/authserver/login"), hosts))
    }

    @Test fun prunesSessionsAtTwoMinuteBoundary() {
        val sessions = java.util.concurrent.ConcurrentHashMap<String, Long>()
        sessions["older"] = 999L
        sessions["boundary"] = 1000L
        sessions["fresh"] = 1001L
        GuetCasAuthClient.pruneExpired(sessions, now = 121000L) { it }
        assertEquals(setOf("fresh"), sessions.keys)
    }

    @Test fun resolvesAuthEndpointsPreservingWebVpnPrefix() {
        val direct = GuetCasAuthClient.resolveAuthEndpoint(
            "https://cas.guet.edu.cn/authserver/login?service=abc",
            "checkNeedCaptcha.htl?username=123"
        )
        assertEquals("https://cas.guet.edu.cn/authserver/checkNeedCaptcha.htl?username=123", direct.toString())

        val vpn = GuetCasAuthClient.resolveAuthEndpoint(
            "https://v.guet.edu.cn/https/77726476706e/authserver/login?service=abc",
            "bfp/info?bfp=ABCD"
        )
        assertEquals("https://v.guet.edu.cn/https/77726476706e/authserver/bfp/info?bfp=ABCD", vpn.toString())

        val reauth = GuetCasAuthClient.resolveAuthEndpoint(
            "https://v.guet.edu.cn/https/77726476706e/authserver/reAuthCheck/reAuthLoginView.do",
            "dynamicCode/getDynamicCodeByReauth.do"
        )
        assertEquals(
            "https://v.guet.edu.cn/https/77726476706e/authserver/dynamicCode/getDynamicCodeByReauth.do",
            reauth.toString()
        )
    }

    @Test fun parsesExecutionByIdAndExtractsShowErrorTip() {
        val html = """
            <form action="/authserver/login">
                <input type="hidden" id="execution" value="id-only-exec" />
                <input type="hidden" id="pwdEncryptSalt" value="1234567890abcdef" />
                <span id="showErrorTip">您提供的用户名或者密码有误</span>
            </form>
        """.trimIndent()
        val form = GuetCasAuthClient.parseLoginForm(html)
        assertNotNull(form)
        assertEquals("id-only-exec", form!!.execution)
        assertEquals("您提供的用户名或者密码有误", GuetCasAuthClient.extractErrorTip(html))
        assertTrue(GuetCasAuthClient.isReAuthUrl("https://cas.guet.edu.cn/authserver/reAuthCheck/reAuthLoginView.do?x=1"))
    }

    @Test fun stripsOnlyCasSessionCookiesAndPreservesCastgc() {
        val jar = mutableMapOf(
            "cas.guet.edu.cn" to mutableMapOf(
                "JSESSIONID" to "old-session",
                "route" to "node1",
                "CASTGC" to "keep-tgt"
            )
        )
        GuetCasAuthClient.stripCasSessionCookies(jar, "cas.guet.edu.cn")
        assertEquals(mapOf("CASTGC" to "keep-tgt"), jar["cas.guet.edu.cn"])
    }
}
