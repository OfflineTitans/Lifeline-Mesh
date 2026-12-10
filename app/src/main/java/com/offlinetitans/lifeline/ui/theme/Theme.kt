package com.offlinetitans.lifeline.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import com.offlinetitans.lifeline.models.Priority

object Brand {
    val Critical = Color(0xFFD32F2F)
    val High = Color(0xFFEF6C00)
    val Normal = Color(0xFFF9A825)
    val Safe = Color(0xFF2E7D32)
    val Offline = Color(0xFF616161)
}

fun priorityColor(p: Int): Color = when (p) {
    Priority.CRITICAL -> Brand.Critical
    Priority.HIGH -> Brand.High
    Priority.NORMAL -> Brand.Normal
    else -> Brand.Safe
}

private val LightColors = lightColorScheme(
    primary = Color(0xFFC62828), onPrimary = Color.White,
    secondary = Color(0xFFEF6C00), onSecondary = Color.White,
    tertiary = Color(0xFF2E7D32), onTertiary = Color.White,
    background = Color(0xFFFFFBFA), surface = Color(0xFFFFFBFA)
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFFFF5F52), onPrimary = Color(0xFF3B0000),
    secondary = Color(0xFFFFA040), onSecondary = Color(0xFF3B1F00),
    tertiary = Color(0xFF66BB6A), onTertiary = Color(0xFF00210A),
    background = Color(0xFF121212), surface = Color(0xFF121212)
)

@Composable
fun LifelineTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) DarkColors else LightColors, content = content)
}
