package com.xingheyuzhuan.shiguangschedule.data.guet

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

internal data class SmartClassSession(val username: String, val jwt: String) {
    init {
        require(jwt.isNotBlank())
        require('\n' !in username && '\r' !in username && '\n' !in jwt && '\r' !in jwt)
    }
}

/**
 * 桂电智慧课堂 JWT 加密存储（Android Keystore AES-256-GCM），
 * 已从 backup_rules.xml 与 data_extraction_rules.xml 排除。
 */
internal class GuetSmartClassTokenStore(context: Context) {
    private val alias = "guet_smartclass_tokens"
    private val prefs = context.getSharedPreferences(alias, Context.MODE_PRIVATE)

    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        return store.getKey(alias, null) as? SecretKey ?: KeyGenerator.getInstance("AES", "AndroidKeyStore").run {
            init(
                KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build()
            )
            generateKey()
        }
    }

    fun save(session: SmartClassSession) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val raw = "${session.username}\n${session.jwt}".toByteArray(Charsets.UTF_8)
        val encoded = Base64.encodeToString(cipher.iv + cipher.doFinal(raw), Base64.NO_WRAP)
        prefs.edit().putString("session", encoded).apply()
    }

    fun load(): SmartClassSession? = runCatching {
        val encoded = prefs.getString("session", null) ?: return null
        val bytes = Base64.decode(encoded, Base64.NO_WRAP)
        if (bytes.size <= 12) return null
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes.copyOf(12)))
        val parts = cipher.doFinal(bytes, 12, bytes.size - 12).decodeToString().split('\n')
        if (parts.size < 2) return null
        SmartClassSession(parts[0], parts[1])
    }.getOrNull()

    fun clear() {
        prefs.edit().clear().apply()
    }
}
