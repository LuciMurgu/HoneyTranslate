package com.honeytranslate.app.auto

import android.app.Notification
import android.content.ComponentName
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import androidx.core.app.NotificationCompat
import com.honeytranslate.app.History
import com.honeytranslate.app.Settings
import com.honeytranslate.app.TasteStore
import com.honeytranslate.app.listen.NowPlayingWatcher
import com.honeytranslate.core.BurstCollector
import com.honeytranslate.core.HoneyApi
import com.honeytranslate.core.HoneyApiException
import com.honeytranslate.core.SummaryRequest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Reads incoming chat notifications from the apps the user picked, after the user
 * grants notification access in Android settings. When a conversation goes quiet
 * after a long burst of messages, it sends them for summarizing and posts the result
 * as a notification.
 *
 * Message text is held in memory only, and dropped once summarized or skipped.
 *
 * Separately, and only if the user turns on "Learn from what I play", it watches which
 * song a music app is playing ([NowPlayingWatcher]). The two features are independent.
 */
class HoneyNotificationListener : NotificationListenerService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val collector = BurstCollector()
    private val pending = HashMap<String, Job>()
    private lateinit var settings: Settings
    private var nowPlaying: NowPlayingWatcher? = null
    private var nowPlayingJob: Job? = null

    override fun onCreate() {
        super.onCreate()
        settings = Settings(this)
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (!settings.autoEnabled || !settings.consentGiven) {
            dropEverything() // turned off: forget any text still buffered
            return
        }
        if (sbn.packageName == packageName || sbn.packageName !in settings.autoPackages) return
        val n = sbn.notification
        if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return

        val extracted = extract(sbn) ?: return
        // Only the people the user chose. Anyone else is ignored right here: nothing is
        // buffered or sent; only their display name is kept so it can be picked later.
        if (!settings.everyone && !People.matches(extracted.senderName, settings.people)) {
            extracted.senderName?.let { settings.noteRecentSender(it) }
            return
        }
        val key = "${sbn.packageName}:${extracted.conversationId}"
        val now = System.currentTimeMillis()
        if (!collector.add(key, extracted.senderName, extracted.items, now)) return

        // Restart the quiet-period timer for this conversation.
        synchronized(pending) {
            pending[key]?.cancel()
            val job = scope.launch {
                delay(collector.quietPeriodMillis)
                summarize(key)
            }
            pending[key] = job
            job.invokeOnCompletion { synchronized(pending) { if (pending[key] === job) pending.remove(key) } }
        }
    }

    private suspend fun summarize(key: String) {
        val burst = collector.takeIfReady(key, System.currentTimeMillis()) ?: return
        val api = settings.api()
        val app = key.substringBefore(':')
        val cut = FailedBursts.looksCut(burst.messages)
        try {
            val result = api.summarize(
                SummaryRequest(burst.messages, burst.senderName, taste = TasteStore.get(this).hints(), songWords = settings.messageWords)
            )
            val history = History.get(this)
            val added = history.add(result, burst.senderName, burst.messages.size, automatic = true)
            val entry = history.update(added.id) { it.copy(sourceApp = app, maybeCut = cut) } ?: added
            SummaryNotifier.post(this, key, entry)
        } catch (e: HoneyApiException) {
            Log.w(TAG, "automatic summary failed: ${e.httpCode}") // never log content
            // Never fail silently: the list shows a row with Retry (text in memory only).
            FailedBursts.add(burst.senderName, app, burst.messages, cut)
        }
    }

    private fun dropEverything() {
        if (settings.recentSenders.isNotEmpty()) settings.recentSenders = emptyList()
        val jobs = synchronized(pending) { pending.values.toList().also { pending.clear() } }
        jobs.forEach { it.cancel() }
        collector.clearAll()
        FailedBursts.clear()
    }

    private data class Extracted(
        val conversationId: String,
        val senderName: String?,
        val items: List<BurstCollector.Incoming>,
    )

    private fun extract(sbn: StatusBarNotification): Extracted? {
        val n = sbn.notification
        val style = NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(n)
        if (style != null) {
            if (style.isGroupConversation) return null // only one-to-one chats
            val items = style.messages.mapNotNull { m ->
                val text = m.text?.toString() ?: return@mapNotNull null
                // A message with no person was written by the device owner.
                val sender = if (m.person == null) BurstCollector.ME else BurstCollector.THEM
                BurstCollector.Incoming(sender, text, m.timestamp)
            }
            val name = style.messages.firstNotNullOfOrNull { it.person?.name?.toString() }
                ?: style.conversationTitle?.toString()
            val id = n.shortcutId ?: style.conversationTitle?.toString() ?: name ?: sbn.key
            return Extracted(id, name, items)
        }

        // Apps without MessagingStyle: fall back to title + text.
        val extras = n.extras
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString() ?: return null
        val text = (extras.getCharSequence(Notification.EXTRA_BIG_TEXT)
            ?: extras.getCharSequence(Notification.EXTRA_TEXT))?.toString() ?: return null
        return Extracted(
            conversationId = n.shortcutId ?: title,
            senderName = title,
            items = listOf(BurstCollector.Incoming(BurstCollector.THEM, text, sbn.postTime)),
        )
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        nowPlayingJob?.cancel()
        nowPlayingJob = scope.launch {
            TasteStore.get(this@HoneyNotificationListener).profile
                .map { it.enabled && it.listening.nowPlaying }
                .distinctUntilChanged()
                .collect { on -> withContext(Dispatchers.Main) { setNowPlaying(on) } }
        }
    }

    private fun setNowPlaying(on: Boolean) {
        if (on) {
            val w = nowPlaying ?: NowPlayingWatcher(this, ComponentName(this, HoneyNotificationListener::class.java))
            nowPlaying = w
            w.start()
        } else {
            nowPlaying?.stop()
            nowPlaying = null
        }
    }

    override fun onListenerDisconnected() {
        nowPlayingJob?.cancel()
        nowPlaying?.stop()
        nowPlaying = null
        dropEverything()
        super.onListenerDisconnected()
    }

    override fun onDestroy() {
        nowPlaying?.stop()
        nowPlaying = null
        scope.cancel()
        collector.clearAll()
        super.onDestroy()
    }

    companion object {
        private const val TAG = "HoneyListener"
    }
}
