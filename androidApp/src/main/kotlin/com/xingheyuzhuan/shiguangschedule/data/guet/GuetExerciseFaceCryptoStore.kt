package com.xingheyuzhuan.shiguangschedule.data.guet

import android.content.Context
import android.graphics.BitmapFactory
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.*
import java.security.KeyStore
import javax.crypto.*
import javax.crypto.spec.GCMParameterSpec

internal const val FACE_PHOTO_MAX_BYTES = 5 * 1024 * 1024

internal fun InputStream.readLimited(limit: Int): ByteArray {
    val out = ByteArrayOutputStream()
    val buffer = ByteArray(16384)
    while (true) {
        val count = read(buffer)
        if (count < 0) return out.toByteArray()
        require(out.size() + count <= limit)
        out.write(buffer, 0, count)
    }
}

internal fun decodeFace(bytes: ByteArray, edge: Int = 768): android.graphics.Bitmap {
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
    require(options.outWidth in 1..32768 && options.outHeight in 1..32768)
    options.inJustDecodeBounds = false
    options.inSampleSize = 1
    while (maxOf(options.outWidth, options.outHeight) / options.inSampleSize > edge) options.inSampleSize *= 2
    return requireNotNull(BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options))
}

internal class GuetExerciseFaceCryptoStore(context: Context) {
    enum class Slot { SCHOOL, DRAFT }
    private val dir = File(context.noBackupFilesDir, "guet_face_cache")
    private val alias = "guet_exercise_face_photo"
    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        return ks.getKey(alias, null) as? SecretKey ?: KeyGenerator.getInstance("AES", "AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setKeySize(256).setBlockModes("GCM").setEncryptionPaddings("NoPadding").build())
            generateKey()
        }
    }

    fun save(slot: Slot, bytes: ByteArray) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        check(cipher.iv.size == 12)
        cipher.updateAAD(slot.name.toByteArray())
        dir.mkdirs()
        val tmp = File(dir, "writing")
        tmp.writeBytes(cipher.iv + cipher.doFinal(bytes))
        check(tmp.renameTo(File(dir, slot.name)))
    }

    fun load(slot: Slot): ByteArray? {
        val file = File(dir, slot.name)
        if (!file.exists()) return null
        val data = file.readBytes()
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, data, 0, 12))
        cipher.updateAAD(slot.name.toByteArray())
        return cipher.doFinal(data, 12, data.size - 12)
    }

    private fun erase(file: File) {
        if (!file.exists()) return
        try {
            RandomAccessFile(file, "rw").use { out ->
                val zero = ByteArray(8192)
                var left = out.length()
                while (left > 0) {
                    out.write(zero, 0, minOf(left, zero.size.toLong()).toInt())
                    left -= zero.size
                }
                out.fd.sync()
            }
        } finally { check(file.delete()) }
    }

    fun clear(slot: Slot) = erase(File(dir, slot.name))
    fun clearAll() {
        if (!dir.exists()) return
        val results = checkNotNull(dir.listFiles()).map { runCatching { erase(it) } }
        results.forEach { it.getOrThrow() }
    }
}
