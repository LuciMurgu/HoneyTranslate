package com.honeytranslate.core

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlin.math.exp
import kotlin.math.ln

/**
 * Artists the listener actually listens to, learned from two optional sources, both
 * off by default and each with its own consent:
 *
 * - **YouTube likes**: music among the videos they liked and their own playlists,
 *   read once when they tap "Connect YouTube" (and again on "Refresh").
 * - **What they play**: artist names from the music app that is playing right now
 *   (Android media sessions, seen through notification access).
 *
 * Only artist names and a weight are kept, never song or video titles. Everything
 * stays on the phone; with a summary request only the top names travel, as
 * [TasteHints.listensTo].
 */
@Serializable
data class HeardArtist(
    /** As first seen, for display and for the request. */
    val name: String,
    val weight: Float,
    /** Epoch millis of the last time this artist was seen. */
    val last: Long,
)

@Serializable
data class ListeningSources(
    /** Replaced on every YouTube import. Key: [TasteLearner.normalize]d name. */
    @SerialName("youtube") val youtube: Map<String, HeardArtist> = emptyMap(),
    /** Epoch millis of the last YouTube import, or null if never connected. */
    @SerialName("youtube_at") val youtubeAt: Long? = null,
    /** How many music videos the last import found (for the Settings line). */
    @SerialName("youtube_songs") val youtubeSongs: Int = 0,
    /** Grows with each song played to the end-ish in a music app; fades over ~2 months. */
    @SerialName("played") val played: Map<String, HeardArtist> = emptyMap(),
    /** Learn from what plays in music apps (needs notification access). */
    @SerialName("now_playing") val nowPlaying: Boolean = false,
)

object Listening {
    /** How many listened-to artists go with a request. */
    const val MAX_SENT = 10
    private const val MAX_KEPT = 300
    /** Plays fade with this half-life, so taste can move on. */
    private const val HALF_LIFE_DAYS = 60.0
    private const val DAY_MS = 86_400_000L

    /** Swaps in a fresh YouTube import ([artists] = display name per music video found). */
    fun withYouTube(s: ListeningSources, artists: List<String>, now: Long): ListeningSources {
        val counts = LinkedHashMap<String, HeardArtist>()
        for (raw in artists) {
            val name = cleanName(raw) ?: continue
            val key = TasteLearner.normalize(name)
            val old = counts[key]
            counts[key] = HeardArtist(old?.name ?: name, (old?.weight ?: 0f) + 1f, now)
        }
        return s.copy(youtube = counts.trimmed(), youtubeAt = now, youtubeSongs = artists.size)
    }

    fun withoutYouTube(s: ListeningSources) = s.copy(youtube = emptyMap(), youtubeAt = null, youtubeSongs = 0)

    /** One song heard in a music app. */
    fun withPlay(s: ListeningSources, artist: String, now: Long): ListeningSources {
        val name = cleanName(artist) ?: return s
        val key = TasteLearner.normalize(name)
        val old = s.played[key]
        val w = (old?.let { decayed(it, now) } ?: 0f) + 1f
        return s.copy(played = (s.played + (key to HeardArtist(old?.name ?: name, w, now))).trimmed())
    }

    private fun decayed(a: HeardArtist, now: Long): Float {
        val days = (now - a.last).coerceAtLeast(0L).toDouble() / DAY_MS
        return (a.weight * exp(-ln(2.0) * days / HALF_LIFE_DAYS)).toFloat()
    }

    /**
     * The artists worth sending, strongest first. A YouTube like counts as much as
     * two plays; plays fade with time. Artists the listener named themselves are
     * already sent as loved, and artists they keep turning down are never sent.
     */
    fun top(p: TasteProfile, now: Long, limit: Int = MAX_SENT): List<String> {
        val skip = p.artists.map { TasteLearner.normalize(it) }.toSet() +
            p.artistScores.filter { it.value <= -2f }.keys
        val score = HashMap<String, Float>()
        val names = HashMap<String, String>()
        for ((k, a) in p.listening.youtube) {
            score[k] = (score[k] ?: 0f) + 2f * a.weight
            names.putIfAbsent(k, a.name)
        }
        for ((k, a) in p.listening.played) {
            score[k] = (score[k] ?: 0f) + decayed(a, now)
            names.putIfAbsent(k, a.name)
        }
        return score.entries
            .filter { it.key !in skip && it.value >= 0.5f }
            .sortedWith(compareByDescending<Map.Entry<String, Float>> { it.value }.thenBy { it.key })
            .take(limit)
            .mapNotNull { names[it.key] }
    }

    /** How many different artists are known, for the Settings line. */
    fun artistCount(s: ListeningSources): Int = (s.youtube.keys + s.played.keys).size

    // Same character set the server accepts for artist names.
    private val allowed = Regex("^[\\p{L}\\p{N}_][\\p{L}\\p{N}_ .,'&!?+/\\-$]{0,59}$")

    /** A tidy artist name, or null if it can't be sent safely. */
    fun cleanName(raw: String): String? {
        val n = raw.replace(Regex("\\s+"), " ").trim().trim('-', '–', '—', ' ')
        return n.takeIf { it.isNotEmpty() && allowed.matches(it) }
    }

    private fun Map<String, HeardArtist>.trimmed(): Map<String, HeardArtist> =
        if (size <= MAX_KEPT) this
        else entries.sortedByDescending { it.value.weight }.take(MAX_KEPT).associate { it.key to it.value }
}

/**
 * Picks music out of YouTube videos and finds the artist. Liked videos mix music
 * with everything else, so a video counts only when YouTube files it as Music
 * (category 10) or it comes from an artist's auto-generated "- Topic" channel.
 */
object YouTubeMusic {
    const val MUSIC_CATEGORY = "10"

    data class Video(val title: String, val channel: String, val categoryId: String?)

    fun isMusic(v: Video): Boolean = v.categoryId == MUSIC_CATEGORY || v.channel.endsWith(" - Topic")

    /** The artist of a music video, or null when it can't be told. */
    fun artistOf(v: Video): String? {
        if (!isMusic(v)) return null
        val channel = v.channel.trim()
        val raw = when {
            channel.endsWith(" - Topic") -> channel.removeSuffix(" - Topic")
            // "Artist - Song (Official Video)" is the usual music upload title.
            Regex("\\s[-–—]\\s").containsMatchIn(v.title) -> v.title.split(Regex("\\s[-–—]\\s"), limit = 2)[0]
            channel.endsWith("VEVO") -> splitCamel(channel.removeSuffix("VEVO"))
            else -> channel.replace(Regex("(?i)\\s*(official( music| artist)?|music|records)$"), "")
        }
        return Listening.cleanName(firstArtist(raw))
    }

    /** "A feat. B", "A x B" -> "A" (bands like "Simon & Garfunkel" stay whole). */
    fun firstArtist(s: String): String =
        s.split(Regex("(?i)\\s+(feat\\.?|ft\\.?|featuring|x|vs\\.?)\\s+"), limit = 2)[0].trim()

    private fun splitCamel(s: String): String = s.replace(Regex("(?<=[a-z])(?=[A-Z])"), " ").trim()
}

/**
 * Decides when a song from a music app counts as "listened to": it played for
 * 30 seconds, or half of a short song. Each song counts once per sitting.
 * Spoken word (very long items) and unknown apps are ignored. Titles are held in
 * memory only, to avoid counting one song twice; they are never saved.
 */
class PlayTracker(
    private val onListened: (artist: String) -> Unit,
    private val minMillis: Long = 30_000,
) {
    private var current: Track? = null
    private var playingSince: Long? = null
    private var heard = 0L
    private var counted = false
    private val recent = ArrayDeque<String>()

    private data class Track(val pkg: String, val artist: String, val title: String, val durationMs: Long)

    /** Called on every metadata or play-state change of the active music session. */
    fun update(pkg: String, artist: String?, title: String?, durationMs: Long, playing: Boolean, now: Long) {
        val track = if (artist.isNullOrBlank() || title.isNullOrBlank() || !countable(pkg, artist, durationMs)) null
        else Track(pkg, artist, title, durationMs)
        if (track != current) {
            pause(now)
            check(now)
            current = track
            heard = 0L
            counted = false
        }
        if (playing && current != null) {
            if (playingSince == null) playingSince = now
        } else {
            pause(now)
        }
        check(now)
    }

    /** Called now and then while something plays. */
    fun tick(now: Long) = check(now)

    /** The music session went away. */
    fun stop(now: Long) {
        pause(now)
        check(now)
        current = null
        heard = 0L
    }

    private fun pause(now: Long) {
        playingSince?.let { heard += (now - it).coerceAtLeast(0L) }
        playingSince = null
    }

    private fun check(now: Long) {
        val t = current ?: return
        if (counted) return
        val total = heard + (playingSince?.let { (now - it).coerceAtLeast(0L) } ?: 0L)
        val need = if (t.durationMs in 1 until 2 * minMillis) t.durationMs / 2 else minMillis
        if (total < need) return
        counted = true
        val id = TasteLearner.normalize(t.artist) + "/" + TasteLearner.normalize(t.title)
        if (id in recent) return
        recent.addLast(id)
        if (recent.size > 20) recent.removeFirst()
        onListened(artistName(t.artist))
    }

    companion object {
        /** Longer than this is a podcast, audiobook or DJ mix, not a song. */
        const val MAX_SONG_MS = 15 * 60_000L

        /** Music apps whose "now playing" is music. */
        val MUSIC_APPS = setOf(
            "com.spotify.music",
            "com.google.android.apps.youtube.music",
            "com.apple.android.music",
            "deezer.android.app",
            "com.aspiro.tidal",
            "com.soundcloud.android",
            "com.amazon.mp3",
            "com.pandora.android",
            "com.sec.android.app.music",
            "com.maxmpz.audioplayer",
            "com.shazam.android",
            "com.qobuz.music",
            "com.anghami",
            "com.audiomack",
            "com.bandcamp.android",
            "com.miui.player",
            "com.huawei.music",
        )
        const val YOUTUBE = "com.google.android.youtube"

        fun countable(pkg: String, artist: String, durationMs: Long): Boolean {
            if (durationMs > MAX_SONG_MS) return false
            return when (pkg) {
                in MUSIC_APPS -> true
                // The YouTube app plays everything; only artist "- Topic" channels are surely music.
                YOUTUBE -> artist.endsWith(" - Topic")
                else -> false
            }
        }

        /** The artist as it should be learned ("Adele - Topic" -> "Adele", "A feat. B" -> "A"). */
        fun artistName(raw: String): String = YouTubeMusic.firstArtist(raw.removeSuffix(" - Topic").trim())
    }
}
