package com.honeytranslate.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.honeytranslate.app.SummaryViewModel
import com.honeytranslate.app.UiState
import com.honeytranslate.core.HistoryEntry
import com.honeytranslate.core.SongPick
import com.honeytranslate.core.SongSignal
import com.honeytranslate.core.TasteLearner
import com.honeytranslate.core.TasteLearner.MESSAGE

/**
 * Known songs that say what the message says, in two simple manners:
 * "As it is" (the default) and "Gently" (the same thing, said more softly).
 * Needs a [LocalSongPlayback] above it for in-app play.
 */
@Composable
fun KnownSongs(
    entry: HistoryEntry,
    state: UiState,
    viewModel: SummaryViewModel,
    autoPlayFirst: Boolean = false,
) {
    val music = entry.result.music ?: return
    val asItIs = music.asItIs
    val gently = music.gentleSongs
    if (asItIs.isEmpty() && gently.isEmpty()) return
    var manner by rememberSaveable(entry.id) { mutableStateOf(if (asItIs.isNotEmpty()) "as_it_is" else "gently") }

    Column(Modifier.fillMaxWidth()) {
        if (asItIs.isNotEmpty() && gently.isNotEmpty()) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 4.dp)) {
                MannerChip("As it is", manner == "as_it_is") { manner = "as_it_is" }
                MannerChip("Gently", manner == "gently") { manner = "gently" }
            }
        }
        val songs = if (manner == "gently") gently else asItIs
        songs.forEach { song -> LearningSongRow("", song, MESSAGE, entry.id, state, viewModel) }
    }

    if (autoPlayFirst) {
        val playback = LocalSongPlayback.current
        val first = asItIs.firstOrNull() ?: gently.firstOrNull()
        if (playback != null && first != null) {
            LaunchedEffect(entry.id) {
                viewModel.songPlayed(entry.id, MESSAGE, first)
                playback.play(first)
            }
        }
    }
}

@Composable
private fun MannerChip(text: String, selected: Boolean, onClick: () -> Unit) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(text, style = MaterialTheme.typography.labelLarge) },
        colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = Deep.Honey.copy(alpha = 0.18f),
            selectedLabelColor = Deep.Honey,
        ),
    )
}

@Composable
internal fun LearningSongRow(label: String, song: SongPick, slot: String, entryId: String, state: UiState, viewModel: SummaryViewModel, playerInSheet: Boolean = false) {
    SongRow(
        label,
        song,
        vote = state.taste.votes[TasteLearner.songKey(slot, song)],
        onVote = if (state.extras && state.taste.enabled) { up -> viewModel.songSignal(slot, song, if (up) SongSignal.Up else SongSignal.Down) } else null,
        onPlay = { viewModel.songPlayed(entryId, slot, song) },
        extras = state.extras,
        playerInSheet = playerInSheet,
    )
}
