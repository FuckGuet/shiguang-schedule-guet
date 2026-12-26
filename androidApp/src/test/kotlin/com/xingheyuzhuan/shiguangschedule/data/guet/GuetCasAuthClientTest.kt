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
    fun parsesCasFormAndDetectsCaptchaAndSlider() {
        val graphicHtml = """
            <form action="/authserver/login?service=https%3A%2F%2Fexample">
                <input type="hidden" name="execution" value="e1s1" />
                <input type="hidden" id="pwdEncryptSalt" value="abcdef0123456789" />
                <img src="/authserver/getCaptcha.htl" />
                <input name="captchaResponse" />
            </form>
        """.trimIndent()
        val form = GuetCasAuthClient.parseLoginForm(graphicHtml)
        assertNotNull(form)
        assertEquals("e1s1", form!!.execution)
        assertEquals("abcdef0123456789", form.salt)
        assertTrue(form.hasGraphicCaptcha)
        assertFalse(form.hasSlider)

        val sliderHtml = """
            <form action="/authserver/login">
                <input type="hidden" name="execution" value="e2s1" />
                <div class="sliderCaptcha">blockPuzzle</div>
            </form>
        """.trimIndent()
        val sliderForm = GuetCasAuthClient.parseLoginForm(sliderHtml)
        assertNotNull(sliderForm)
        assertTrue(sliderForm!!.hasSlider)
        assertFalse(sliderForm.hasGraphicCaptcha)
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
}
