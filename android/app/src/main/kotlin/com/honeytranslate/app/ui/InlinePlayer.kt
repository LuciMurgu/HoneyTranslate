package com.honeytranslate.app.ui

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.honeytranslate.core.PlayResponse
import com.honeytranslate.core.SongPick

/** What the in-app player is doing for one song. */
sealed interface PlayState {
    data object Idle : PlayState
    data object Finding : PlayState
    /** Plays the first of [videoIds]; the player moves on to the next if YouTube refuses one. */
    data class Playing(val videoIds: List<String>) : PlayState {
        val videoId: String get() = videoIds.first()
    }
    data class Unavailable(val message: String) : PlayState
}

/**
 * Plays songs inside the app with YouTube's embedded player. One song plays at a
 * time: starting a song stops the other one.
 *
 * YouTube's rules shape this: the player is always visible while it plays, nothing
 * is drawn over it, it never plays in the background, and the app doesn't change
 * how the player looks or works. Spotify / YouTube buttons stay as the fallback.
 */
/**
 * One song at a time across the whole app: starting any song (a pick in any message, or a
 * made song) stops the one that was playing, so the new one starts right away.
 */
object OnePlayer {
    private var stopCurrent: (() -> Unit)? = null
    private var owner: Any? = null

    /** [who] starts playing; whatever else was playing is stopped first. */
    fun claim(who: Any, stop: () -> Unit) {
        if (owner !== who) stopCurrent?.invoke()
        owner = who
        stopCurrent = stop
    }

    /** [who] stopped by itself (pause, close, finished). */
    fun release(who: Any) {
        if (owner === who) { owner = null; stopCurrent = null }
    }
}

@Stable
class SongPlayback(
    private val lookup: suspend (SongPick) -> PlayResponse,
    /** Tells the server a video won't play in the app, so no one is offered it again. */
    private val reportRefused: (videoId: String, error: Int) -> Unit = { _, _ -> },
) {
    private val states = mutableStateMapOf<String, PlayState>()
    var nowPlaying by mutableStateOf<String?>(null)
        private set

    fun state(song: SongPick): PlayState = states[key(song)] ?: PlayState.Idle

    suspend fun play(song: SongPick) {
        val k = key(song)
        nowPlaying?.takeIf { it != k }?.let { states[it] = PlayState.Idle }
        nowPlaying = k
        OnePlayer.claim(this) { stopAll() }
        states[k] = PlayState.Finding
        val next = try {
            val r = lookup(song)
            r.safeVideoIds.takeIf { it.isNotEmpty() }?.let { PlayState.Playing(it) } ?: PlayState.Unavailable(
                if (r.reason == "not_found") "Couldn't find this song to play here. Try Spotify or YouTube."
                else "Playing here isn't available right now. Try Spotify or YouTube."
            )
        } catch (e: Exception) {
            PlayState.Unavailable(e.message ?: "Couldn't play it here. Try Spotify or YouTube.")
        }
        // The listener may have started another song meanwhile.
        if (nowPlaying == k) states[k] = next
    }

    /** YouTube's player refused one video (it moves on to the next by itself). */
    fun refused(videoId: String, error: Int) = reportRefused(videoId, error)

    /** YouTube's player refused every video found for this song. */
    fun cantPlayHere(song: SongPick) {
        val k = key(song)
        if (states[k] is PlayState.Playing) states[k] = PlayState.Unavailable(CANT_PLAY_HERE)
    }

    fun stop(song: SongPick) {
        val k = key(song)
        states[k] = PlayState.Idle
        if (nowPlaying == k) { nowPlaying = null; OnePlayer.release(this) }
    }

    /** Another song started somewhere else in the app. */
    private fun stopAll() {
        nowPlaying?.let { states[it] = PlayState.Idle }
        nowPlaying = null
    }

    private fun key(song: SongPick) = song.recordingId ?: "${song.title}\u0000${song.artist}"
}

const val CANT_PLAY_HERE = "This song's owner doesn't let it play inside other apps. Open it in Spotify or YouTube."

val LocalSongPlayback = staticCompositionLocalOf<SongPlayback?> { null }

private fun playerPage(videoIds: List<String>, origin: String): String = """
<!DOCTYPE html>
<html><head>
<meta name="viewport" content="width=device-width, initial-scale=1">
<style>html,body{margin:0;padding:0;height:100%;background:#000;overflow:hidden}#p{width:100%;height:100%}</style>
</head><body>
<div id="p"></div>
<script>
var ids = [${videoIds.joinToString(",") { "'$it'" }}];
var at = 0;
var player;
function onYouTubeIframeAPIReady() {
  player = new YT.Player('p', {
    width: '100%', height: '100%',
    host: 'https://www.youtube-nocookie.com',
    videoId: ids[0],
    playerVars: { playsinline: 1, rel: 0, fs: 0, origin: '$origin' },
    events: {
      onReady: function (e) { e.target.playVideo(); },
      // 2 bad id, 5 can't play in this player, 100 removed or private,
      // 101/150 owner blocks embedded playback, 152/153 player setup refused.
      onError: function (e) {
        if (window.HoneyPlayer) { HoneyPlayer.refused(ids[at], Number(e.data) || 0); }
        at += 1;
        if (at < ids.length) { player.loadVideoById(ids[at]); }
        else if (window.HoneyPlayer) { HoneyPlayer.cantPlay(); }
      }
    }
  });
}
function pausePlayer() { if (player && player.pauseVideo) player.pauseVideo(); }
</script>
<script src="https://www.youtube.com/iframe_api"></script>
</body></html>
""".trimIndent()

/**
 * The embedded YouTube player for one song, 16:9 at full card width. It pauses
 * when the app leaves the screen or the player scrolls out of view, and is torn
 * down when the song is stopped or the screen closes.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun InlineYouTubePlayer(
    videoIds: List<String>,
    songTitle: String,
    modifier: Modifier = Modifier,
    onCantPlay: () -> Unit = {},
    onRefused: (videoId: String, error: Int) -> Unit = { _, _ -> },
) {
    val context = LocalContext.current
    // YouTube needs to know which app embeds the player: an https origin named
    // after the app id is sent as the Referer (see YouTube's Required Minimum Functionality).
    val origin = "https://${context.packageName}"
    val latestOnCantPlay by rememberUpdatedState(onCantPlay)
    val latestOnRefused by rememberUpdatedState(onRefused)
    val webView = remember(videoIds) {
        WebView(context).apply {
            setBackgroundColor(android.graphics.Color.BLACK)
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            // The listener tapped Play, so let the player start without a second tap.
            settings.mediaPlaybackRequiresUserGesture = false
            CookieManager.getInstance().setAcceptThirdPartyCookies(this, false)
            webViewClient = object : WebViewClient() {
                // Links inside the player (YouTube logo, title) open in the YouTube app or browser.
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                    if (!request.isForMainFrame) return false
                    runCatching {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(request.url.toString())))
                    }
                    return true
                }
            }
            // Tells the app which videos YouTube refused; only ids from our own list are passed on.
            addJavascriptInterface(
                object {
                    @JavascriptInterface
                    fun cantPlay() {
                        post { latestOnCantPlay() }
                    }

                    @JavascriptInterface
                    fun refused(videoId: String?, error: Int) {
                        if (videoId != null && videoId in videoIds) post { latestOnRefused(videoId, error) }
                    }
                },
                "HoneyPlayer",
            )
            loadDataWithBaseURL("$origin/", playerPage(videoIds, origin), "text/html", "utf-8", null)
        }
    }

    fun pause() {
        webView.evaluateJavascript("pausePlayer()", null)
    }

    // No background playback: pause when the app goes to the background.
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, webView) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> { pause(); webView.onPause() }
                Lifecycle.Event.ON_RESUME -> webView.onResume()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            webView.stopLoading()
            webView.loadUrl("about:blank")
            webView.destroy()
        }
    }

    var wasVisible by remember(videoIds) { mutableStateOf(true) }
    AndroidView(
        factory = { webView },
        modifier = modifier
            .fillMaxWidth()
            .aspectRatio(16f / 9f)
            .background(Color.Black)
            .semantics { contentDescription = "YouTube player: $songTitle" }
            .onGloballyPositioned { coords ->
                // Pause once the player has scrolled fully off screen.
                val visible = coords.boundsInWindow().height > 0f
                if (wasVisible && !visible) pause()
                wasVisible = visible
            },
    )
}
