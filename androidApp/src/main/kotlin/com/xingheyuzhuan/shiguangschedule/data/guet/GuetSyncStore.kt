package com.xingheyuzhuan.shiguangschedule.data.guet

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import org.koin.core.annotation.Single

/**
 * GUET 专版：自动同步目标存储。
 *
 * 记录"哪个课表 ← 哪个学期 ← 从哪个入口地址"同步，以及上次同步结果。
 * 仅保存在应用私有 SharedPreferences 中；不涉及任何凭据（会话复用 WebView Cookie）。
 */
@Single(createdAtStart = true)
class GuetSyncStore(private val appContext: Context) {

    data class Target(
        val tableId: String,
        val semesterId: String?,
        val baseUrl: String?,
        val adapterId: String?,
        val adapterName: String?,
        val enabled: Boolean = true,
        val updatedAt: Long = System.currentTimeMillis()
    )

    private val prefs: SharedPreferences
        get() = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    /** 新增或更新一个同步目标（以 tableId 为键）。 */
    fun upsert(target: Target) {
        val list = all().filterNot { it.tableId == target.tableId } + target
        write(list)
    }

    /** 全部已登记目标。 */
    fun all(): List<Target> {
        val raw = prefs.getString(KEY_TARGETS, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                val tableId = o.optString("tableId", "")
                if (tableId.isEmpty()) null else Target(
                    tableId = tableId,
                    semesterId = o.optStringOrNull("semesterId"),
                    baseUrl = o.optStringOrNull("baseUrl"),
                    adapterId = o.optStringOrNull("adapterId"),
                    adapterName = o.optStringOrNull("adapterName"),
                    enabled = o.optBoolean("enabled", true),
                    updatedAt = o.optLong("updatedAt", 0L)
                )
            }
        }.getOrDefault(emptyList())
    }

    /** 已启用且信息完整（含 semesterId 与 baseUrl）的目标。 */
    fun enabledTargets(): List<Target> =
        all().filter { it.enabled && !it.semesterId.isNullOrBlank() && !it.baseUrl.isNullOrBlank() }

    fun setEnabled(tableId: String, enabled: Boolean) {
        write(all().map { if (it.tableId == tableId) it.copy(enabled = enabled) else it })
    }

    fun remove(tableId: String) {
        write(all().filterNot { it.tableId == tableId })
    }

    /** 作息来源：standard=2025官方标准模板（默认，优先为准）；derived=教务推导。 */
    fun slotMode(): String = prefs.getString(KEY_SLOT_MODE, "standard") ?: "standard"

    fun saveSlotMode(mode: String) {
        prefs.edit().putString(KEY_SLOT_MODE, mode).apply()
    }

    /** 手动设置的开学日期（yyyy-MM-dd），无法自动识别时兜底。 */
    fun startDate(): String? = prefs.getString(KEY_START_DATE, null)

    fun saveStartDate(date: String) {
        prefs.edit().putString(KEY_START_DATE, date).apply()
    }

    /** 记录最近一次同步结果，便于在 App 内排查。 */
    fun markResult(tableId: String, ok: Boolean, message: String?) {
        prefs.edit()
            .putString(KEY_LAST_TABLE, tableId)
            .putBoolean(KEY_LAST_OK, ok)
            .putString(KEY_LAST_MESSAGE, message)
            .putLong(KEY_LAST_AT, System.currentTimeMillis())
            .apply()
    }

    fun lastResult(): String {
        val tableId = prefs.getString(KEY_LAST_TABLE, null) ?: return "尚未执行自动同步"
        val ok = prefs.getBoolean(KEY_LAST_OK, false)
        val msg = prefs.getString(KEY_LAST_MESSAGE, "") ?: ""
        val at = prefs.getLong(KEY_LAST_AT, 0L)
        val time = if (at > 0) java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.getDefault()).format(java.util.Date(at)) else "-"
        return "[$time] 课表=$tableId ${if (ok) "成功" else "失败"} $msg"
    }

    private fun write(list: List<Target>) {
        val arr = JSONArray()
        list.forEach { t ->
            arr.put(JSONObject().apply {
                put("tableId", t.tableId)
                put("semesterId", t.semesterId ?: JSONObject.NULL)
                put("baseUrl", t.baseUrl ?: JSONObject.NULL)
                put("adapterId", t.adapterId ?: JSONObject.NULL)
                put("adapterName", t.adapterName ?: JSONObject.NULL)
                put("enabled", t.enabled)
                put("updatedAt", t.updatedAt)
            })
        }
        prefs.edit().putString(KEY_TARGETS, arr.toString()).apply()
    }

    private fun JSONObject.optStringOrNull(key: String): String? {
        if (!has(key) || isNull(key)) return null
        val v = optString(key, "")
        return v.ifEmpty { null }
    }

    private companion object {
        const val PREFS_NAME = "guet_auto_sync"
        const val KEY_TARGETS = "sync_targets"
        const val KEY_LAST_TABLE = "last_table"
        const val KEY_LAST_OK = "last_ok"
        const val KEY_LAST_MESSAGE = "last_message"
        const val KEY_LAST_AT = "last_at"
        const val KEY_START_DATE = "start_date"
        const val KEY_SLOT_MODE = "slot_mode"
    }
}
