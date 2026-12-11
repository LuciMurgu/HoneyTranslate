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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.honeytranslate.app.Screen
import com.honeytranslate.app.SummaryViewModel
import com.honeytranslate.app.UiState
import com.honeytranslate.app.auto.KnownApps
import com.honeytranslate.core.HistoryEntry

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(state: UiState, viewModel: SummaryViewModel) {
    val context = LocalContext.current
    var showHowTo by remember { mutableStateOf(false) }

    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            TopAppBar(
                title = { Text("Honey Translate", style = MaterialTheme.typography.titleLarge) },
                actions = {
                    IconButton(onClick = { viewModel.navigate(Screen.Settings) }) {
                        Icon(Icons.Filled.Settings, contentDescription = "Settings", tint = Deep.TextDim)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
            )
        },
    ) { padding ->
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
                WaveView(
                    WaveSpec(amplitude = 0.5f, frequency = 3.2f),
                    colors = listOf(Deep.Honey, Deep.Mind, Deep.Calm),
                    modifier = Modifier.fillMaxWidth().height(140.dp),
                )
                Text(
                    buildAnnotatedString {
                        append("Breathe.\n")
                        withStyle(SpanStyle(color = Deep.Honey)) { append("Then read the gist.") }
                    },
                    style = MaterialTheme.typography.headlineMedium,
                )
                Text(
                    "Share a long message from any chat and see the gist, calmly.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 10.dp, bottom = 18.dp),
                )
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Button(onClick = { viewModel.openPaste(readClipboard(context)) }) { Text("Paste message") }
                    TextButton(onClick = { showHowTo = true }) { Text("How to share") }
                }
                Spacer(Modifier.height(22.dp))
                AutoStatusCard(state) { viewModel.navigate(Screen.Settings) }
                // Once they've had a couple of summaries and caught their breath, offer the extras once.
                if (!state.improveInviteDone && state.history.size >= 2) ImproveInvite(viewModel)
                Row(
                    Modifier.fillMaxWidth().padding(top = 26.dp, bottom = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Bottom,
                ) {
                    Text("Recent", style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
                }
                if (state.history.isEmpty()) {
                    Text(
                        "Your summaries will appear here, and disappear by themselves after 7 days.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 14.dp),
                    )
                }
            }
            items(state.history, key = { it.id }) { entry ->
                HistoryRow(entry) { viewModel.navigate(Screen.Result(entry.id)) }
                HorizontalDivider(color = Deep.Line)
            }
        }
    }

    if (showHowTo) {
        AlertDialog(
            onDismissRequest = { showHowTo = false },
            title = { Text("Share from a chat") },
            text = {
                Text(
                    "1. In WhatsApp, Messages or another chat app, long-press the messages and " +
                        "select the ones you want.\n2. Tap Share (or Copy).\n3. Pick Honey " +
                        "Translate, or come back here and tap Paste message."
                )
            },
            confirmButton = { TextButton(onClick = { showHowTo = false }) { Text("Got it") } },
        )
    }
}

@Composable
private fun AutoStatusCard(state: UiState, onClick: () -> Unit) {
    val on = state.autoEnabled && state.notificationAccess
    val apps = KnownApps.all.filter { it.packageName in state.autoPackages }.joinToString(", ") { it.label }
    DeepCard(
        modifier = Modifier.clickable(onClick = onClick),
        padding = PaddingValues(horizontal = 18.dp, vertical = 14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Spacer(
                Modifier
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(if (on) Deep.Calm else Deep.TextDim.copy(alpha = 0.4f))
            )
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    if (on) "Listening for long messages" else "Automatic summaries are off",
                    style = MaterialTheme.typography.titleSmall,
                )
                Text(
                    if (on) "${apps.ifBlank { "No apps picked" }} · group chats skipped"
                    else "Get a summary when someone sends a long burst",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = Deep.TextDim)
        }
    }
}

@Composable
private fun HistoryRow(entry: HistoryEntry, onClick: () -> Unit) {
    val r = entry.result
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        WaveView(
            WaveSpec.fromIntensity(r.intensity),
            colors = listOf(intensityColor(r.intensity)),
            modifier = Modifier.size(width = 56.dp, height = 28.dp),
            glow = false,
            animate = false,
            description = "Intensity ${r.intensity} of 10",
        )
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(entry.senderName ?: "Pasted messages", style = MaterialTheme.typography.titleSmall)
                Text(
                    DateUtils.getRelativeTimeSpanString(entry.createdAt).toString(),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                r.summary,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** Text on the clipboard, if any. Android only lets the app read it while it is in front. */
private fun readClipboard(context: Context): String? {
    val cm = context.getSystemService(ClipboardManager::class.java) ?: return null
    val clip = cm.primaryClip ?: return null
    if (clip.itemCount == 0) return null
    return clip.getItemAt(0).coerceToText(context)?.toString()?.takeIf { it.isNotBlank() }
}
