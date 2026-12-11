package com.biritbox.tv.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val BiritBoxColors = darkColorScheme(
    primary = Color(0xFFFF5CA8),
    onPrimary = Color(0xFF240016),
    secondary = Color(0xFF8C7BFF),
    onSecondary = Color.White,
    tertiary = Color(0xFF4DE1C1),
    background = Color(0xFF0B0712),
    onBackground = Color(0xFFF8F2FF),
    surface = Color(0xFF171022),
    onSurface = Color(0xFFF8F2FF),
    surfaceVariant = Color(0xFF241A33),
    onSurfaceVariant = Color(0xFFC9BAD9),
    outline = Color(0xFF554268),
)

@Composable
fun BiritBoxTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = BiritBoxColors,
        content = content,
    )
}
