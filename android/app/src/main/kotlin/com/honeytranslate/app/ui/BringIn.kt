package com.honeytranslate.app.ui

import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.honeytranslate.app.R
import com.honeytranslate.app.SummaryViewModel
import com.honeytranslate.app.auto.OpenChat
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * The guided way in for the test build (no automatic reading): share from WhatsApp first,
 * then copy and paste, then whole chats and screenshots. The clipboard's text is read only
 * when the person taps; on coming back to the app only Android's description of the clip is
 * looked at (is it text, and is it new), which reads nothing.
 */
object CopiedText {
    /** Copy time of the clip already used or waved away, so it isn't offered again. */
    var handled = 0L

    /** Copy time of a text clip the app hasn't offered yet, or null. Reads no content. */
    fun fresh(context: Context): Long? {
        val cm = context.getSystemService(ClipboardManager::class.java) ?: return null
        val d = runCatching { cm.primaryClipDescription }.getOrNull() ?: return null
        if (!d.hasMimeType(ClipDescription.MIMETYPE_TEXT_PLAIN) && !d.hasMimeType("text/*")) return null
        val ts = d.timestamp
        return ts.takeIf { it > handled }
    }
}

/** One tap: whatever was copied goes straight to a summary. Nothing copied: the paste box. */
fun pasteNow(context: Context, viewModel: SummaryViewModel) {
    val cm = context.getSystemService(ClipboardManager::class.java)
    CopiedText.handled = runCatching { cm?.primaryClipDescription?.timestamp }.getOrNull() ?: CopiedText.handled
    val text = readClipboardText(context)
    if (text != null && text.trim().length >= 2) {
        viewModel.onSharedText(text)
    } else {
        Toast.makeText(context, "Nothing copied yet. Paste or type the message here.", Toast.LENGTH_LONG).show()
        viewModel.openPaste(null)
    }
}

/** True while there is newly copied text to offer (checked each time the app comes back). */
@Composable
fun rememberFreshCopy(): Pair<Boolean, () -> Unit> {
    val context = LocalContext.current
    var ts by remember { mutableLongStateOf(0L) }
    val scope = rememberCoroutineScope()
    LifecycleResumeEffect(Unit) {
        // Android only shows the clipboard to the app in front; give the window a moment.
        val job = scope.launch {
            repeat(3) {
                delay(400)
                CopiedText.fresh(context)?.let { ts = it; return@launch }
            }
            ts = 0L
        }
        onPauseOrDispose { job.cancel() }
    }
    val show = ts != 0L && ts > CopiedText.handled
    return show to { CopiedText.handled = ts; ts = 0L }
}

/** "Press and hold › Share › Honey Test" as small pills. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ShareSteps(modifier: Modifier = Modifier) {
    val appName = stringResource(R.string.app_name)
    val steps = listOf("Press and hold the message", "Share", appName)
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = modifier.semantics(mergeDescendants = true) {
            contentDescription = "In WhatsApp, press and hold the message, tap Share, then $appName."
        },
    ) {
        steps.forEachIndexed { i, s ->
            Text(
                s,
                style = MaterialTheme.typography.labelLarge,
                color = if (i == steps.lastIndex) Deep.Honey else MaterialTheme.colorScheme.onSurface,
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(Deep.CardHigh)
                    .padding(horizontal = 12.dp, vertical = 6.dp),
            )
            if (i < steps.lastIndex) Text("›", color = Deep.TextDim, modifier = Modifier.align(Alignment.CenterVertically))
        }
    }
}

/** Shown right after the person comes back with something copied. */
@Composable
fun CopiedOffer(viewModel: SummaryViewModel, onDismiss: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    DeepCard(modifier = modifier.padding(bottom = 8.dp)) {
        Text("You copied something", style = MaterialTheme.typography.titleMedium)
        Text(
            "Read it now? It goes to the AI only when you tap.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 2.dp),
        )
        Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Button(onClick = { onDismiss(); pasteNow(context, viewModel) }) { Text("Read what I copied") }
            TextButton(onClick = onDismiss) { Text("Not now", color = Deep.TextDim) }
        }
    }
}

/**
 * The always-visible "how to bring a message in" for the test build: share first (the
 * easiest), then copy and paste, then whole chats and screenshots.
 */
@Composable
fun BringInCard(viewModel: SummaryViewModel, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var wentToWhatsApp by remember { mutableStateOf(false) }
    DeepCard(modifier = modifier.padding(bottom = 8.dp)) {
        Text("Got a long message?", style = MaterialTheme.typography.titleMedium)
        Text(
            if (wentToWhatsApp) "In WhatsApp, share it to ${stringResource(R.string.app_name)} like this. Or copy it, come back and tap Paste."
            else "Easiest: share it from WhatsApp.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 2.dp, bottom = 8.dp),
        )
        ShareSteps()
        Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { wentToWhatsApp = true; OpenChat.openOrSay(context, null, "") }) { Text("Open WhatsApp") }
            OutlinedButton(onClick = { pasteNow(context, viewModel) }) { Text("Paste") }
        }
        TextButton(onClick = viewModel::openPast, modifier = Modifier.padding(top = 2.dp)) {
            Text("A whole chat or screenshots")
        }
    }
}

/** The first-run version: the same three ways, bigger, with the steps spelled out. */
@Composable
fun BringInFirstRun(viewModel: SummaryViewModel) {
    val context = LocalContext.current
    val appName = stringResource(R.string.app_name)
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Easiest: share it from WhatsApp", style = MaterialTheme.typography.titleMedium)
        ShareSteps()
        Button(
            onClick = { viewModel.finishOnboarding(); OpenChat.openOrSay(context, null, "") },
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp).height(52.dp),
        ) { Text("Open WhatsApp", style = MaterialTheme.typography.titleMedium) }
        Text(
            "The summary opens here by itself. Or copy the message in WhatsApp, come back to $appName and tap Paste.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        OutlinedButton(
            onClick = { viewModel.finishOnboarding(); pasteNow(context, viewModel) },
            modifier = Modifier.fillMaxWidth().height(52.dp),
        ) { Text("Paste what I copied") }
    }
}
