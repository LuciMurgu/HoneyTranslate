package com.honeytranslate.app.ui

import android.Manifest
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.honeytranslate.app.BuildConfig
import com.honeytranslate.app.SummaryViewModel
import com.honeytranslate.app.UiState
import com.honeytranslate.app.auto.KnownApps
import com.honeytranslate.app.auto.NotificationAccess

private const val DEFAULT_NAME = "Me"
private const val WHATSAPP = "com.whatsapp"

private data class Goal(val key: String, val title: String, val color: Color)

private val goals = listOf(
    Goal("calm", "Calm me", Deep.Calm),
    Goal("feel", "Feel it", Deep.Mind),
    Goal("lift", "Lift me", Deep.Honey),
)
private val eras = listOf(null to "Anything", "1990s" to "90s", "2000s" to "2000s", "2010s" to "2010s", "2020s" to "Today")

/**
 * First run, three light steps: 1. your name, 2. whose messages + connect WhatsApp,
 * 3. done. (The music question is asked in context, inside the first open message.)
 * No agreements up front: each one pops up at the moment it's needed.
 */
@Composable
fun OnboardingScreen(state: UiState, viewModel: SummaryViewModel) {
    var step by rememberSaveable { mutableStateOf(0) }
    // The value comes first: a worked example before any question, so a new person sees
    // in seconds what the app does with a long message.
    var seenExample by rememberSaveable { mutableStateOf(false) }
    // Back steps back through the first run (connect -> name -> example) instead of closing the app.
    // The file-installed test build has no automatic reading: name -> done, no connect step.
    val auto = BuildConfig.AUTO_READ
    BackHandler(enabled = step > 0) { step = if (step == 3 && auto) 2 else 0 }
    BackHandler(enabled = step == 0 && seenExample) { seenExample = false }
    if (!seenExample) {
        Column(
            Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .padding(horizontal = 24.dp)
                .verticalScroll(rememberScrollState()),
        ) {
            ExampleStep { seenExample = true }
        }
        return
    }
    Column(
        Modifier
            .fillMaxSize()
            .safeDrawingPadding()
            .imePadding()
            .padding(horizontal = 24.dp),
    ) {
        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
            if (auto) Dots(if (step == 0) 0 else if (step == 2) 1 else 2, 3)
            else Dots(if (step == 0) 0 else 1, 2)
            Spacer(Modifier.weight(1f))
            if (step == 2) {
                TextButton(onClick = {
                    if (step == 1) viewModel.skipTaste() // no music questions later on the result screen
                    step += 1
                }) { Text("Skip", color = Deep.TextDim) }
            }
        }
        AnimatedContent(
            targetState = step,
            transitionSpec = { fadeIn() togetherWith fadeOut() },
            label = "step",
            modifier = Modifier.weight(1f),
        ) { s ->
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                when (s) {
                    0 -> NameStep(state.myName) { name -> viewModel.saveMyName(name); step = if (auto) 2 else 3 }
                    1 -> TasteStep { era, goal -> viewModel.saveFirstRunTaste(era, goal); step = 2 }
                    2 -> ConnectStep(state, viewModel) { step = 3 }
                    else -> FirstSummaryStep(state, viewModel)
                }
            }
        }
    }
}

@Composable
private fun Title(first: String, second: String) {
    Text(
        buildAnnotatedString {
            append(first)
            append("\n")
            withStyle(SpanStyle(color = Deep.TextDim)) { append(second) }
        },
        style = MaterialTheme.typography.headlineMedium,
        modifier = Modifier.padding(top = 8.dp, bottom = 12.dp).semantics { heading() },
    )
}

@Composable
private fun Hint(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun PrimaryButton(text: String, onClick: () -> Unit) {
    Button(onClick = onClick, modifier = Modifier.fillMaxWidth().padding(top = 28.dp).height(52.dp)) {
        Text(text, style = MaterialTheme.typography.titleMedium)
    }
}

// --- 0. an example first ------------------------------------------------------------

/**
 * What the app does, shown before it asks anything: a made-up long message and the kind of
 * reading it gets (gist, feeling, intensity, a song). Drawn on the phone, no server call.
 */
@Composable
private fun ColumnScope.ExampleStep(onNext: () -> Unit) {
    Title("A long, upset message?", "See its gist and feeling first.")
    Text(
        "Example",
        style = MaterialTheme.typography.labelMedium,
        color = Deep.Honey,
        modifier = Modifier.padding(bottom = 8.dp),
    )
    // The message as it arrives: long, and hard to read in one go.
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Deep.Card)
            .padding(14.dp),
    ) {
        Text("Ana · 5 messages", style = MaterialTheme.typography.labelLarge, color = Deep.TextDim)
        Text(
            "I can't believe you forgot again. I told you three times this week that tonight mattered to me " +
                "and you just said ok and went back to your phone. I'm not even angry anymore, I'm just tired…",
            style = MaterialTheme.typography.bodyMedium,
            color = Deep.TextDim,
            maxLines = 3,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 4.dp),
        )
    }
    Text(
        "What Honey Translate shows you",
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 16.dp, bottom = 8.dp),
    )
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .border(1.dp, Deep.Line, RoundedCornerShape(16.dp))
            .padding(14.dp),
    ) {
        IntensityMeter(6)
        Text(
            "They may be feeling hurt and tired.",
            style = MaterialTheme.typography.titleSmall,
            modifier = Modifier.padding(top = 12.dp),
        )
        Text(
            "Ana says tonight mattered to her and she reminded you three times this week. " +
                "She says she is past anger and mostly tired, and feels she is the one who remembers things about you two.",
            style = SummaryTextStyle,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.9f),
            modifier = Modifier.padding(top = 6.dp),
        )
        Text(
            "A song that says it: The Sound of Silence · Simon & Garfunkel",
            style = MaterialTheme.typography.bodyMedium,
            color = Deep.Mind,
            modifier = Modifier.padding(top = 10.dp),
        )
        Text(
            "AI summary. It may be wrong, and it is not advice.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 10.dp),
        )
    }
    PrimaryButton("Try it with my messages", onNext)
}

// --- 1. name -------------------------------------------------------------------

@Composable
private fun ColumnScope.NameStep(saved: String, onNext: (String) -> Unit) {
    var name by rememberSaveable { mutableStateOf(saved.ifBlank { DEFAULT_NAME }) }
    WaveView(
        WaveSpec(amplitude = 0.5f, frequency = 3.2f),
        colors = listOf(Deep.Honey, Deep.Mind, Deep.Calm),
        modifier = Modifier.fillMaxWidth().height(150.dp),
    )
    Title("Hi.", "What should we call you?")
    Hint("Keep \"$DEFAULT_NAME\" or type the name you use in chats, so your own messages are told apart.")
    OutlinedTextField(
        value = name,
        onValueChange = { if (it.length <= 40) name = it },
        singleLine = true,
        label = { Text("Your name") },
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { onNext(name.ifBlank { DEFAULT_NAME }) }),
        modifier = Modifier.fillMaxWidth().padding(top = 16.dp),
    )
    PrimaryButton("Continue") { onNext(name.ifBlank { DEFAULT_NAME }) }
}

// --- 2. a few taps ---------------------------------------------------------------

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ColumnScope.TasteStep(onNext: (era: String?, goal: String?) -> Unit) {
    var goal by rememberSaveable { mutableStateOf("calm") }
    var era by rememberSaveable { mutableStateOf<String?>(null) }
    Title("After a hard message,", "music should…")
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        goals.forEach { g -> GoalRow(g, selected = goal == g.key) { goal = g.key } }
    }
    Text(
        "Your music years",
        style = MaterialTheme.typography.titleMedium,
        modifier = Modifier.padding(top = 26.dp, bottom = 10.dp).semantics { heading() },
    )
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        eras.forEach { (key, label) -> Pill(label, selected = era == key) { era = key } }
    }
    PrimaryButton("Continue") { onNext(era, goal) }
}

@Composable
private fun GoalRow(g: Goal, selected: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(20.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(if (selected) g.color.copy(alpha = 0.12f) else Color.Transparent)
            .border(1.dp, if (selected) g.color.copy(alpha = 0.7f) else Deep.Line, shape)
            .semantics { this.selected = selected }
            .clickable(role = Role.RadioButton, onClick = onClick)
            .heightIn(min = 56.dp)
            .padding(horizontal = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(10.dp).clip(CircleShape).background(g.color))
        Spacer(Modifier.width(14.dp))
        Text(g.title, style = MaterialTheme.typography.titleMedium)
    }
}

@Composable
private fun Pill(text: String, selected: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(22.dp)
    Box(
        Modifier
            .clip(shape)
            .background(if (selected) Deep.Honey.copy(alpha = 0.14f) else Color.Transparent)
            .border(1.dp, if (selected) Deep.Honey.copy(alpha = 0.7f) else Deep.Line, shape)
            .semantics { this.selected = selected }
            .clickable(role = Role.RadioButton, onClick = onClick)
            .heightIn(min = 48.dp)
            .padding(horizontal = 18.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = MaterialTheme.typography.labelLarge, color = if (selected) Deep.Honey else Deep.Text)
    }
}

// --- 3. connect WhatsApp ------------------------------------------------------------

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ColumnScope.ConnectStep(state: UiState, viewModel: SummaryViewModel, onNext: () -> Unit) {
    val context = LocalContext.current
    var picked by rememberSaveable { mutableStateOf(setOf(WHATSAPP)) }
    var disclosure by rememberSaveable { mutableStateOf(false) }
    var asked by rememberSaveable { mutableStateOf(false) }
    val askNotifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        if (!state.notificationAccess) NotificationAccess.openSettings(context)
    }

    // Back from Android's settings with access on: move on by itself.
    LaunchedEffect(state.notificationAccess, asked) { if (asked && state.notificationAccess) onNext() }

    Title("Whose long messages?", "Then connect WhatsApp.")
    Hint("Choose them from your phone contacts, or type their name as it shows in WhatsApp, or their number. Messages from anyone else are ignored. Muted chats send no notification, so they aren't seen.")
    Spacer(Modifier.height(12.dp))
    PeoplePicker(state, viewModel)
    FlowRow(
        Modifier.padding(top = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        KnownApps.all.forEach { app ->
            Pill(app.label, selected = app.packageName in picked) {
                picked = if (app.packageName in picked) picked - app.packageName else picked + app.packageName
            }
        }
    }
    val label = when {
        picked.isEmpty() -> "Pick an app"
        state.people.isEmpty() && !state.everyone -> "Add someone first"
        picked == setOf(WHATSAPP) -> "Connect WhatsApp"
        else -> "Connect ${picked.size} apps"
    }
    Button(
        onClick = { disclosure = true },
        enabled = picked.isNotEmpty() && (state.people.isNotEmpty() || state.everyone),
        modifier = Modifier.fillMaxWidth().padding(top = 28.dp).height(52.dp),
    ) { Text(label, style = MaterialTheme.typography.titleMedium) }
    TextButton(onClick = onNext, modifier = Modifier.align(Alignment.CenterHorizontally)) {
        Text("Not now", color = Deep.TextDim)
    }

    if (disclosure) {
        // Google Play's prominent disclosure, shown in the app right before Android's
        // own permission screen. Short, but says what is read and where it goes.
        AlertDialog(
            onDismissRequest = { disclosure = false },
            title = { Text("Read incoming messages?") },
            text = {
                Text(
                    (if (state.everyone) "Honey Translate will read the notifications of the apps you picked, including " +
                        "message text and the sender's name. Group chats are skipped."
                    else "Honey Translate will read the notifications of the apps you picked, and keep only " +
                        "messages from ${state.people.sorted().joinToString(", ")}. Anyone else's are ignored " +
                        "as they arrive (only their name is kept, so you can add them later).") +
                        "\n\nWhen a chosen person sends a long burst, that text " +
                        "goes to our server and to Anthropic's Claude AI to make a summary. We don't store " +
                        "your messages; the summary stays on this phone for 7 days. Summaries are AI " +
                        "readings: they may be wrong and are never advice.\n\nYou can turn this off any " +
                        "time in Settings."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    disclosure = false
                    asked = true
                    viewModel.connectApps(picked)
                    if (Build.VERSION.SDK_INT >= 33) askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                    else if (!state.notificationAccess) NotificationAccess.openSettings(context)
                }) { Text("Agree") }
            },
            dismissButton = { TextButton(onClick = { disclosure = false }) { Text("Not now") } },
        )
    }
}

// --- 4. first summary ----------------------------------------------------------------

@Composable
private fun ColumnScope.FirstSummaryStep(state: UiState, viewModel: SummaryViewModel) {
    val connected = state.autoEnabled && state.notificationAccess
    WaveView(
        WaveSpec(amplitude = 0.35f, frequency = 2.4f),
        colors = listOf(Deep.Calm, Deep.Mind),
        modifier = Modifier.fillMaxWidth().height(120.dp),
    )
    if (!BuildConfig.AUTO_READ) {
        ShareFirstStep(viewModel)
        return
    }
    if (connected) {
        Title("You're all set.", "Long messages will wait for you.")
        Hint("Each one waits in your list with a short gist. Tap it to read it, then pick Calm me, Feel it or Lift me for songs that fit.")
    } else {
        Title("That's it.", "Your list is ready.")
        Hint("Connect WhatsApp anytime from the list. Until then, try it with a message you already got: a few taps in WhatsApp.")
    }
    PrimaryButton("Go to my messages") { viewModel.finishOnboarding() }
    // Their own past message says more than any sample: a few taps in WhatsApp.
    OutlinedButton(
        onClick = viewModel::openPast,
        modifier = Modifier.fillMaxWidth().padding(top = 10.dp).height(52.dp),
    ) { Text("Try it with a past message") }
    TextButton(
        onClick = viewModel::trySample,
        modifier = Modifier.align(Alignment.CenterHorizontally).padding(top = 6.dp),
    ) { Text("See an example", color = Deep.TextDim) }
}

/** Test build (installed from a file): led straight to sharing from WhatsApp, or pasting. */
@Composable
private fun ColumnScope.ShareFirstStep(viewModel: SummaryViewModel) {
    Title("Got a long message?", "Bring it here in a few taps.")
    BringInFirstRun(viewModel)
    TextButton(
        onClick = viewModel::openPast,
        modifier = Modifier.align(Alignment.CenterHorizontally).padding(top = 10.dp),
    ) { Text("A whole chat or screenshots") }
    TextButton(
        onClick = viewModel::trySample,
        modifier = Modifier.align(Alignment.CenterHorizontally),
    ) { Text("See an example first", color = Deep.TextDim) }
    TextButton(
        onClick = viewModel::finishOnboarding,
        modifier = Modifier.align(Alignment.CenterHorizontally),
    ) { Text("Go to my messages", color = Deep.TextDim) }
    Hint("This test version doesn't read WhatsApp by itself: you choose each message you bring in.")
}

@Composable
private fun Dots(current: Int, count: Int) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.semantics(mergeDescendants = true) {}) {
        repeat(count) { i ->
            Box(
                Modifier
                    .height(6.dp)
                    .width(if (i == current) 18.dp else 6.dp)
                    .clip(CircleShape)
                    .background(if (i <= current) Deep.Honey else Deep.Line)
            )
        }
    }
}

/** The AI-processing agreement, asked once, right before the first summary. */
@Composable
fun ConsentDialog(onAccept: () -> Unit, onDecline: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDecline,
        title = { Text("Before the first summary") },
        text = {
            Text(
                "These messages go to our server and to Anthropic's Claude AI to be summarized. We " +
                    "don't store them; the summary stays on this phone for 7 days.\n\nIt's an AI " +
                    "reading: it may be wrong, and it's never advice."
            )
        },
        confirmButton = { TextButton(onClick = onAccept) { Text("OK, summarize") } },
        dismissButton = { TextButton(onClick = onDecline) { Text("Cancel") } },
    )
}
