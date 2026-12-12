package com.honeytranslate.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.IconButton
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.honeytranslate.core.SongPick
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** Vibes sit on the same valence/arousal plane as the message wave. */
private val VibeColors = mapOf(
    "love" to Deep.Rose,
    "heat" to Deep.Heat,
    "ache" to Deep.Mind,
    "balance" to Deep.Calm,
)
private val VibeWords = mapOf(
    "love" to "Love",
    "heat" to "Heat",
    "ache" to "Ache",
    "balance" to "Balance",
)

internal fun vibeColor(v: String) = VibeColors[v] ?: Deep.TextDim
internal fun vibeWord(v: String) = VibeWords[v] ?: v.replaceFirstChar { it.uppercase() }

/**
 * One plain word for how a song sounds, from its own warmth and energy. Finer than the
 * four vibes (most calm songs used to all read "Balance"), and about the song only:
 * it says nothing about the people in the message.
 */
internal fun songMood(song: SongPick): String = songMood(song.valence, song.arousal)

internal fun songMood(valence: Float, arousal: Float): String = when {
    arousal > 0.35f -> when {
        valence < -0.2f -> "Fiery"
        valence > 0.3f -> "Joyful"
        else -> "Driving"
    }
    arousal < -0.3f -> when {
        valence < -0.2f -> "Wistful"
        valence > 0.3f -> "Tender"
        else -> "Quiet"
    }
    else -> when {
        valence < -0.2f -> "Aching"
        valence > 0.3f -> "Warm"
        else -> "Steady"
    }
}

/** Same anchors as the server (backend/honey_core/music.py VIBE_ANCHORS). */
private val VibeAnchors = mapOf(
    "love" to (0.7f to 0.1f),
    "heat" to (-0.2f to 0.8f),
    "ache" to (-0.6f to -0.3f),
    "balance" to (0.2f to -0.6f),
)

/** The nearest vibe to a point on the valence/arousal plane. */
internal fun nearestVibe(valence: Float, arousal: Float): String =
    VibeAnchors.minBy { (_, p) -> (valence - p.first).let { it * it } + (arousal - p.second).let { it * it } }.key

/**
 * The one way a song appears anywhere in the app.
 *
 * At rest it is a single quiet row: a small wave, title, artist and vibe, and a Play
 * button. Tapping the row opens it in place: what the song is about, its vibe mix,
 * the Spotify / YouTube Music buttons, "Peek the waves" and the thumbs. Play starts
 * YouTube's embedded player under the row (when a [LocalSongPlayback] is provided).
 *
 * The row's wave is drawn from the song's own warmth and intensity, the first real
 * "song wave" data (see [WaveSpec]).
 */
@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun SongRow(
    label: String,
    song: SongPick,
    vote: Int? = null,
    onVote: ((up: Boolean) -> Unit)? = null,
    onPlay: (() -> Unit)? = null,
    /** Vibe bar and "Peek the waves": only with extras on. */
    extras: Boolean = true,
    /** Play in a sheet over the list, so an open message never grows past one screen. */
    playerInSheet: Boolean = false,
) {
    var open by remember { mutableStateOf(false) }
    var peek by remember { mutableStateOf(false) }
    val uriHandler = LocalUriHandler.current
    val playback = LocalSongPlayback.current
    val scope = rememberCoroutineScope()
    val playState = playback?.state(song) ?: PlayState.Idle
    val color = vibeColor(song.vibe)

    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .clickable(onClickLabel = if (open) "Show less" else "Show more about this song") { open = !open }
                .padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            WaveView(
                songWave(song),
                colors = listOf(color),
                modifier = Modifier.size(width = 40.dp, height = 26.dp),
                glow = false,
                animate = false,
            )
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                if (label.isNotBlank()) {
                    Text(
                        label,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(song.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    "${song.artist} · ${songMood(song)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            when {
                playback == null -> Unit
                playState is PlayState.Playing -> IconButton(onClick = { playback.stop(song) }) {
                    Icon(Icons.Filled.Close, contentDescription = "Stop ${song.title}", tint = Deep.Honey)
                }
                playState == PlayState.Finding -> Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = Deep.Honey)
                }
                else -> FilledTonalIconButton(onClick = { onPlay?.invoke(); scope.launch { playback.play(song) } }) {
                    Icon(Icons.Filled.PlayArrow, contentDescription = "Play ${song.title}")
                }
            }
        }

        when (playState) {
            is PlayState.Playing -> if (playerInSheet) {
                ModalBottomSheet(onDismissRequest = { playback?.stop(song) }, containerColor = Deep.Night) {
                    Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 24.dp)) {
                        SheetClose { playback?.stop(song) }
                        Text(song.title, style = MaterialTheme.typography.titleLarge)
                        Text(
                            "${song.artist} · ${songMood(song)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(bottom = 10.dp),
                        )
                        InlineYouTubePlayer(
                            playState.videoIds,
                            song.title,
                            onCantPlay = { playback?.cantPlayHere(song) },
                            onRefused = { id, code -> playback?.refused(id, code) },
                        )
                        Text(
                            "Playing from YouTube. Found by AI, so it may not be the exact recording.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 6.dp),
                        )
                    }
                }
            } else {
                // Nothing may be drawn over YouTube's player, so its label sits underneath.
                InlineYouTubePlayer(
                    playState.videoIds,
                    song.title,
                    Modifier.padding(top = 4.dp),
                    onCantPlay = { playback?.cantPlayHere(song) },
                    onRefused = { id, code -> playback?.refused(id, code) },
                )
                Text(
                    "Playing from YouTube. Found by AI, so it may not be the exact recording.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
            is PlayState.Unavailable -> Text(
                playState.message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            else -> Unit
        }

        AnimatedVisibility(open) {
            Column(Modifier.padding(start = 54.dp, top = 4.dp, bottom = 8.dp)) {
                if (song.translation.isNotBlank()) {
                    Text(
                        song.translation,
                        style = SummaryTextStyle.copy(fontSize = 17.sp, lineHeight = 25.sp, fontStyle = FontStyle.Italic),
                    )
                }
                if (extras && song.vibeMix.isNotEmpty()) VibeBar(song, Modifier.padding(top = 12.dp))
                FlowRow(
                    Modifier.fillMaxWidth().padding(top = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    // Opens the Spotify / YouTube Music app if installed, otherwise the browser.
                    OutlinedButton(onClick = { onPlay?.invoke(); runCatching { uriHandler.openUri(song.spotifyUrl) } }) { Text("Spotify") }
                    OutlinedButton(onClick = { onPlay?.invoke(); runCatching { uriHandler.openUri(song.youtubeMusicUrl) } }) { Text("YouTube Music") }
                    if (extras && (song.arc.size >= 2 || song.vibeMix.isNotEmpty())) {
                        TextButton(onClick = { peek = true }) { Text("Peek the waves") }
                    }
                }
                if (onVote != null) SongVote(vote, onVote)
            }
        }
    }
    if (peek) SongWavesSheet(song, onDismiss = { peek = false })
}

/** A song's wave from its own warmth (valence) and intensity (arousal). */
fun songWave(song: SongPick): WaveSpec {
    val intensity = ((song.arousal + 1f) / 2f).coerceIn(0f, 1f)
    val warmth = ((song.valence + 1f) / 2f).coerceIn(0f, 1f)
    return WaveSpec(amplitude = 0.15f + intensity * 0.75f, frequency = 1.4f + intensity * 2.6f, phase = warmth * 3f)
}

/** Thumbs for the taste learner. Tapping the chosen thumb again takes it back. */
@Composable
private fun SongVote(vote: Int?, onVote: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            when (vote) {
                1 -> "Noted. More like this."
                -1 -> "Noted. Less like this."
                else -> "Right for you?"
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f).padding(start = 12.dp),
        )
        IconToggleButton(checked = vote == 1, onCheckedChange = { onVote(true) }) {
            Icon(
                Icons.Filled.ThumbUp,
                contentDescription = "Fits me",
                tint = if (vote == 1) Deep.Honey else Deep.TextDim,
                modifier = Modifier.size(20.dp),
            )
        }
        IconToggleButton(checked = vote == -1, onCheckedChange = { onVote(false) }) {
            // The core icon set has no thumbs down; it is the thumbs up turned over.
            Icon(
                Icons.Filled.ThumbUp,
                contentDescription = "Not for me",
                tint = if (vote == -1) Deep.Rose else Deep.TextDim,
                modifier = Modifier.size(20.dp).rotate(180f),
            )
        }
    }
}

/** A thin bar split by vibe share, with the shares underneath. */
@Composable
private fun VibeBar(song: SongPick, modifier: Modifier = Modifier) {
    val ranked = song.vibesRanked
    if (ranked.isEmpty()) return
    val summary = ranked.joinToString(", ") { (v, share) -> "${vibeWord(v)} ${(share * 100).roundToInt()}%" }
    Column(modifier.semantics { contentDescription = "Vibe mix: $summary" }) {
        Row(
            Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(RoundedCornerShape(3.dp))
        ) {
            ranked.forEach { (v, share) ->
                Box(
                    Modifier
                        .weight(share.coerceAtLeast(0.01f))
                        .height(6.dp)
                        .background(vibeColor(v))
                )
            }
        }
        Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            ranked.forEach { (v, share) ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(vibeColor(v))
                    )
                    Text(
                        " ${vibeWord(v)} ${(share * 100).roundToInt()}%",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SongWavesSheet(song: SongPick, onDismiss: () -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = Deep.Surface,
    ) {
        Column(
            Modifier
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            SheetClose(onDismiss)
            Column {
                Text(song.title, style = MaterialTheme.typography.headlineSmall)
                Text(song.artist, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(10.dp))
                AiBadge(
                    if (song.arcSource == "measured") "Measured from the audio"
                    else "Estimated by AI, not measured from the audio"
                )
            }

            if (song.vibeMix.isNotEmpty()) {
                Column {
                    SectionLabel("Vibe mix")
                    VibeBar(song)
                }
            }

            if (song.arc.size >= 2) {
                Column {
                    SectionLabel("Waves through the song")
                    ArcChart(song)
                    song.peak?.let { p ->
                        Text(
                            "Peaks in the ${p.part}: energy ${signed(p.energy)}, warmth ${signed(p.warmth)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 8.dp),
                        )
                    }
                }
            }

            Column {
                SectionLabel("Where it sits")
                MoodMap(song)
                Text(
                    "Left to right: dark to warm. Bottom to top: still to intense.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }

            if (song.why.isNotBlank()) {
                Column {
                    SectionLabel("How it connects")
                    Text(song.why, style = MaterialTheme.typography.bodyLarge)
                }
            }

            Text(
                "These waves describe the music, not anyone's brain or body. " +
                    "Picked and described by AI. Not advice.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) { Text("Close") }
        }
    }
}

private fun signed(v: Float): String = (if (v >= 0) "+" else "") + "%.1f".format(v)

/** Energy and warmth across the song's sections, on a -1..1 scale. */
@Composable
private fun ArcChart(song: SongPick) {
    val arc = song.arc
    val energyColor = Deep.Honey
    val warmthColor = Deep.Rose
    val desc = arc.joinToString("; ") { "${it.part}: energy ${signed(it.energy)}, warmth ${signed(it.warmth)}" }
    Column {
        Canvas(
            Modifier
                .fillMaxWidth()
                .height(150.dp)
                .semantics { contentDescription = "Song arc. $desc" }
        ) {
            val pad = 8.dp.toPx()
            val w = size.width - 2 * pad
            val h = size.height - 2 * pad
            fun x(i: Int) = pad + w * i / (arc.size - 1).coerceAtLeast(1)
            fun y(v: Float) = pad + h * (1f - (v + 1f) / 2f)
            // Calm midline and the section ticks.
            drawLine(Deep.Line, Offset(pad, y(0f)), Offset(pad + w, y(0f)), strokeWidth = 1.dp.toPx())
            arc.indices.forEach { i ->
                drawLine(Deep.Line.copy(alpha = 0.5f), Offset(x(i), pad), Offset(x(i), pad + h), strokeWidth = 1f)
            }
            fun smooth(values: List<Float>): Path = Path().apply {
                moveTo(x(0), y(values[0]))
                for (i in 1 until values.size) {
                    val cx = (x(i - 1) + x(i)) / 2f
                    cubicTo(cx, y(values[i - 1]), cx, y(values[i]), x(i), y(values[i]))
                }
            }
            val energy = smooth(arc.map { it.energy })
            drawPath(energy, energyColor.copy(alpha = 0.25f), style = Stroke(10.dp.toPx() / 2, cap = StrokeCap.Round))
            drawPath(energy, energyColor, style = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round))
            drawPath(smooth(arc.map { it.warmth }), warmthColor, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round))
            song.peak?.let { p ->
                val i = arc.indexOf(p)
                drawCircle(energyColor, radius = 5.dp.toPx(), center = Offset(x(i), y(p.energy)))
            }
        }
        Row(Modifier.fillMaxWidth()) {
            arc.forEach { p ->
                Text(
                    p.part,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    modifier = Modifier.weight(1f),
                )
            }
        }
        Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Legend("Energy", energyColor)
            Legend("Warmth", warmthColor)
        }
    }
}

@Composable
private fun Legend(text: String, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier
                .width(14.dp)
                .height(3.dp)
                .background(color)
        )
        Text(" $text", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** The valence/arousal plane: warmth left to right, energy bottom to top, with the song's dot. */
@Composable
private fun MoodMap(song: SongPick) {
    val dot = vibeColor(song.vibe)
    Box(
        Modifier
            .fillMaxWidth(0.7f)
            .aspectRatio(1f)
            .semantics {
                contentDescription = "Mood map: warmth ${signed(song.valence)}, energy ${signed(song.arousal)}, " +
                    "closest to ${vibeWord(song.vibe)}"
            }
    ) {
        Canvas(Modifier.matchParentSize()) {
            val s = size.minDimension
            drawRoundRect(Deep.Card, size = size, cornerRadius = androidx.compose.ui.geometry.CornerRadius(16.dp.toPx()))
            drawLine(Deep.Line, Offset(s / 2, 0f), Offset(s / 2, s), strokeWidth = 1f)
            drawLine(Deep.Line, Offset(0f, s / 2), Offset(s, s / 2), strokeWidth = 1f)
            val c = Offset(s * (song.valence + 1f) / 2f, s * (1f - (song.arousal + 1f) / 2f))
            drawCircle(dot.copy(alpha = 0.2f), radius = 18.dp.toPx(), center = c)
            drawCircle(dot, radius = 6.dp.toPx(), center = c)
        }
        // Where each vibe lives on the plane (matches the server's anchors).
        Text("Heat", Modifier.align(Alignment.TopCenter).padding(top = 8.dp), style = MaterialTheme.typography.labelSmall, color = vibeColor("heat"))
        Text("Love", Modifier.align(Alignment.CenterEnd).padding(end = 8.dp), style = MaterialTheme.typography.labelSmall, color = vibeColor("love"))
        Text("Ache", Modifier.align(Alignment.BottomStart).padding(8.dp), style = MaterialTheme.typography.labelSmall, color = vibeColor("ache"))
        Text("Balance", Modifier.align(Alignment.BottomEnd).padding(8.dp), style = MaterialTheme.typography.labelSmall, color = vibeColor("balance"))
    }
}
