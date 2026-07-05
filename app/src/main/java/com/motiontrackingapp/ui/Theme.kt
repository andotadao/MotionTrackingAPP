package com.motiontrackingapp.ui

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val StudioScheme: ColorScheme = lightColorScheme(
    primary = Color(0xFF006F91),
    onPrimary = Color.White,
    secondary = Color(0xFFFF6B5F),
    tertiary = Color(0xFFFFC857),
    background = Color(0xFFF4F1EB),
    onBackground = Color(0xFF151A1D),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF151A1D),
    surfaceVariant = Color(0xFFDDE4E1),
    onSurfaceVariant = Color(0xFF647174),
    outline = Color(0xFFD7DEDB)
)

@Composable
fun MotionTrackTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = StudioScheme,
        typography = MaterialTheme.typography,
        content = content
    )
}
