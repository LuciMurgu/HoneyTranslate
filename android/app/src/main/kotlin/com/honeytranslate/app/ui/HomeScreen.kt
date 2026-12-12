package com.honeytranslate.app.ui

import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.OutlinedTextField
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import com.honeytranslate.app.auto.FailedBursts
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import android.content.ClipboardManager
import android.content.Context
import android.text.format.DateUtils
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.OutlinedButton
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.honeytranslate.app.BuildConfig
import com.honeytranslate.app.Screen
import com.honeytranslate.app.SummaryViewModel
import com.honeytranslate.app.ReportStatus
import com.honeytranslate.app.UiState
import com.honeytranslate.app.auto.OpenChat
import com.honeytranslate.core.HistoryEntry
import com.honeytranslate.core.SummaryResult
import com.honeytranslate.core.TasteLearner
import com.honeytranslate.core.shownDisclaimer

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
    LaunchedEffect(Unit) { viewModel.loadSongOptions() }
    // Back closes the open message before it ever leaves the app.
    // Only while Home is the screen on top: Settings, Paste or Make it yours go back first.
    BackHandler(enabled = state.expanded != null && state.screen == Screen.Home) { state.expanded?.let(viewModel::toggleExpanded) }
    val visible = state.history.filterNot { it.id == state.pendingDelete }
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(state.pendingDelete) {
        if (state.pendingDelete != null) {
            val r = snackbar.showSnackbar("Message deleted", actionLabel = "Undo", duration = SnackbarDuration.Short)
            if (r == SnackbarResult.ActionPerformed) viewModel.undoDelete() else viewModel.commitDelete()
        }
    }
    // A message opened from a notification may be far down the list: scroll to it first,
    // then the row itself brings its open part into view.
    val listState = rememberLazyListState()
    LaunchedEffect(state.expanded) {
        // Closed a message: show the whole list again from the top.
        if (state.expanded == null && listState.firstVisibleItemIndex > 0) listState.animateScrollToItem(0)
        val i = visible.indexOfFirst { it.id == state.expanded }
        if (i >= 0 && listState.layoutInfo.visibleItemsInfo.none { it.key == state.expanded }) {
            listState.scrollToItem(i + 1) // +1 for the hint/invite item at the top
        }
    }
    val connected = state.autoEnabled && state.notificationAccess
    // Test build: offer newly copied text when the person comes back (read only on their tap).
    val (freshCopy, dismissCopy) = rememberFreshCopy()

    Scaffold(
        containerColor = Color.Transparent,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = { Text("Messages", style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() }) },
                // With a message open, a visible way back to the whole list (not only the Back gesture).
                navigationIcon = {
                    val open = state.expanded
                    if (open != null) {
                        IconButton(onClick = { viewModel.toggleExpanded(open) }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "All messages")
                        }
                    }
                },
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
                            text = { Text("Vibe of my own message") },
                            onClick = { menu = false; viewModel.openPaste(readClipboard(context), mine = true) },
                        )
                        DropdownMenuItem(
                            text = { Text("A past message") },
                            onClick = { menu = false; viewModel.openPast() },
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
        if (visible.isEmpty() && state.failed.isEmpty() && state.past.waiting.isEmpty()) {
            if (!BuildConfig.AUTO_READ) {
                Column(
                    Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp),
                ) {
                    if (freshCopy) CopiedOffer(viewModel, dismissCopy)
                    BringInCard(viewModel)
                    TextButton(onClick = { viewModel.trySample() }, modifier = Modifier.align(Alignment.CenterHorizontally)) {
                        Text("See an example")
                    }
                }
                return@Scaffold
            }
            EmptyHome(connected, Modifier.padding(padding), viewModel)
            return@Scaffold
        }
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 20.dp,
                end = 20.dp,
                top = padding.calculateTopPadding(),
                bottom = padding.calculateBottomPadding() + 24.dp,
            ),
        ) {
            item {
                if (state.past.waiting.isNotEmpty()) {
                    PastMomentsHint(state.past, viewModel)
                }
                if (!connected && BuildConfig.AUTO_READ) ConnectHint { viewModel.navigate(Screen.Settings) }
                if (!BuildConfig.AUTO_READ) {
                    if (freshCopy) CopiedOffer(viewModel, dismissCopy)
                    BringInCard(viewModel)
                }
                // Once they've had a couple of summaries and caught their breath, offer the extras once.
                if (!state.improveInviteDone && state.history.size >= 2) ImproveInvite(viewModel)
                state.failed.forEach { f -> FailedRow(f, state.retrying == f.id, viewModel) }
            }
            items(visible, key = { it.id }) { entry ->
                MessageRow(entry, open = state.expanded == entry.id, state, viewModel)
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

}

/**
 * The vibe a message carries, from the message's own reading: its place on the
 * valence/arousal plane when the server gave one, else its feeling words. Never from a
 * song: the first song's vibe used to colour (and label) the message.
 */
internal fun messageVibe(r: SummaryResult): String {
    val e = r.emotionalState
    if (e.valence != null && e.arousal != null) return nearestVibe(e.valence!!, e.arousal!!)
    val words = (listOf(e.primary) + e.secondary).joinToString(" ").lowercase()
    return when {
        listOf("love", "affection", "tender", "grat", "hope", "warm", "iub", "drag", "recunosc").any { it in words } -> "love"
        listOf("ang", "frust", "furi", "rage", "irrit", "resent", "nerv", "enerv", "mânie", "manie").any { it in words } || r.intensity >= 7 -> "heat"
        listOf("sad", "hurt", "lonel", "grief", "disappoint", "long", "fear", "anx", "reject", "exhaust", "tired",
            "trist", "răn", "singur", "dor", "dezam", "fric", "teamă", "obos").any { it in words } -> "ache"
        else -> "balance"
    }
}

/** First sentence of the summary: the gist at a glance. */
private fun gist(summary: String): String {
    val end = Regex("""(?<=[.!?])\s""").find(summary)?.range?.first
    return if (end != null && end in 40..200) summary.substring(0, end) else summary
}

/**
 * One message. Closed: who, when, the gist, and one mark for the feeling (a small wave:
 * its colour is the vibe, its height the intensity). Tapped: it opens in place.
 */
@Composable
private fun MessageRow(entry: HistoryEntry, open: Boolean, state: UiState, viewModel: SummaryViewModel) {
    val r = entry.result
    val vibe = messageVibe(r)
    val color = vibeColor(vibe)
    val bring = remember { BringIntoViewRequester() }
    LaunchedEffect(open) { if (open) bring.bringIntoView() }
    Column(
        Modifier
            .fillMaxWidth()
            .bringIntoViewRequester(bring)
            .padding(vertical = 10.dp)
            .animateContentSize(spring(stiffness = Spring.StiffnessMediumLow)),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .clip(MaterialTheme.shapes.medium)
                .clickable(onClickLabel = if (open) "Close" else "Open") { viewModel.toggleExpanded(entry.id) }
                .padding(vertical = 6.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                WaveView(
                    WaveSpec.fromIntensity(r.intensity),
                    colors = listOf(color),
                    modifier = Modifier.padding(top = 4.dp).size(width = 52.dp, height = 30.dp),
                    animate = open,
                    description = "${vibeWord(vibe)}, intensity ${r.intensity.coerceIn(0, 10)} of 10, ${intensityWord(r.intensity)}",
                )
                // The number itself, readable at a glance in the list (not only by TalkBack).
                Text(
                    "${r.intensity.coerceIn(0, 10)}/10",
                    style = MaterialTheme.typography.labelMedium,
                    color = intensityColor(r.intensity),
                    modifier = Modifier.padding(top = 2.dp).clearAndSetSemantics {},
                )
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(
                        entry.title,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    Text(
                        // A past message brought in from an export shows when it was sent.
                        entry.sentAt?.let { DateUtils.formatDateTime(LocalContext.current, it, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH) }
                            ?: DateUtils.getRelativeTimeSpanString(entry.createdAt).toString(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 8.dp),
                    )
                }
                if (!open) {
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
        }
        if (open) OpenMessage(entry, state, viewModel)
    }
}

/**
 * The open message: the summary and its AI note, one quiet choice of what the songs do
 * (Calm me · Feel it · Lift me, remembered), the songs, Make a song, then Report and Delete.
 * Extras (key points, check-in) appear only when switched on in "Make it yours".
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun OpenMessage(entry: HistoryEntry, state: UiState, viewModel: SummaryViewModel) {
    val r = entry.result
    val context = LocalContext.current
    var reporting by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().padding(top = 6.dp)) {
        r.safetyNote?.let { SafetyCard(it) }
        if (entry.maybeCut) CutNote(entry, context)
        if (entry.senderName == null && !entry.mine) WhoSent(entry, state, viewModel)
        IntensityMeter(r.intensity, Modifier.padding(bottom = 12.dp), mine = entry.mine)
        Text(feelingLine(r, entry.mine), style = MaterialTheme.typography.titleSmall)
        Text(
            r.summary,
            style = SummaryTextStyle,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.9f),
            modifier = Modifier.padding(top = 6.dp),
        )
        Text(
            r.shownDisclaimer,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 10.dp),
        )

        r.music?.let { music ->
            val need = state.taste.afterGoal ?: "calm"
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 4.dp)) {
                NEEDS.forEachIndexed { i, (key, label) ->
                    SegmentedButton(
                        selected = need == key,
                        onClick = { viewModel.setNeed(key) },
                        shape = SegmentedButtonDefaults.itemShape(i, NEEDS.size),
                        icon = {},
                    ) { Text(label) }
                }
            }
            val playback = remember(entry.id) { SongPlayback(viewModel::findVideo, viewModel::reportRefusedVideo) }
            val slot = if (need == "calm") TasteLearner.AFTER else TasteLearner.MESSAGE
            CompositionLocalProvider(LocalSongPlayback provides playback) {
                val songs = music.songsFor(need).take(2)
                songs.forEach { song -> LearningSongRow("", song, slot, entry.id, state, viewModel, playerInSheet = true) }
                // Some picks can't be confirmed as real songs and are dropped: say so
                // instead of leaving an empty space under the choice.
                if (songs.isEmpty()) {
                    Text(
                        "No song for this one. Try another choice.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 10.dp),
                    )
                }
            }
            if (state.extras && music.note.isNotBlank()) {
                Text(
                    music.note,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
        MadeSongRow(entry, state, viewModel)
        if (state.extras) {
            CheckInCard(entry, state, viewModel)
            Details(r, entry.senderName, inSheet = true, mine = entry.mine)
        }
        // Their message just read: the reader can see how their own answer may read, the
        // same humble way (no suggestions). Hidden under the reader's own message.
        if (!entry.mine) {
            OutlinedButton(
                onClick = { viewModel.openReply() },
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp).heightIn(min = 48.dp),
            ) { Text("See how my reply may come across") }
        }
        // The only step away from this page: the original lives in the chat app,
        // because Honey Translate never keeps message text.
        Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            if (entry.automatic || entry.sourceApp != null) {
                TextButton(onClick = { OpenChat.openOrSay(context, entry.sourceApp) }) {
                    Text("Read the original", color = MaterialTheme.colorScheme.primary)
                }
            }
            Spacer(Modifier.weight(1f))
            TextButton(onClick = { viewModel.resetReport(); reporting = true }) { Text("Report", color = Deep.TextDim) }
            TextButton(onClick = { viewModel.deleteEntry(entry.id) }) { Text("Delete", color = Deep.TextDim) }
        }
        OutlinedButton(
            onClick = { viewModel.toggleExpanded(entry.id) },
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 8.dp).heightIn(min = 48.dp),
        ) { Text("Back to all messages") }
    }
    if (reporting) {
        ReportDialog(
            status = state.report,
            onSend = { reason, note -> viewModel.report(entry, reason, note) },
            onDismiss = { reporting = false },
        )
    }
    LaunchedEffect(state.report) {
        // The dialog closes by itself once sent: say so, or it looks like nothing happened.
        if (state.report == ReportStatus.Sent && reporting) {
            reporting = false
            android.widget.Toast.makeText(context, "Thanks. Your report was sent.", android.widget.Toast.LENGTH_SHORT).show()
        }
    }
}

/**
 * Android shortens very long notification text, so this summary may be missing the end
 * of a message. One tap opens the chat; sharing the message to Honey Translate (or
 * copying it and using Paste a message) summarizes the full text.
 */
@Composable
private fun CutNote(entry: HistoryEntry, context: android.content.Context) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(bottom = 8.dp)
            .clip(MaterialTheme.shapes.medium)
            .background(Deep.CardHigh)
            .padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        Text("A message may be cut off", style = MaterialTheme.typography.titleSmall)
        Text(
            "Android shortens very long notifications. For the full text, open the chat, then share or copy the message here.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        TextButton(onClick = { OpenChat.openOrSay(context, entry.sourceApp) }, contentPadding = PaddingValues(0.dp)) {
            Text("Open ${OpenChat.label(entry.sourceApp)}")
        }
    }
}

/**
 * A message that came in without a name (one shared WhatsApp message carries none):
 * one tap on a name already known, or type one. Only the name is kept, on this phone.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WhoSent(entry: HistoryEntry, state: UiState, viewModel: SummaryViewModel) {
    var typing by remember(entry.id) { mutableStateOf(false) }
    val known = (state.history.mapNotNull { it.senderName } + state.people)
        .map { it.trim() }
        .filter { it.isNotBlank() && it !in HistoryEntry.NOT_PEOPLE }
        .distinctBy { it.lowercase() }
        .take(4)
    Column(
        Modifier
            .fillMaxWidth()
            .padding(bottom = 12.dp)
            .clip(MaterialTheme.shapes.medium)
            .background(Deep.CardHigh)
            .padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        Text("Who sent this?", style = MaterialTheme.typography.titleSmall)
        FlowRow(
            Modifier.padding(top = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            known.forEach { name ->
                AssistChip(onClick = { viewModel.setSender(entry.id, name) }, label = { Text(name) })
            }
            AssistChip(onClick = { typing = true }, label = { Text("Add a name") })
        }
    }
    if (typing) {
        var name by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { typing = false },
            title = { Text("Who sent this?") },
            text = {
                OutlinedTextField(
                    value = name,
                    onValueChange = { if (it.length <= 40) name = it },
                    singleLine = true,
                    label = { Text("Their name") },
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { viewModel.setSender(entry.id, name); typing = false }),
                )
            },
            confirmButton = {
                TextButton(enabled = name.isNotBlank(), onClick = { viewModel.setSender(entry.id, name); typing = false }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { typing = false }) { Text("Cancel") } },
        )
    }
}

/** An automatic summary that couldn't be made: never dropped silently. */
@Composable
private fun FailedRow(f: FailedBursts.Failed, retrying: Boolean, viewModel: SummaryViewModel) {
    Column(Modifier.fillMaxWidth().padding(vertical = 10.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(f.senderName ?: "A message", style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
            Text(DateUtils.getRelativeTimeSpanString(f.at).toString(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 8.dp))
        }
        Text(
            if (retrying) "Trying again…" else "Couldn't summarize this one. The connection or our server may be busy.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 4.dp).semantics { liveRegion = LiveRegionMode.Polite },
        )
        Row {
            TextButton(enabled = !retrying, onClick = { viewModel.retryFailed(f.id) }) { Text("Retry") }
            TextButton(onClick = { viewModel.dismissFailed(f.id) }) { Text("Dismiss", color = Deep.TextDim) }
        }
        HorizontalDivider(color = Deep.Line)
    }
}

/** One vocabulary for what the songs do, used everywhere. */
internal val NEEDS = listOf("calm" to "Calm me", "feel" to "Feel it", "lift" to "Lift me")

@Composable
private fun EmptyHome(connected: Boolean, modifier: Modifier, viewModel: SummaryViewModel) {
    val context = LocalContext.current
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
            else if (!BuildConfig.AUTO_READ) "Share a long message here from WhatsApp (press and hold it, then Share), or paste it. Its gist and vibe will wait for you here."
            else "Connect WhatsApp and long messages will wait for you here, with their gist and vibe.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 8.dp, bottom = 20.dp),
        )
        if (!BuildConfig.AUTO_READ) Button(onClick = { viewModel.openPaste(readClipboard(context)) }) { Text("Paste a message") }
        else if (!connected) Button(onClick = { viewModel.navigate(Screen.Settings) }) { Text("Connect WhatsApp") }
        Row(horizontalArrangement = Arrangement.Center) {
            // Something they already lived through says more than a sample.
            TextButton(onClick = viewModel::openPast) { Text("Try it with a past message") }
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




/** Text on the clipboard, if any. Android only lets the app read it while it is in front. */
internal fun readClipboardText(context: Context): String? = readClipboard(context)

private fun readClipboard(context: Context): String? {
    val cm = context.getSystemService(ClipboardManager::class.java) ?: return null
    val clip = cm.primaryClip ?: return null
    if (clip.itemCount == 0) return null
    return clip.getItemAt(0).coerceToText(context)?.toString()?.takeIf { it.isNotBlank() }
}
