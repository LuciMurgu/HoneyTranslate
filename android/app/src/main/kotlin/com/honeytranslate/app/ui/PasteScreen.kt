package com.honeytranslate.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.honeytranslate.app.SummaryViewModel
import com.honeytranslate.app.UiState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PasteScreen(state: UiState, viewModel: SummaryViewModel) {
    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            TopAppBar(
                title = { Text(if (state.pasteMine) "Your message" else "Messages to read") },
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
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (state.loading) {
                Reading(if (state.pasteMine) "Reading your message…" else "Reading the messages…")
                return@Column
            }
            // Whose words these are: someone else's messages, or one the reader wrote.
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                listOf(false to "Their messages", true to "My message").forEachIndexed { i, (mine, label) ->
                    SegmentedButton(
                        selected = state.pasteMine == mine,
                        onClick = { viewModel.setPasteMine(mine) },
                        shape = SegmentedButtonDefaults.itemShape(i, 2),
                        icon = {},
                    ) { Text(label) }
                }
            }
            Text(
                if (state.pasteMine) {
                    "Paste something you wrote, sent or not yet, to see how it may come across and the songs " +
                        "that go with it. It's only a reading: no suggestions, and nothing is kept but the AI summary."
                } else {
                    "Paste a conversation copied from a chat, or share it straight from the chat app."
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedTextField(
                value = state.input,
                onValueChange = viewModel::onInputChange,
                modifier = Modifier.fillMaxWidth().heightIn(min = 220.dp, max = 420.dp),
                label = { Text(if (state.pasteMine) "Your message" else "Messages") },
            )
            state.error?.let {
                Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
            }
            Button(
                onClick = { viewModel.summarize() },
                enabled = state.input.isNotBlank(),
                modifier = Modifier.fillMaxWidth().height(52.dp),
            ) { Text(if (state.pasteMine) "Get the vibe" else "Read it for me", style = MaterialTheme.typography.titleMedium) }
            if (state.input.isNotBlank()) {
                TextButton(onClick = { viewModel.onInputChange("") }, modifier = Modifier.align(Alignment.CenterHorizontally)) {
                    Text("Clear")
                }
            }
        }
    }
}

@Composable
internal fun Reading(title: String = "Reading the messages…") {
    Column(
        Modifier.fillMaxWidth().padding(top = 80.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        WaveView(
            WaveSpec(amplitude = 0.35f, frequency = 2.5f),
            colors = listOf(Deep.Honey, Deep.Mind),
            modifier = Modifier.fillMaxWidth().height(120.dp),
            settle = false,
            description = "Reading the messages",
        )
        Text(title, style = MaterialTheme.typography.titleLarge, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        Text(
            "Take a breath. This usually takes a few seconds.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
