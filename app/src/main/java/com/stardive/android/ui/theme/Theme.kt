package com.stardive.android.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val StardiveBackground = Color(0xFF05070B)
val StardiveSurface = Color(0xFF101521)
val StardiveCard = Color(0x14FFFFFF)
val StardiveCyan = Color(0xFF22D3EE)
val StardiveBlue = Color(0xFF3B82F6)
val StardiveIndigo = Color(0xFF818CF8)
val StardiveGreen = Color(0xFF4ADE80)
val StardiveOrange = Color(0xFFFB923C)
val StardiveRed = Color(0xFFEF4444)
val StardiveTextSecondary = Color(0xFF9AA8BC)

private val StardiveDarkColors = darkColorScheme(
    primary = StardiveBlue,
    onPrimary = Color.White,
    secondary = StardiveCyan,
    onSecondary = Color.Black,
    tertiary = StardiveIndigo,
    background = StardiveBackground,
    onBackground = Color(0xFFF3F6FA),
    surface = StardiveSurface,
    onSurface = Color(0xFFF3F6FA),
    surfaceVariant = Color(0xFF1A2233),
    onSurfaceVariant = StardiveTextSecondary,
    error = StardiveRed,
    outline = Color(0x28FFFFFF),
)

@Composable
fun StardiveTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = StardiveDarkColors,
        content = content,
    )
}
