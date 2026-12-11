package com.honeytranslate.app.listen

import android.content.ComponentName
import android.content.Context
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import com.honeytranslate.app.TasteStore
import com.honeytranslate.core.PlayTracker

/**
 * Optional "learn from what I play". Runs inside the notification listener (Android
 * only shares other apps' media sessions with a granted notification listener).
 *
 * Reads only the artist, title, length and play/pause state of the music app that is
 * playing, and only from known music apps (see [PlayTracker.MUSIC_APPS]). After about
 * 30 seconds of a song the artist's name is added to the on-phone taste. Song titles
 * are never saved. Stops the moment the user turns it off.
 */
class NowPlayingWatcher(private val context: Context, listener: ComponentName) {
    private val main = Handler(Looper.getMainLooper())
    private val manager = context.getSystemService(MediaSessionManager::class.java)
    private val component = listener
    private val tracker = PlayTracker({ artist -> TasteStore.get(context).recordPlay(artist) })
    private val callbacks = HashMap<MediaSession.Token, Pair<MediaController, MediaController.Callback>>()
    private var running = false

    private val sessionsChanged = MediaSessionManager.OnActiveSessionsChangedListener { list -> attach(list.orEmpty()) }

    private val ticker = object : Runnable {
        override fun run() {
            tracker.tick(System.currentTimeMillis())
            if (running && callbacks.isNotEmpty()) main.postDelayed(this, TICK_MS)
        }
    }

    fun start() {
        if (running) return
        running = true
        try {
            manager.addOnActiveSessionsChangedListener(sessionsChanged, component, main)
            attach(manager.getActiveSessions(component))
        } catch (e: SecurityException) {
            // Notification access was taken away: nothing to watch.
            stop()
        }
    }

    fun stop() {
        if (!running) return
        running = false
        runCatching { manager.removeOnActiveSessionsChangedListener(sessionsChanged) }
        callbacks.values.forEach { (c, cb) -> c.unregisterCallback(cb) }
        callbacks.clear()
        main.removeCallbacks(ticker)
        tracker.stop(System.currentTimeMillis())
    }

    private fun attach(controllers: List<MediaController>) {
        if (!running) return
        val wanted = controllers.filter { it.packageName in PlayTracker.MUSIC_APPS || it.packageName == PlayTracker.YOUTUBE }
        val keys = wanted.map { it.sessionToken }.toSet()
        // Forget sessions that ended.
        callbacks.keys.filter { it !in keys }.forEach { k ->
            callbacks.remove(k)?.let { (c, cb) -> c.unregisterCallback(cb) }
        }
        for (c in wanted) {
            val key = c.sessionToken
            if (key in callbacks) continue
            val cb = object : MediaController.Callback() {
                override fun onMetadataChanged(metadata: MediaMetadata?) = report(c)
                override fun onPlaybackStateChanged(state: PlaybackState?) = report(c)
                override fun onSessionDestroyed() {
                    callbacks.remove(key)?.let { (cc, cbb) -> cc.unregisterCallback(cbb) }
                }
            }
            c.registerCallback(cb, main)
            callbacks[key] = c to cb
            report(c)
        }
        // Tick only while a music app holds a session.
        main.removeCallbacks(ticker)
        if (callbacks.isNotEmpty()) main.postDelayed(ticker, TICK_MS)
    }

    private fun report(c: MediaController) {
        if (!running) return
        val m = c.metadata
        val artist = m?.getString(MediaMetadata.METADATA_KEY_ARTIST) ?: m?.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)
        val title = m?.getString(MediaMetadata.METADATA_KEY_TITLE)
        val duration = m?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0L
        val playing = c.playbackState?.state == PlaybackState.STATE_PLAYING
        // Several apps can hold a session; a paused one mustn't interrupt the one playing.
        if (!playing && callbacks.values.any { (oc, _) -> oc !== c && oc.playbackState?.state == PlaybackState.STATE_PLAYING }) return
        tracker.update(c.packageName, artist, title, duration, playing, System.currentTimeMillis())
    }

    companion object {
        private const val TICK_MS = 10_000L
    }
}
