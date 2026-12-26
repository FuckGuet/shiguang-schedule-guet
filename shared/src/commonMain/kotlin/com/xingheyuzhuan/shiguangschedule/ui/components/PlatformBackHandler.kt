package com.xingheyuzhuan.shiguangschedule.ui.components

import androidx.compose.runtime.Composable

/**
 * 跨平台系统返回键拦截（Android 委托给 BackHandler，其他平台为空实现）。
 */
@Composable
expect fun PlatformBackHandler(enabled: Boolean = true, onBack: () -> Unit)

/**
 * 主页面栈底防误触退出：第一次按返回弹轻量提示，2 秒内再次按返回才退出应用。
 */
@Composable
expect fun PlatformDoubleBackToExit(
    enabled: Boolean = true,
    message: String = "再按一次退出拾光课程表"
)
