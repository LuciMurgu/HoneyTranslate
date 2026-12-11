package com.honeytranslate.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.honeytranslate.app.SummaryStatus
import com.honeytranslate.app.SummaryViewModel
import com.honeytranslate.app.UiState
import com.honeytranslate.core.MusicPicks
import com.honeytranslate.core.SongPick
import com.honeytranslate.core.SummaryResult
import com.honeytranslate.core.shownDisclaimer

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SummaryScreen(viewModel: SummaryViewModel) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Honey Translate") },
                actions = { TextButton(onClick = { viewModel.openSettings(true) }) { Text("Settings") } },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (!state.consentGiven) {
                ConsentCard(onAccept = viewModel::giveConsent)
            }
            Text(
                "Share messages here from any chat app, or paste them below.",
                style = MaterialTheme.typography.bodyMedium,
            )
            OutlinedTextField(
                value = state.input,
                onValueChange = viewModel::onInputChange,
                modifier = Modifier.fillMaxWidth().heightIn(min = 140.dp, max = 260.dp),
                label = { Text("Messages") },
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = viewModel::summarize,
                    enabled = state.consentGiven && state.input.isNotBlank() && state.status != SummaryStatus.Loading,
                ) { Text("Summarize") }
                OutlinedButton(onClick = viewModel::clear) { Text("Clear") }
            }
            when (val s = state.status) {
                SummaryStatus.Idle -> Unit
                SummaryStatus.Loading -> Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(modifier = Modifier.size(24.dp))
                    Spacer(Modifier.size(12.dp))
                    Text("Reading the messages…")
                }
                is SummaryStatus.Failed -> Text(s.message, color = MaterialTheme.colorScheme.error)
                is SummaryStatus.Done -> ResultCard(s.result)
            }
            AutoSummariesCard(state, viewModel)
            Spacer(Modifier.height(24.dp))
        }
    }

    if (state.showSettings) SettingsDialog(state, viewModel)
}

@Composable
private fun ConsentCard(onAccept: () -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Before you start", fontWeight = FontWeight.Bold)
            Text(
                "Messages you share are sent to the Honey Translate server and to Anthropic's " +
                    "Claude AI to be summarized. Honey Translate doesn't store them; Anthropic " +
                    "processes them under its API data policy. Summaries are AI-generated, " +
                    "may be wrong, and are never advice."
            )
            Button(onClick = onAccept) { Text("I understand") }
        }
    }
}

@Composable
private fun ResultCard(r: SummaryResult) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            r.safetyNote?.let {
                Text(it, color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.Bold)
            }

            Text("Intensity ${r.intensity}/10", fontWeight = FontWeight.Bold)
            LinearProgressIndicator(
                progress = { r.intensity.coerceIn(0, 10) / 10f },
                modifier = Modifier.fillMaxWidth().height(8.dp),
                color = intensityColor(r.intensity),
            )
            Text(r.intensityReason, style = MaterialTheme.typography.bodySmall)

            Text("How they may be feeling", fontWeight = FontWeight.Bold)
            val emotions = listOf(r.emotionalState.primary) + r.emotionalState.secondary
            Text(emotions.joinToString(" · "), style = MaterialTheme.typography.titleMedium)
            Text(r.emotionalState.description)

            Text("Summary", fontWeight = FontWeight.Bold)
            Text(r.summary)

            if (r.keyPoints.isNotEmpty()) {
                Text("Key points", fontWeight = FontWeight.Bold)
                r.keyPoints.forEach { Text("• $it") }
            }

            r.music?.let { MusicSection(it) }

            Text(
                r.shownDisclaimer,
                style = MaterialTheme.typography.bodySmall,
                fontStyle = FontStyle.Italic,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun MusicSection(music: MusicPicks) {
    Text("Music for this moment", fontWeight = FontWeight.Bold)
    music.messageSong?.let { SongRow("Sounds like the message", it) }
    music.afterSong?.let { SongRow("To sit with afterwards", it) }
    Text(
        music.note,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun SongRow(label: String, song: SongPick) {
    val uriHandler = LocalUriHandler.current
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
        val year = song.year?.let { " ($it)" } ?: ""
        Text("${song.title} · ${song.artist}$year", style = MaterialTheme.typography.titleSmall)
        if (song.why.isNotBlank()) Text(song.why, style = MaterialTheme.typography.bodySmall)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            // Opens the Spotify / YouTube Music app if installed, otherwise the browser.
            TextButton(onClick = { runCatching { uriHandler.openUri(song.spotifyUrl) } }) { Text("Spotify") }
            TextButton(onClick = { runCatching { uriHandler.openUri(song.youtubeMusicUrl) } }) { Text("YouTube Music") }
        }
    }
}

@Composable
private fun SettingsDialog(state: UiState, viewModel: SummaryViewModel) {
    var url by remember { mutableStateOf(state.serverUrl) }
    var key by remember { mutableStateOf(state.appKey) }
    var name by remember { mutableStateOf(state.myName) }
    AlertDialog(
        onDismissRequest = { viewModel.openSettings(false) },
        title = { Text("Settings") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(url, { url = it }, label = { Text("Server address") }, singleLine = true)
                OutlinedTextField(
                    key, { key = it }, label = { Text("App key") }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                )
                OutlinedTextField(name, { name = it }, label = { Text("Your name in chats") }, singleLine = true)
            }
        },
        confirmButton = { TextButton(onClick = { viewModel.saveSettings(url, key, name) }) { Text("Save") } },
        dismissButton = { TextButton(onClick = { viewModel.openSettings(false) }) { Text("Cancel") } },
    )
}
