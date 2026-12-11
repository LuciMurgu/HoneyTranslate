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
import androidx.compose.material3.AlertDialog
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
import androidx.compose.material3.Switch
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
import com.honeytranslate.core.SongSale
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.delay
import java.io.File

/**
 * "Hear this message as music": one quiet row under the songs. When the server can
 * sing, songs come with words by default (asked once, in a small pop-up); "Change"
 * also offers Instrumental.
 *
 * Nothing is made until the reader taps Create (each track costs money). Vibe and
 * style are pre-filled (the message's own vibe; their last style, or one that fits
 * their era) and sit behind a small "Change" link, so one tap is enough.
 * Hidden when the server has no music provider, or when a safety concern was flagged.
 */
@Composable
fun MadeSongRow(
    entry: HistoryEntry,
    state: UiState,
    viewModel: SummaryViewModel,
    simple: Boolean = !state.extras,
    /** Type and voice shown as chips right in the row (Lucian: "generate by types"). */
    inlineChoices: Boolean = false,
) {
    LaunchedEffect(Unit) { viewModel.loadSongOptions() }
    val options = state.songMaker.options
    if (options?.available != true || !SongMaking.allowed(entry.result)) return

    var vibe by remember(entry.id) { mutableStateOf<String?>(null) }
    var style by remember(entry.id) { mutableStateOf(SongMaking.defaultStyle(state.taste)) }
    // null = the usual (words when the server sings and the reader said OK).
    var words by remember(entry.id) { mutableStateOf<Boolean?>(null) }
    var choosing by remember { mutableStateOf(false) }
    val sings = SongMaking.wantsWords(options, state.songMaker.wordsConsent, words)
    val canChooseWords = options.lyricsAvailable && options.instrumentalAvailable
    val making = state.songMaker.making == entry.id
    val file = entry.madeSong?.let { viewModel.songFile(entry) }
    val error = state.songMaker.error.takeIf { state.songMaker.errorFor == entry.id }
    // A made song is the one thing that plays by itself: once, right when it's ready.
    var wasMaking by remember(entry.id) { mutableStateOf(false) }
    var justMade by remember(entry.id) { mutableStateOf(false) }
    var remaking by remember(entry.id) { mutableStateOf(false) }
    LaunchedEffect(making) {
        if (making) wasMaking = true else if (wasMaking) { wasMaking = false; justMade = true }
    }

    Column(Modifier.fillMaxWidth().padding(top = 4.dp)) {
        val made = entry.madeSong
        if (made != null && file != null && !making && !remaking) {
            MadeSongPlayer(file, made.describe, made.label, made.vibe, made.lyrics, autoPlay = justMade)
            KeepSong(entry, state, viewModel)
            TextButton(
                onClick = {
                    when {
                        inlineChoices -> { remaking = true }
                        simple -> { viewModel.makeSong(entry, vibe, style, words) }
                        else -> { choosing = true }
                    }
                },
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
                            if (sings) "Writing the words and making your song…" else "Making your song…",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        )
                    } else if (simple || inlineChoices) {
                        Text(
                            if (inlineChoices) "AI-made from this message. Plays when it's ready."
                            else if (sings) "AI-made from this message, with words" else "AI-made from this message, instrumental",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        Text(
                            listOfNotNull(
                                SongMaking.vibeLabel(vibe),
                                SongMaking.styleLabel(style),
                                if (canChooseWords) (if (sings) "With words" else "Instrumental") else null,
                                "Change",
                            ).joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable(onClickLabel = "Change vibe, style and words") { choosing = true }
                                .heightIn(min = 32.dp)
                                .padding(vertical = 6.dp),
                        )
                    }
                }
                if (making) {
                    CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 2.dp)
                } else {
                    FilledTonalButton(onClick = { remaking = false; viewModel.makeSong(entry, vibe, style, words) }) { Text("Create") }
                }
            }
            if (inlineChoices && !making) {
                InlineSongChoices(
                    style = style,
                    onStyle = { style = it },
                    sings = if (canChooseWords) sings else null,
                    onSings = { words = it },
                )
            }
            // The simple row's subtitle already says it's AI-made; this line keeps the open message short.
            if (!simple && !inlineChoices) Text(
                if (sings) {
                    "An AI-made song that retells this summary. Its words are an AI interpretation."
                } else {
                    "An AI-made instrumental from this summary's mood. Your messages are not sent for it."
                },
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
            words = if (canChooseWords) sings else null,
            messageWords = if (options.lyricsAvailable) state.songMaker.messageWords else null,
            onMessageWords = viewModel::setMessageWords,
            onDone = { v, s, w ->
                vibe = v
                style = s
                if (w != null) words = w
                choosing = false
                if (entry.madeSong != null) viewModel.makeSong(entry, v, s, w ?: words)
            },
            onDismiss = { choosing = false },
            remake = entry.madeSong != null,
        )
    }

    if (state.songMaker.askMessageWords && choosing) MessageWordsDialog(viewModel)

    if (state.songMaker.askWords?.entryId == entry.id) {
        WordsConsentDialog(
            onYes = { viewModel.answerWords(true) },
            onNo = { viewModel.answerWords(false) },
            onDismiss = viewModel::dismissWords,
            canInstrumental = options.instrumentalAvailable,
        )
    }
}

/**
 * Asked once, just before the first song with words: the summary now reaches a
 * second AI step and the finished words reach the music service.
 */
@Composable
private fun WordsConsentDialog(onYes: () -> Unit, onNo: () -> Unit, onDismiss: () -> Unit, canInstrumental: Boolean) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Sing it with words?") },
        text = {
            Text(
                "The words are written from the summary on this phone, not from the messages: " +
                    "the summary goes to Anthropic's AI to write them, and only the finished words go " +
                    "to Google's Lyria, which sings them. Nothing is kept on our server, and the song " +
                    "stays on this phone. The words are an AI interpretation and may be wrong.",
                style = MaterialTheme.typography.bodyMedium,
            )
        },
        confirmButton = { TextButton(onClick = onYes) { Text("Sing it") } },
        dismissButton = {
            TextButton(onClick = if (canInstrumental) onNo else onDismiss) {
                Text(if (canInstrumental) "No words" else "Not now")
            }
        },
    )
}

/** A small player for the made song: play/pause, progress, and the AI label. */
@Composable
private fun MadeSongPlayer(file: File, describe: String, label: String, vibe: String, lyrics: String?, autoPlay: Boolean = false) {
    var showWords by remember(file) { mutableStateOf(false) }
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
    LaunchedEffect(player) {
        if (autoPlay && player != null) {
            runCatching { player.start() }.onSuccess { playing = true }
        }
    }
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
    if (!lyrics.isNullOrBlank()) {
        TextButton(onClick = { showWords = !showWords }) { Text(if (showWords) "Hide the words" else "Show the words") }
        if (showWords) {
            Text(
                lyrics,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f),
                modifier = Modifier.padding(start = 4.dp, bottom = 4.dp),
            )
        }
    }
    if (player == null) {
        Text("This song can't be played on this phone.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
    }
}

/** Type and voice as chips under "Make a song", so the choice is in plain sight. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun InlineSongChoices(style: String, onStyle: (String) -> Unit, sings: Boolean?, onSings: (Boolean) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(start = 54.dp, bottom = 4.dp)) {
        Text("Type", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            SongMaking.STYLES.forEach { option ->
                FilterChip(
                    selected = style == option,
                    onClick = { onStyle(option) },
                    label = { Text(SongMaking.styleLabel(option)) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = Deep.Honey.copy(alpha = 0.18f),
                        selectedLabelColor = Deep.Honey,
                    ),
                )
            }
        }
        if (sings != null) {
            Text("Voice", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(true to "With words", false to "No words").forEach { (value, label) ->
                    FilterChip(
                        selected = sings == value,
                        onClick = { onSings(value) },
                        label = { Text(label) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = Deep.Honey.copy(alpha = 0.18f),
                            selectedLabelColor = Deep.Honey,
                        ),
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun SongChoices(
    vibe: String?,
    style: String,
    /** null = the choice isn't offered (the server can only do one kind). */
    words: Boolean?,
    /** "Use words from the message"; null = not offered (no singing on this server). */
    messageWords: Boolean?,
    onMessageWords: (Boolean) -> Unit,
    remake: Boolean,
    onDone: (String?, String, Boolean?) -> Unit,
    onDismiss: () -> Unit,
) {
    var v by remember { mutableStateOf(vibe) }
    var s by remember { mutableStateOf(style) }
    var w by remember { mutableStateOf(words) }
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
            if (w != null) {
                SectionLabel("Words", Modifier.padding(top = 16.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = w == true, onClick = { w = true }, label = { Text("With words") })
                    FilterChip(selected = w == false, onClick = { w = false }, label = { Text("Instrumental") })
                }
            }
            if (messageWords != null && w != false) {
                Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Use words from the message", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            "Off: songs retell the summary in the AI's words. On: a phrase or two of theirs, for personal use.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(checked = messageWords, onCheckedChange = onMessageWords)
                }
            }
            Text(
                "The music starts in the message's mood and ends where you like to land.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 16.dp),
            )
            Button(onClick = { onDone(v, s, w) }, modifier = Modifier.fillMaxWidth().padding(top = 16.dp)) {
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

/**
 * "Keep this song": listening in the app is free; keeping the file costs one Play
 * purchase. One quiet line under the player, a short sheet that says what you get,
 * then Google Play's own purchase sheet. After that: "Saved to Music · Share".
 */
@Composable
private fun KeepSong(entry: HistoryEntry, state: UiState, viewModel: SummaryViewModel) {
    LaunchedEffect(Unit) { viewModel.loadSale() }
    val made = entry.madeSong ?: return
    val sale = state.sale
    val context = LocalContext.current
    val saved = made.savedUri
    if (saved != null) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "Saved to your Music folder",
                style = MaterialTheme.typography.bodySmall,
                color = Deep.Calm,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = {
                viewModel.shareSong(entry)?.let { runCatching { context.startActivity(it) } }
            }) { Text("Share") }
        }
        return
    }
    val price = sale.price ?: return
    if (!SongSale.canSell(made, state.songMaker.options)) return
    val busy = sale.busy == entry.id
    Row(verticalAlignment = Alignment.CenterVertically) {
        TextButton(enabled = sale.busy == null, onClick = { viewModel.askKeep(entry) }) {
            Text(if (busy) "Saving…" else "Keep this song · $price" + if (sale.test) " (test, no charge)" else "")
        }
        if (busy) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
    }
    sale.message?.takeIf { sale.messageFor == entry.id }?.let {
        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (sale.confirm == entry.id) {
        AlertDialog(
            onDismissRequest = viewModel::closeKeep,
            title = { Text("Keep this song") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Saves it to your phone's Music folder as an MP3, yours to keep and share after " +
                            "the summary is gone. Listening here stays free.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    if (made.personalUse) {
                        Text(
                            "It uses words from the message, so it's for your personal use only. " +
                                "Anyone you share it with will hear them.",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    } else if (!made.lyrics.isNullOrBlank()) {
                        Text(
                            "Its words retell the summary in the AI's own words.",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                    Text(
                        "It's AI-made, and the file says so.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { context.findActivity()?.let { viewModel.buyKeep(it, entry) } }) {
                    Text(if (sale.test) "Keep it (test)" else "Buy · $price")
                }
            },
            dismissButton = { TextButton(onClick = viewModel::closeKeep) { Text("Not now") } },
        )
    }
}

private fun android.content.Context.findActivity(): android.app.Activity? {
    var c: android.content.Context? = this
    while (c is android.content.ContextWrapper) {
        if (c is android.app.Activity) return c
        c = c.baseContext
    }
    return null
}

/**
 * The just-in-time agreement for "Use words from the message": the reader's own
 * choice, personal use only, and exactly what is kept and sent.
 */
@Composable
fun MessageWordsDialog(viewModel: SummaryViewModel) {
    AlertDialog(
        onDismissRequest = { viewModel.agreeMessageWords(false) },
        title = { Text("Use words from the message?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "Songs can include a phrase or two the sender actually wrote. This is your choice, " +
                        "and songs made this way are for your personal use only.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    "From your next summaries, the AI keeps up to two short phrases (no names or numbers) " +
                        "with each summary on this phone, for its 7 days. When you make a song they go to " +
                        "Anthropic's AI to write the words, and the words go to Google's Lyria to sing them. " +
                        "Nothing is kept on our server. Turning this off deletes the kept phrases.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = { TextButton(onClick = { viewModel.agreeMessageWords(true) }) { Text("I agree") } },
        dismissButton = { TextButton(onClick = { viewModel.agreeMessageWords(false) }) { Text("Not now") } },
    )
}
