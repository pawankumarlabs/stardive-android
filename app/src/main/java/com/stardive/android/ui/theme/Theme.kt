package com.stardive.android.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val StardiveBackground = Color(0xFF06090F)
val StardiveSurface = Color(0xFF0F1624)
val StardiveCard = Color(0xFF131B2C)
val StardiveCardElevated = Color(0xFF182236)
val StardiveBorder = Color(0x1EFFFFFF)
val StardiveBorderStrong = Color(0x33FFFFFF)
val StardiveCyan = Color(0xFF22D3EE)
val StardiveBlue = Color(0xFF3B82F6)
val StardiveIndigo = Color(0xFF818CF8)
val StardiveGreen = Color(0xFF34D399)
val StardiveOrange = Color(0xFFF59E0B)
val StardiveRed = Color(0xFFF43F5E)
val StardiveTextPrimary = Color(0xFFF4F7FB)
val StardiveTextSecondary = Color(0xFF94A3B8)

private val StardiveDarkColors = darkColorScheme(
    primary = StardiveBlue,
    onPrimary = Color.White,
    secondary = StardiveCyan,
    onSecondary = Color(0xFF041018),
    tertiary = StardiveIndigo,
    background = StardiveBackground,
    onBackground = StardiveTextPrimary,
    surface = StardiveSurface,
    onSurface = StardiveTextPrimary,
    surfaceVariant = StardiveCardElevated,
    onSurfaceVariant = StardiveTextSecondary,
    error = StardiveRed,
    outline = StardiveBorder,
)

@Composable
fun StardiveTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = StardiveDarkColors,
        content = content,
    )
}
