package com.honeytranslate.app.ui

import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.honeytranslate.app.R

/**
 * "Deep" palette: a calm night-blue field with a warm honey glow. Always dark, so
 * reading an upsetting message never starts with a bright white screen.
 */
object Deep {
    val Night = Color(0xFF0B0F1C)
    val NightTop = Color(0xFF1A2346)
    val Surface = Color(0xFF121830)
    val Card = Color(0xFF151C35)
    val CardHigh = Color(0xFF18203B)
    val Line = Color(0xFF2A3355)
    val Text = Color(0xFFE9E7F2)
    val TextDim = Color(0xFFA3A8C3)
    val Honey = Color(0xFFF2B544)
    val Mind = Color(0xFF9DB2FF)
    val Calm = Color(0xFF7FD1C7)
    val Rose = Color(0xFFF08A8A)
}

private val DeepColors = darkColorScheme(
    primary = Deep.Honey,
    onPrimary = Color(0xFF2A1C00),
    primaryContainer = Color(0xFF3A2C0C),
    onPrimaryContainer = Color(0xFFFFDFA0),
    secondary = Deep.Mind,
    onSecondary = Color(0xFF0E1A4A),
    secondaryContainer = Color(0xFF26305A),
    onSecondaryContainer = Color(0xFFDCE1FF),
    tertiary = Deep.Calm,
    onTertiary = Color(0xFF003732),
    tertiaryContainer = Color(0xFF12403B),
    onTertiaryContainer = Color(0xFFA0F2E7),
    background = Deep.Night,
    onBackground = Deep.Text,
    surface = Deep.Night,
    onSurface = Deep.Text,
    surfaceVariant = Deep.CardHigh,
    onSurfaceVariant = Deep.TextDim,
    surfaceContainerLowest = Color(0xFF080B15),
    surfaceContainerLow = Deep.Surface,
    surfaceContainer = Deep.Card,
    surfaceContainerHigh = Deep.CardHigh,
    surfaceContainerHighest = Color(0xFF222B4A),
    inverseSurface = Deep.Text,
    inverseOnSurface = Deep.Night,
    // 3.5:1 on the night background: enough for text-field borders (WCAG 1.4.11).
    outline = Color(0xFF5F6890),
    outlineVariant = Deep.Line,
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF5C1A1A),
    onErrorContainer = Color(0xFFFFDAD6),
    scrim = Color.Black,
)

/** Fraunces (SIL OFL), a soft serif for headings; the body stays in the system sans. */
val Fraunces = FontFamily(
    Font(R.font.fraunces_regular, FontWeight.Normal),
    Font(R.font.fraunces_medium, FontWeight.Medium),
)

private val base = Typography()
private val DeepType = Typography(
    displaySmall = base.displaySmall.copy(fontFamily = Fraunces, fontWeight = FontWeight.Medium),
    headlineLarge = base.headlineLarge.copy(fontFamily = Fraunces, fontWeight = FontWeight.Normal),
    headlineMedium = base.headlineMedium.copy(fontFamily = Fraunces, fontWeight = FontWeight.Normal, lineHeight = 38.sp),
    headlineSmall = base.headlineSmall.copy(fontFamily = Fraunces, fontWeight = FontWeight.Normal),
    titleLarge = base.titleLarge.copy(fontFamily = Fraunces, fontWeight = FontWeight.Normal),
    titleMedium = base.titleMedium.copy(fontWeight = FontWeight.SemiBold),
    labelSmall = base.labelSmall.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 1.4.sp),
)

/** Serif reading style for the summary itself. */
val SummaryTextStyle = TextStyle(fontFamily = Fraunces, fontSize = 19.sp, lineHeight = 28.sp)

@Composable
fun HoneyTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = DeepColors, typography = DeepType) {
        // Compose's default text colour is black, and only Surface-like containers change
        // it. Our night background isn't one, so set it here for every screen.
        CompositionLocalProvider(LocalContentColor provides Deep.Text, content = content)
    }
}

/** Calm teal, honey, then rose as the 0-10 intensity rises. */
fun intensityColor(intensity: Int): Color = when (intensity.coerceIn(0, 10)) {
    in 0..3 -> Deep.Calm
    in 4..6 -> Deep.Honey
    else -> Deep.Rose
}

fun intensityWord(intensity: Int): String = when (intensity.coerceIn(0, 10)) {
    in 0..2 -> "Calm"
    in 3..4 -> "Tense"
    in 5..6 -> "Upset"
    in 7..8 -> "Heated"
    else -> "Very intense"
}

/** Colours for emotion chips, in order: the primary feeling first. */
val EmotionColors = listOf(Deep.Rose, Deep.Mind, Deep.Honey, Deep.Calm)
