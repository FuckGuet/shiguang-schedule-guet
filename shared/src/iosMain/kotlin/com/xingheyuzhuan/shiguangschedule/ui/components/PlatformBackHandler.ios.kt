package com.xingheyuzhuan.shiguangschedule.ui.components

import androidx.compose.runtime.Composable

@Composable
actual fun PlatformBackHandler(enabled: Boolean, onBack: () -> Unit) = Unit

@Composable
actual fun PlatformDoubleBackToExit(enabled: Boolean, message: String) = Unit
