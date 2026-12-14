package com.bekti.portl.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext

/** Material You colors from the wallpaper, in the system's light or dark mode. */
@Composable
fun PortlTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val context = LocalContext.current
    MaterialTheme(
        colorScheme = if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context),
        content = content
    )
}

/** Material 3 has no success role. These greens keep at least 4.5:1 contrast on light and dark surfaces. */
val ColorScheme.success: Color
    get() = if (surface.luminance() > 0.5f) Color(0xFF1E6B34) else Color(0xFF8BD39C)
