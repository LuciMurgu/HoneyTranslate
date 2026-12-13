package com.honeytranslate.core

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * What the phone sends with a summary request so songs fit the listener.
 * Mirrors backend `Taste`. The server uses it in memory and never stores it.
 */
@Serializable
data class TasteHints(
    val era: String? = null,
    val artists: List<String> = emptyList(),
    @SerialName("avoid_artists") val avoidArtists: List<String> = emptyList(),
    @SerialName("after_goal") val afterGoal: String? = null,
    @SerialName("message_vibes") val messageVibes: Map<String, Float> = emptyMap(),
    @SerialName("after_vibes") val afterVibes: Map<String, Float> = emptyMap(),
    @SerialName("mirror_floor") val mirrorFloor: Float? = null,
    /** From the optional check-in: how the listener usually feels per intensity band. Never pulse. */
    @SerialName("reader_states") val readerStates: Map<String, ReaderState> = emptyMap(),
    /** Artists they often listen to (optional YouTube likes / music apps). A weaker signal than [artists]. */
    @SerialName("listens_to") val listensTo: List<String> = emptyList(),
)

/** A Beta(alpha, beta) belief that the listener likes songs of one vibe. Starts at Beta(1, 1). */
@Serializable
data class Belief(val alpha: Float = 1f, val beta: Float = 1f) {
    val mean: Float get() = alpha / (alpha + beta)
}

/**
 * Everything the app knows about the listener's music taste. Lives only on the phone.
 *
 * - Onboarding answers: era, a few artists, what music should do after a hard message.
 * - Learned: a Beta belief per (slot, vibe), artist scores, and the darkest message song
 *   they accept. Fed by thumbs up/down and by tapping a song to play it.
 */
@Serializable
data class TasteProfile(
    /** True once onboarding was finished or skipped, so it is shown only once. */
    val onboardingSeen: Boolean = false,
    /** Off = nothing is learned and nothing is sent. */
    val enabled: Boolean = true,
    val era: String? = null,
    val artists: List<String> = emptyList(),
    /** "calm", "lift" or "feel". */
    val afterGoal: String? = null,
    /** Key "slot:vibe", e.g. "message_song:ache". */
    val beliefs: Map<String, Belief> = emptyMap(),
    /** Normalized artist name to net likes. */
    val artistScores: Map<String, Float> = emptyMap(),
    val mirrorFloor: Float? = null,
    /** Song key ("slot|id") to the last vote, +1 or -1, so the UI can show it and undo it. */
    val votes: Map<String, Int> = emptyMap(),
    /** Ask "How did this land?" under each summary (one tap, skippable). */
    val askCheckIn: Boolean = true,
    /** Check-in answers per intensity band ("low", "mid", "high"). */
    val reactions: Map<String, ReactionStats> = emptyMap(),
    /** Last style picked for "Hear this message as music", so one tap repeats it. */
    val songStyle: String? = null,
    /** Last pace picked for a made song (slow / medium / fast); null = any. */
    val songPace: String? = null,
    /** Last singer picked for a song with words (female / male); null = any. */
    val songVoice: String? = null,
    /** Optional: artists learned from YouTube likes and from music apps. See [Listening]. */
    val listening: ListeningSources = ListeningSources(),
) {
    val hasAnswers: Boolean get() = era != null || artists.isNotEmpty() || afterGoal != null

    fun toJson(): String = HoneyApi.json.encodeToString(serializer(), this)

    companion object {
        /** A saved profile, or a fresh one if it's missing or unreadable. */
        fun fromJson(text: String?): TasteProfile =
            text?.let { runCatching { HoneyApi.json.decodeFromString(serializer(), it) }.getOrNull() } ?: TasteProfile()
    }
}

enum class SongSignal(val weight: Float) {
    Up(1f),
    Down(1f),
    /** Opened the song in Spotify / YouTube Music: a soft yes. */
    Played(0.4f),
}

object TasteLearner {
    const val MESSAGE = "message_song"
    const val AFTER = "after_song"
    val VIBES = listOf("love", "heat", "ache", "balance")
    val ERAS = listOf("1960s", "1970s", "1980s", "1990s", "2000s", "2010s", "2020s")
    val GOALS = listOf("calm", "lift", "feel")

    const val MAX_ARTISTS = 5
    private const val MAX_AVOID = 10
    private const val MAX_VOTES = 300
    /** Beliefs are scaled down past this much evidence, so taste can keep changing. */
    private const val MAX_EVIDENCE = 30f
    private const val DEFAULT_FLOOR = -0.6f
    private const val FEEL_FLOOR = -0.85f
    private const val FLOOR_STEP = 0.1f
    private const val SAD = -0.3f

    fun songKey(slot: String, song: SongPick): String =
        "$slot|" + (song.recordingId ?: (normalize(song.title) + "/" + normalize(song.artist)))

    fun normalize(name: String): String =
        name.lowercase().replace("&", " and ").replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim()
            .removePrefix("the ").replace(Regex("\\s+"), " ")

    fun withAnswers(p: TasteProfile, era: String?, artists: List<String>, afterGoal: String?): TasteProfile =
        p.copy(
            onboardingSeen = true,
            era = era?.takeIf { it in ERAS },
            artists = artists.map { it.trim().replace(Regex("\\s+"), " ") }.filter { it.isNotEmpty() && it.length <= 60 }
                .distinctBy { it.lowercase() }.take(MAX_ARTISTS),
            afterGoal = afterGoal?.takeIf { it in GOALS },
        )

    /**
     * Records a thumbs or a play. Tapping the same thumb again undoes it; switching
     * thumbs undoes the old one first. Plays are never undone (they only nudge).
     */
    fun record(p: TasteProfile, slot: String, song: SongPick, signal: SongSignal): TasteProfile {
        if (!p.enabled) return p
        val key = songKey(slot, song)
        val old = p.votes[key]
        var next = p
        val vote = when (signal) {
            SongSignal.Up -> 1
            SongSignal.Down -> -1
            SongSignal.Played -> return apply(p, slot, song, 1, SongSignal.Played.weight, isPlay = true)
        }
        if (old != null) next = apply(next, slot, song, old, -1f) // undo the earlier vote
        return if (old == vote) {
            next.copy(votes = next.votes - key)
        } else {
            apply(next, slot, song, vote, 1f).copy(votes = (next.votes - key + (key to vote)).trimmed())
        }
    }

    /**
     * Moves the beliefs. [direction] +1 like / -1 dislike, [amount] how much (negative undoes).
     */
    private fun apply(
        p: TasteProfile,
        slot: String,
        song: SongPick,
        direction: Int,
        amount: Float,
        isPlay: Boolean = false,
    ): TasteProfile {
        val mix = song.vibeMix.ifEmpty { mapOf(song.vibe to 1f) }
        val beliefs = p.beliefs.toMutableMap()
        for ((vibe, share) in mix) {
            if (vibe !in VIBES) continue
            val k = "$slot:$vibe"
            val b = beliefs[k] ?: Belief()
            val d = share * amount
            var nb = if (direction > 0) b.copy(alpha = max(1f, b.alpha + d)) else b.copy(beta = max(1f, b.beta + d))
            val total = nb.alpha + nb.beta
            if (total > MAX_EVIDENCE) nb = Belief(nb.alpha * MAX_EVIDENCE / total, nb.beta * MAX_EVIDENCE / total)
            beliefs[k] = nb
        }

        val artistKey = normalize(song.artist)
        val scores = p.artistScores.toMutableMap()
        if (artistKey.isNotEmpty()) {
            val s = (scores[artistKey] ?: 0f) + direction * amount
            if (s == 0f) scores.remove(artistKey) else scores[artistKey] = s.coerceIn(-5f, 5f)
            if (scores.size > 200) scores.entries.sortedBy { kotlin.math.abs(it.value) }.take(scores.size - 200).forEach { scores.remove(it.key) }
        }

        // A "no" to a sad message song means: keep that slot a little lighter for me.
        var floor = p.mirrorFloor
        // A "yes" lets it go a little deeper. Undoing a vote (negative amount) reverses it.
        if (slot == MESSAGE && song.valence < SAD && !isPlay) {
            val base = floor ?: defaultFloor(p)
            floor = (base - FLOOR_STEP * direction * amount).coerceIn(FEEL_FLOOR, -0.2f)
        }
        return p.copy(beliefs = beliefs, artistScores = scores, mirrorFloor = floor)
    }

    private fun defaultFloor(p: TasteProfile) = if (p.afterGoal == "feel") FEEL_FLOOR else DEFAULT_FLOOR

    private fun Map<String, Int>.trimmed(): Map<String, Int> =
        if (size <= MAX_VOTES) this else entries.drop(size - MAX_VOTES).associate { it.key to it.value }

    /**
     * What to send with the next request, or null when there is nothing to send.
     * Vibe weights are Thompson samples (2 x a draw from each Beta belief), so the
     * picker keeps trying vibes the listener hasn't judged much yet.
     */
    fun hints(p: TasteProfile, random: Random = Random.Default, now: Long = System.currentTimeMillis()): TasteHints? {
        if (!p.enabled) return null
        val liked = p.artistScores.filter { it.value >= 2f }.entries.sortedByDescending { it.value }.map { displayName(p, it.key) }
        val artists = (p.artists + liked).distinctBy { normalize(it) }.take(MAX_ARTISTS)
        val avoid = p.artistScores.filter { it.value <= -2f }.entries.sortedBy { it.value }.map { it.key }.take(MAX_AVOID)
        fun weights(slot: String): Map<String, Float> {
            if (VIBES.none { "$slot:$it" in p.beliefs }) return emptyMap()
            return VIBES.associateWith { v ->
                val b = p.beliefs["$slot:$v"] ?: Belief()
                (2f * sampleBeta(b.alpha.toDouble(), b.beta.toDouble(), random).toFloat()).coerceIn(0f, 2f)
            }
        }
        val h = TasteHints(
            era = p.era,
            artists = artists,
            avoidArtists = avoid,
            afterGoal = p.afterGoal,
            messageVibes = weights(MESSAGE),
            afterVibes = weights(AFTER),
            mirrorFloor = p.mirrorFloor,
            readerStates = CheckIns.readerStates(p),
            listensTo = Listening.top(p, now).filter { n -> artists.none { normalize(it) == normalize(n) } },
        )
        return h.takeUnless { it == TasteHints() }
    }

    private fun displayName(p: TasteProfile, key: String) = p.artists.firstOrNull { normalize(it) == key } ?: key

    /** Beta draw from two Gamma draws (Marsaglia-Tsang). */
    internal fun sampleBeta(a: Double, b: Double, random: Random): Double {
        val x = sampleGamma(a, random)
        val y = sampleGamma(b, random)
        return if (x + y == 0.0) 0.5 else x / (x + y)
    }

    private fun sampleGamma(shape: Double, random: Random): Double {
        if (shape < 1.0) return sampleGamma(shape + 1.0, random) * random.nextDouble().pow(1.0 / shape)
        val d = shape - 1.0 / 3.0
        val c = 1.0 / sqrt(9.0 * d)
        while (true) {
            var x: Double
            var v: Double
            do {
                x = gaussian(random)
                v = 1.0 + c * x
            } while (v <= 0.0)
            v *= v * v
            val u = random.nextDouble()
            if (u < 1.0 - 0.0331 * x * x * x * x) return d * v
            if (ln(u) < 0.5 * x * x + d * (1.0 - v + ln(v))) return d * v
        }
    }

    private fun gaussian(random: Random): Double {
        // Box-Muller.
        val u1 = random.nextDouble().coerceAtLeast(1e-12)
        val u2 = random.nextDouble()
        return sqrt(-2.0 * ln(u1)) * kotlin.math.cos(2.0 * Math.PI * u2)
    }
}
