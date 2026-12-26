package com.xingheyuzhuan.shiguangschedule.data.guet

import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * 桂电金智（Wisedu）CAS 密码加密与设备指纹生成纯函数模块（对齐 wilinz/guet_cas）。
 */
internal object GuetCasCrypto {
    private const val AES_CHARS = "ABCDEFGHJKMNPQRSTWXYZabcdefhijkmnprstwxyz2345678"
    private val random = SecureRandom()

    private fun randomAesString(length: Int): String = buildString(length) {
        repeat(length) { append(AES_CHARS[random.nextInt(AES_CHARS.length)]) }
    }

    /** 生成 32 位大写十六进制浏览器指纹（16 字节随机数）。 */
    fun generateBfp(): String {
        val bytes = ByteArray(16)
        random.nextBytes(bytes)
        return bytes.joinToString("") { "%02X".format(it) }
    }

    /**
     * 金智 CAS 标准 AES-128-CBC 加密：
     * 64 字节 ASCII 随机前缀 + 明文密码，16 字节 salt 作为 key，16 字节 ASCII 字符作为 IV，PKCS5Padding 后 Base64。
     * IV 必须为 ASCII 字符，避免服务端 UTF-8 解码首分组时偶发认证失败。
     */
    fun encryptCasPassword(
        password: String,
        salt: String,
        randomPrefix: String? = null,
        randomIv: String? = null
    ): String {
        val trimmedSalt = salt.trim()
        if (trimmedSalt.length != 16) return password
        val prefix = randomPrefix ?: randomAesString(64)
        val iv = randomIv ?: randomAesString(16)
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(
            Cipher.ENCRYPT_MODE,
            SecretKeySpec(trimmedSalt.toByteArray(Charsets.UTF_8), "AES"),
            IvParameterSpec(iv.toByteArray(Charsets.UTF_8))
        )
        val encrypted = cipher.doFinal((prefix + password).toByteArray(Charsets.UTF_8))
        return Base64.getEncoder().encodeToString(encrypted)
    }
}
