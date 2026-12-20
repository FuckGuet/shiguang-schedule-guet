package com.xingheyuzhuan.shiguangschedule.data.guet

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import com.googlecode.tesseract.android.TessBaseAPI
import com.xingheyuzhuan.shiguangschedule.BuildConfig
import org.koin.core.annotation.Single
import java.io.File

/**
 * GUET 专版：树维 AAS 登录验证码识别（Tesseract 4.x，PSM=单词 + 字母数字白名单）。
 *
 * 流程：assets/tessdata/eng.traineddata → 首次运行时复制到 filesDir → 预处理
 * （灰度 + Otsu 二值化 + 放大） → OCR → 只保留字母数字。
 *
 * 任何一步失败都返回 null（调用方回退到"通知用户手动登录"），绝不抛异常影响主流程。
 */
@Single
class GuetCaptchaSolver(private val appContext: Context) {

    @Volatile
    private var initFailed = false

    /** 识别验证码；返回清理后的字符串（可能为空/长度异常，由调用方决定是否使用）。 */
    fun solve(pngBytes: ByteArray): String? {
        if (initFailed) return null
        return runCatching {
            val dataPath = ensureTrainedData() ?: run {
                initFailed = true
                Log.w(TAG, "未找到 tessdata，跳过 OCR")
                return null
            }

            val bitmap = BitmapFactory.decodeByteArray(pngBytes, 0, pngBytes.size) ?: run {
                Log.w(TAG, "验证码图片解码失败（${pngBytes.size} 字节）")
                return null
            }

            var processed: Bitmap? = null
            val api = TessBaseAPI()
            try {
                processed = preprocess(bitmap)
                if (!api.init(dataPath, LANGUAGE)) {
                    initFailed = true
                    Log.w(TAG, "Tesseract 初始化失败")
                    return null
                }
                api.setPageSegMode(TessBaseAPI.PageSegMode.PSM_SINGLE_WORD)
                api.setVariable("tessedit_char_whitelist", WHITELIST)
                api.setVariable("classify_bln_numeric_mode", "0")
                api.setImage(processed)
                val raw = api.utF8Text ?: ""
                val cleaned = raw.replace(NOT_ALLOWED, "")
                if (BuildConfig.DEBUG) {
                    Log.d(TAG, "OCR 原始='${raw.trim()}' 清理后='$cleaned'")
                }
                cleaned.ifEmpty { null }
            } finally {
                // tesseract4android 4.x：释放实例用 recycle()（旧版 tess-two 的 end() 已移除）
                runCatching { api.recycle() }
                if (processed != null && processed !== bitmap && !processed.isRecycled) {
                    processed.recycle()
                }
                if (!bitmap.isRecycled) {
                    bitmap.recycle()
                }
            }
        }.getOrElse {
            Log.w(TAG, "OCR 异常：${it.message}")
            null
        }
    }

    /** 首次运行时把 assets 中的模型复制到 filesDir（Tesseract 需要文件系统路径）。 */
    private fun ensureTrainedData(): String? {
        val dir = File(appContext.filesDir, "tessdata")
        val target = File(dir, "$LANGUAGE.traineddata")
        if (!dir.exists() && !dir.mkdirs()) return null

        val assetSize = runCatching {
            appContext.assets.open("tessdata/$LANGUAGE.traineddata").use { it.available().toLong() }
        }.getOrNull() ?: return if (target.exists()) appContext.filesDir.absolutePath else null

        if (!target.exists() || target.length() != assetSize) {
            runCatching {
                appContext.assets.open("tessdata/$LANGUAGE.traineddata").use { input ->
                    target.outputStream().use { output -> input.copyTo(output) }
                }
                if (BuildConfig.DEBUG) {
                    Log.d(TAG, "已释放语言模型到 ${target.absolutePath}（${target.length()} 字节）")
                }
            }.onFailure {
                Log.w(TAG, "释放语言模型失败：${it.message}")
                return null
            }
        }
        // TessBaseAPI.init(datapath, lang) appends "/tessdata/" internally.
        return appContext.filesDir.absolutePath
    }

    /**
     * 预处理：放大 3 倍 → 灰度 → Otsu 阈值二值化 → 若前景偏白则反色。
     * 与闭源版 `OCR/preprocess/OCRPreProAAS` 的思路一致（去噪 + 二值化 + 放大）。
     */
    private fun preprocess(src: Bitmap): Bitmap {
        val scale = 3
        val width = src.width * scale
        val height = src.height * scale
        val scaled = Bitmap.createScaledBitmap(src, width, height, true)
        val pixels = IntArray(width * height)
        try {
            scaled.getPixels(pixels, 0, width, 0, 0, width, height)
        } finally {
            if (scaled !== src && !scaled.isRecycled) {
                scaled.recycle()
            }
        }

        val gray = IntArray(pixels.size)
        for (i in pixels.indices) {
            val p = pixels[i]
            val r = (p shr 16) and 0xFF
            val g = (p shr 8) and 0xFF
            val b = p and 0xFF
            gray[i] = ((r * 299 + g * 587 + b * 114) / 1000).coerceIn(0, 255)
        }

        val threshold = otsuThreshold(gray)

        var darkCount = 0
        for (v in gray) if (v <= threshold) darkCount++
        val invert = darkCount > gray.size / 2

        val out = IntArray(pixels.size)
        for (i in gray.indices) {
            val isDark = gray[i] <= threshold
            val black = if (invert) !isDark else isDark
            out[i] = if (black) 0xFF000000.toInt() else 0xFFFFFFFF.toInt()
        }

        return Bitmap.createBitmap(out, width, height, Bitmap.Config.ARGB_8888)
    }

    /** Otsu 自动阈值。 */
    private fun otsuThreshold(gray: IntArray): Int {
        val histogram = IntArray(256)
        for (v in gray) histogram[v]++

        val total = gray.size
        var sum = 0.0
        for (i in 0..255) sum += i.toDouble() * histogram[i]

        var sumB = 0.0
        var weightB = 0
        var maxVariance = -1.0
        var threshold = 127

        for (t in 0..255) {
            weightB += histogram[t]
            if (weightB == 0) continue
            val weightF = total - weightB
            if (weightF == 0) break

            sumB += t.toDouble() * histogram[t]
            val meanB = sumB / weightB
            val meanF = (sum - sumB) / weightF
            val variance = weightB.toDouble() * weightF * (meanB - meanF) * (meanB - meanF)

            if (variance > maxVariance) {
                maxVariance = variance
                threshold = t
            }
        }
        return threshold
    }

    private companion object {
        const val TAG = "GuetCaptchaSolver"
        const val LANGUAGE = "eng"
        const val WHITELIST =
            "0123456789abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ"
        val NOT_ALLOWED = Regex("[^0-9A-Za-z]")
    }
}
