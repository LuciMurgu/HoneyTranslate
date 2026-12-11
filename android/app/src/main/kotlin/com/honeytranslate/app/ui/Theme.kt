package com.honeytranslate.app.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val Honey = Color(0xFFE8A317)
private val HoneyDark = Color(0xFF8A5A00)

@Composable
fun HoneyTheme(content: @Composable () -> Unit) {
    val colors = if (isSystemInDarkTheme()) {
        darkColorScheme(primary = Honey, secondary = Color(0xFFFFD27A))
    } else {
        lightColorScheme(primary = HoneyDark, secondary = Honey, surface = Color(0xFFFFFBF2))
    }
    MaterialTheme(colorScheme = colors, content = content)
}

/** Calm green to red, for the 0-10 intensity scale. */
fun intensityColor(intensity: Int): Color = when (intensity.coerceIn(0, 10)) {
    in 0..2 -> Color(0xFF3A9D5D)
    in 3..4 -> Color(0xFF9DBB3A)
    in 5..6 -> Color(0xFFE8A317)
    in 7..8 -> Color(0xFFE06A1B)
    else -> Color(0xFFC62828)
}
