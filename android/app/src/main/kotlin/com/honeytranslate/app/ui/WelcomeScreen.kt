package com.honeytranslate.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.background
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp

/** First launch: what the app does, its limits, and where messages go. Needs a tap to continue. */
@Composable
fun WelcomeScreen(onAccept: () -> Unit) {
    Column(
        Modifier
            .fillMaxSize()
            .safeDrawingPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp),
    ) {
        WaveView(
            WaveSpec(amplitude = 0.5f, frequency = 3.2f),
            colors = listOf(Deep.Honey, Deep.Mind, Deep.Calm),
            modifier = Modifier.fillMaxWidth().height(170.dp),
        )
        Text(
            buildAnnotatedString {
                append("Breathe.\n")
                withStyle(SpanStyle(color = Deep.Honey)) { append("Then read the gist.") }
            },
            style = MaterialTheme.typography.headlineMedium,
        )
        Spacer(Modifier.height(24.dp))
        Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
            Point(
                Deep.Honey,
                "What it does",
                "Turns a long, emotional burst of messages into a short summary, the feeling " +
                    "underneath, and how intense it is.",
            )
            Point(
                Deep.Rose,
                "An AI reading, not the truth",
                "Summaries are AI-generated and may be wrong. Honey Translate never tells you " +
                    "what to do. Always read the original messages too.",
            )
            Point(
                Deep.Calm,
                "Your messages",
                "Messages you share are sent to the Honey Translate server and to Anthropic's " +
                    "Claude AI to be summarized. Honey Translate doesn't store them; Anthropic " +
                    "processes them under its API data policy. The summaries are kept on this " +
                    "phone for 7 days, then deleted.",
            )
        }
        Spacer(Modifier.height(28.dp))
        Button(onClick = onAccept, modifier = Modifier.fillMaxWidth().height(52.dp)) {
            Text("I understand, continue", style = MaterialTheme.typography.titleMedium)
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun Point(color: Color, title: String, body: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Spacer(
            Modifier
                .padding(top = 8.dp)
                .size(8.dp)
                .clip(CircleShape)
                .background(color)
        )
        Column {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
