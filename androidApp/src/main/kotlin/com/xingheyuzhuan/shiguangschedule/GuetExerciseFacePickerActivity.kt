package com.xingheyuzhuan.shiguangschedule

import android.graphics.Bitmap
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.lifecycleScope
import com.xingheyuzhuan.shiguangschedule.data.guet.*
import kotlinx.coroutines.*
import java.io.ByteArrayOutputStream
import java.util.concurrent.ConcurrentHashMap

class GuetExerciseFacePickerActivity : ComponentActivity() {
    internal companion object {
        val replies = ConcurrentHashMap<String, CompletableDeferred<ByteArray?>>()
    }

    private val picker = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        val reply = replies[intent.getStringExtra("request").orEmpty()]
        if (uri == null || reply == null || uri.scheme != "content") {
            finish()
            return@registerForActivityResult
        }
        lifecycleScope.launch {
            val jpeg = withContext(Dispatchers.IO) { runCatching {
                val bytes = requireNotNull(contentResolver.openInputStream(uri)).use { it.readLimited(24 * 1024 * 1024) }
                val bitmap = decodeFace(bytes, 1600)
                try {
                    val output = ByteArrayOutputStream()
                    for (quality in listOf(92, 82, 70, 58)) {
                        output.reset()
                        check(bitmap.compress(Bitmap.CompressFormat.JPEG, quality, output))
                        if (output.size() <= 2 * 1024 * 1024) break
                    }
                    require(output.size() in 1..2097152)
                    output.toByteArray()
                } finally { bitmap.recycle() }
            }.getOrNull() }
            reply.complete(jpeg)
            finish()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!replies.containsKey(intent.getStringExtra("request").orEmpty())) finish()
        else if (savedInstanceState == null) runCatching { picker.launch("image/*") }.onFailure { finish() }
    }

    override fun onDestroy() {
        if (isFinishing) replies[intent.getStringExtra("request").orEmpty()]?.complete(null)
        super.onDestroy()
    }
}
