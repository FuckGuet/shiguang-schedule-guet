package com.xingheyuzhuan.shiguangschedule.ui.guet.courses

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.serialization.Serializable

@Serializable
enum class TronThemeMode(val label: String) { SYSTEM("跟随系统"), LIGHT("浅色"), DARK("深色") }

@Immutable
internal data class TronPalette(
    val bg: Color, val surface: Color, val surfaceAlt: Color, val divider: Color,
    val accent: Color, val textPrimary: Color, val textSecondary: Color, val danger: Color, val navBg: Color
)

internal object TronTokens {
    val brand = Color(0xFF00BBBD)
    val dark = TronPalette(
        Color(0xFF14191F), Color(0xFF1E252D), Color(0xFF252E38), Color(0xFF2D3743),
        Color(0xFF22C6C6), Color(0xFFF2F5F8), Color(0xFF9AA4B0), Color(0xFFFF6B6B), Color(0xFF1A2027)
    )
    val light = TronPalette(
        Color(0xFFF4F7FA), Color(0xFFFFFFFF), Color(0xFFEAF0F5), Color(0xFFDCE3EB),
        Color(0xFF00A8A8), Color(0xFF1A222C), Color(0xFF607080), Color(0xFFD93838), Color(0xFFFFFFFF)
    )
    val tiny = RoundedCornerShape(4.dp)
    val small = RoundedCornerShape(8.dp)
    val card = RoundedCornerShape(14.dp)
    val pill = RoundedCornerShape(20.dp)
    val gap = 8.dp
    val inset = gap * 2
    val avatar = gap * 5
    val illustration = gap * 12
    val badge = 10.sp
    val caption = 12.sp
    val body = 14.sp
    val item = 16.sp
    val heading = 18.sp
    val symbol = 20.sp
    val title = 24.sp
}

internal val LocalTron = staticCompositionLocalOf { TronTokens.light }

@Composable
internal fun TronTheme(mode: TronThemeMode, large: Boolean, content: @Composable () -> Unit) {
    val dark = mode == TronThemeMode.DARK || (mode == TronThemeMode.SYSTEM && isSystemInDarkTheme())
    val p = if (dark) TronTokens.dark else TronTokens.light
    val density = LocalDensity.current
    val scheme = (if (dark) darkColorScheme() else lightColorScheme()).copy(
        primary = p.accent, onPrimary = TronTokens.light.textPrimary,
        background = p.bg, onBackground = p.textPrimary, surface = p.surface, onSurface = p.textPrimary,
        onSurfaceVariant = p.textSecondary, outline = p.divider, error = p.danger
    )
    CompositionLocalProvider(LocalTron provides p, LocalDensity provides
        Density(density.density, density.fontScale * if (large) 1.18f else 1f)) {
        MaterialTheme(colorScheme = scheme, content = content)
    }
}
