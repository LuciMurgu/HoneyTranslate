package com.honeytranslate.app.ui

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
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import com.honeytranslate.app.BuildConfig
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
            AutoSummariesCard(state, viewModel)
            NameCard(state.myName, viewModel::saveMyName)
            HistoryCard(state.history.size, viewModel::clearHistory)
            DeveloperCard(state, viewModel)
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
                    "Headings use the Fraunces typeface (SIL Open Font License).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 10.dp),
                )
            }
            Spacer(Modifier.height(24.dp))
        }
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
        SectionLabel("Recent waves")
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
