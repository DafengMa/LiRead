package com.liread.app.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val LiReadGreen = Color(0xFF4F9D3A)
val LiReadGreenLight = Color(0xFF7BBA61)
val LiReadGreenSoft = Color(0xFFE7F3DE)
val LiReadInk = Color(0xFF1F241C)

private val LightScheme = lightColorScheme(
    primary = LiReadGreen,
    onPrimary = Color.White,
    primaryContainer = LiReadGreenSoft,
    onPrimaryContainer = Color(0xFF18300D),
    secondary = LiReadGreenLight,
    onSecondary = Color.White,
    background = Color(0xFFFFFFFF),
    onBackground = LiReadInk,
    surface = Color(0xFFFFFFFF),
    onSurface = LiReadInk,
    surfaceVariant = Color(0xFFF3F5F0),
    onSurfaceVariant = Color(0xFF4A5544),
    outline = Color(0xFFC9D3C3)
)

@Composable
fun LiReadTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = LightScheme,
        typography = Typography(),
        content = content
    )
}