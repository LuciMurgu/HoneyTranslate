package com.honeytranslate.app.ui

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.honeytranslate.app.SummaryViewModel
import com.honeytranslate.app.UiState
import com.honeytranslate.app.auto.KnownApps
import com.honeytranslate.app.auto.NotificationAccess

@Composable
fun AutoSummariesCard(state: UiState, viewModel: SummaryViewModel) {
    val context = LocalContext.current
    val askNotifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    var showDisclosure by remember { mutableStateOf(false) }

    if (showDisclosure) {
        // Google Play "prominent disclosure": shown in the app, before Android's own
        // permission screen, saying what is read, where it goes, and needing a tap.
        AlertDialog(
            onDismissRequest = { showDisclosure = false },
            title = { Text("Read incoming messages?") },
            text = {
                Text(
                    "Honey Translate will read the notifications of the chat apps you pick below, " +
                        "including the text of incoming one-to-one messages and the sender's name.\n\n" +
                        "When someone sends a long burst of messages, that text is sent to the Honey " +
                        "Translate server and to Anthropic's Claude AI to make a summary. It is kept " +
                        "in memory only and is not stored by Honey Translate; only the summary is kept " +
                        "on this phone, for 7 days. Group chats and short " +
                        "exchanges are skipped.\n\n" +
                        "Android will ask you to allow notification access next. You can turn this off " +
                        "here at any time."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showDisclosure = false
                    viewModel.setAutoEnabled(true)
                    if (Build.VERSION.SDK_INT >= 33) askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                    if (!state.notificationAccess) NotificationAccess.openSettings(context)
                }) { Text("Agree and continue") }
            },
            dismissButton = { TextButton(onClick = { showDisclosure = false }) { Text("No thanks") } },
        )
    }

    DeepCard {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.switchRow(checked = state.autoEnabled, onChange = { on ->
                        if (on) showDisclosure = true else viewModel.setAutoEnabled(false)
                    }), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Connect WhatsApp", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Long messages from the people you choose wait in your list once they stop " +
                            "typing. Group chats and muted chats aren't seen.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                Spacer(Modifier.padding(4.dp))
                Switch(checked = state.autoEnabled, onCheckedChange = null)
            }

            if (state.autoEnabled) {
                if (!state.notificationAccess) {
                    Text(
                        "Honey Translate needs notification access to read incoming messages. " +
                            "Android will ask you to confirm.",
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                    )
                    OutlinedButton(onClick = { NotificationAccess.openSettings(context) }) {
                        Text("Grant notification access")
                    }
                } else if (state.people.isEmpty() && !state.everyone) {
                    Text(
                        "Choose someone below. Until then, nothing is read.",
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                    )
                } else {
                    Text("Connected.", style = MaterialTheme.typography.bodySmall)
                }
                Text("Whose messages", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 8.dp))
                Text(
                    "Only these people's long messages are read. Anyone else's are ignored as they arrive.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 6.dp),
                )
                PeoplePicker(state, viewModel)
                Text("Also read from", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 8.dp))
                KnownApps.all.forEach { app ->
                    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).checkboxRow(checked = app.packageName in state.autoPackages, onChange = { _ -> viewModel.toggleAutoPackage(app.packageName) }), verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = app.packageName in state.autoPackages, onCheckedChange = null)
                        Text(app.label)
                    }
                }
            }
        }
    }
}
