package com.wafuv.modrinth.ui

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

private val green = Color(0xFF1BD96A)
private val ink = Color(0xFF092315)

@Composable
fun ClientTheme(mode: String, content: @Composable () -> Unit) {
    val context = LocalContext.current
    val dark = darkColorScheme(
        primary = green, onPrimary = ink, primaryContainer = Color(0xFF173B2A),
        onPrimaryContainer = Color(0xFF9AF1B9), background = Color(0xFF16181C),
        surface = Color(0xFF1C1F24), surfaceContainer = Color(0xFF202329),
        surfaceContainerHigh = Color(0xFF26292F), onSurface = Color(0xFFF0F1F4),
        onSurfaceVariant = Color(0xFFBAC0CA), outline = Color(0xFF676F7F),
        outlineVariant = Color(0xFF343944),
    )
    val light = lightColorScheme(primary = Color(0xFF006D35), primaryContainer = Color(0xFF99F6B1))
    val colors = when (mode) {
        "light" -> light
        "black" -> dark.copy(background = Color.Black, surface = Color.Black, surfaceContainer = Color(0xFF111111))
        "dynamic" -> if (Build.VERSION.SDK_INT >= 31) {
            if (isSystemInDarkTheme()) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        } else dark
        else -> dark
    }
    MaterialTheme(colorScheme = colors, content = content)
}
