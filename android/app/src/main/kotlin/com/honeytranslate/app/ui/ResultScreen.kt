package com.honeytranslate.app.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.honeytranslate.app.ReportStatus
import com.honeytranslate.app.SummaryViewModel
import com.honeytranslate.app.UiState
import com.honeytranslate.core.HistoryEntry
import com.honeytranslate.core.MusicPicks
import com.honeytranslate.core.SongPick
import com.honeytranslate.core.SummaryResult
import com.honeytranslate.core.shownDisclaimer

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ResultScreen(state: UiState, entryId: String, viewModel: SummaryViewModel) {
    val entry = state.history.firstOrNull { it.id == entryId }
    var menu by remember { mutableStateOf(false) }
    var reporting by remember { mutableStateOf(false) }

    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        entry?.let { titleFor(it) } ?: "Summary",
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                navigationIcon = {
                    IconButton(onClick = { viewModel.back() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    if (entry != null) {
                        IconButton(onClick = { menu = true }) {
                            Icon(Icons.Filled.MoreVert, contentDescription = "More")
                        }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            DropdownMenuItem(
                                text = { Text("Delete this summary") },
                                onClick = { menu = false; viewModel.deleteEntry(entry.id) },
                            )
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
            )
        },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (entry == null) {
                Text(
                    "This summary is no longer available. Summaries are deleted after 7 days.",
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 24.dp),
                )
                return@Column
            }
            val r = entry.result
            AiBadge()
            r.safetyNote?.let { SafetyCard(it) }
            WaveCard(r)
            DeepCard {
                SectionLabel("In short")
                Text(r.summary, style = SummaryTextStyle)
            }
            KeyPointsCard(r, entry.senderName)
            r.music?.let { MusicCard(it, r.intensity) }
            Text(
                r.shownDisclaimer,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
            val context = LocalContext.current
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = {
                    val text = r.summary + "\n\n" + r.shownDisclaimer
                    context.getSystemService(ClipboardManager::class.java)
                        ?.setPrimaryClip(ClipData.newPlainText("AI summary", text))
                    Toast.makeText(context, "Summary copied", Toast.LENGTH_SHORT).show()
                }) { Text("Copy") }
                OutlinedButton(onClick = { viewModel.resetReport(); reporting = true }) { Text("Report this summary") }
            }
            if (state.report == ReportStatus.Sent) {
                Text("Thanks. Your report was sent.", style = MaterialTheme.typography.bodySmall, color = Deep.Calm)
            }
            Spacer(Modifier.height(24.dp))
        }
    }

    if (reporting && entry != null) {
        ReportDialog(
            status = state.report,
            onSend = { reason, note -> viewModel.report(entry, reason, note) },
            onDismiss = { reporting = false },
        )
    }
    LaunchedEffect(state.report) { if (state.report == ReportStatus.Sent) reporting = false }
}

private fun titleFor(entry: HistoryEntry): String {
    val who = entry.senderName?.let { "From $it" } ?: "Pasted messages"
    return if (entry.messageCount > 0) "$who · ${entry.messageCount} messages" else who
}

@Composable
private fun SafetyCard(note: String) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(MaterialTheme.colorScheme.errorContainer)
            .padding(18.dp)
    ) {
        Text(note, color = MaterialTheme.colorScheme.onErrorContainer, style = MaterialTheme.typography.bodyLarge)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WaveCard(r: SummaryResult) {
    val intensity = r.intensity.coerceIn(0, 10)
    var why by remember { mutableStateOf(false) }
    DeepCard(padding = PaddingValues(vertical = 20.dp)) {
        SectionLabel("The message wave", Modifier.padding(horizontal = 20.dp))
        WaveView(
            WaveSpec.fromIntensity(intensity),
            colors = listOf(Deep.Honey, Deep.Rose, Deep.Mind),
            modifier = Modifier.fillMaxWidth().height(120.dp),
            description = "Intensity $intensity of 10, ${intensityWord(intensity)}",
        )
        Row(Modifier.padding(horizontal = 20.dp), verticalAlignment = Alignment.Bottom) {
            Text("$intensity", style = MaterialTheme.typography.displaySmall, color = intensityColor(intensity))
            Text(
                " / 10",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 8.dp),
            )
            Spacer(Modifier.width(12.dp))
            Text(intensityWord(intensity), style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(bottom = 4.dp))
        }
        val emotions = listOf(r.emotionalState.primary) + r.emotionalState.secondary
        FlowRow(
            Modifier.padding(start = 20.dp, end = 20.dp, top = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            emotions.filter { it.isNotBlank() }.forEachIndexed { i, e -> Chip(e, EmotionColors[i % EmotionColors.size]) }
        }
        Text(
            r.emotionalState.description,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 14.dp),
        )
        if (r.intensityReason.isNotBlank()) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable { why = !why }
                    .padding(horizontal = 20.dp)
                    .padding(top = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Why a $intensity?", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                Icon(
                    if (why) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
                    contentDescription = if (why) "Hide reason" else "Show reason",
                    tint = Deep.TextDim,
                )
            }
            AnimatedVisibility(why) {
                Text(
                    r.intensityReason,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 8.dp),
                )
            }
        }
    }
}

@Composable
private fun KeyPointsCard(r: SummaryResult, senderName: String?) {
    if (r.keyPoints.isEmpty()) return
    DeepCard {
        SectionLabel(if (senderName != null) "What $senderName said" else "Key points")
        r.keyPoints.forEach { point ->
            Row(Modifier.padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Spacer(
                    Modifier
                        .padding(top = 9.dp)
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(Deep.Honey)
                )
                Text(point, style = MaterialTheme.typography.bodyLarge)
            }
        }
    }
}

@Composable
private fun MusicCard(music: MusicPicks, intensity: Int) {
    if (music.messageSong == null && music.afterSong == null) return
    DeepCard {
        SectionLabel("Music for this moment")
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            // Song waves are drawn from the message intensity for now; real song analysis later.
            music.messageSong?.let { SongCard("Meets the wave", it, WaveSpec.fromIntensity(intensity - 1), Deep.Rose) }
            music.afterSong?.let { SongCard("Settles it afterwards", it, WaveSpec.fromIntensity(2), Deep.Calm) }
        }
        if (music.note.isNotBlank()) {
            Text(
                music.note,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 12.dp),
            )
        }
    }
}

@Composable
private fun SongCard(label: String, song: SongPick, wave: WaveSpec, color: Color) {
    val uriHandler = LocalUriHandler.current
    val shape = RoundedCornerShape(18.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Color(0xFF0E1428))
            .padding(14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(song.title, style = MaterialTheme.typography.titleMedium)
                val year = song.year?.let { " · $it" } ?: ""
                Text("${song.artist}$year", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            WaveView(wave, listOf(color, Deep.Mind), Modifier.size(width = 100.dp, height = 40.dp), animate = false)
        }
        if (song.why.isNotBlank()) {
            Text(
                song.why,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 6.dp),
            )
        }
        Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            // Opens the Spotify / YouTube Music app if installed, otherwise the browser.
            OutlinedButton(onClick = { runCatching { uriHandler.openUri(song.spotifyUrl) } }) { Text("▶ Spotify") }
            OutlinedButton(onClick = { runCatching { uriHandler.openUri(song.youtubeMusicUrl) } }) { Text("▶ YouTube Music") }
        }
    }
}

private val reportReasons = listOf(
    "inaccurate" to "It's wrong or misleading",
    "advice" to "It tells me what to do",
    "harmful" to "It's offensive or harmful",
    "other" to "Something else",
)

@Composable
private fun ReportDialog(status: ReportStatus, onSend: (String, String) -> Unit, onDismiss: () -> Unit) {
    var reason by remember { mutableStateOf("inaccurate") }
    var note by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Report this summary") },
        text = {
            Column {
                Text(
                    "This sends the summary you see (not your messages) so we can improve it.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(8.dp))
                reportReasons.forEach { (key, label) ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .selectable(selected = reason == key, onClick = { reason = key }, role = Role.RadioButton),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = reason == key, onClick = null)
                        Spacer(Modifier.width(8.dp))
                        Text(label)
                    }
                }
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it.take(500) },
                    label = { Text("Anything to add? (optional)") },
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                )
                if (status is ReportStatus.Failed) {
                    Text(status.message, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            TextButton(enabled = status != ReportStatus.Sending, onClick = { onSend(reason, note) }) {
                Text(if (status == ReportStatus.Sending) "Sending…" else "Send report")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
