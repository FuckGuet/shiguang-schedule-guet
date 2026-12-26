package com.xingheyuzhuan.shiguangschedule.data.guet

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.xingheyuzhuan.shiguangschedule.tool.GuetInAppUpdater
import com.xingheyuzhuan.shiguangschedule.tool.GuetInAppUpdaterPolicy
import com.xingheyuzhuan.shiguangschedule.tool.GuetInAppUpdaterRegistry
import com.xingheyuzhuan.shiguangschedule.tool.InAppUpdateState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.koin.core.annotation.Single
import java.io.File
import java.net.HttpURLConnection
import java.net.URI
import java.security.MessageDigest

/**
 * Android 应用内 APK 流式下载、SHA-256 完整性校验与 FileProvider 安装触发器。
 */
@Single(createdAtStart = true)
class GuetInAppUpdaterAndroid(
    private val context: Context
) : GuetInAppUpdater {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _state = MutableStateFlow<InAppUpdateState>(InAppUpdateState.Idle)
    override val state: StateFlow<InAppUpdateState> = _state.asStateFlow()

    @Volatile private var downloadJob: Job? = null
    @Volatile private var readyFile: File? = null
    @Volatile private var readyVersion: String = ""

    init {
        GuetInAppUpdaterRegistry.updater = this
    }

    override fun startDownload(versionName: String, rawApkUrl: String, changelog: String, useMirror: Boolean) {
        val targetUrl = GuetInAppUpdaterPolicy.buildDownloadUrl(rawApkUrl, useMirror)
        if (targetUrl == null) {
            _state.value = InAppUpdateState.Failed("下载地址不在本仓库官方发布白名单内，已拒绝下载。")
            return
        }
        downloadJob?.cancel()
        val expectedHash = GuetInAppUpdaterPolicy.extractExpectedSha256(changelog)

        downloadJob = scope.launch {
            val updateDir = File(context.cacheDir, "apk_updates").apply { mkdirs() }
            // 清理旧版本缓存包
            updateDir.listFiles()?.forEach { runCatching { it.delete() } }

            val safeName = versionName.filter { it.isLetterOrDigit() || it in ".-_" }.ifBlank { "latest" }
            val tempFile = File(updateDir, "shiguang-$safeName.apk.part")
            val finalFile = File(updateDir, "shiguang-$safeName.apk")

            try {
                _state.value = InAppUpdateState.Downloading(versionName, 0L, -1L)
                val conn = openFollowingHttpsRedirects(targetUrl)
                try {
                    val code = conn.responseCode
                    if (code !in 200..299) {
                        _state.value = InAppUpdateState.Failed("下载失败（HTTP $code），可切换镜像或改用浏览器下载。")
                        return@launch
                    }
                    val total = conn.contentLengthLong
                    if (total > MAX_APK_BYTES) {
                        _state.value = InAppUpdateState.Failed("安装包体积异常，已中止下载。")
                        return@launch
                    }
                    val digest = MessageDigest.getInstance("SHA-256")
                    var downloaded = 0L
                    var lastEmit = 0L
                    conn.inputStream.use { input ->
                        tempFile.outputStream().use { output ->
                            val buf = ByteArray(16 * 1024)
                            while (isActive) {
                                val n = input.read(buf)
                                if (n <= 0) break
                                downloaded += n
                                if (downloaded > MAX_APK_BYTES) {
                                    throw IllegalStateException("安装包体积超过限制")
                                }
                                output.write(buf, 0, n)
                                digest.update(buf, 0, n)
                                val now = System.currentTimeMillis()
                                if (now - lastEmit >= 120L || (total > 0L && downloaded >= total)) {
                                    lastEmit = now
                                    _state.value = InAppUpdateState.Downloading(versionName, downloaded, total)
                                }
                            }
                        }
                    }
                    if (!isActive) {
                        runCatching { tempFile.delete() }
                        _state.value = InAppUpdateState.Idle
                        return@launch
                    }

                    _state.value = InAppUpdateState.Verifying(versionName)
                    val actualHash = digest.digest().joinToString("") { "%02x".format(it) }
                    if (expectedHash != null && !actualHash.equals(expectedHash, ignoreCase = true)) {
                        runCatching { tempFile.delete() }
                        _state.value = InAppUpdateState.Failed("安装包 SHA-256 校验不通过，已自动删除以保障安全。")
                        return@launch
                    }
                    if (finalFile.exists()) finalFile.delete()
                    check(tempFile.renameTo(finalFile)) { "无法保存安装包" }

                    readyFile = finalFile
                    readyVersion = versionName
                    val verified = expectedHash != null
                    _state.value = InAppUpdateState.ReadyToInstall(versionName, verified)
                    triggerSystemInstaller(finalFile, versionName)
                } finally {
                    conn.disconnect()
                }
            } catch (_: CancellationException) {
                runCatching { tempFile.delete() }
                _state.value = InAppUpdateState.Idle
            } catch (e: Exception) {
                runCatching { tempFile.delete() }
                _state.value = InAppUpdateState.Failed("下载出错（${e.javaClass.simpleName}），可切换镜像或改用浏览器。")
            }
        }
    }

    override fun cancelDownload() {
        downloadJob?.cancel()
        downloadJob = null
        _state.value = InAppUpdateState.Idle
    }

    override fun installDownloaded() {
        val file = readyFile
        if (file == null || !file.isFile) {
            _state.value = InAppUpdateState.Failed("安装包缓存不存在，请重新下载。")
            return
        }
        triggerSystemInstaller(file, readyVersion)
    }

    override fun openInstallPermissionSettings() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            runCatching {
                val intent = Intent(
                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:${context.packageName}")
                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(intent)
            }
        }
    }

    override fun reset() {
        downloadJob?.cancel()
        downloadJob = null
        _state.value = InAppUpdateState.Idle
    }

    private fun triggerSystemInstaller(apkFile: File, versionName: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !context.packageManager.canRequestPackageInstalls()) {
            _state.value = InAppUpdateState.PermissionRequired(versionName)
            return
        }
        runCatching {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apkFile)
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(intent)
        }.onFailure {
            _state.value = InAppUpdateState.Failed("无法拉起系统安装界面，请改用浏览器下载安装。")
        }
    }

    private fun openFollowingHttpsRedirects(startUrl: String): HttpURLConnection {
        var current = URI(startUrl)
        repeat(MAX_REDIRECTS + 1) { attempt ->
            require(current.scheme.equals("https", ignoreCase = true)) { "仅允许 HTTPS 下载" }
            val conn = (current.toURL().openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                instanceFollowRedirects = false
                connectTimeout = 15_000
                readTimeout = 30_000
                setRequestProperty("User-Agent", "ShiguangSchedule-GUET-Updater/1.0")
            }
            val code = conn.responseCode
            if (code in 300..399 && attempt < MAX_REDIRECTS) {
                val loc = conn.getHeaderField("Location")
                conn.disconnect()
                require(!loc.isNullOrBlank()) { "重定向地址为空" }
                current = current.resolve(loc)
                return@repeat
            }
            return conn
        }
        throw IllegalStateException("重定向次数过多")
    }

    private companion object {
        const val MAX_REDIRECTS = 5
        const val MAX_APK_BYTES = 150L * 1024 * 1024 // 150 MB 上限保护
    }
}
