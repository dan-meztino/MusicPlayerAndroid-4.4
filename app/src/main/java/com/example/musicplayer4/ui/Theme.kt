// Dark Material 3 theme with the teal accent (#4DD0B8), same look as the earlier Android app.
package com.example.musicplayer4.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val Teal = Color(0xFF4DD0B8)

private val colors = darkColorScheme(
    primary = Teal, onPrimary = Color(0xFF00382F),
    primaryContainer = Color(0xFF1C4A42), onPrimaryContainer = Color(0xFFB8F2E6),
    secondary = Color(0xFF9CCFC5), background = Color(0xFF101514), surface = Color(0xFF101514),
    surfaceVariant = Color(0xFF1D2624), onBackground = Color(0xFFE0E4E2), onSurface = Color(0xFFE0E4E2),
)

@Composable
fun AppTheme(content: @Composable () -> Unit) = MaterialTheme(colorScheme = colors, content = content)
