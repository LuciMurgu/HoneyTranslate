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
import androidx.compose.foundation.layout.PaddingValues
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
import com.honeytranslate.app.SummaryViewModel
import com.honeytranslate.app.UiState
import com.honeytranslate.app.auto.KnownApps
import com.honeytranslate.app.auto.NotificationAccess

private const val WHATSAPP = "com.whatsapp"


/**
 * First run, summary first (Lucian, Dec 11 night): 1. an example of what a summary looks
 * like and Connect WhatsApp (the disclosure pop-up, then Android's own switch),
 * 2. pick whose messages from the names the phone already shows. No name step (the
 * default "Me" only matters for pasted conversations; it can be changed in Settings).
 * No agreements up front beyond the disclosure Google Play requires before access.
 */
@Composable
fun OnboardingScreen(state: UiState, viewModel: SummaryViewModel) {
    var step by rememberSaveable { mutableStateOf(0) }
    BackHandler(enabled = step > 0) { step = 0 }
    Column(
        Modifier
            .fillMaxSize()
            .safeDrawingPadding()
            .imePadding()
            .padding(horizontal = 24.dp),
    ) {
        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
            Dots(step, 2)
        }
        AnimatedContent(
            targetState = step,
            transitionSpec = { fadeIn() togetherWith fadeOut() },
            label = "step",
            modifier = Modifier.weight(1f),
        ) { s ->
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                when (s) {
                    0 -> ExampleStep(state, viewModel) { step = 1 }
                    else -> PickPeopleStep(state, viewModel)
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

// --- 1. what it does + connect ------------------------------------------------------

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ColumnScope.ExampleStep(state: UiState, viewModel: SummaryViewModel, onNext: () -> Unit) {
    val context = LocalContext.current
    var picked by rememberSaveable { mutableStateOf(setOf(WHATSAPP)) }
    var disclosure by rememberSaveable { mutableStateOf(false) }
    var asked by rememberSaveable { mutableStateOf(false) }
    val askNotifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        if (!state.notificationAccess) NotificationAccess.openSettings(context)
    }
    // Back from Android's settings with access on: move on by itself.
    LaunchedEffect(state.notificationAccess, asked) { if (asked && state.notificationAccess) onNext() }

    Title("Long messages,", "made easy to read.")
    Hint("When someone you choose sends a long message, you get a short summary like this one.")
    ExampleCard()
    Text(
        "Read from",
        style = MaterialTheme.typography.labelLarge,
        color = Deep.TextDim,
        modifier = Modifier.padding(top = 20.dp, bottom = 8.dp),
    )
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        KnownApps.all.forEach { app ->
            Pill(app.label, selected = app.packageName in picked) {
                picked = if (app.packageName in picked) picked - app.packageName else picked + app.packageName
            }
        }
    }
    Spacer(Modifier.weight(1f))
    val label = when {
        picked.isEmpty() -> "Pick an app"
        picked == setOf(WHATSAPP) -> "Connect WhatsApp"
        else -> "Connect ${picked.size} apps"
    }
    Button(
        onClick = { if (state.notificationAccess && state.autoEnabled && state.consentGiven) onNext() else disclosure = true },
        enabled = picked.isNotEmpty(),
        modifier = Modifier.fillMaxWidth().padding(top = 24.dp).height(52.dp),
    ) { Text(label, style = MaterialTheme.typography.titleMedium) }
    Row(Modifier.align(Alignment.CenterHorizontally)) {
        TextButton(onClick = viewModel::openPast) { Text("Use a past message", color = Deep.TextDim) }
        TextButton(onClick = viewModel::finishOnboarding) { Text("Not now", color = Deep.TextDim) }
    }

    if (disclosure) {
        // Google Play's prominent disclosure, shown in the app right before Android's
        // own permission screen. Short, but says what is read and where it goes.
        AlertDialog(
            onDismissRequest = { disclosure = false },
            title = { Text("Read incoming messages?") },
            text = {
                Text(
                    "Honey Translate will read the notifications of the apps you picked. Only people " +
                        "you choose next are summarized. Anyone else's messages are ignored as they " +
                        "arrive (only their name is kept, so you can pick them). Group chats are skipped." +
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
                    if (state.notificationAccess) onNext()
                    else if (Build.VERSION.SDK_INT >= 33) askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                    else NotificationAccess.openSettings(context)
                }) { Text("Agree") }
            },
            dismissButton = { TextButton(onClick = { disclosure = false }) { Text("Not now") } },
        )
    }
}

/** A fixed, clearly labelled example: what a summary looks like, before anything is connected. */
@Composable
private fun ExampleCard() {
    DeepCard(modifier = Modifier.padding(top = 16.dp), padding = PaddingValues(18.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Alex", style = MaterialTheme.typography.titleMedium)
            Text(
                "Example",
                style = MaterialTheme.typography.labelSmall,
                color = Deep.TextDim,
                modifier = Modifier
                    .padding(start = 10.dp)
                    .border(1.dp, Deep.Line, RoundedCornerShape(10.dp))
                    .padding(horizontal = 8.dp, vertical = 2.dp),
            )
            Spacer(Modifier.weight(1f))
            Text("7 of 10", style = MaterialTheme.typography.labelLarge, color = Deep.Honey)
        }
        Text("They may be feeling hurt.", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 8.dp))
        Text(
            "She feels ignored because plans were cancelled twice this week, and says it is about feeling she comes last.",
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(top = 4.dp),
        )
        listOf("Plans cancelled twice", "Wants to talk tonight, in person").forEach {
            Text("•  $it", style = MaterialTheme.typography.bodySmall, color = Deep.Text, modifier = Modifier.padding(top = 4.dp))
        }
        Text(
            "AI summary. It may be wrong and it is not advice.",
            style = MaterialTheme.typography.bodySmall,
            color = Deep.TextDim,
            modifier = Modifier.padding(top = 8.dp),
        )
    }
}

// --- 2. whose messages ----------------------------------------------------------------

@Composable
private fun ColumnScope.PickPeopleStep(state: UiState, viewModel: SummaryViewModel) {
    // Names already showing in the notification shade are noted by the listener as soon
    // as access is on; check again for a little while so they appear without a refresh.
    LaunchedEffect(Unit) {
        repeat(20) {
            viewModel.refreshSenders()
            kotlinx.coroutines.delay(1_000)
        }
    }
    val connected = state.autoEnabled && state.notificationAccess
    if (connected) {
        Text("Connected", style = MaterialTheme.typography.labelLarge, color = Deep.Calm)
    }
    Title("Whose long messages?", "Tap a name, or type one.")
    Hint(
        if (state.recentSenders.isEmpty()) "Names show up here once people write to you. You can also type a name as it shows in WhatsApp, or a number."
        else "These people wrote to you lately. Tap one or more. Messages from anyone else are ignored."
    )
    Spacer(Modifier.height(12.dp))
    PeoplePicker(state, viewModel)
    Hint("Muted chats send no notification, so they aren't seen.")
    Spacer(Modifier.weight(1f))
    Button(
        onClick = viewModel::finishOnboarding,
        enabled = state.people.isNotEmpty() || state.everyone,
        modifier = Modifier.fillMaxWidth().padding(top = 24.dp).height(52.dp),
    ) { Text(if (state.people.isNotEmpty() || state.everyone) "Done" else "Pick someone first", style = MaterialTheme.typography.titleMedium) }
    TextButton(onClick = viewModel::finishOnboarding, modifier = Modifier.align(Alignment.CenterHorizontally)) {
        Text("Choose later", color = Deep.TextDim)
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
            .clickable(role = Role.Checkbox, onClick = onClick)
            .heightIn(min = 48.dp)
            .padding(horizontal = 18.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = MaterialTheme.typography.labelLarge, color = if (selected) Deep.Honey else Deep.Text)
    }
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
