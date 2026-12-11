package com.honeytranslate.app.ui

import android.content.ClipboardManager
import android.content.Context
import android.text.format.DateUtils
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.honeytranslate.app.Screen
import com.honeytranslate.app.SummaryViewModel
import com.honeytranslate.app.UiState
import com.honeytranslate.core.HistoryEntry
import com.honeytranslate.core.SongMaking
import com.honeytranslate.core.SummaryResult

/**
 * Home is only the list of synced messages: each one's vibe, wave and a short gist.
 * Before reading, a row offers two things in place, in a sheet: known songs that say
 * what the message says, and a song made from it. Tapping the row opens the message.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(state: UiState, viewModel: SummaryViewModel) {
    val context = LocalContext.current
    var menu by remember { mutableStateOf(false) }
    var listenTo by remember { mutableStateOf<String?>(null) }
    var makeFor by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { viewModel.loadSongOptions() }
    val canMake = state.songMaker.options?.available == true
    val connected = state.autoEnabled && state.notificationAccess

    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            TopAppBar(
                title = { Text("Messages", style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() }) },
                actions = {
                    IconButton(onClick = { menu = true }) {
                        Icon(Icons.Filled.MoreVert, contentDescription = "More", tint = Deep.TextDim)
                    }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(
                            text = { Text("Paste a message") },
                            onClick = { menu = false; viewModel.openPaste(readClipboard(context)) },
                        )
                        DropdownMenuItem(
                            text = { Text("Settings") },
                            onClick = { menu = false; viewModel.navigate(Screen.Settings) },
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
            )
        },
    ) { padding ->
        if (state.history.isEmpty()) {
            EmptyHome(connected, Modifier.padding(padding), viewModel)
            return@Scaffold
        }
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 20.dp,
                end = 20.dp,
                top = padding.calculateTopPadding(),
                bottom = padding.calculateBottomPadding() + 24.dp,
            ),
        ) {
            item {
                if (!connected) ConnectHint { viewModel.navigate(Screen.Settings) }
                // Once they've had a couple of summaries and caught their breath, offer the extras once.
                if (!state.improveInviteDone && state.history.size >= 2) ImproveInvite(viewModel)
            }
            items(state.history, key = { it.id }) { entry ->
                MessageRow(
                    entry,
                    canMake = canMake,
                    onOpen = { viewModel.navigate(Screen.Result(entry.id)) },
                    onListen = { listenTo = entry.id },
                    onMake = { makeFor = entry.id },
                )
                HorizontalDivider(color = Deep.Line)
            }
            item {
                Text(
                    "Only AI summaries are kept, on this phone, for 7 days. Never the messages themselves.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 16.dp),
                )
            }
        }
    }

    state.history.firstOrNull { it.id == listenTo }?.let { entry ->
        RowSheet(onDismiss = { listenTo = null }) {
            val playback = remember(entry.id) { SongPlayback(viewModel::findVideo) }
            SheetHeader("Songs that say it", entry)
            CompositionLocalProvider(LocalSongPlayback provides playback) {
                KnownSongs(entry, state, viewModel)
            }
            entry.result.music?.note?.takeIf { it.isNotBlank() }?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp))
            }
            OpenMessage { listenTo = null; viewModel.navigate(Screen.Result(entry.id)) }
        }
    }
    state.history.firstOrNull { it.id == makeFor }?.let { entry ->
        RowSheet(onDismiss = { makeFor = null }) {
            SheetHeader("A song made from this message", entry)
            LaunchedEffect(entry.id) { viewModel.makeSongNow(entry) }
            MadeSongRow(entry, state, viewModel)
            Text(
                "An instrumental the AI makes from the message's wave. It never hears the message itself.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 8.dp),
            )
            OpenMessage { makeFor = null; viewModel.navigate(Screen.Result(entry.id)) }
        }
    }
}

/** The vibe a message carries: its mirror song's vibe, or a reading of its main feeling. */
internal fun messageVibe(r: SummaryResult): String {
    r.music?.messageSong?.vibe?.let { return it }
    val words = (listOf(r.emotionalState.primary) + r.emotionalState.secondary).joinToString(" ").lowercase()
    return when {
        listOf("love", "affection", "tender", "grat", "hope", "warm").any { it in words } -> "love"
        listOf("ang", "frust", "furi", "rage", "irrit", "resent").any { it in words } || r.intensity >= 7 -> "heat"
        listOf("sad", "hurt", "lonel", "grief", "disappoint", "long", "fear", "anx", "reject").any { it in words } -> "ache"
        else -> "balance"
    }
}

/** First sentence of the summary: the gist at a glance. */
private fun gist(summary: String): String {
    val end = Regex("""(?<=[.!?])\s""").find(summary)?.range?.first
    return if (end != null && end in 40..200) summary.substring(0, end) else summary
}

@Composable
private fun MessageRow(
    entry: HistoryEntry,
    canMake: Boolean,
    onOpen: () -> Unit,
    onListen: () -> Unit,
    onMake: () -> Unit,
) {
    val r = entry.result
    val vibe = messageVibe(r)
    val color = vibeColor(vibe)
    val hasSongs = r.music?.hasKnownSongs == true
    val made = canMake && SongMaking.allowed(r)
    Column(Modifier.fillMaxWidth().padding(vertical = 12.dp)) {
        Row(
            Modifier
                .fillMaxWidth()
                .clip(MaterialTheme.shapes.medium)
                .clickable(onClickLabel = "Read the summary", onClick = onOpen)
                .padding(vertical = 4.dp),
            verticalAlignment = Alignment.Top,
        ) {
            WaveView(
                WaveSpec.fromIntensity(r.intensity),
                colors = listOf(color),
                modifier = Modifier.padding(top = 4.dp).size(width = 52.dp, height = 30.dp),
                glow = false,
                animate = false,
                description = "${vibeWord(vibe)}, intensity ${r.intensity} of 10",
            )
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(
                        entry.senderName ?: "Pasted messages",
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    Text(
                        DateUtils.getRelativeTimeSpanString(entry.createdAt).toString(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 8.dp),
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 2.dp)) {
                    Spacer(Modifier.size(8.dp).clip(CircleShape).background(color))
                    Text(
                        "${vibeWord(vibe)} · ${r.intensity.coerceIn(0, 10)}/10",
                        style = MaterialTheme.typography.labelMedium,
                        color = color,
                        modifier = Modifier.padding(start = 6.dp),
                    )
                }
                Text(
                    gist(r.summary),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.82f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
        if (hasSongs || made) {
            Row(
                Modifier.padding(start = 66.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (hasSongs) {
                    AssistChip(
                        onClick = onListen,
                        label = { Text("Listen") },
                        leadingIcon = { Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp)) },
                        colors = AssistChipDefaults.assistChipColors(leadingIconContentColor = Deep.Honey),
                    )
                }
                if (made) {
                    AssistChip(
                        onClick = onMake,
                        label = { Text(if (entry.madeSong != null) "Its song" else "Make a song") },
                    )
                }
            }
        }
    }
}

@Composable
private fun EmptyHome(connected: Boolean, modifier: Modifier, viewModel: SummaryViewModel) {
    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        WaveView(
            WaveSpec(amplitude = 0.35f, frequency = 2.4f),
            colors = listOf(Deep.Honey, Deep.Mind, Deep.Calm),
            modifier = Modifier.fillMaxWidth().height(110.dp),
        )
        Text(
            if (connected) "All quiet" else "No messages yet",
            style = MaterialTheme.typography.headlineSmall,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 12.dp).semantics { heading() },
        )
        Text(
            if (connected) "When someone sends you a long message, its gist and vibe will wait for you here."
            else "Connect WhatsApp and long messages will wait for you here, with their gist and vibe.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 8.dp, bottom = 20.dp),
        )
        if (connected) {
            TextButton(onClick = { viewModel.trySample() }) { Text("See an example") }
        } else {
            Button(onClick = { viewModel.navigate(Screen.Settings) }) { Text("Connect WhatsApp") }
            TextButton(onClick = { viewModel.trySample() }) { Text("See an example") }
        }
    }
}

@Composable
private fun ConnectHint(onClick: () -> Unit) {
    DeepCard(
        modifier = Modifier.padding(bottom = 8.dp).clickable(onClick = onClick),
        padding = PaddingValues(horizontal = 18.dp, vertical = 14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("New messages aren't syncing", style = MaterialTheme.typography.titleSmall)
                Text(
                    "Connect WhatsApp to see them here",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = Deep.TextDim)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RowSheet(onDismiss: () -> Unit, content: @Composable () -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = Deep.Night,
    ) {
        Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 16.dp).navigationBarsPadding()) {
            content()
        }
    }
}

@Composable
private fun SheetHeader(title: String, entry: HistoryEntry) {
    Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
    Text(
        "${entry.senderName ?: "Pasted messages"} · ${vibeWord(messageVibe(entry.result))}",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 2.dp, bottom = 10.dp),
    )
}

@Composable
private fun OpenMessage(onClick: () -> Unit) {
    TextButton(onClick = onClick, modifier = Modifier.padding(top = 4.dp)) { Text("Read the message summary") }
}

/** Text on the clipboard, if any. Android only lets the app read it while it is in front. */
private fun readClipboard(context: Context): String? {
    val cm = context.getSystemService(ClipboardManager::class.java) ?: return null
    val clip = cm.primaryClip ?: return null
    if (clip.itemCount == 0) return null
    return clip.getItemAt(0).coerceToText(context)?.toString()?.takeIf { it.isNotBlank() }
}
