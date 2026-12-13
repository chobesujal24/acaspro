package com.acaspro.pure.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val DarkColors = darkColorScheme(
    primary = Color(0xFF8FC7A8),
    onPrimary = Color(0xFF062117),
    secondary = Color(0xFFA9BBD1),
    background = Color(0xFF0B0F14),
    surface = Color(0xFF121820),
    onSurface = Color(0xFFE7EDF5)
)

private val LightColors = lightColorScheme(
    primary = Color(0xFF1F6B48),
    onPrimary = Color.White,
    secondary = Color(0xFF43566E),
    background = Color(0xFFF6F8FB),
    surface = Color.White,
    onSurface = Color(0xFF141A22)
)

@Composable
fun AcasPureTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if(isSystemInDarkTheme()) DarkColors else LightColors,
        typography = Typography(),
        content = content
    )
}
