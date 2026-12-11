package com.honeytranslate.app.pulse

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import com.honeytranslate.app.BuildConfig
import com.honeytranslate.app.ui.DeepBackground
import com.honeytranslate.app.ui.HoneyTheme

/**
 * Opened by Health Connect when the user taps "Read privacy policy" on the
 * permission screen (Android 13 and older) or "How this app uses your data"
 * in Health Connect's app settings (Android 14 and newer). Required by Play.
 */
class PulsePrivacyActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        setContent {
            HoneyTheme {
                DeepBackground {
                    Column(
                        Modifier
                            .fillMaxSize()
                            .safeDrawingPadding()
                            .verticalScroll(rememberScrollState())
                            .padding(24.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        Text("How Honey Translate uses your pulse", style = MaterialTheme.typography.headlineSmall)
                        PULSE_USE_TEXT.forEach {
                            Text(it, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (BuildConfig.PRIVACY_POLICY_URL.isNotBlank()) {
                            val uri = LocalUriHandler.current
                            TextButton(onClick = { runCatching { uri.openUri(BuildConfig.PRIVACY_POLICY_URL) } }) {
                                Text("Full privacy policy")
                            }
                        }
                        Button(onClick = { finish() }) { Text("Close") }
                    }
                }
            }
        }
    }
}

/** Shown before asking for access, and again from Health Connect. Keep it in step with the privacy policy. */
val PULSE_USE_TEXT = listOf(
    "Pulse is optional and off until you turn it on. It needs a watch or band that shares heart rate with Health Connect.",
    "The app reads your heart rate and heart rate variability only while it's open: from 10 minutes before to 20 minutes after a message arrived, while you listen to a suggested song, and your 3-day average to compare with. It never writes to Health Connect and never reads in the background.",
    "Readings stay on this phone with the summary they belong to and are deleted with it after 7 days. They're never sent to our server, to the AI, or to anyone else, and never used for ads.",
    "Pulse shows how stirred up your body was, not what you felt. Walking, coffee or heat raise it too. It's not a medical measurement.",
    "Turn it off any time in Settings. The app then forgets every reading and hands its access back to Health Connect.",
)
