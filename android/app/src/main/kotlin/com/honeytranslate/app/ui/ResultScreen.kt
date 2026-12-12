package com.honeytranslate.app.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.heading
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.material3.ModalBottomSheet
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.honeytranslate.app.ReportStatus
import com.honeytranslate.app.SummaryViewModel
import com.honeytranslate.app.UiState
import com.honeytranslate.core.HistoryEntry
import com.honeytranslate.core.TasteLearner.AFTER
import com.honeytranslate.core.SummaryResult
import com.honeytranslate.core.shownDisclaimer

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ResultScreen(state: UiState, entryId: String, viewModel: SummaryViewModel, focus: String? = null) {
    val entry = state.history.firstOrNull { it.id == entryId }
    val context = LocalContext.current
    var menu by remember { mutableStateOf(false) }
    var reporting by remember { mutableStateOf(false) }
    // One player per result screen; it stops when the screen closes.
    val playback = remember(entryId) { SongPlayback(viewModel::findVideo, viewModel::reportRefusedVideo) }

    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        entry?.title ?: "Pasted messages",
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
                            Icon(Icons.Filled.MoreVert, contentDescription = "More options")
                        }
                        // Everything secondary lives here, so the screen itself stays quiet.
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            DropdownMenuItem(text = { Text("Copy summary") }, onClick = {
                                menu = false
                                val r = entry.result
                                context.getSystemService(ClipboardManager::class.java)
                                    ?.setPrimaryClip(ClipData.newPlainText("AI summary", r.summary + "\n\n" + r.shownDisclaimer))
                                Toast.makeText(context, "Summary copied", Toast.LENGTH_SHORT).show()
                            })
                            DropdownMenuItem(text = { Text("Report this summary") }, onClick = {
                                menu = false
                                viewModel.resetReport()
                                reporting = true
                            })
                            DropdownMenuItem(
                                text = { Text("Delete") },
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
                .padding(horizontal = 24.dp),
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
            val music: @Composable (autoPlay: Boolean) -> Unit = { autoPlay ->
                r.music?.let { music ->
                    if (music.hasKnownSongs || music.afterSong != null) {
                        CompositionLocalProvider(LocalSongPlayback provides playback) {
                            if (music.hasKnownSongs) {
                                SectionLabel("Songs that say it", Modifier.padding(top = 8.dp, bottom = 4.dp))
                                KnownSongs(entry, state, viewModel, autoPlayFirst = autoPlay)
                            }
                            music.afterSong?.let { LearningSongRow("To sit with afterwards", it, AFTER, entry.id, state, viewModel) }
                        }
                        if (music.note.isNotBlank()) {
                            Text(
                                music.note,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = 4.dp),
                            )
                        }
                    }
                }
            }
            r.safetyNote?.let { SafetyCard(it) }
            // Picked on Home "before reading": the chosen music comes first, the words after.
            when (focus) {
                "known" -> {
                    music(true)
                    HorizontalDivider(color = Deep.Line, modifier = Modifier.padding(top = 12.dp, bottom = 8.dp))
                }
                "song" -> {
                    MadeSongRow(entry, state, viewModel)
                    LaunchedEffect(entry.id) { viewModel.makeSongNow(entry) }
                    HorizontalDivider(color = Deep.Line, modifier = Modifier.padding(top = 12.dp, bottom = 8.dp))
                }
            }
            MessageWave(r)
            Text(
                feelingLine(r, entry.mine),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(top = 20.dp).semantics { heading() },
            )
            Text(
                r.summary,
                style = SummaryTextStyle,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.88f),
                modifier = Modifier.padding(top = 12.dp),
            )
            // The one AI label on the screen, right under what the AI wrote.
            Text(
                r.shownDisclaimer,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 16.dp),
            )
            if (focus != "known" && r.music != null) {
                HorizontalDivider(color = Deep.Line, modifier = Modifier.padding(top = 20.dp, bottom = 8.dp))
                music(false)
            }
            // "Hear this message as music": tap to create, hidden without a music provider.
            if (focus != "song") MadeSongRow(entry, state, viewModel)
            // Optional "How did this land?" question; it stays out of the way once answered.
            CheckInCard(entry, state, viewModel)
            Details(r, entry.senderName, mine = entry.mine)
            if (state.report == ReportStatus.Sent) {
                Text(
                    "Thanks. Your report was sent.",
                    style = MaterialTheme.typography.bodySmall,
                    color = Deep.Calm,
                    modifier = Modifier.padding(top = 12.dp),
                )
            }
            Spacer(Modifier.height(32.dp))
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

/** A song row wired to the on-device taste learner (thumbs and plays). */
@Composable
private fun TasteInvite(viewModel: SummaryViewModel) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(top = 12.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(Deep.Honey.copy(alpha = 0.08f))
            .padding(start = 16.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            "Want songs that fit you? Three quick questions.",
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f),
        )
        TextButton(onClick = viewModel::skipTaste) { Text("Not now", color = Deep.TextDim) }
        TextButton(onClick = viewModel::openTaste) { Text("Start") }
    }
}

/** One humble line: what they may be feeling, never what they "are". */
internal fun feelingLine(r: SummaryResult, mine: Boolean = false): String {
    val feelings = (listOf(r.emotionalState.primary) + r.emotionalState.secondary)
        .map { it.trim().lowercase() }
        .filter { it.isNotBlank() }
        .distinct()
        .take(2)
    // The feeling words come in the message's language, so the sentence around them must too.
    val lang = r.language.lowercase()
    if (mine) return when {
        lang.startsWith("ro") -> when (feelings.size) {
            0 -> "Mesajul tău are multă emoție în el."
            1 -> "Mesajul tău poate suna ${feelings[0]}."
            else -> "Mesajul tău poate suna ${feelings[0]} și ${feelings[1]}."
        }
        !lang.startsWith("en") && feelings.isNotEmpty() ->
            feelings.joinToString(" · ").replaceFirstChar { it.uppercase() }
        else -> when (feelings.size) {
            0 -> "Your message has feeling in it."
            1 -> "You may come across as ${feelings[0]}."
            else -> "You may come across as ${feelings[0]} and ${feelings[1]}."
        }
    }
    return when {
        lang.startsWith("ro") -> when (feelings.size) {
            0 -> "Un mesaj cu multă emoție în el."
            1 -> "S-ar putea să se simtă ${feelings[0]}."
            else -> "S-ar putea să se simtă ${feelings[0]} și ${feelings[1]}."
        }
        !lang.startsWith("en") && feelings.isNotEmpty() ->
            feelings.joinToString(" · ").replaceFirstChar { it.uppercase() }
        else -> when (feelings.size) {
            0 -> "A message with feeling in it."
            1 -> "They may be feeling ${feelings[0]}."
            else -> "They may be feeling ${feelings[0]} and ${feelings[1]}."
        }
    }
}

@Composable
internal fun SafetyCard(note: String) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(bottom = 12.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(MaterialTheme.colorScheme.errorContainer)
            .padding(18.dp)
    ) {
        Text(note, color = MaterialTheme.colorScheme.onErrorContainer, style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
private fun MessageWave(r: SummaryResult) {
    val intensity = r.intensity.coerceIn(0, 10)
    WaveView(
        WaveSpec.fromIntensity(intensity),
        colors = listOf(intensityColor(intensity), Deep.Mind),
        modifier = Modifier.fillMaxWidth().height(110.dp),
        description = "Intensity $intensity of 10, ${intensityWord(intensity)}",
    )
    Row(verticalAlignment = Alignment.Bottom, modifier = Modifier.semantics(mergeDescendants = true) {}) {
        Text("$intensity", style = MaterialTheme.typography.displaySmall, color = intensityColor(intensity))
        Text(
            " / 10 · ${intensityWord(intensity)}",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(bottom = 8.dp),
        )
    }
}

/** Key points, feelings and the reason for the score, folded away until asked for. */
@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
internal fun Details(r: SummaryResult, senderName: String?, inSheet: Boolean = false, mine: Boolean = false) {
    var open by remember { mutableStateOf(false) }
    Row(
        Modifier
            .fillMaxWidth()
            .padding(top = 16.dp)
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClickLabel = if (open) "Show less" else "Show more detail") { open = !open }
            .heightIn(min = 48.dp)
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(if (open) "Less" else "More detail", style = MaterialTheme.typography.titleSmall, color = Deep.Honey, modifier = Modifier.weight(1f))
        Icon(
            if (open) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
            contentDescription = null,
            tint = Deep.Honey,
        )
    }
    if (inSheet) {
        if (open) {
            ModalBottomSheet(onDismissRequest = { open = false }, containerColor = Deep.Night) {
                Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 24.dp).verticalScroll(rememberScrollState())) {
                    SheetClose { open = false }
                    DetailsCard(r, senderName, mine)
                }
            }
        }
    } else {
        AnimatedVisibility(open) { DetailsCard(r, senderName, mine) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DetailsCard(r: SummaryResult, senderName: String?, mine: Boolean = false) {
    DeepCard {
        if (r.keyPoints.isNotEmpty()) {
            SectionLabel(if (mine) "What you said" else if (senderName != null) "What $senderName said" else "Key points")
            r.keyPoints.forEach { point ->
                Row(Modifier.padding(vertical = 5.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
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
            Spacer(Modifier.height(14.dp))
        }
        SectionLabel(if (mine) "How you may come across" else "How they may be feeling")
        val emotions = (listOf(r.emotionalState.primary) + r.emotionalState.secondary).filter { it.isNotBlank() }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            emotions.forEachIndexed { i, e -> Chip(e, EmotionColors[i % EmotionColors.size]) }
        }
        Text(
            r.emotionalState.description,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 10.dp),
        )
        if (r.intensityReason.isNotBlank()) {
            SectionLabel("Why a ${r.intensity.coerceIn(0, 10)}", Modifier.padding(top = 14.dp))
            Text(r.intensityReason, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
internal fun ReportDialog(status: ReportStatus, onSend: (String, String) -> Unit, onDismiss: () -> Unit) {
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
