package com.honeytranslate.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.honeytranslate.app.Screen
import com.honeytranslate.app.SummaryViewModel
import com.honeytranslate.app.UiState

/** "Make it yours": the optional extras, in one calm list. Each is one tap and can be undone. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ImproveScreen(state: UiState, viewModel: SummaryViewModel) {
    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            TopAppBar(
                title = { Text("Make it yours", style = MaterialTheme.typography.titleLarge) },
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
                .padding(horizontal = 24.dp),
        ) {
            Text(
                "All optional. Everything here stays on this phone.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 12.dp),
            )
            LinkRow("Artists you love", "A few names help pick songs that sound like you.") { viewModel.openTaste() }
            HorizontalDivider(color = Deep.Line)
            SwitchRow(
                "More about each message and song",
                "Key points, thumbs up or down, song style options and Peek the waves.",
                state.extras,
                viewModel::setExtras,
            )
            HorizontalDivider(color = Deep.Line)
            Row(
                Modifier
                    .fillMaxWidth()
                    .toggleable(
                        value = state.taste.askCheckIn,
                        role = Role.Switch,
                        onValueChange = viewModel::setAskCheckIn,
                    )
                    .heightIn(min = 72.dp)
                    .padding(vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Ask how a message landed", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "One tap inside a message. It helps choose the songs. Needs the switch above.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.width(12.dp))
                Switch(checked = state.taste.askCheckIn, onCheckedChange = null)
            }
            HorizontalDivider(color = Deep.Line)
            Spacer(Modifier.height(12.dp))
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                MusicTasteCard(state, viewModel)
                ListeningCard(state, viewModel)
                PulseCard(state, viewModel)
                NameCard(state.myName, viewModel::saveMyName)
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun LinkRow(title: String, line: String, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .heightIn(min = 72.dp)
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(line, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = Deep.TextDim)
    }
}

/** Shown on Home once, after a couple of summaries: an offer, never a nag. */
@Composable
fun ImproveInvite(viewModel: SummaryViewModel) {
    DeepCard(modifier = Modifier.padding(top = 12.dp), padding = androidx.compose.foundation.layout.PaddingValues(start = 18.dp, end = 6.dp, top = 14.dp, bottom = 6.dp)) {
        Text("Want it to fit you better?", style = MaterialTheme.typography.titleSmall)
        Text(
            "A few optional extras for songs and summaries. Takes a minute.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            androidx.compose.material3.TextButton(onClick = viewModel::answerImproveInvite) { Text("No thanks", color = Deep.TextDim) }
            androidx.compose.material3.TextButton(onClick = viewModel::openImprove) { Text("Show me") }
        }
    }
}

@Composable
private fun SwitchRow(title: String, line: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .toggleable(value = checked, role = Role.Switch, onValueChange = onChange)
            .heightIn(min = 72.dp)
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(line, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = null)
    }
}
