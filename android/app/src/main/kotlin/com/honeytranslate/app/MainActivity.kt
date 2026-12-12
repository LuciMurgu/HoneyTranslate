package com.honeytranslate.app

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import com.honeytranslate.app.auto.NotificationAccess
import com.honeytranslate.app.auto.SummaryNotifier
import com.honeytranslate.app.ui.AppRoot
import com.honeytranslate.app.ui.HoneyTheme

class MainActivity : ComponentActivity() {
    private val viewModel: SummaryViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // The app is always dark: light status and navigation bar icons.
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        if (savedInstanceState == null) handleIntent(intent)
        // A safety net under the screens' own Back handling: while a message is open or a
        // screen sits on top of the list, Back always lands on the list in the app, never
        // outside it (whichever way the message came in: share, paste, chat, screenshot).
        // Registered before the screens, so their handlers still go first when they work.
        val backToList = object : OnBackPressedCallback(false) {
            override fun handleOnBackPressed() {
                val s = viewModel.state.value
                if (s.stack.size > 1) viewModel.back()
                else s.expanded?.let(viewModel::toggleExpanded)
            }
        }
        onBackPressedDispatcher.addCallback(this, backToList)
        lifecycleScope.launch {
            viewModel.state.collect { s -> backToList.isEnabled = s.stack.size > 1 || (s.expanded != null && s.screen == Screen.Home) }
        }
        setContent {
            HoneyTheme { AppRoot(viewModel) }
        }
    }

    /** Access as of the last resume, to confirm the moment it is switched on. */
    private var lastGranted: Boolean? = null

    override fun onResume() {
        super.onResume()
        // The user may have just come back from the notification-access screen.
        val granted = NotificationAccess.isGranted(this)
        if (granted && lastGranted == false) {
            val s = viewModel.state.value
            val msg = if (s.people.isEmpty() && !s.everyone) "Connected. Now choose whose messages to read." else "Connected. Long messages will wait for you here."
            android.widget.Toast.makeText(this, msg, android.widget.Toast.LENGTH_LONG).show()
        }
        lastGranted = granted
        viewModel.onResume(granted)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        intent?.getStringExtra(SummaryNotifier.EXTRA_ENTRY_ID)?.let {
            viewModel.openEntry(it)
            return
        }
        // Screenshots of a chat, from any messenger or the gallery.
        if (intent != null && intent.type?.startsWith("image/") == true &&
            (intent.action == Intent.ACTION_SEND || intent.action == Intent.ACTION_SEND_MULTIPLE)
        ) {
            viewModel.onSharedImages(sharedImages(intent))
            return
        }
        if (intent?.action == Intent.ACTION_SEND) {
            // An exported chat ("Export chat" > Without media) arrives as a file, not as text.
            sharedFile(intent)?.let {
                viewModel.onSharedExport(it, intent.getStringExtra(Intent.EXTRA_SUBJECT))
                return
            }
        }
        val text = when (intent?.action) {
            Intent.ACTION_SEND -> intent.getStringExtra(Intent.EXTRA_TEXT)
            Intent.ACTION_PROCESS_TEXT -> intent.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)?.toString()
            else -> null
        }
        if (!text.isNullOrBlank()) viewModel.onSharedText(text)
    }

    private fun sharedImages(intent: Intent): List<android.net.Uri> {
        val list: List<android.net.Uri>? = if (intent.action == Intent.ACTION_SEND_MULTIPLE) {
            if (android.os.Build.VERSION.SDK_INT >= 33) intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, android.net.Uri::class.java)
            else @Suppress("DEPRECATION") intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM)
        } else {
            listOfNotNull(sharedFile(intent))
        }
        val fromClip = intent.clipData?.let { c -> (0 until c.itemCount).mapNotNull { c.getItemAt(it).uri } }
        return (list?.takeIf { it.isNotEmpty() } ?: fromClip.orEmpty()).distinct()
    }

    private fun sharedFile(intent: Intent): android.net.Uri? {
        val uri = if (android.os.Build.VERSION.SDK_INT >= 33) {
            intent.getParcelableExtra(Intent.EXTRA_STREAM, android.net.Uri::class.java)
        } else {
            @Suppress("DEPRECATION") intent.getParcelableExtra(Intent.EXTRA_STREAM)
        }
        return uri ?: intent.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.uri
    }
}
