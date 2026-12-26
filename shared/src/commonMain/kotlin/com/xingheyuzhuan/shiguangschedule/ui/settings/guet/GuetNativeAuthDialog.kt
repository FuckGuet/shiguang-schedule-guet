package com.xingheyuzhuan.shiguangschedule.ui.settings.guet

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp

/**
 * 拾光原生统一认证 / 验证码弹窗状态模型（全课表与智慧体育共用）。
 */
sealed interface GuetNativeAuthChallenge {
    val message: String

    data class Credentials(
        val initialUsername: String = "",
        val allowSaveAccount: Boolean = true,
        val defaultSaveAccount: Boolean = true,
        override val message: String = "请使用桂电统一身份认证账号登录"
    ) : GuetNativeAuthChallenge

    class Captcha(
        val sessionId: String,
        val image: ImageBitmap?,
        val allowWebFallback: Boolean = false,
        override val message: String = "请输入图形验证码完成认证"
    ) : GuetNativeAuthChallenge

    data class DynamicCode(
        val sessionId: String,
        val mobileHint: String = "",
        val cooldownSeconds: Int = 0,
        val allowWebFallback: Boolean = true,
        override val message: String = "学校统一认证需要短信/邮箱动态验证码"
    ) : GuetNativeAuthChallenge

    data class SliderFallback(
        override val message: String = "学校认证当前要求滑块验证，请点击下方按钮在网页中完成一次滑块验证。"
    ) : GuetNativeAuthChallenge
}

/**
 * 拾光原生 Material 3 统一认证与验证码弹窗。
 * 常规场景全程原生完成；仅在学校 CAS 强制触发滑块风控时提供次要网页兜底按钮。
 */
@Composable
fun GuetNativeAuthDialog(
    title: String,
    challenge: GuetNativeAuthChallenge,
    busy: Boolean,
    error: String = "",
    onDismiss: () -> Unit,
    onSubmitCredentials: ((username: String, password: String, saveAccount: Boolean) -> Unit)? = null,
    onSubmitCaptcha: ((sessionId: String, code: String) -> Unit)? = null,
    onRefreshCaptcha: ((sessionId: String) -> Unit)? = null,
    onSendDynamicCode: ((sessionId: String) -> Unit)? = null,
    onSubmitDynamicCode: ((sessionId: String, code: String) -> Unit)? = null,
    onFallbackWeb: (() -> Unit)? = null
) {
    when (challenge) {
        is GuetNativeAuthChallenge.Credentials -> {
            var username by remember(challenge.initialUsername) { mutableStateOf(challenge.initialUsername) }
            var password by remember { mutableStateOf("") }
            var showPassword by remember { mutableStateOf(false) }
            var saveAccount by remember(challenge.defaultSaveAccount) { mutableStateOf(challenge.defaultSaveAccount) }

            AlertDialog(
                onDismissRequest = { if (!busy) onDismiss() },
                title = { Text(title) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (challenge.message.isNotBlank()) {
                            Text(challenge.message, style = MaterialTheme.typography.bodySmall)
                        }
                        OutlinedTextField(
                            value = username,
                            onValueChange = { username = it.trim() },
                            label = { Text("学号") },
                            singleLine = true,
                            enabled = !busy,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = password,
                            onValueChange = { password = it },
                            label = { Text("统一认证密码") },
                            singleLine = true,
                            enabled = !busy,
                            visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                            trailingIcon = {
                                TextButton(onClick = { showPassword = !showPassword }, enabled = !busy) {
                                    Text(if (showPassword) "隐藏" else "显示")
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        )
                        if (challenge.allowSaveAccount) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(
                                    checked = saveAccount,
                                    onCheckedChange = { saveAccount = it },
                                    enabled = !busy
                                )
                                Text("同步保存为课表账号（本地加密）", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                        if (error.isNotBlank()) {
                            Text(error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                        }
                        if (onFallbackWeb != null) {
                            TextButton(onClick = onFallbackWeb, enabled = !busy) {
                                Text("改用网页授权兜底")
                            }
                        }
                    }
                },
                confirmButton = {
                    Button(
                        onClick = { onSubmitCredentials?.invoke(username.trim(), password, saveAccount) },
                        enabled = !busy && username.isNotBlank() && password.isNotBlank() && onSubmitCredentials != null
                    ) { Text("登录") }
                },
                dismissButton = {
                    TextButton(onClick = onDismiss, enabled = !busy) { Text("取消") }
                }
            )
        }

        is GuetNativeAuthChallenge.Captcha -> {
            var code by remember(challenge.sessionId, challenge.image) { mutableStateOf("") }
            AlertDialog(
                onDismissRequest = { if (!busy) onDismiss() },
                title = { Text(title) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (challenge.message.isNotBlank()) {
                            Text(challenge.message, style = MaterialTheme.typography.bodySmall)
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Surface(
                                tonalElevation = 2.dp,
                                shape = MaterialTheme.shapes.small,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(56.dp)
                                    .clickable(enabled = !busy && onRefreshCaptcha != null) {
                                        onRefreshCaptcha?.invoke(challenge.sessionId)
                                    }
                            ) {
                                Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                                    if (challenge.image != null) {
                                        Image(
                                            bitmap = challenge.image,
                                            contentDescription = "验证码图片，点击刷新",
                                            contentScale = ContentScale.Fit,
                                            modifier = Modifier.fillMaxSize().padding(4.dp)
                                        )
                                    } else {
                                        Text("验证码加载失败，点击刷新", style = MaterialTheme.typography.bodySmall)
                                    }
                                }
                            }
                            if (onRefreshCaptcha != null) {
                                OutlinedButton(
                                    onClick = { onRefreshCaptcha(challenge.sessionId) },
                                    enabled = !busy
                                ) { Text("换一张") }
                            }
                        }
                        OutlinedTextField(
                            value = code,
                            onValueChange = { code = it.trim().take(12) },
                            label = { Text("图形验证码") },
                            singleLine = true,
                            enabled = !busy,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii),
                            modifier = Modifier.fillMaxWidth()
                        )
                        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                        if (error.isNotBlank()) {
                            Text(error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                        }
                        if (challenge.allowWebFallback && onFallbackWeb != null) {
                            TextButton(onClick = onFallbackWeb, enabled = !busy) {
                                Text("改用网页授权兜底")
                            }
                        }
                    }
                },
                confirmButton = {
                    Button(
                        onClick = { onSubmitCaptcha?.invoke(challenge.sessionId, code.trim()) },
                        enabled = !busy && code.isNotBlank() && onSubmitCaptcha != null
                    ) { Text("提交验证") }
                },
                dismissButton = {
                    TextButton(onClick = onDismiss, enabled = !busy) { Text("取消") }
                }
            )
        }

        is GuetNativeAuthChallenge.DynamicCode -> {
            var code by remember(challenge.sessionId) { mutableStateOf("") }
            var remaining by remember(challenge.sessionId, challenge.cooldownSeconds) {
                mutableIntStateOf(challenge.cooldownSeconds.coerceAtLeast(0))
            }
            LaunchedEffect(remaining) {
                if (remaining > 0) {
                    kotlinx.coroutines.delay(1000L)
                    remaining--
                }
            }
            AlertDialog(
                onDismissRequest = { if (!busy) onDismiss() },
                title = { Text(title) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (challenge.message.isNotBlank()) {
                            Text(challenge.message, style = MaterialTheme.typography.bodySmall)
                        }
                        if (challenge.mobileHint.isNotBlank()) {
                            Text("验证手机号：${challenge.mobileHint}", style = MaterialTheme.typography.bodySmall)
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedTextField(
                                value = code,
                                onValueChange = { code = it.trim().take(12) },
                                label = { Text("动态验证码") },
                                singleLine = true,
                                enabled = !busy,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedButton(
                                onClick = { onSendDynamicCode?.invoke(challenge.sessionId) },
                                enabled = !busy && remaining == 0 && onSendDynamicCode != null
                            ) {
                                Text(if (remaining > 0) "${remaining}s" else "获取验证码")
                            }
                        }
                        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                        if (error.isNotBlank()) {
                            Text(error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                        }
                        if (challenge.allowWebFallback && onFallbackWeb != null) {
                            TextButton(onClick = onFallbackWeb, enabled = !busy) {
                                Text("改用网页授权兜底")
                            }
                        }
                    }
                },
                confirmButton = {
                    Button(
                        onClick = { onSubmitDynamicCode?.invoke(challenge.sessionId, code.trim()) },
                        enabled = !busy && code.isNotBlank() && onSubmitDynamicCode != null
                    ) { Text("提交验证") }
                },
                dismissButton = {
                    TextButton(onClick = onDismiss, enabled = !busy) { Text("取消") }
                }
            )
        }

        is GuetNativeAuthChallenge.SliderFallback -> {
            AlertDialog(
                onDismissRequest = { if (!busy) onDismiss() },
                title = { Text(title) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(challenge.message, style = MaterialTheme.typography.bodyMedium)
                        if (error.isNotBlank()) {
                            Text(error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                },
                confirmButton = {
                    if (onFallbackWeb != null) {
                        Button(onClick = onFallbackWeb, enabled = !busy) { Text("前往网页滑块验证") }
                    }
                },
                dismissButton = {
                    TextButton(onClick = onDismiss, enabled = !busy) { Text("关闭") }
                }
            )
        }
    }
}
