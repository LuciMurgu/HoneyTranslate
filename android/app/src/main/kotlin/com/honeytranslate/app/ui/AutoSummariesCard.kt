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
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.honeytranslate.app.SummaryViewModel
import com.honeytranslate.app.UiState
import com.honeytranslate.app.auto.KnownApps
import com.honeytranslate.app.auto.NotificationAccess

@Composable
fun AutoSummariesCard(state: UiState, viewModel: SummaryViewModel) {
    val context = LocalContext.current
    val askNotifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Automatic summaries", fontWeight = FontWeight.Bold)
                    Text(
                        "When someone sends a long burst of messages, get a summary notification " +
                            "once they stop typing. Group chats are skipped.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                Spacer(Modifier.padding(4.dp))
                Switch(
                    checked = state.autoEnabled,
                    enabled = state.consentGiven,
                    onCheckedChange = { on ->
                        viewModel.setAutoEnabled(on)
                        if (on && Build.VERSION.SDK_INT >= 33) {
                            askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                        if (on && !state.notificationAccess) NotificationAccess.openSettings(context)
                    },
                )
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
                } else {
                    Text("Notification access is on.", style = MaterialTheme.typography.bodySmall)
                }
                Text("Apps to watch", fontWeight = FontWeight.Bold)
                KnownApps.all.forEach { app ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(
                            checked = app.packageName in state.autoPackages,
                            onCheckedChange = { viewModel.toggleAutoPackage(app.packageName) },
                        )
                        Text(app.label)
                    }
                }
            }
        }
    }
}
