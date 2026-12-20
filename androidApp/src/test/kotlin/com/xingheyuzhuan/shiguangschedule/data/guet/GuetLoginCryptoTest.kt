package com.xingheyuzhuan.shiguangschedule.data.guet

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigInteger
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.interfaces.RSAPublicKey
import java.security.spec.X509EncodedKeySpec
import java.util.Base64

/**
 * [GuetLoginCrypto] 的密码学验证。
 *
 * 说明：RSA 加密**只能用私钥反解**（公钥做幂运算不是逆运算），因此这里用测试内生成的
 * 1024 位密钥对来验证"算法 + 明文格式"，再用客户端里那个真实公钥验证"密文长度/编码"。
 */
class GuetLoginCryptoTest {

    /** 生成 1024 位密钥对（与客户端真实公钥同强度），用于端到端验证加密算法。 */
    private fun generateKeyPair() = KeyPairGenerator.getInstance("RSA").apply { initialize(1024) }.generateKeyPair()

    private fun publicKeyBase64(pair: java.security.KeyPair): String =
        Base64.getEncoder().encodeToString(pair.public.encoded)

    /** 手写 PKCS#1 v1.5 反解：m = c^d mod n，并按模长对齐字节。 */
    private fun recoverBlock(cipherBase64: String, pair: java.security.KeyPair): ByteArray {
        val priv = pair.private as java.security.interfaces.RSAPrivateKey
        val block = BigInteger(1, Base64.getDecoder().decode(cipherBase64))
            .modPow(priv.privateExponent, priv.modulus)
        val size = (priv.modulus.bitLength() + 7) / 8
        val raw = block.toByteArray()
        val trimmed = if (raw.size > size) raw.copyOfRange(raw.size - size, raw.size) else raw
        val out = ByteArray(size)
        System.arraycopy(trimmed, 0, out, size - trimmed.size, trimmed.size)
        return out
    }

    /** 解析 `00 02 <非零填充> 00 <明文>`。 */
    private fun parsePkcs1Block(block: ByteArray): String {
        assertEquals("块首字节应为 0x00", 0x00, block[0].toInt() and 0xFF)
        assertEquals("块类型应为 0x02（加密）", 0x02, block[1].toInt() and 0xFF)

        var separator = 2
        while (separator < block.size && block[separator].toInt() != 0x00) separator++
        assertTrue("未找到 0x00 分隔符", separator < block.size)
        assertTrue("填充长度至少 8 字节", separator - 2 >= 8)

        return String(block, separator + 1, block.size - separator - 1, Charsets.UTF_8)
    }

    @Test
    fun `加密结果可被私钥反解为 PKCS1 v1_5 结构且明文为 salt-密码`() {
        val pair = generateKeyPair()
        val salt = "0123456789abcdef"
        val password = "S3cret!Pass"

        val base64 = GuetLoginCrypto.encryptPassword(salt, password, publicKeyBase64(pair))
        val block = recoverBlock(base64, pair)

        assertEquals("1024 位密钥 => 128 字节块", 128, block.size)
        assertEquals("$salt-$password", parsePkcs1Block(block))
    }

    @Test
    fun `两次加密结果不同但都能反解出同一明文`() {
        val pair = generateKeyPair()
        val first = GuetLoginCrypto.encryptPassword("s1", "p", publicKeyBase64(pair))
        val second = GuetLoginCrypto.encryptPassword("s1", "p", publicKeyBase64(pair))

        assertNotEquals("PKCS#1 v1.5 随机填充，两次密文不应相同", first, second)
        assertEquals("s1-p", parsePkcs1Block(recoverBlock(first, pair)))
        assertEquals("s1-p", parsePkcs1Block(recoverBlock(second, pair)))
    }

    @Test
    fun `真实公钥可解析且密文为 128 字节标准 Base64 且不换行`() {
        val base64 = GuetLoginCrypto.encryptPassword("salt", "pwd")

        assertTrue("不应包含换行（NO_WRAP）", base64.none { it == '\n' || it == '\r' })
        assertTrue(
            "应只使用标准 Base64 字符集（NO_WRAP 不是 URL-Safe）",
            base64.all { it.isLetterOrDigit() || it == '+' || it == '/' || it == '=' }
        )
        assertEquals("带填充（长度 4 的倍数）", 0, base64.length % 4)
        assertEquals("1024 位公钥 => 128 字节密文", 128, Base64.getDecoder().decode(base64).size)
    }

    @Test
    fun `真实公钥是 1024 位 RSA`() {
        val key = KeyFactory.getInstance("RSA").generatePublic(
            X509EncodedKeySpec(Base64.getDecoder().decode(GuetLoginCrypto.AAS_SUP_WISDOM_LDAP_PUBLIC_KEY))
        ) as RSAPublicKey
        assertEquals(1024, key.modulus.bitLength())
        assertEquals(BigInteger.valueOf(65537), key.publicExponent)
    }

    @Test
    fun `明文格式为 salt-密码`() {
        assertEquals("abc-xyz", GuetLoginCrypto.plainText("abc", "xyz"))
    }
}
