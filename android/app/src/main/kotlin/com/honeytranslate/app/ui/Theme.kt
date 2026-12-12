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
 * The final look: Studio discipline (flat, quiet, one accent, pill buttons) on a warm
 * charcoal, with honey as the single accent, for the main action and the current choice.
 * Always dark, so reading an upsetting message never starts with a bright white screen.
 * Colour elsewhere is meaning only: the vibe of a message or a song.
 *
 * (The object keeps its old name so the screens didn't all need renaming.)
 */
object Deep {
    val Night = Color(0xFF1C1A17)
    val NightTop = Color(0xFF1C1A17)
    val Surface = Color(0xFF181614)
    val Card = Color(0xFF26231F)
    val CardHigh = Color(0xFF2E2A25)
    val Line = Color(0xFF3A362F)
    val Text = Color(0xFFFBF8F2)
    val TextDim = Color(0xFFB8B1A5)
    /** The one accent: honey, 9.5:1 on the background. */
    val Honey = Color(0xFFF2B544)
    val Accent = Honey
    /** Vibe colours (meaning, not decoration). */
    val Mind = Color(0xFF9DB2FF)
    val Calm = Color(0xFF7FD1C7)
    val Rose = Color(0xFFF08A8A)
    /** Heat: a red-orange, kept clear of the honey accent. */
    val Heat = Color(0xFFFF6E4A)
    val Warm = Honey
}

private val DeepColors = darkColorScheme(
    primary = Deep.Accent,
    onPrimary = Color(0xFF2A1C00),
    primaryContainer = Color(0xFF3A2C0C),
    onPrimaryContainer = Color(0xFFFFDFA0),
    secondary = Color(0xFFEDE7DC),
    onSecondary = Color(0xFF1C1A17),
    secondaryContainer = Color(0xFF3A342B),
    onSecondaryContainer = Color(0xFFFBF8F2),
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
    surfaceContainerLowest = Color(0xFF12110F),
    surfaceContainerLow = Deep.Surface,
    surfaceContainer = Deep.Card,
    surfaceContainerHigh = Deep.CardHigh,
    surfaceContainerHighest = Color(0xFF38332C),
    inverseSurface = Deep.Text,
    inverseOnSurface = Deep.Night,
    // 3.9:1 on the background: enough for borders and switches (WCAG 1.4.11).
    outline = Color(0xFF7D766B),
    outlineVariant = Deep.Line,
    error = Color(0xFFF87171),
    onError = Color(0xFF450A0A),
    errorContainer = Color(0xFF5C1A1A),
    onErrorContainer = Color(0xFFFFDAD6),
    scrim = Color.Black,
)

/** Inter Tight (SIL OFL): light, slightly tight headings; the body stays in the system sans. */
val HeadingFont = FontFamily(
    Font(R.font.inter_tight_light, FontWeight.Light),
    Font(R.font.inter_tight_regular, FontWeight.Normal),
    Font(R.font.inter_tight_medium, FontWeight.Medium),
)

private val base = Typography()
private fun TextStyle.heading(weight: FontWeight = FontWeight.Normal) =
    copy(fontFamily = HeadingFont, fontWeight = weight, letterSpacing = (-0.02 * fontSize.value).sp)
private val DeepType = Typography(
    displaySmall = base.displaySmall.heading(FontWeight.Normal),
    headlineLarge = base.headlineLarge.heading(),
    headlineMedium = base.headlineMedium.heading().copy(lineHeight = 38.sp),
    headlineSmall = base.headlineSmall.heading(),
    titleLarge = base.titleLarge.heading(FontWeight.Medium),
    titleMedium = base.titleMedium.copy(fontWeight = FontWeight.SemiBold),
    labelSmall = base.labelSmall.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 1.4.sp),
)

/** Light reading style for the summary itself. */
val SummaryTextStyle = TextStyle(fontFamily = HeadingFont, fontWeight = FontWeight.Light, fontSize = 18.sp, lineHeight = 27.sp)

@Composable
fun HoneyTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = DeepColors, typography = DeepType) {
        // Compose's default text colour is black, and only Surface-like containers change
        // it. Our night background isn't one, so set it here for every screen.
        CompositionLocalProvider(LocalContentColor provides Deep.Text, content = content)
    }
}

/** Calm teal, warm honey, then rose as the 0-10 intensity rises. */
fun intensityColor(intensity: Int): Color = when (intensity.coerceIn(0, 10)) {
    in 0..3 -> Deep.Calm
    in 4..6 -> Deep.Warm
    else -> Deep.Rose
}

/**
 * How strong the feeling in the message reads, in plain words. It describes the message,
 * never the person: no "angry", "overreacting" or "dramatic".
 */
fun intensityWord(intensity: Int): String = when (intensity.coerceIn(0, 10)) {
    in 0..2 -> "calm"
    in 3..4 -> "mild"
    in 5..6 -> "strong"
    in 7..8 -> "very strong"
    else -> "intense"
}

/** Colours for emotion chips, in order: the primary feeling first. */
val EmotionColors = listOf(Deep.Rose, Deep.Mind, Deep.Warm, Deep.Calm)
