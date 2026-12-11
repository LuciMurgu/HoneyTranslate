package com.honeytranslate.app.ui

import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.honeytranslate.app.PastPhase
import com.honeytranslate.app.PastState
import com.honeytranslate.app.SHOTS
import androidx.activity.result.PickVisualMediaRequest
import com.honeytranslate.app.SummaryViewModel
import com.honeytranslate.app.UiState
import com.honeytranslate.app.auto.OpenChat
import com.honeytranslate.core.ChatExport
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/**
 * "Try it with a past message". WhatsApp has no way for another app to read old chats,
 * but it can export one chat to an app. So: the few taps in WhatsApp, shown as a tiny
 * picture; then the export comes back here, is read on the phone, the newest long
 * message is summarized straight away and the other long ones wait as rows to tap.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PastScreen(state: UiState, viewModel: SummaryViewModel) {
    val past = state.past
    val chooseFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) viewModel.onSharedExport(uri, null)
    }
    // The system photo picker: no storage permission, only the images the person taps.
    val chooseShots = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(8)) { uris ->
        viewModel.onSharedImages(uris)
    }
    val pickShots = { chooseShots.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
    // One door: a chat export (.txt/.zip) or screenshots. The kind is worked out here.
    val context = LocalContext.current
    val chooseAny = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        val images = uris.filter { context.contentResolver.getType(it)?.startsWith("image/") == true }
        if (images.isNotEmpty()) viewModel.onSharedImages(images.take(8))
        else viewModel.onSharedExport(uris.first(), null)
    }
    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            TopAppBar(
                title = { Text(if (past.phase == PastPhase.Pick) "Past messages" else "Bring in a message") },
                navigationIcon = {
                    IconButton(onClick = { viewModel.back() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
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
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (past.busy == SHOTS || past.phase == PastPhase.Shots) {
                Reading("Reading the screenshots…")
                return@Column
            }
            val busy = past.waiting.firstOrNull { it.key == past.busy }
            if (busy != null) {
                Reading("Reading ${busy.other}'s message…")
                return@Column
            }
            when (past.phase) {
                PastPhase.Howto -> Howto(state, viewModel, chooseAny = { chooseAny.launch(ANY_TYPES) })
                PastPhase.Shots -> Reading("Reading the screenshots…")
                PastPhase.ShotsFailed -> {
                    Text("Couldn't read these", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(top = 8.dp).semantics { heading() })
                    Text(past.problem ?: "Try clearer screenshots of one chat.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Button(onClick = pickShots, modifier = Modifier.fillMaxWidth().height(52.dp)) { Text("Choose screenshots") }
                    TextButton(onClick = viewModel::addAnotherChat, modifier = Modifier.align(Alignment.CenterHorizontally)) { Text("Other ways") }
                }
                PastPhase.Reading -> Reading("Looking for long messages…")
                PastPhase.Who -> Who(past, viewModel)
                PastPhase.Pick -> Pick(past, viewModel)
                PastPhase.Group -> Problem(
                    "This is a group chat",
                    "Honey Translate reads one-to-one chats only. Export a chat with one person.",
                    viewModel,
                )
                PastPhase.NotAChat -> Problem(
                    "This isn't a chat export",
                    "Share it from WhatsApp with Export chat, then Without media.",
                    viewModel,
                )
                PastPhase.NoneFound -> Problem(
                    "No long messages here",
                    "Honey Translate looks for a long message (about 400 letters) or 5 or more in a row from ${past.other ?: "the other person"}.",
                    viewModel,
                )
            }
        }
    }
}

private val EXPORT_TYPES = arrayOf("text/plain", "application/zip", "application/x-zip-compressed")

/** The taps in WhatsApp, as a row of small pills. */
private val TAPS = listOf("⋮", "More", "Export chat", "Without media", "Honey Translate")

private val ANY_TYPES = arrayOf("text/plain", "application/zip", "application/x-zip-compressed", "image/*")

/**
 * "Bring in a message": one button for anything already on the phone (a WhatsApp chat
 * export or screenshots from any app), one for pasted text. How to export from WhatsApp
 * is folded under a small link, for the first time only.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ColumnScope.Howto(state: UiState, viewModel: SummaryViewModel, chooseAny: () -> Unit) {
    val context = LocalContext.current
    var showHow by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf(false) }
    // A chosen person saved by full number can be opened straight at their chat.
    val person = state.people.singleOrNull { it.trim().startsWith("+") || it.trim().startsWith("00") }
    Text(
        "Pick a WhatsApp chat export, screenshots from any app, or paste the text. Honey Translate works out the rest.",
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 4.dp),
    )
    Button(onClick = chooseAny, modifier = Modifier.fillMaxWidth().height(52.dp)) {
        Text("Choose from this phone", style = MaterialTheme.typography.titleMedium)
    }
    OutlinedButton(onClick = { viewModel.openPaste(readClip(context)) }, modifier = Modifier.fillMaxWidth().height(52.dp)) {
        Text("Paste text")
    }
    Text(
        "Tip: in any chat app you can also tap Share and pick Honey Translate.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    TextButton(onClick = { showHow = !showHow }, contentPadding = PaddingValues(0.dp)) {
        Text(if (showHow) "Hide how to export from WhatsApp" else "How to export a chat from WhatsApp")
    }
    if (showHow) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.semantics(mergeDescendants = true) {
                contentDescription = "In the chat, tap the three dots, More, Export chat, Without media, then Honey Translate."
            },
        ) {
            TAPS.forEachIndexed { i, tap ->
                Text(
                    tap,
                    style = MaterialTheme.typography.labelLarge,
                    color = if (i == TAPS.lastIndex) Deep.Honey else MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(Deep.CardHigh)
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                )
                if (i < TAPS.lastIndex) {
                    Text("›", color = Deep.TextDim, modifier = Modifier.align(Alignment.CenterVertically))
                }
            }
        }
        Text(
            "The newest long message is read right away. Others from that chat wait here to tap.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        OutlinedButton(onClick = { OpenChat.openPerson(context, person) }, modifier = Modifier.fillMaxWidth().height(48.dp)) {
            Text(if (person != null) "Open the chat in WhatsApp" else "Open WhatsApp")
        }
    }
    Text(
        "A chat is read on this phone and let go; screenshots are read once by the AI and never kept. Only the summary stays, for 7 days.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(bottom = 24.dp),
    )
}

@Composable
private fun Who(past: PastState, viewModel: SummaryViewModel) {
    Text("Whose messages?", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(top = 8.dp).semantics { heading() })
    Text(
        "Pick the other person in this chat.",
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    past.names.forEach { name ->
        OutlinedButton(onClick = { viewModel.pickOther(name) }, modifier = Modifier.fillMaxWidth().height(52.dp)) {
            Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun ColumnScope.Pick(past: PastState, viewModel: SummaryViewModel) {
    Text(
        if (past.waiting.isEmpty()) "All read. Add another chat to see more." else "Long messages, newest first. Tap one to read it.",
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    past.problem?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
    past.people.forEach { person ->
        Column {
            Text(person, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 4.dp).semantics { heading() })
            past.waiting.filter { it.other == person }.forEach { w ->
                MomentRow(w.moment) { viewModel.readMoment(w.key) }
                HorizontalDivider(color = Deep.Line)
            }
        }
    }
    OutlinedButton(onClick = viewModel::addAnotherChat, modifier = Modifier.fillMaxWidth().height(48.dp)) {
        Text("Add another chat")
    }
    Text(
        "These wait in memory only, until you close the app.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    if (past.waiting.isNotEmpty()) {
        TextButton(onClick = viewModel::dismissPast, modifier = Modifier.align(Alignment.CenterHorizontally).padding(bottom = 24.dp)) {
            Text("Let them go", color = Deep.TextDim)
        }
    }
}

@Composable
private fun MomentRow(m: ChatExport.Moment, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .clickable(onClickLabel = "Read it", onClick = onClick)
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Row {
                Text(momentDate(m), style = MaterialTheme.typography.titleSmall)
                Text(
                    "  ·  " + if (m.theirCount == 1) "1 long message" else "${m.theirCount} messages",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                m.preview,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.75f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = Deep.TextDim)
    }
}

@Composable
private fun Problem(title: String, body: String, viewModel: SummaryViewModel) {
    Text(title, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(top = 8.dp).semantics { heading() })
    Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Button(onClick = viewModel::addAnotherChat, modifier = Modifier.fillMaxWidth().height(52.dp)) { Text("Try another chat") }
}

private val dateFormat = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)

private fun momentDate(m: ChatExport.Moment): String =
    m.start?.let { runCatching { it.format(dateFormat) }.getOrNull() } ?: m.messages.firstOrNull()?.sentAt ?: "Earlier"

/**
 * On Home, under the title: the other long messages found in the chats brought in,
 * waiting to be tapped. In memory only; × lets them go.
 */
@Composable
internal fun PastMomentsHint(past: PastState, viewModel: SummaryViewModel) {
    val n = past.waiting.size
    val who = past.people.let { if (it.size <= 2) it.joinToString(" and ") else "${it[0]}, ${it[1]} and others" }
    val reading = past.waiting.firstOrNull { it.key == past.busy }
    DeepCard(
        modifier = Modifier.padding(bottom = 8.dp).clickable(onClick = viewModel::openPast),
        padding = PaddingValues(start = 18.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
                Text(
                    if (reading != null) "Reading one more from ${reading.other}…"
                    else if (n == 1) "1 more long message from $who" else "$n more long messages from $who",
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text("From the chats you brought in", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.width(4.dp))
            IconButton(onClick = viewModel::dismissPast) {
                Icon(Icons.Filled.Close, contentDescription = "Let them go", tint = Deep.TextDim)
            }
        }
    }
}

private fun readClip(context: Context): String? {
    val cm = context.getSystemService(ClipboardManager::class.java) ?: return null
    val clip = cm.primaryClip ?: return null
    if (clip.itemCount == 0) return null
    return clip.getItemAt(0).coerceToText(context)?.toString()?.takeIf { it.isNotBlank() }
}
