package com.xingheyuzhuan.shiguangschedule.ui.components

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.SystemClock
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext

@Composable
actual fun PlatformBackHandler(enabled: Boolean, onBack: () -> Unit) {
    BackHandler(enabled = enabled, onBack = onBack)
}

@Composable
actual fun PlatformDoubleBackToExit(enabled: Boolean, message: String) {
    val context = LocalContext.current
    var lastBackMs by remember { mutableLongStateOf(0L) }
    BackHandler(enabled = enabled) {
        val now = SystemClock.elapsedRealtime()
        if (now - lastBackMs <= 2000L) {
            context.findActivity()?.finish()
        } else {
            lastBackMs = now
            Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
        }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
