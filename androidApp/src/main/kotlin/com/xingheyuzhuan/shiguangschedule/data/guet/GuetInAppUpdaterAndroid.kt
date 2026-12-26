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
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.koin.core.annotation.Single
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URI
import java.security.MessageDigest

/**
 * Android 应用内 APK 流式下载、前台服务保活、HTTP Range 断点续传、SHA-256 完整性校验与安装触发器。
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

        // 启动前台保活服务，防止切屏后国产系统冻结后台网络
        GuetInAppUpdateService.start(context, versionName)

        downloadJob = scope.launch {
            val updateDir = File(context.cacheDir, "apk_updates").apply { mkdirs() }
            val safeName = versionName.filter { it.isLetterOrDigit() || it in ".-_" }.ifBlank { "latest" }
            val tempFile = File(updateDir, "shiguang-$safeName.apk.part")
            val finalFile = File(updateDir, "shiguang-$safeName.apk")

            // 清理其他旧版本残留文件，保留同版本 .part 以支持断点续传
            updateDir.listFiles()?.forEach { f ->
                if (f.name != tempFile.name && f.name != finalFile.name) {
                    runCatching { f.delete() }
                }
            }

            try {
                // 若同版本完整 APK 已缓存且校验通过，直接进入安装态
                if (finalFile.isFile && finalFile.length() > 0L) {
                    if (expectedHash == null || sha256OfFile(finalFile).equals(expectedHash, ignoreCase = true)) {
                        readyFile = finalFile
                        readyVersion = versionName
                        _state.value = InAppUpdateState.ReadyToInstall(versionName, expectedHash != null)
                        GuetInAppUpdateService.complete(context, versionName, finalFile)
                        triggerSystemInstaller(finalFile, versionName)
                        return@launch
                    } else {
                        runCatching { finalFile.delete() }
                    }
                }

                var totalBytes = -1L
                var attempt = 0
                var finished = false
                var lastError: Exception? = null

                while (isActive && attempt <= MAX_RETRIES && !finished) {
                    val resumeOffset = if (tempFile.isFile) tempFile.length().coerceAtLeast(0L) else 0L
                    _state.value = InAppUpdateState.Downloading(versionName, resumeOffset, totalBytes)
                    GuetInAppUpdateService.updateProgress(context, versionName, resumeOffset, totalBytes)

                    try {
                        val conn = openFollowingHttpsRedirects(targetUrl, resumeOffset)
                        try {
                            val code = conn.responseCode
                            if (code == 416) {
                                // Range 越界，清空重下
                                runCatching { tempFile.delete() }
                                attempt++
                                continue
                            }
                            if (code !in 200..299 && code != 206) {
                                throw IllegalStateException("HTTP $code")
                            }
                            val appendMode = (code == 206 && resumeOffset > 0L)
                            var downloaded = if (appendMode) resumeOffset else 0L
                            val contentLen = conn.contentLengthLong
                            totalBytes = when {
                                appendMode && contentLen > 0L -> resumeOffset + contentLen
                                !appendMode && contentLen > 0L -> contentLen
                                else -> totalBytes
                            }
                            if (totalBytes > MAX_APK_BYTES) {
                                throw IllegalStateException("安装包体积异常")
                            }

                            var lastUiEmit = 0L
                            var lastNotifyEmit = 0L
                            conn.inputStream.use { input ->
                                FileOutputStream(tempFile, appendMode).use { output ->
                                    val buf = ByteArray(16 * 1024)
                                    while (isActive) {
                                        val n = input.read(buf)
                                        if (n <= 0) break
                                        downloaded += n
                                        if (downloaded > MAX_APK_BYTES) {
                                            throw IllegalStateException("安装包体积超过限制")
                                        }
                                        output.write(buf, 0, n)
                                        val now = System.currentTimeMillis()
                                        if (now - lastUiEmit >= 120L || (totalBytes > 0L && downloaded >= totalBytes)) {
                                            lastUiEmit = now
                                            _state.value = InAppUpdateState.Downloading(versionName, downloaded, totalBytes)
                                        }
                                        if (now - lastNotifyEmit >= 500L || (totalBytes > 0L && downloaded >= totalBytes)) {
                                            lastNotifyEmit = now
                                            GuetInAppUpdateService.updateProgress(context, versionName, downloaded, totalBytes)
                                        }
                                    }
                                }
                            }
                            if (isActive) {
                                if (totalBytes <= 0L || downloaded >= totalBytes) {
                                    finished = true
                                } else {
                                    throw IllegalStateException("连接提前中断（已下载 $downloaded / $totalBytes）")
                                }
                            }
                        } finally {
                            conn.disconnect()
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        lastError = e
                        attempt++
                        if (attempt <= MAX_RETRIES && isActive) {
                            delay(1_200L * attempt)
                        }
                    }
                }

                if (!isActive) {
                    GuetInAppUpdateService.stop(context)
                    _state.value = InAppUpdateState.Idle
                    return@launch
                }

                if (!finished) {
                    GuetInAppUpdateService.stop(context)
                    val reason = lastError?.javaClass?.simpleName ?: "NetworkError"
                    _state.value = InAppUpdateState.Failed("下载中断（$reason），已保留断点，点击重试可继续下载或切换镜像。")
                    return@launch
                }

                _state.value = InAppUpdateState.Verifying(versionName)
                GuetInAppUpdateService.updateProgress(context, versionName, totalBytes.coerceAtLeast(0L), totalBytes, verifying = true)
                val actualHash = sha256OfFile(tempFile)
                if (expectedHash != null && !actualHash.equals(expectedHash, ignoreCase = true)) {
                    runCatching { tempFile.delete() }
                    GuetInAppUpdateService.stop(context)
                    _state.value = InAppUpdateState.Failed("安装包 SHA-256 校验不通过，已自动删除以保障安全。")
                    return@launch
                }
                if (finalFile.exists()) finalFile.delete()
                check(tempFile.renameTo(finalFile)) { "无法保存安装包" }

                readyFile = finalFile
                readyVersion = versionName
                _state.value = InAppUpdateState.ReadyToInstall(versionName, expectedHash != null)
                GuetInAppUpdateService.complete(context, versionName, finalFile)
                triggerSystemInstaller(finalFile, versionName)
            } catch (_: CancellationException) {
                GuetInAppUpdateService.stop(context)
                _state.value = InAppUpdateState.Idle
            } catch (e: Exception) {
                GuetInAppUpdateService.stop(context)
                _state.value = InAppUpdateState.Failed("下载出错（${e.javaClass.simpleName}），可切换镜像或改用浏览器。")
            }
        }
    }

    override fun cancelDownload() {
        downloadJob?.cancel()
        downloadJob = null
        GuetInAppUpdateService.stop(context)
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
        GuetInAppUpdateService.stop(context)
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

    private fun sha256OfFile(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(16 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n <= 0) break
                digest.update(buf, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun openFollowingHttpsRedirects(startUrl: String, rangeOffset: Long): HttpURLConnection {
        var current = URI(startUrl)
        repeat(MAX_REDIRECTS + 1) { attempt ->
            require(current.scheme.equals("https", ignoreCase = true)) { "仅允许 HTTPS 下载" }
            val conn = (current.toURL().openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                instanceFollowRedirects = false
                connectTimeout = 15_000
                readTimeout = 30_000
                setRequestProperty("User-Agent", "ShiguangSchedule-GUET-Updater/1.0")
                if (rangeOffset > 0L) {
                    setRequestProperty("Range", "bytes=$rangeOffset-")
                }
            }
            val code = conn.responseCode
            if (code in listOf(301, 302, 303, 307, 308)) {
                val loc = conn.getHeaderField("Location").orEmpty()
                conn.disconnect()
                if (loc.isBlank() || attempt >= MAX_REDIRECTS) {
                    throw IllegalStateException("重定向异常")
                }
                current = current.resolve(loc)
            } else {
                return conn
            }
        }
        throw IllegalStateException("重定向次数过多")
    }

    companion object {
        private const val MAX_APK_BYTES = 180L * 1024L * 1024L
        private const val MAX_REDIRECTS = 6
        private const val MAX_RETRIES = 3
    }
}
