package com.honeytranslate.app.ui

import androidx.compose.ui.draw.clip
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import android.content.Context
import android.content.pm.ApplicationInfo
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import com.honeytranslate.app.BuildConfig
import com.honeytranslate.app.Screen
import com.honeytranslate.app.SummaryViewModel
import com.honeytranslate.app.UiState
import com.honeytranslate.core.FALLBACK_DISCLAIMER

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(state: UiState, viewModel: SummaryViewModel) {
    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            TopAppBar(
                title = { Text("Settings", style = MaterialTheme.typography.titleLarge) },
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
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (BuildConfig.AUTO_READ) AutoSummariesCard(state, viewModel)
            else DeepCard {
                // Test build installed from a file: no automatic reading of chat apps.
                SectionLabel("Bring in messages")
                Text(
                    "This test version doesn't read WhatsApp by itself. Share a message to Honey Test " +
                        "(press and hold it in WhatsApp, then Share), paste it, or bring in an exported " +
                        "chat or a screenshot from the menu.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
            // Always reachable here, even after "No thanks" on the invite in the list.
            DeepCard {
                Row(
                    Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).clickable { viewModel.openImprove() },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Make it yours", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "More about each message and song, your music, check-ins.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = Deep.TextDim)
                }
            }
            MusicTasteCard(state, viewModel)
            if (BuildConfig.AUTO_READ) ListeningCard(state, viewModel)
            PulseCard(state, viewModel)
            NameCard(state.myName, viewModel::saveMyName)
            HistoryCard(state.history.size, viewModel::clearHistory)
            // Only test builds can change the server; real users never see this.
            if (isDebuggable(LocalContext.current)) DeveloperCard(state, viewModel)
            DeepCard {
                SectionLabel("About")
                Text(FALLBACK_DISCLAIMER, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (BuildConfig.PRIVACY_POLICY_URL.isNotBlank()) {
                    val uriHandler = LocalUriHandler.current
                    TextButton(
                        onClick = { runCatching { uriHandler.openUri(BuildConfig.PRIVACY_POLICY_URL) } },
                        modifier = Modifier.padding(top = 6.dp),
                    ) { Text("Privacy policy") }
                }
                // Required by YouTube's API terms, because songs can play in YouTube's embedded player.
                val links = LocalUriHandler.current
                Text(
                    "Songs played in the app use YouTube's player. By playing them you agree to " +
                        "YouTube's Terms of Service; Google's Privacy Policy applies to the player.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 10.dp),
                )
                Row {
                    TextButton(onClick = { runCatching { links.openUri("https://www.youtube.com/t/terms") } }) {
                        Text("YouTube Terms")
                    }
                    TextButton(onClick = { runCatching { links.openUri("https://policies.google.com/privacy") } }) {
                        Text("Google Privacy Policy")
                    }
                }
                Text(
                    "Headings use the Inter Tight typeface (SIL Open Font License).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 10.dp),
                )
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

/** The listener's music taste: what's saved, edit it, turn learning off, or forget it all. */
@Composable
private fun MusicTasteCard(state: UiState, viewModel: SummaryViewModel) {
    val t = state.taste
    var confirm by remember { mutableStateOf(false) }
    val votes = t.votes.size
    DeepCard {
        Row(Modifier.switchRow(checked = t.enabled, onChange = viewModel::setPersonalize), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                SectionLabel("Your music")
                Text("Songs that fit you", style = MaterialTheme.typography.titleMedium)
            }
            Switch(checked = t.enabled, onCheckedChange = null)
        }
        val summary = buildList {
            t.afterGoal?.let { g -> add(NEEDS.firstOrNull { it.first == g }?.second ?: g) }
            t.era?.let { add(it) }
            if (t.artists.isNotEmpty()) add(t.artists.joinToString(", "))
            if (votes > 0) add("$votes song${if (votes == 1) "" else "s"} rated")
            val checkIns = t.reactions.values.sumOf { it.n.toDouble() }.toInt()
            if (checkIns > 0) add("$checkIns check-in${if (checkIns == 1) "" else "s"}")
        }.joinToString(" · ")
        Text(
            if (!t.enabled) "Off. Songs are picked for the message only, and nothing about your taste is sent."
            else (summary.ifBlank { "Not set yet. Songs lean to older music until you tell it more." }) +
                "\nKept on this phone. Sent with a summary only to pick songs, never saved.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 6.dp),
        )
        Row(Modifier.switchRow(checked = t.enabled && t.askCheckIn, enabled = t.enabled, onChange = viewModel::setAskCheckIn).padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Ask how a summary landed", style = MaterialTheme.typography.bodyMedium)
                Text(
                    "One optional tap. Helps pick the song for afterwards.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(checked = t.enabled && t.askCheckIn, enabled = t.enabled, onCheckedChange = null)
        }
        // Shown only once the reader has answered the pop-up, so there's something to change.
        if (state.songMaker.options?.lyricsAvailable == true && state.songMaker.wordsConsent != null) {
            Row(Modifier.switchRow(checked = state.songMaker.wordsConsent == true, onChange = viewModel::setSongWords).padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Made songs with words", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        "The summary goes to the AI to write the words; only the words go to the music service.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(checked = state.songMaker.wordsConsent == true, onCheckedChange = null)
            }
        }
        if (state.songMaker.options?.lyricsAvailable == true) {
            Row(Modifier.switchRow(checked = state.songMaker.messageWords, onChange = viewModel::setMessageWords).padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Use words from the message", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        "Off: songs never contain the sender's words. On: up to two short phrases, personal use only.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(checked = state.songMaker.messageWords, onCheckedChange = null)
            }
            if (state.songMaker.askMessageWords) MessageWordsDialog(viewModel)
        }
        Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(enabled = t.enabled, onClick = { viewModel.navigate(Screen.Taste) }) { Text("Edit") }
            TextButton(enabled = t.hasAnswers || votes > 0 || t.beliefs.isNotEmpty() || t.reactions.isNotEmpty() ||
                t.listening.played.isNotEmpty() || t.listening.youtube.isNotEmpty(), onClick = { confirm = true }) { Text("Forget my taste") }
        }
    }
    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text("Forget your music taste?") },
            text = { Text("This removes your answers and everything learned from your thumbs and your listening on this phone.") },
            confirmButton = { TextButton(onClick = { confirm = false; viewModel.resetTaste() }) { Text("Forget") } },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun NameCard(saved: String, onSave: (String) -> Unit) {
    var name by remember(saved) { mutableStateOf(saved) }
    DeepCard {
        SectionLabel("Your name in chats")
        Text(
            "So the messages you wrote are marked as yours when you paste a conversation.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(name, { name = it }, singleLine = true, modifier = Modifier.weight(1f), label = { Text("Name") })
            TextButton(enabled = name.trim() != saved, onClick = { onSave(name) }) { Text("Save") }
        }
    }
}

@Composable
private fun HistoryCard(count: Int, onClear: () -> Unit) {
    var confirm by remember { mutableStateOf(false) }
    DeepCard {
        SectionLabel("Recent summaries")
        Text(
            "Only the AI summaries are kept, never your messages. They stay on this phone and " +
                "are deleted after 7 days. Saved now: $count.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        OutlinedButton(enabled = count > 0, onClick = { confirm = true }, modifier = Modifier.padding(top = 10.dp)) {
            Text("Delete all summaries")
        }
    }
    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text("Delete all summaries?") },
            text = { Text("This removes every saved summary from this phone.") },
            confirmButton = { TextButton(onClick = { confirm = false; onClear() }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text("Cancel") } },
        )
    }
}

private fun isDebuggable(context: Context): Boolean =
    context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0

/** Server address and key. Hidden by default: ordinary users never need them. */
@Composable
private fun DeveloperCard(state: UiState, viewModel: SummaryViewModel) {
    var open by remember { mutableStateOf(false) }
    var url by remember(state.serverUrl) { mutableStateOf(state.serverUrl) }
    var key by remember(state.appKey) { mutableStateOf(state.appKey) }
    DeepCard {
        Row(Modifier.fillMaxWidth().clickable { open = !open }, verticalAlignment = Alignment.CenterVertically) {
            Text("Developer options", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            Icon(
                if (open) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
                contentDescription = null,
                tint = Deep.TextDim,
            )
        }
        AnimatedVisibility(open) {
            Column(Modifier.padding(top = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(url, { url = it }, label = { Text("Server address") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(key, { key = it }, label = { Text("App key") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                TextButton(
                    enabled = url.trim() != state.serverUrl || key.trim() != state.appKey,
                    onClick = { viewModel.saveServer(url, key) },
                ) { Text("Save") }
            }
        }
    }
}
