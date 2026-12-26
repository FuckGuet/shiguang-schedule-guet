package com.xingheyuzhuan.shiguangschedule.data.guet

import org.junit.Assert.*
import org.junit.Test

class GuetExerciseFaceCryptoStoreTest {
    @Test fun recognizesPhotoSignatures() {
        fun photo(vararg bytes: Int) = GuetExercisePolicy.isPhoto(
            ByteArray(12) { bytes.getOrElse(it) { 0 }.toByte() }
        )
        assertTrue(photo(255, 216, 255))
        assertTrue(photo(137, 80, 78, 71, 13, 10, 26, 10))
        assertTrue(GuetExercisePolicy.isPhoto("RIFF0000WEBP".encodeToByteArray()))
        assertFalse(GuetExercisePolicy.isPhoto("RIFF0000WAVE".encodeToByteArray()))
        assertFalse(GuetExercisePolicy.isPhoto("RIFF0000WEB".encodeToByteArray()))
        assertFalse(photo(255, 216, 0))
        assertFalse(photo(137, 80, 78, 71))
    }

    @Test fun acceptsExactlyFiveMiB() {
        val size = 5 * 1024 * 1024
        assertEquals(size, ByteArray(size).inputStream().readLimited(FACE_PHOTO_MAX_BYTES).size)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsOneByteOverFiveMiB() {
        ByteArray(5 * 1024 * 1024 + 1).inputStream().readLimited(FACE_PHOTO_MAX_BYTES)
    }
}
