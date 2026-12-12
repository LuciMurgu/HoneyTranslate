package com.honeytranslate.app.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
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
import com.honeytranslate.app.auto.NotificationAccess
import com.honeytranslate.app.listen.YouTubeConnect
import java.text.DateFormat
import java.util.Date

/** Shown before Google's own consent screen (Play / Google API prominent disclosure). */
private val YOUTUBE_USE_TEXT = listOf(
    "Honey Translate will ask Google for read-only access to your YouTube account.",
    "It reads the videos you liked and your own playlists, keeps only the music, and saves just the " +
        "artists' names on this phone. Video titles, your watch history and your account details are not saved.",
    "Up to 10 of these artist names go with a summary request so the songs fit you. Our server uses them " +
        "in memory and doesn't store them. Nothing from YouTube is used for ads or shared with anyone else.",
    "Disconnect here any time: the names are deleted and the app's access to your account is removed.",
)

private val NOW_PLAYING_USE_TEXT = listOf(
    "When a song plays in Spotify, YouTube Music or another music app, Honey Translate notes the artist " +
        "after about 30 seconds. Only artist names are saved, on this phone. Song titles are not kept, " +
        "and podcasts are skipped.",
    "Up to 10 artist names go with a summary request so the songs fit you. Our server doesn't store them.",
    "Android shares what's playing only with apps that have notification access, so Android may ask " +
        "you to allow it. This feature uses only the music information. Messages are read only if you " +
        "also turn on Automatic summaries.",
    "Turn it off here any time and what it learned is deleted.",
)

/**
 * Settings > Learn from your listening. Two optional sources, each off until the
 * listener turns it on and agrees to its own explanation.
 */
@Composable
fun ListeningCard(state: UiState, viewModel: SummaryViewModel) {
    val context = LocalContext.current
    val t = state.taste
    val l = t.listening
    val offerYouTube = remember { YouTubeConnect.offered(context) }
    var explainYouTube by remember { mutableStateOf(false) }
    var explainPlaying by remember { mutableStateOf(false) }
    var confirmDisconnect by remember { mutableStateOf(false) }

    val consent = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        viewModel.onYouTubeConsent(result.data)
    }
    fun connect() = viewModel.connectYouTube { pending ->
        runCatching { consent.launch(IntentSenderRequest.Builder(pending.intentSender).build()) }
    }

    DeepCard {
        SectionLabel("Learn from your listening")
        Text("Start from songs you already love", style = MaterialTheme.typography.titleMedium)
        Text(
            if (!t.enabled) "Turn on \"Songs that fit you\" above to use this."
            else "Optional. Only artist names are kept, on this phone.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 4.dp),
        )

        if (offerYouTube) {
            Column(Modifier.padding(top = 14.dp)) {
                Text("YouTube likes", style = MaterialTheme.typography.bodyMedium)
                val at = l.youtubeAt
                Text(
                    when {
                        state.youtubeBusy -> "Reading your liked music…"
                        at != null -> "${l.youtubeSongs} song${if (l.youtubeSongs == 1) "" else "s"} found, " +
                            "${l.youtube.size} artist${if (l.youtube.size == 1) "" else "s"} · " +
                            DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(at))
                        else -> "Music you liked and saved in playlists on YouTube."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                state.youtubeError?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 4.dp))
                }
                Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (at == null) {
                        OutlinedButton(enabled = t.enabled && !state.youtubeBusy, onClick = { explainYouTube = true }) {
                            Text("Connect YouTube")
                        }
                    } else {
                        OutlinedButton(enabled = t.enabled && !state.youtubeBusy, onClick = { connect() }) { Text("Refresh") }
                        TextButton(enabled = !state.youtubeBusy, onClick = { confirmDisconnect = true }) { Text("Disconnect") }
                    }
                }
            }
        }

        Row(Modifier.switchRow(checked = t.enabled && l.nowPlaying, enabled = t.enabled, onChange = { on -> if (on) explainPlaying = true else viewModel.setNowPlaying(false) }).padding(top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("What you play", style = MaterialTheme.typography.bodyMedium)
                val count = l.played.size
                Text(
                    when {
                        l.nowPlaying && !state.notificationAccess -> "Waiting for notification access."
                        l.nowPlaying && count > 0 -> "On. $count artist${if (count == 1) "" else "s"} so far."
                        l.nowPlaying -> "On. Learns as you listen."
                        else -> "Artists you play in Spotify, YouTube Music and other music apps."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(checked = t.enabled && l.nowPlaying, enabled = t.enabled, onCheckedChange = null)
        }
        if (t.enabled && l.nowPlaying && !state.notificationAccess) {
            OutlinedButton(onClick = { NotificationAccess.openSettings(context) }, modifier = Modifier.padding(top = 6.dp)) {
                Text("Allow notification access")
            }
        }
    }

    if (explainYouTube) {
        UseDialog("Connect YouTube?", YOUTUBE_USE_TEXT, onDismiss = { explainYouTube = false }) {
            explainYouTube = false
            connect()
        }
    }
    if (explainPlaying) {
        UseDialog("Learn from what you play?", NOW_PLAYING_USE_TEXT, onDismiss = { explainPlaying = false }) {
            explainPlaying = false
            viewModel.setNowPlaying(true)
            if (!state.notificationAccess) NotificationAccess.openSettings(context)
        }
    }
    if (confirmDisconnect) {
        AlertDialog(
            onDismissRequest = { confirmDisconnect = false },
            title = { Text("Disconnect YouTube?") },
            text = { Text("The artists found on YouTube are deleted from this phone and the app's access to your account is removed.") },
            confirmButton = { TextButton(onClick = { confirmDisconnect = false; viewModel.disconnectYouTube() }) { Text("Disconnect") } },
            dismissButton = { TextButton(onClick = { confirmDisconnect = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun UseDialog(title: String, lines: List<String>, onDismiss: () -> Unit, onAgree: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                lines.forEach { Text(it, style = MaterialTheme.typography.bodyMedium) }
            }
        },
        confirmButton = { TextButton(onClick = onAgree) { Text("Agree and continue") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Not now") } },
    )
}
