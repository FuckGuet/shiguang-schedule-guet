package com.xingheyuzhuan.shiguangschedule.data.guet

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import org.koin.core.annotation.Single
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * 桂电 CAS 信任设备与免密票据加密存储（Android Keystore AES-256-GCM）。
 *
 * - 仅持久化白名单 Cookie：`CASTGC`（TGT 免密秒登票根）与 `MULTIFACTOR_BROWSER_FINGERPRINT`（信任设备标识）；
 * - 绝不持久化 `JSESSIONID`、`route` 等易过期污染的短期会话 Cookie；
 * - 按学号绑定隔离存储，已从 backup_rules.xml 与 data_extraction_rules.xml 排除。
 */
@Single(createdAtStart = true)
class GuetCasCookieStore(context: Context) {
    private val alias = "guet_cas_session_cookies"
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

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

    fun load(username: String): Map<String, Map<String, String>> {
        val user = username.trim()
        if (user.isEmpty()) return emptyMap()
        return runCatching {
            val raw = prefs.getString(KEY_PAYLOAD, null) ?: return emptyMap()
            val bytes = Base64.decode(raw, Base64.NO_WRAP)
            if (bytes.size <= 12) return emptyMap()
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes.copyOf(12)))
            val text = cipher.doFinal(bytes, 12, bytes.size - 12).decodeToString()
            deserialize(text, expectedUsername = user)
        }.getOrElse { emptyMap() }
    }

    fun saveMerged(username: String, latestCookies: Map<String, Map<String, String>>) {
        val user = username.trim()
        if (user.isEmpty()) return
        val filtered = filterPersistableCookies(latestCookies)
        if (filtered.isEmpty()) return
        val merged = mergeCookies(load(user), filtered)
        val payload = serialize(user, merged)
        runCatching {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, key())
            val encrypted = cipher.iv + cipher.doFinal(payload.toByteArray(Charsets.UTF_8))
            prefs.edit().putString(KEY_PAYLOAD, Base64.encodeToString(encrypted, Base64.NO_WRAP)).apply()
        }
    }

    fun clear() {
        prefs.edit().clear().apply()
    }

    internal companion object {
        const val PREFS_NAME = "guet_cas_cookies"
        private const val KEY_PAYLOAD = "payload"
        val PERSISTABLE_COOKIE_NAMES = setOf("CASTGC", "MULTIFACTOR_BROWSER_FINGERPRINT", "happyVoyage")
        val SESSION_COOKIE_NAMES = setOf("JSESSIONID", "route")

        /** 清理指定域名下残留的 JSESSIONID / route 短期会话 Cookie（保留 CASTGC 等长期票据）。 */
        fun stripCasSessionCookies(jar: MutableMap<String, MutableMap<String, String>>, host: String?) {
            val bucket = host?.lowercase()?.let { jar[it] } ?: return
            SESSION_COOKIE_NAMES.forEach { bucket.remove(it) }
        }

        /** 仅提取白名单中允许持久化的长期/信任设备 Cookie。 */
        fun filterPersistableCookies(cookies: Map<String, Map<String, String>>): Map<String, Map<String, String>> {
            val result = linkedMapOf<String, Map<String, String>>()
            cookies.forEach { (host, map) ->
                val cleanHost = host.trim().lowercase()
                if (cleanHost.isEmpty()) return@forEach
                val kept = linkedMapOf<String, String>()
                map.forEach { (k, v) ->
                    val name = k.trim()
                    if (name in PERSISTABLE_COOKIE_NAMES && v.isNotBlank()) {
                        kept[name] = v
                    }
                }
                if (kept.isNotEmpty()) result[cleanHost] = kept
            }
            return result
        }

        fun mergeCookies(
            base: Map<String, Map<String, String>>,
            updates: Map<String, Map<String, String>>
        ): Map<String, Map<String, String>> {
            val merged = linkedMapOf<String, MutableMap<String, String>>()
            base.forEach { (h, m) -> merged[h.lowercase()] = m.toMutableMap() }
            updates.forEach { (h, m) ->
                val bucket = merged.getOrPut(h.lowercase()) { linkedMapOf() }
                bucket.putAll(m)
            }
            return merged.mapValues { it.value.toMap() }
        }

        fun serialize(username: String, cookies: Map<String, Map<String, String>>): String {
            val filtered = filterPersistableCookies(cookies)
            return buildJsonObject {
                put("u", JsonPrimitive(username.trim()))
                put("c", buildJsonObject {
                    filtered.forEach { (host, map) ->
                        put(host, buildJsonObject {
                            map.forEach { (k, v) -> put(k, JsonPrimitive(v)) }
                        })
                    }
                })
            }.toString()
        }

        fun deserialize(text: String, expectedUsername: String): Map<String, Map<String, String>> {
            val root = runCatching { Json.parseToJsonElement(text).jsonObject }.getOrNull() ?: return emptyMap()
            val storedUser = (root["u"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
            if (storedUser != expectedUsername.trim()) return emptyMap()
            val hostsObj = root["c"] as? JsonObject ?: return emptyMap()
            val parsed = linkedMapOf<String, Map<String, String>>()
            hostsObj.forEach { (host, element) ->
                val obj = element as? JsonObject ?: return@forEach
                val map = linkedMapOf<String, String>()
                obj.forEach { (k, v) ->
                    val value = (v as? JsonPrimitive)?.contentOrNull.orEmpty()
                    if (k in PERSISTABLE_COOKIE_NAMES && value.isNotBlank()) {
                        map[k] = value
                    }
                }
                if (map.isNotEmpty()) parsed[host.lowercase()] = map
            }
            return parsed
        }
    }
}
