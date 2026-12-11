package com.honeytranslate.app.ui

import android.provider.Settings
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import kotlin.math.PI
import kotlin.math.sin

/**
 * The shape of one wave.
 *
 * Today a wave is drawn from the 0-10 intensity only. The plan is to fill these from
 * real analysis later (the "waves" a message provokes, and a song's own waves), so
 * screens take a [WaveSpec] and don't care where it came from.
 */
data class WaveSpec(
    /** 0..1, share of the available height. */
    val amplitude: Float,
    /** Full cycles across the width. */
    val frequency: Float,
    val phase: Float = 0f,
) {
    companion object {
        fun fromIntensity(intensity: Int): WaveSpec {
            val i = intensity.coerceIn(0, 10)
            return WaveSpec(amplitude = (i / 10f).coerceAtLeast(0.08f), frequency = 1.5f + i * 0.35f)
        }
    }
}

/** A wave with softer echo layers and a glow. Drifts slowly unless animations are off. */
@Composable
fun WaveView(
    spec: WaveSpec,
    colors: List<Color>,
    modifier: Modifier = Modifier,
    glow: Boolean = true,
    animate: Boolean = true,
    description: String? = null,
) {
    val context = LocalContext.current
    val motionOn = remember {
        Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0f
    }
    val drift = if (animate && motionOn) {
        val t = rememberInfiniteTransition(label = "wave")
        val v by t.animateFloat(
            initialValue = 0f,
            targetValue = (2 * PI).toFloat(),
            animationSpec = infiniteRepeatable(tween(9000, easing = LinearEasing), RepeatMode.Restart),
            label = "drift",
        )
        v
    } else 0f

    val semantics = if (description != null) Modifier.semantics { contentDescription = description } else Modifier
    Canvas(modifier.then(semantics)) {
        colors.forEachIndexed { i, color ->
            val layer = spec.copy(
                amplitude = spec.amplitude * (1f - i * 0.22f),
                frequency = spec.frequency + i * 0.4f,
                phase = spec.phase + i * 1.1f + drift * (if (i % 2 == 0) 1f else -1f),
            )
            val path = wavePath(layer)
            if (i == 0 && glow) {
                drawPath(path, color.copy(alpha = 0.18f), style = Stroke(width = 12f, cap = StrokeCap.Round))
                drawPath(path, color.copy(alpha = 0.35f), style = Stroke(width = 6f, cap = StrokeCap.Round))
            }
            drawPath(
                path,
                color.copy(alpha = if (i == 0) 1f else 0.5f),
                style = Stroke(width = if (i == 0) 2.5f * density / 1.5f else 1.4f * density / 1.5f, cap = StrokeCap.Round),
            )
        }
    }
}

private fun DrawScope.wavePath(spec: WaveSpec): Path {
    val w = size.width
    val mid = size.height / 2f
    val maxAmp = size.height / 2f - 6f
    val path = Path()
    var x = 0f
    while (x <= w) {
        val envelope = sin(PI * x / w).toFloat() // calm at the edges, strongest in the middle
        val y = mid + sin(x / w * 2 * PI * spec.frequency + spec.phase).toFloat() * maxAmp * spec.amplitude * envelope
        if (x == 0f) path.moveTo(x, y) else path.lineTo(x, y)
        x += 3f
    }
    return path
}
