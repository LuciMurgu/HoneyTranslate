package com.honeytranslate.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.HorizontalDivider
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.honeytranslate.app.SummaryViewModel
import com.honeytranslate.app.UiState
import com.honeytranslate.core.HistoryEntry
import com.honeytranslate.core.PulseMath
import com.honeytranslate.core.Reaction

/**
 * "How did this land?" under a summary: one optional tap, plus the pulse lines when
 * the reader turned pulse on. Shows nothing when both are off.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CheckInCard(entry: HistoryEntry, state: UiState, viewModel: SummaryViewModel) {
    // Never on the first summaries: the question appears once the person has settled in.
    val ask = state.extras && state.taste.enabled && state.taste.askCheckIn && state.history.size >= 3
    val pulse = state.pulse.enabled
    if (!ask && !pulse) return

    if (pulse) LaunchedEffect(entry.id) { viewModel.readPulse(entry.id) }

    // No box: a quiet section under the songs, like the rest of the result screen.
    HorizontalDivider(color = Deep.Line, modifier = Modifier.padding(top = 16.dp, bottom = 14.dp))
    Column(Modifier.fillMaxWidth()) {
        SectionLabel(if (ask) "How did this land?" else "Your pulse")
        if (ask) {
            val chosen = Reaction.of(entry.checkIn)
            FlowRow(
                Modifier.padding(top = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Reaction.entries.forEach { r ->
                    Choice(r.label, selected = r == chosen, color = reactionColor(r)) { viewModel.checkIn(entry, r) }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (chosen == null) "Optional. Helps pick the song for afterwards. Stays on this phone."
                    else "Thanks. Tap it again to clear.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f).padding(top = 8.dp),
                )
                if (chosen == null) {
                    TextButton(onClick = { viewModel.setAskCheckIn(false) }) { Text("Don't ask") }
                }
            }
        }
        if (pulse) PulseLines(entry, reading = state.pulse.reading == entry.id) { viewModel.readPulse(entry.id, force = true) }
    }
}

@Composable
private fun PulseLines(entry: HistoryEntry, reading: Boolean, onRetry: () -> Unit) {
    val p = entry.pulse
    val dim = MaterialTheme.colorScheme.onSurfaceVariant
    val lines = buildList {
        p?.messageBpm?.let { add("When it arrived: " + PulseMath.describe(it, p.usualBpm)) }
        p?.listeningBpm?.let { add("While listening: " + PulseMath.describe(it, p.usualBpm)) }
        p?.hrvMs?.let { add("Heart rate variability: $it ms") }
    }
    Text(
        "Pulse",
        style = MaterialTheme.typography.titleSmall,
        modifier = Modifier.padding(top = 12.dp),
    )
    when {
        lines.isNotEmpty() -> lines.forEach {
            Text(it, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 4.dp))
        }
        reading -> Text("Reading…", style = MaterialTheme.typography.bodyMedium, color = dim)
        else -> Text(
            "No watch reading for this time yet. Watches can take a while to sync.",
            style = MaterialTheme.typography.bodyMedium,
            color = dim,
        )
    }
    Text(
        "Shows how stirred up your body was, not what you felt. Moving around raises it too.",
        style = MaterialTheme.typography.bodySmall,
        color = dim,
        modifier = Modifier.padding(top = 6.dp),
    )
    TextButton(enabled = !reading, onClick = onRetry) { Text("Check again") }
}

@Composable
private fun Choice(text: String, selected: Boolean, color: Color, onClick: () -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    Text(
        text,
        style = MaterialTheme.typography.labelLarge,
        color = if (selected) Deep.Night else color,
        modifier = Modifier
            .minimumInteractiveComponentSize() // 48 dp touch target around the pill
            .clip(shape)
            .background(if (selected) color else color.copy(alpha = 0.08f))
            .border(1.dp, color.copy(alpha = if (selected) 1f else 0.35f), shape)
            .semantics { this.selected = selected }
            .clickable(role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 9.dp),
    )
}

private fun reactionColor(r: Reaction): Color = when (r) {
    Reaction.Okay -> Deep.Calm
    Reaction.Tense -> Deep.Honey
    Reaction.Heavy -> Deep.Mind
    Reaction.Overwhelmed -> Deep.Rose
}
