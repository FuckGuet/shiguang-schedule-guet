package com.xingheyuzhuan.shiguangschedule.data.guet

import java.security.KeyFactory
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import javax.crypto.Cipher

/**
 * GUET 新版教务（树维 AAS）LDAP 登录的密码加密——纯 JVM 实现，便于单元测试与交叉验证。
 *
 * 逆向自 GUET课程表 v7.36.2 `login/LoginPartially`：
 * ```java
 * Cipher cipher = Cipher.getInstance("RSA/ECB/PKCS1Padding");
 * cipher.init(ENCRYPT_MODE, KeyFactory.getInstance("RSA")
 *     .generatePublic(new X509EncodedKeySpec(Base64.decode(AAS_SUP_WISDOM_LDAP_PUBLIC_KEY, 0))));
 * return Base64.encodeToString(cipher.doFinal((salt + "-" + pwd).getBytes(UTF_8)), 2); // flag 2 = NO_WRAP
 * ```
 *
 * 注意：Android `Base64.NO_WRAP` = **标准字母表 + 保留 `=` 填充、不换行**（不是 URL-Safe），
 * 因此这里用 `java.util.Base64.getEncoder()`（标准 MIME 字母表、带填充、不折行）与之等价。
 */
object GuetLoginCrypto {

    /** 逆向自 LoginPartially.AAS_SUP_WISDOM_LDAP_PUBLIC_KEY（1024-bit RSA，X.509 DER Base64）。 */
    const val AAS_SUP_WISDOM_LDAP_PUBLIC_KEY =
        "MIGfMA0GCSqGSIb3DQEBAQUAA4GNADCBiQKBgQCFY5N+9UX+0BF+xz1svFguI4CIDvmQTfINkOZ1HOO3ltBNHGQTUirUPQTyEph/+q/l8b16YYw3I2fyTH6y15s3tHf5jMei+R/20jFRGo5udwVJUwq/RozKQIRzCtPYkXG4YWBnHKhXalZ5K2fhd5i/QtB016nVugH/7eiBDWbKVwIDAQAB"

    /** 明文格式：`salt + "-" + 密码`。 */
    fun plainText(salt: String, password: String): String = "$salt-$password"

    /** 返回 PKCS#1 v1.5 密文的 Base64（NO_WRAP 语义）。 */
    fun encryptPassword(
        salt: String,
        password: String,
        publicKeyBase64: String = AAS_SUP_WISDOM_LDAP_PUBLIC_KEY
    ): String {
        val publicKey = decodePublicKey(publicKeyBase64)
        val cipher = Cipher.getInstance("RSA/ECB/PKCS1Padding")
        cipher.init(Cipher.ENCRYPT_MODE, publicKey)
        val cipherBytes = cipher.doFinal(plainText(salt, password).toByteArray(Charsets.UTF_8))
        return encodeNoWrap(cipherBytes)
    }

    /** 与 Android `Base64.encodeToString(bytes, Base64.NO_WRAP)` 等价。 */
    fun encodeNoWrap(bytes: ByteArray): String = Base64.getEncoder().encodeToString(bytes)

    fun decodePublicKey(publicKeyBase64: String) =
        KeyFactory.getInstance("RSA")
            .generatePublic(X509EncodedKeySpec(Base64.getDecoder().decode(publicKeyBase64)))
}
