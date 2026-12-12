package com.honeytranslate.app.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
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
import com.honeytranslate.app.pulse.HealthPulse
import com.honeytranslate.app.pulse.HealthPulse.Availability
import com.honeytranslate.app.pulse.PULSE_USE_TEXT

/**
 * Settings > Pulse. Off by default. Turning it on first explains, in full, what is
 * read and where it goes (Play's prominent-disclosure rule), then hands over to
 * Health Connect's own permission screen.
 */
@Composable
fun PulseCard(state: UiState, viewModel: SummaryViewModel) {
    val p = state.pulse
    val context = LocalContext.current
    var explain by remember { mutableStateOf(false) }
    var denied by remember { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(HealthPulse.permissionContract()) { granted ->
        viewModel.onPulsePermissionResult(granted)
        denied = HealthPulse.PERMISSIONS.none { it in granted }
    }

    DeepCard {
        Row(Modifier.switchRow(checked = p.enabled, enabled = p.enabled || p.availability == Availability.Ready, onChange = { on -> if (on) explain = true else viewModel.turnPulseOff() }), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                SectionLabel("Pulse")
                Text("Heart rate from your watch", style = MaterialTheme.typography.titleMedium)
            }
            Switch(checked = p.enabled, enabled = p.enabled || p.availability == Availability.Ready, onCheckedChange = null)
        }
        val text = when {
            p.enabled -> "On. Shown under each summary, kept on this phone, never sent anywhere."
            p.availability == Availability.Unsupported -> "Needs Android 9 or newer with Health Connect."
            denied -> "Health Connect didn't give access, so pulse stays off."
            else -> "Optional. For watches that share heart rate with Health Connect. " +
                "See how your pulse moved when a message arrived and while you listened."
        }
        Text(
            text,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 6.dp),
        )
        if (!p.enabled && p.availability == Availability.NeedsInstall) {
            OutlinedButton(
                onClick = { runCatching { context.startActivity(HealthPulse.installIntent()) } },
                modifier = Modifier.padding(top = 8.dp),
            ) { Text("Get Health Connect") }
        }
    }

    if (explain) {
        AlertDialog(
            onDismissRequest = { explain = false },
            title = { Text("Turn on pulse?") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    PULSE_USE_TEXT.forEach { Text(it, style = MaterialTheme.typography.bodyMedium) }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    explain = false
                    runCatching { launcher.launch(HealthPulse.PERMISSIONS) }
                }) { Text("Continue") }
            },
            dismissButton = { TextButton(onClick = { explain = false }) { Text("Not now") } },
        )
    }
}
