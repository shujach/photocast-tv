package com.photocast.tv.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

object TvColors {
    val Background = Color(0xFF0B0E14)
    val Surface = Color(0xFF141B29)
    val SurfaceElevated = Color(0xFF1D273B)
    val Primary = Color(0xFF4F8EF7)
    val Accent = Color(0xFF8B5CF6)
    val Success = Color(0xFF10B981)
    val Danger = Color(0xFFEF4444)
    val Warning = Color(0xFFF59E0B)
    val TextPrimary = Color(0xFFF8FAFC)
    val TextSecondary = Color(0xFF94A3B8)
    val FocusBorder = Color(0xFF93C5FD)
}

private val DarkScheme = darkColorScheme(
    primary = TvColors.Primary,
    secondary = TvColors.Accent,
    background = TvColors.Background,
    surface = TvColors.Surface,
    surfaceVariant = TvColors.SurfaceElevated,
    onPrimary = Color.White,
    onSecondary = Color.White,
    onBackground = TvColors.TextPrimary,
    onSurface = TvColors.TextPrimary,
    onSurfaceVariant = TvColors.TextSecondary,
    error = TvColors.Danger
)

@Composable
fun PhotoCastTvTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = DarkScheme,
        content = content
    )
}
