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

internal class ExerciseSession(val access: String, val refresh: String, val cookie: String) {
    init {
        require(access.isNotBlank() && refresh.isNotBlank())
        require(listOf(access, refresh, cookie).none { '\n' in it || '\r' in it })
    }
}

internal class GuetExerciseTokenStore(context: Context) {
    private val alias = "guet_exercise_tokens"
    private val prefs = context.getSharedPreferences(alias, Context.MODE_PRIVATE)
    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        return store.getKey(alias, null) as? SecretKey ?: KeyGenerator.getInstance("AES", "AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
            generateKey()
        }
    }

    fun save(session: ExerciseSession) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val bytes = listOf(session.access, session.refresh, session.cookie).joinToString("\n").toByteArray()
        val encoded = Base64.encodeToString(cipher.iv + cipher.doFinal(bytes), Base64.NO_WRAP)
        check(prefs.edit().putString("session", encoded).commit())
    }

    fun load(): ExerciseSession? = runCatching {
        val bytes = Base64.decode(prefs.getString("session", null) ?: return null, Base64.NO_WRAP)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes.copyOf(12)))
        val parts = cipher.doFinal(bytes, 12, bytes.size - 12).decodeToString().split('\n')
        ExerciseSession(parts[0], parts[1], parts[2])
    }.getOrNull()

    fun clear() = check(prefs.edit().clear().commit())
}
