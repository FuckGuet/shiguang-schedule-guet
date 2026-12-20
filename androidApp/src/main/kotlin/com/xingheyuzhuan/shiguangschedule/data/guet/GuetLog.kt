package com.xingheyuzhuan.shiguangschedule.data.guet

import android.content.Context
import android.os.Build
import android.os.Environment
import android.util.Log
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * GUET 专版：专项日志。
 *
 * 用途：把"页面抓取"与"原生静默登录"两条链路的每一步（请求 URL、HTTP 状态、响应片段、
 * 元素命中、开学日期候选、入库结果、异常）写到一个文件里，供反馈问题时直接发回。
 *
 * 存储位置：
 *  - 默认：**内置存储根目录** `/storage/emulated/0/GUETLogs/`（Android 11+ 需要"所有文件访问"权限，
 *    开关打开时自动呼出授权页；未授权则回退到应用专属外部目录，无需权限）
 *  - 可自选：由用户在界面上指定目录（记录在 SharedPreferences）
 */
object GuetLog {

    private const val TAG = "GuetLog"
    private const val PREFS = "guet_log_prefs"
    private const val KEY_ENABLED = "enabled"
    private const val KEY_DIR = "dir"
    private const val FILE_PREFIX = "guet-"
    private const val MAX_BYTES = 4L * 1024 * 1024 // 单文件上限，超出自动换新文件

    private val lock = Any()
    private var appContext: Context? = null
    private var sessionFile: File? = null

    fun attach(context: Context) {
        if (appContext == null) appContext = context.applicationContext
    }

    private val prefs get() = appContext?.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    var enabled: Boolean
        get() = prefs?.getBoolean(KEY_ENABLED, false) ?: false
        set(value) {
            prefs?.edit()?.putBoolean(KEY_ENABLED, value)?.apply()
            if (value) write("LOG", "日志已开启；目录=${logDirectory().absolutePath}")
        }

    /** 默认目录：内置存储根目录（无权限时回退应用专属目录）。 */
    fun defaultDirectory(): File {
        val ctx = appContext
        val root = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            if (Environment.isExternalStorageManager()) {
                Environment.getExternalStorageDirectory()
            } else {
                ctx?.getExternalFilesDir(null)
            }
        } else {
            @Suppress("DEPRECATION")
            Environment.getExternalStorageDirectory()
        }
        val base = root ?: ctx?.filesDir ?: File("/data/local/tmp")
        return File(base, "GUETLogs")
    }

    /** 用户自选目录（未选则用默认目录）。 */
    fun logDirectory(): File {
        val custom = prefs?.getString(KEY_DIR, null)
        val dir = if (!custom.isNullOrBlank()) File(custom) else defaultDirectory()
        if (!dir.exists()) runCatching { dir.mkdirs() }
        return dir
    }

    fun setCustomDirectory(path: String) {
        prefs?.edit()?.putString(KEY_DIR, path)?.apply()
        write("LOG", "日志目录已切换为 $path")
    }

    fun clearCustomDirectory() {
        prefs?.edit()?.remove(KEY_DIR)?.apply()
    }

    fun currentFilePath(): String {
        val f = sessionFile
        return if (f != null && f.exists()) f.absolutePath else logDirectory().absolutePath
    }

    /** 是否需要"所有文件访问"权限（Android 11+）。 */
    fun needsAllFilesAccess(): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && appContext?.let {
            !Environment.isExternalStorageManager()
        } ?: false

    fun write(tag: String, message: String) {
        if (!enabled) return
        val ctx = appContext ?: return
        runCatching {
            synchronized(lock) {
                val file = ensureFile()
                val ts = SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.getDefault()).format(Date())
                file.appendText("[$ts] [$tag] $message\n", Charsets.UTF_8)
            }
        }.onFailure { Log.w(TAG, "写日志失败：${it.message}") }
        // 同时输出到 logcat，便于 adb 直接抓
        Log.d("GUET", "[$tag] $message")
    }

    private fun ensureFile(): File {
        val dir = logDirectory()
        val existing = sessionFile
        if (existing != null && existing.exists() && existing.length() < MAX_BYTES) return existing

        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.getDefault()).format(Date())
        val f = File(dir, "$FILE_PREFIX$stamp.log")
        sessionFile = f
        if (!f.exists()) {
            f.appendText(
                "GUET 专版日志 · ${Date()}\n" +
                    "设备：${Build.MANUFACTURER} ${Build.MODEL} · Android ${Build.VERSION.RELEASE}(API ${Build.VERSION.SDK_INT})\n" +
                    "-------------------------------\n",
                Charsets.UTF_8
            )
        }
        return f
    }

    /** 摘要：当前状态，用于界面展示。 */
    fun statusText(): String {
        val dir = logDirectory()
        return buildString {
            append(if (enabled) "已开启" else "已关闭")
            append("｜目录：").append(dir.absolutePath)
            if (needsAllFilesAccess() && !dir.canWrite()) append("（无写入权限，将回退应用目录）")
            val f = sessionFile
            if (f != null && f.exists()) append("｜当前文件：").append(f.name)
        }
    }
}
