package com.honeytranslate.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/**
 * The intensity, said plainly: "Intensity 4 of 10 · mild" over ten small steps that fill
 * in its colour. Half of what the app promises, so it is never only a squiggle.
 */
@Composable
fun IntensityMeter(intensity: Int, modifier: Modifier = Modifier, mine: Boolean = false) {
    val i = intensity.coerceIn(0, 10)
    val color = intensityColor(i)
    val word = intensityWord(i)
    val label = if (mine) "Intensity of your message" else "Intensity"
    Column(
        modifier
            .fillMaxWidth()
            .clearAndSetSemantics { contentDescription = "$label $i of 10, $word" },
    ) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                label,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 3.dp),
            )
            Spacer(Modifier.width(10.dp))
            Text("$i", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold, color = color)
            Text(
                " of 10 · $word",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(bottom = 3.dp),
            )
        }
        Row(
            Modifier.fillMaxWidth().padding(top = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            for (n in 1..10) {
                Spacer(
                    Modifier
                        .weight(1f)
                        .height(6.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(if (n <= i) color else Deep.Line),
                )
            }
        }
    }
}
