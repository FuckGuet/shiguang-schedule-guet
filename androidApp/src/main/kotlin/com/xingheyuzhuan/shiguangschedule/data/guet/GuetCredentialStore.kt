package com.xingheyuzhuan.shiguangschedule.data.guet

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.util.Log
import com.xingheyuzhuan.shiguangschedule.BuildConfig
import org.koin.core.annotation.Single
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * GUET 专版：学号/密码的本地加密存储（Android Keystore + AES-GCM）。
 *
 * 仅在用户在导入流程中**明确同意**后写入；密钥不出安全硬件，密文存于应用私有
 * SharedPreferences。用于"教务会话过期后自动重新登录"。
 */
@Single(createdAtStart = true)
class GuetCredentialStore(private val appContext: Context) {

    private val prefs
        get() = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun has(): Boolean = prefs.contains(KEY_CIPHER)

    fun isAutoLoginPaused(): Boolean = prefs.getBoolean(KEY_AUTO_LOGIN_PAUSED, false)

    fun setAutoLoginPaused(paused: Boolean) {
        prefs.edit().putBoolean(KEY_AUTO_LOGIN_PAUSED, paused).apply()
    }

    fun save(username: String, password: String) {
        val key = getOrCreateKey()
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key)
        val payload = "$username\u0000$password".toByteArray(Charsets.UTF_8)
        val encrypted = cipher.doFinal(payload)
        prefs.edit()
            .putString(KEY_IV, Base64.encodeToString(cipher.iv, Base64.NO_WRAP))
            .putString(KEY_CIPHER, Base64.encodeToString(encrypted, Base64.NO_WRAP))
            .putBoolean(KEY_AUTO_LOGIN_PAUSED, false)
            .apply()
        if (BuildConfig.DEBUG) {
            val masked = if (username.length <= 4) "***" else "${username.take(2)}***${username.takeLast(2)}"
            Log.d(TAG, "凭据已加密保存（用户=$masked）")
        }
    }

    fun load(): Pair<String, String>? {
        val ivB64 = prefs.getString(KEY_IV, null) ?: return null
        val dataB64 = prefs.getString(KEY_CIPHER, null) ?: return null
        return runCatching {
            val key = getOrCreateKey()
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(
                Cipher.DECRYPT_MODE, key,
                GCMParameterSpec(128, Base64.decode(ivB64, Base64.NO_WRAP))
            )
            val plain = String(cipher.doFinal(Base64.decode(dataB64, Base64.NO_WRAP)), Charsets.UTF_8)
            val idx = plain.indexOf('\u0000')
            if (idx <= 0) return@runCatching null
            plain.substring(0, idx) to plain.substring(idx + 1)
        }.getOrElse {
            Log.w(TAG, "凭据解密失败，已清除: ${it.message}")
            clear()
            null
        }
    }

    fun clear() {
        prefs.edit().clear().apply()
        Log.d(TAG, "凭据已清除")
    }

    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (keyStore.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return generator.generateKey()
    }

    private companion object {
        const val TAG = "GuetCredentialStore"
        const val PREFS_NAME = "guet_credentials"
        const val KEY_IV = "iv"
        const val KEY_CIPHER = "cipher"
        const val KEY_AUTO_LOGIN_PAUSED = "auto_login_paused"
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val KEY_ALIAS = "guet_auto_login_key"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
    }
}
