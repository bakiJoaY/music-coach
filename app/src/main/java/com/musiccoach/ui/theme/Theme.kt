package com.musiccoach.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val Bg = Color(0xFF12110F)
val Amber = Color(0xFFE8943A)
val TextPrimary = Color(0xFFF3EDE4)
val TextMuted = Color(0xFF9A938A)
val TextDim = Color(0xFF7E776E)
val CBand = Color(0xFF2E4E5C)

private val scheme = darkColorScheme(
    primary = Amber,
    onPrimary = Color.White,
    background = Bg,
    surface = Bg,
    onBackground = TextPrimary,
    onSurface = TextPrimary,
)

@Composable
fun MusicCoachTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = scheme, content = content)
}
