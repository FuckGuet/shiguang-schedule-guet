package com.xingheyuzhuan.shiguangschedule.tool

import kotlinx.coroutines.flow.StateFlow

/**
 * 应用内 APK 更新安全白名单与哈希提取纯函数（KMP commonTest 可直接测试）。
 */
object GuetInAppUpdaterPolicy {
    private const val ALLOWED_PREFIX = "https://github.com/${UpdateChecker.GITHUB_REPO}/releases/download/"
    private const val MIRROR_PREFIX = "https://gh-proxy.com/"
    private val SHA256_REGEX = Regex("""(?:APK\s*)?SHA-?256[：:\s*`]*([0-9a-fA-F]{64})""", RegexOption.IGNORE_CASE)

    /** 严格白名单：仅允许下载本仓库官方 Releases 下的 .apk 文件，阻止跨站/路径穿越。 */
    fun isAllowedApkUrl(url: String): Boolean {
        val clean = url.trim()
        if (!clean.startsWith(ALLOWED_PREFIX)) return false
        val rest = clean.removePrefix(ALLOWED_PREFIX).substringBefore('?').substringBefore('#')
        if (rest.isBlank() || rest.contains("..") || rest.contains('\\')) return false
        return rest.endsWith(".apk", ignoreCase = true)
    }

    /** 根据白名单原链接构造直连或国内镜像下载地址。 */
    fun buildDownloadUrl(rawUrl: String, useMirror: Boolean): String? {
        val clean = rawUrl.trim()
        if (!isAllowedApkUrl(clean)) return null
        return if (useMirror) "$MIRROR_PREFIX$clean" else clean
    }

    /** 从 Release 说明文本中提取 64 位十六进制 APK SHA-256（小写返回）。 */
    fun extractExpectedSha256(changelog: String): String? =
        SHA256_REGEX.find(changelog)?.groupValues?.getOrNull(1)?.lowercase()
}

sealed interface InAppUpdateState {
    data object Idle : InAppUpdateState
    data class Downloading(
        val versionName: String,
        val downloadedBytes: Long,
        val totalBytes: Long
    ) : InAppUpdateState {
        val progress: Float?
            get() = if (totalBytes > 0L) (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else null
    }
    data class Verifying(val versionName: String) : InAppUpdateState
    data class ReadyToInstall(val versionName: String, val sha256Verified: Boolean) : InAppUpdateState
    data class PermissionRequired(val versionName: String) : InAppUpdateState
    data class Failed(val message: String) : InAppUpdateState
}

interface GuetInAppUpdater {
    val state: StateFlow<InAppUpdateState>
    fun startDownload(versionName: String, rawApkUrl: String, changelog: String, useMirror: Boolean)
    fun cancelDownload()
    fun installDownloaded()
    fun openInstallPermissionSettings()
    fun reset()
}

object GuetInAppUpdaterRegistry {
    @Volatile
    var updater: GuetInAppUpdater? = null
}
