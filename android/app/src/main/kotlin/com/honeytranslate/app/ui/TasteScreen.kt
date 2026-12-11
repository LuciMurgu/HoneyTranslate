package com.honeytranslate.app.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material3.IconButton
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.activity.compose.BackHandler
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.honeytranslate.core.TasteLearner
import com.honeytranslate.core.TasteProfile

private data class Choice(val key: String, val title: String, val line: String, val color: Color)

private val Goals = listOf(
    Choice("calm", "Calm me down", "Slow, quiet, settled", Deep.Calm),
    Choice("lift", "Lift me a little", "Warmer, gently hopeful", Deep.Honey),
    Choice("feel", "Let me feel it first", "Close to the feeling, then easing", Deep.Mind),
)

private val EraLabels = mapOf(
    "1960s" to "60s", "1970s" to "70s", "1980s" to "80s", "1990s" to "90s",
    "2000s" to "2000s", "2010s" to "2010s", "2020s" to "Today",
)

/**
 * Three quick questions so songs fit the listener: one tap, one tap, optional names.
 * Each tap moves on by itself. Skip is always one tap away. About 15 seconds.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TasteScreen(
    saved: TasteProfile,
    onDone: (era: String?, artists: List<String>, afterGoal: String?) -> Unit,
    onSkip: () -> Unit,
    onBack: () -> Unit = onSkip,
) {
    var step by remember { mutableIntStateOf(0) }
    var goal by remember { mutableStateOf(saved.afterGoal) }
    var era by remember { mutableStateOf(saved.era) }
    val artists = remember { mutableStateListOf<String>().apply { addAll(saved.artists) } }
    // Hoisted so a name typed but not yet added still counts when Done is tapped.
    var typed by remember { mutableStateOf("") }

    Column(
        Modifier
            .fillMaxSize()
            .safeDrawingPadding()
            .imePadding()
            .padding(horizontal = 24.dp),
    ) {
        // Back steps back through the questions first, then leaves (same as Skip).
        BackHandler(enabled = step > 0) { step-- }
        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { if (step > 0) step-- else onBack() }, modifier = Modifier.padding(end = 4.dp)) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = Deep.TextDim)
            }
            StepDots(step, 3)
            Spacer(Modifier.weight(1f))
            TextButton(onClick = onSkip) { Text("Skip", color = Deep.TextDim) }
        }
        AnimatedContent(
            targetState = step,
            transitionSpec = { (fadeIn() + slideInHorizontally { it / 6 }) togetherWith fadeOut() },
            label = "taste-step",
            modifier = Modifier.weight(1f),
        ) { s ->
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                Spacer(Modifier.height(16.dp))
                when (s) {
                    0 -> {
                        Question("After a hard message,", "music should…")
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Goals.forEach { c ->
                                ChoiceRow(c, selected = goal == c.key) { goal = c.key; step = 1 }
                            }
                        }
                    }
                    1 -> {
                        Question("Which years", "sound like you?")
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            TasteLearner.ERAS.forEach { e ->
                                Pill(EraLabels[e] ?: e, selected = era == e) { era = e; step = 2 }
                            }
                            Pill("A bit of everything", selected = false) { era = null; step = 2 }
                        }
                    }
                    else -> {
                        Question("A few artists", "you love")
                        Text(
                            "Optional. Up to ${TasteLearner.MAX_ARTISTS}.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = Deep.TextDim,
                        )
                        Spacer(Modifier.height(14.dp))
                        ArtistInput(artists, typed) { typed = it }
                    }
                }
            }
        }
        if (step == 2) {
            Button(
                onClick = { onDone(era, artists.toList() + typed, goal) },
                modifier = Modifier.fillMaxWidth().height(52.dp),
            ) { Text("Done", style = MaterialTheme.typography.titleMedium) }
        } else if (step > 0) {
            TextButton(onClick = { step -= 1 }) { Text("Back", color = Deep.TextDim) }
        }
        Text(
            "Kept on this phone. Sent with a summary only to pick songs, never saved. " +
                "Your thumbs on songs teach it more. Change it any time in Settings.",
            style = MaterialTheme.typography.bodySmall,
            color = Deep.TextDim,
            modifier = Modifier.padding(vertical = 14.dp),
        )
    }
}

@Composable
private fun Question(first: String, second: String) {
    Text(first, style = MaterialTheme.typography.headlineMedium)
    Text(second, style = MaterialTheme.typography.headlineMedium, color = Deep.Honey)
    Spacer(Modifier.height(28.dp))
}

@Composable
private fun StepDots(current: Int, count: Int) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        repeat(count) { i ->
            Box(
                Modifier
                    .height(6.dp)
                    .width(if (i == current) 18.dp else 6.dp)
                    .clip(CircleShape)
                    .background(if (i <= current) Deep.Honey else Deep.Line)
            )
        }
    }
}

@Composable
private fun ChoiceRow(c: Choice, selected: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(20.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(if (selected) c.color.copy(alpha = 0.12f) else Deep.Card.copy(alpha = 0.85f))
            .border(1.dp, if (selected) c.color.copy(alpha = 0.6f) else Deep.Line, shape)
            .clickable(role = Role.RadioButton, onClick = onClick)
            .semantics { this.selected = selected }
            .padding(horizontal = 18.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(10.dp).clip(CircleShape).background(c.color))
        Column(Modifier.padding(start = 14.dp)) {
            Text(c.title, style = MaterialTheme.typography.titleMedium)
            Text(c.line, style = MaterialTheme.typography.bodyMedium, color = Deep.TextDim)
        }
    }
}

@Composable
private fun Pill(text: String, selected: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(22.dp)
    Text(
        text,
        style = MaterialTheme.typography.titleMedium,
        color = if (selected) Deep.Honey else Deep.Text,
        modifier = Modifier
            .clip(shape)
            .background(if (selected) Deep.Honey.copy(alpha = 0.12f) else Deep.Card.copy(alpha = 0.85f))
            .border(1.dp, if (selected) Deep.Honey.copy(alpha = 0.6f) else Deep.Line, shape)
            .clickable(role = Role.RadioButton, onClick = onClick)
            .semantics { this.selected = selected }
            .padding(horizontal = 18.dp, vertical = 12.dp),
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ArtistInput(artists: MutableList<String>, text: String, onText: (String) -> Unit) {
    fun add() {
        val name = text.trim().replace(Regex("\\s+"), " ")
        if (name.isNotEmpty() && name.length <= 60 && artists.none { it.equals(name, ignoreCase = true) } &&
            artists.size < TasteLearner.MAX_ARTISTS
        ) {
            artists.add(name)
        }
        onText("")
    }
    OutlinedTextField(
        value = text,
        onValueChange = { if (it.length <= 60) onText(it) },
        enabled = artists.size < TasteLearner.MAX_ARTISTS,
        singleLine = true,
        label = { Text("Artist or band") },
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { add() }),
        trailingIcon = { if (text.isNotBlank()) TextButton(onClick = { add() }) { Text("Add") } },
        modifier = Modifier.fillMaxWidth(),
    )
    Spacer(Modifier.height(12.dp))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        artists.forEach { name ->
            val shape = RoundedCornerShape(18.dp)
            Row(
                Modifier
                    .clip(shape)
                    .background(Deep.Honey.copy(alpha = 0.08f))
                    .border(1.dp, Deep.Honey.copy(alpha = 0.35f), shape)
                    .clickable(onClickLabel = "Remove $name") { artists.remove(name) }
                    .heightIn(min = 48.dp) // full-size touch target for removing an artist
                    .padding(start = 14.dp, end = 12.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(name, style = MaterialTheme.typography.labelLarge, color = Deep.Honey)
                Icon(Icons.Filled.Close, contentDescription = null, tint = Deep.Honey, modifier = Modifier.padding(start = 4.dp).size(16.dp))
            }
        }
    }
}
