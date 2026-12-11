package com.honeytranslate.app.ui

import android.media.AudioAttributes
import android.media.MediaPlayer
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.material3.LocalContentColor
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.honeytranslate.app.SummaryViewModel
import com.honeytranslate.app.UiState
import com.honeytranslate.core.HistoryEntry
import com.honeytranslate.core.SongMaking
import kotlinx.coroutines.delay
import java.io.File

/**
 * "Hear this message as music": one quiet row under the songs.
 *
 * Nothing is made until the reader taps Create (each track costs money). Vibe and
 * style are pre-filled (the message's own vibe; their last style, or one that fits
 * their era) and sit behind a small "Change" link, so one tap is enough.
 * Hidden when the server has no music provider, or when a safety concern was flagged.
 */
@Composable
fun MadeSongRow(entry: HistoryEntry, state: UiState, viewModel: SummaryViewModel, simple: Boolean = !state.extras) {
    LaunchedEffect(Unit) { viewModel.loadSongOptions() }
    val options = state.songMaker.options
    if (options?.available != true || !SongMaking.allowed(entry.result)) return

    var vibe by remember(entry.id) { mutableStateOf<String?>(null) }
    var style by remember(entry.id) { mutableStateOf(SongMaking.defaultStyle(state.taste)) }
    var choosing by remember { mutableStateOf(false) }
    val making = state.songMaker.making == entry.id
    val file = entry.madeSong?.let { viewModel.songFile(entry) }
    val error = state.songMaker.error.takeIf { state.songMaker.errorFor == entry.id }

    Column(Modifier.fillMaxWidth().padding(top = 4.dp)) {
        val made = entry.madeSong
        if (made != null && file != null && !making) {
            MadeSongPlayer(file, made.describe, made.label, made.vibe)
            TextButton(
                onClick = { if (simple) viewModel.makeSong(entry, vibe, style) else choosing = true },
                enabled = state.songMaker.making == null,
            ) {
                Text("Make another", color = Deep.TextDim)
            }
        } else {
            Row(
                Modifier.fillMaxWidth().padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                WaveView(
                    WaveSpec.fromIntensity(entry.result.intensity),
                    colors = listOf(Deep.Honey),
                    modifier = Modifier.size(width = 40.dp, height = 26.dp),
                    glow = false,
                    animate = making,
                )
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text("Make a song", style = MaterialTheme.typography.titleMedium)
                    if (making) {
                        Text(
                            "Making your song…",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        )
                    } else if (simple) {
                        Text(
                            "From this message",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        Text(
                            "${SongMaking.vibeLabel(vibe)} · ${SongMaking.styleLabel(style)} · Change",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable(onClickLabel = "Change vibe and style") { choosing = true }
                                .heightIn(min = 32.dp)
                                .padding(vertical = 6.dp),
                        )
                    }
                }
                if (making) {
                    CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 2.dp)
                } else {
                    FilledTonalButton(onClick = { viewModel.makeSong(entry, vibe, style) }) { Text("Create") }
                }
            }
            Text(
                "An AI-made instrumental from this summary's mood. Your messages are not sent for it.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        error?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 4.dp))
        }
    }

    if (choosing) {
        SongChoices(
            vibe = vibe,
            style = style,
            onDone = { v, s ->
                vibe = v
                style = s
                choosing = false
                if (entry.madeSong != null) viewModel.makeSong(entry, v, s)
            },
            onDismiss = { choosing = false },
            remake = entry.madeSong != null,
        )
    }
}

/** A small player for the made song: play/pause, progress, and the AI label. */
@Composable
private fun MadeSongPlayer(file: File, describe: String, label: String, vibe: String) {
    var playing by remember(file) { mutableStateOf(false) }
    var progress by remember(file) { mutableFloatStateOf(0f) }
    val player = remember(file, file.lastModified()) {
        runCatching {
            MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                )
                setDataSource(file.path)
                prepare()
                setOnCompletionListener { playing = false; progress = 0f }
            }
        }.getOrNull()
    }
    DisposableEffect(player) { onDispose { player?.release() } }
    LaunchedEffect(player, playing) {
        while (playing && player != null) {
            progress = runCatching { player.currentPosition.toFloat() / player.duration.coerceAtLeast(1) }.getOrDefault(0f)
            delay(300)
        }
    }

    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        FilledTonalIconButton(
            enabled = player != null,
            onClick = {
                val p = player ?: return@FilledTonalIconButton
                if (playing) p.pause() else p.start()
                playing = !playing
            },
        ) {
            if (playing) {
                PauseGlyph(Modifier.semantics { contentDescription = "Pause the song" })
            } else {
                Icon(Icons.Filled.PlayArrow, contentDescription = "Play the song")
            }
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(
                "This message as music",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(describe, style = MaterialTheme.typography.titleMedium, maxLines = 1)
            LinearProgressIndicator(
                progress = { progress },
                color = vibeColor(vibe),
                trackColor = Deep.Line,
                modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
            )
        }
    }
    Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    if (player == null) {
        Text("This song can't be played on this phone.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun SongChoices(
    vibe: String?,
    style: String,
    remake: Boolean,
    onDone: (String?, String) -> Unit,
    onDismiss: () -> Unit,
) {
    var v by remember { mutableStateOf(vibe) }
    var s by remember { mutableStateOf(style) }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.padding(horizontal = 24.dp).padding(bottom = 32.dp)) {
            SectionLabel("Vibe")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                SongMaking.VIBES.forEach { option ->
                    FilterChip(
                        selected = v == option,
                        onClick = { v = option },
                        label = { Text(SongMaking.vibeLabel(option)) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = (option?.let { vibeColor(it) } ?: Deep.Honey).copy(alpha = 0.25f),
                        ),
                    )
                }
            }
            SectionLabel("Style", Modifier.padding(top = 16.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                SongMaking.STYLES.forEach { option ->
                    FilterChip(selected = s == option, onClick = { s = option }, label = { Text(SongMaking.styleLabel(option)) })
                }
            }
            Text(
                "The music starts in the message's mood and ends where you like to land.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 16.dp),
            )
            Button(onClick = { onDone(v, s) }, modifier = Modifier.fillMaxWidth().padding(top = 16.dp)) {
                Text(if (remake) "Create" else "Done")
            }
        }
    }
}

/** Two rounded bars (the core icon set has no pause icon). */
@Composable
private fun PauseGlyph(modifier: Modifier = Modifier) {
    val color = LocalContentColor.current
    Canvas(modifier.size(24.dp)) {
        val barW = size.width * 0.2f
        val barH = size.height * 0.6f
        val top = (size.height - barH) / 2
        val r = CornerRadius(barW / 3)
        drawRoundRect(color, Offset(size.width * 0.25f, top), Size(barW, barH), r)
        drawRoundRect(color, Offset(size.width * 0.55f, top), Size(barW, barH), r)
    }
}
