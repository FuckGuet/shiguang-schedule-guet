package com.xingheyuzhuan.shiguangschedule.ui.settings.additional

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.xingheyuzhuan.shiguangschedule.data.model.StartScreen
import com.xingheyuzhuan.shiguangschedule.tool.GuetInAppUpdaterPolicy
import com.xingheyuzhuan.shiguangschedule.tool.GuetInAppUpdaterRegistry
import com.xingheyuzhuan.shiguangschedule.tool.InAppUpdateState
import com.xingheyuzhuan.shiguangschedule.tool.UpdatePlatform
import com.xingheyuzhuan.shiguangschedule.tool.UpdateStatus
import org.jetbrains.compose.resources.stringResource
import shiguangschedule.shared.generated.resources.Res
import shiguangschedule.shared.generated.resources.action_cancel
import shiguangschedule.shared.generated.resources.action_confirm
import shiguangschedule.shared.generated.resources.btn_download_update
import shiguangschedule.shared.generated.resources.dialog_checking_update
import shiguangschedule.shared.generated.resources.dialog_current_version_latest
import shiguangschedule.shared.generated.resources.dialog_new_version_found
import shiguangschedule.shared.generated.resources.dialog_select_start_screen
import shiguangschedule.shared.generated.resources.dialog_select_update_channel
import shiguangschedule.shared.generated.resources.dialog_update_check_failed
import shiguangschedule.shared.generated.resources.label_error_message
import shiguangschedule.shared.generated.resources.label_version_prefix
import shiguangschedule.shared.generated.resources.tip_please_wait

/**
 * 启动页面选择弹窗
 */
@Composable
fun StartScreenSelectionDialog(
    showDialog: Boolean,
    currentSelected: StartScreen,
    onDismiss: () -> Unit,
    onConfirm: (StartScreen) -> Unit
) {
    if (!showDialog) return

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.dialog_select_start_screen)) },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                StartScreen.entries.forEach { screen ->
                    ListItem(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onConfirm(screen) },
                        headlineContent = { Text(stringResource(screen.labelRes)) },
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        leadingContent = {
                            RadioButton(
                                selected = screen == currentSelected,
                                onClick = { onConfirm(screen) }
                            )
                        }
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(Res.string.action_cancel))
            }
        }
    )
}

/**
 * 更新渠道选择弹窗
 */
@Composable
fun ChannelSelectionDialog(
    showDialog: Boolean,
    currentSelected: UpdatePlatform,
    onDismiss: () -> Unit,
    onConfirm: (UpdatePlatform) -> Unit
) {
    if (!showDialog) return

    var selectedPlatform by remember(currentSelected) { mutableStateOf(currentSelected) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.dialog_select_update_channel)) },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                UpdatePlatform.entries.forEach { platform ->
                    ListItem(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { selectedPlatform = platform },
                        headlineContent = { Text(text = platform.title) },
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        leadingContent = {
                            RadioButton(
                                selected = platform == selectedPlatform,
                                onClick = { selectedPlatform = platform }
                            )
                        }
                    )
                }
            }
        },
        confirmButton = {
            Button(onClick = { onConfirm(selectedPlatform) }) {
                Text(stringResource(Res.string.action_confirm))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(Res.string.action_cancel))
            }
        }
    )
}

private fun formatMegabytes(bytes: Long): String {
    val tenths = ((bytes.coerceAtLeast(0L) * 10L) / (1024L * 1024L))
    return "${tenths / 10}.${tenths % 10} MB"
}

/**
 * 更新检查结果弹窗（Android 端支持应用内直下、SHA-256 校验与一键调起系统安装器）。
 */
@Composable
fun UpdateResultDialog(
    showDialog: Boolean,
    updateStatus: UpdateStatus,
    onDismiss: () -> Unit,
    onDownloadClick: (String) -> Unit
) {
    if (!showDialog || updateStatus is UpdateStatus.Idle || updateStatus is UpdateStatus.NotSupported) return

    if (updateStatus is UpdateStatus.Checking) {
        AlertDialog(
            onDismissRequest = { },
            title = { Text(stringResource(Res.string.dialog_checking_update)) },
            text = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(16.dp))
                    Text(stringResource(Res.string.tip_please_wait))
                }
            },
            confirmButton = {}
        )
        return
    }

    if (updateStatus is UpdateStatus.Found) {
        val updater = remember { GuetInAppUpdaterRegistry.updater }
        val inAppSupported = updater != null && updateStatus.isDirectDownload &&
            GuetInAppUpdaterPolicy.isAllowedApkUrl(updateStatus.targetUrl)
        val inAppState by (updater?.state?.collectAsState() ?: remember { mutableStateOf(InAppUpdateState.Idle) })
        var useMirror by remember { mutableStateOf(true) }
        val isBusy = inAppState is InAppUpdateState.Downloading || inAppState is InAppUpdateState.Verifying

        AlertDialog(
            onDismissRequest = { if (!isBusy) onDismiss() },
            title = { Text(stringResource(Res.string.dialog_new_version_found, updateStatus.versionName)) },
            text = {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 260.dp)
                            .verticalScroll(rememberScrollState())
                    ) {
                        Text(
                            text = updateStatus.changelog,
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }

                    if (inAppSupported) {
                        HorizontalDivider()
                        when (val st = inAppState) {
                            is InAppUpdateState.Idle -> {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.clickable { useMirror = !useMirror }
                                ) {
                                    Checkbox(checked = useMirror, onCheckedChange = { useMirror = it })
                                    Text("使用国内镜像加速下载", style = MaterialTheme.typography.bodySmall)
                                }
                            }
                            is InAppUpdateState.Downloading -> {
                                val pct = st.progress?.let { (it * 100).toInt() }
                                val label = if (pct != null) {
                                    "正在下载更新… $pct%（${formatMegabytes(st.downloadedBytes)} / ${formatMegabytes(st.totalBytes)}）"
                                } else {
                                    "正在下载更新… 已下载 ${formatMegabytes(st.downloadedBytes)}"
                                }
                                Text(label, style = MaterialTheme.typography.bodySmall)
                                if (st.progress != null) {
                                    LinearProgressIndicator(
                                        progress = { st.progress!! },
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                } else {
                                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                                }
                            }
                            is InAppUpdateState.Verifying -> {
                                Text("正在校验安装包 SHA-256 完整性…", style = MaterialTheme.typography.bodySmall)
                                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                            }
                            is InAppUpdateState.ReadyToInstall -> {
                                Text(
                                    if (st.sha256Verified) "安装包已下载并通过 SHA-256 校验，可立即安装。"
                                    else "安装包已下载完成，可立即安装。",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            is InAppUpdateState.PermissionRequired -> {
                                Text(
                                    "请先在系统设置中允许拾光课程表「安装未知应用」，授权后返回点击「立即安装」。",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error
                                )
                            }
                            is InAppUpdateState.Failed -> {
                                Text(
                                    st.message,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error
                                )
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.clickable { useMirror = !useMirror }
                                ) {
                                    Checkbox(checked = useMirror, onCheckedChange = { useMirror = it })
                                    Text("使用国内镜像加速下载", style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                if (inAppSupported && updater != null) {
                    when (inAppState) {
                        is InAppUpdateState.Idle, is InAppUpdateState.Failed -> {
                            Button(onClick = {
                                updater.startDownload(
                                    versionName = updateStatus.versionName,
                                    rawApkUrl = updateStatus.targetUrl,
                                    changelog = updateStatus.changelog,
                                    useMirror = useMirror
                                )
                            }) {
                                Text(if (inAppState is InAppUpdateState.Failed) "重新下载" else "应用内直接更新")
                            }
                        }
                        is InAppUpdateState.Downloading -> {
                            OutlinedButton(onClick = { updater.cancelDownload() }) {
                                Text("取消下载")
                            }
                        }
                        is InAppUpdateState.Verifying -> {
                            Button(onClick = {}, enabled = false) { Text("校验中…") }
                        }
                        is InAppUpdateState.ReadyToInstall -> {
                            Button(onClick = { updater.installDownloaded() }) {
                                Text("立即安装")
                            }
                        }
                        is InAppUpdateState.PermissionRequired -> {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(onClick = { updater.openInstallPermissionSettings() }) {
                                    Text("去授权")
                                }
                                Button(onClick = { updater.installDownloaded() }) {
                                    Text("立即安装")
                                }
                            }
                        }
                    }
                } else {
                    Button(onClick = { onDownloadClick(updateStatus.targetUrl) }) {
                        Text(stringResource(Res.string.btn_download_update))
                    }
                }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (inAppSupported && !isBusy) {
                        TextButton(onClick = { onDownloadClick(updateStatus.targetUrl) }) {
                            Text("浏览器打开")
                        }
                    }
                    TextButton(
                        onClick = {
                            if (inAppState !is InAppUpdateState.Downloading && inAppState !is InAppUpdateState.Verifying) {
                                updater?.reset()
                                onDismiss()
                            }
                        },
                        enabled = !isBusy
                    ) {
                        Text(stringResource(Res.string.action_cancel))
                    }
                }
            }
        )
        return
    }

    val (title, text) = when (updateStatus) {
        is UpdateStatus.Latest -> Pair(
            stringResource(Res.string.dialog_current_version_latest),
            stringResource(Res.string.label_version_prefix, updateStatus.currentVersion)
        )
        is UpdateStatus.Error -> Pair(
            stringResource(Res.string.dialog_update_check_failed),
            stringResource(Res.string.label_error_message, updateStatus.message)
        )
        else -> return
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 350.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                Text(
                    text = text,
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(Res.string.action_confirm))
            }
        }
    )
}