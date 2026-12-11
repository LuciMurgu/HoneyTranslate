package com.honeytranslate.core

import kotlinx.serialization.Serializable

/**
 * The optional one-tap check-in under a summary: "How did this land?".
 *
 * Each answer is a point on the valence/arousal plane (Russell's circumplex), the
 * same plane songs live on, so the afterwards song can start near where the reader
 * is and lead somewhere calmer (the iso principle).
 */
enum class Reaction(val key: String, val label: String, val valence: Float, val arousal: Float) {
    Okay("okay", "I'm okay", 0.3f, -0.2f),
    Tense("tense", "Tense", -0.4f, 0.6f),
    Heavy("heavy", "Heavy", -0.6f, -0.4f),
    Overwhelmed("overwhelmed", "Overwhelmed", -0.7f, 0.9f),
    ;

    companion object {
        fun of(key: String?): Reaction? = entries.firstOrNull { it.key == key }
    }
}

/** Valence/arousal sent to the server. Mirrors backend `ReaderState`. */
@Serializable
data class ReaderState(val valence: Float, val arousal: Float)

/** Running sums for one intensity band, so an answer can be changed exactly. */
@Serializable
data class ReactionStats(val n: Float = 0f, val valence: Float = 0f, val arousal: Float = 0f)

object CheckIns {
    /** Older answers fade once a band holds this many, so the picture can change. */
    private const val MAX_EVIDENCE = 12f
    /** A band is sent only after this many answers: one tap is not a pattern. */
    const val MIN_ANSWERS = 2f

    fun band(intensity: Int): String = when {
        intensity <= 3 -> "low"
        intensity <= 6 -> "mid"
        else -> "high"
    }

    /**
     * Records (or changes, or with [new] null undoes) the check-in for one summary.
     * [old] is the answer it had before. Does nothing while learning is off.
     */
    fun record(p: TasteProfile, intensity: Int, old: Reaction?, new: Reaction?): TasteProfile {
        if (!p.enabled || old == new) return p
        val b = band(intensity)
        var s = p.reactions[b] ?: ReactionStats()
        if (old != null) s = s.add(old, -1f)
        if (new != null) s = s.add(new, 1f)
        if (s.n > MAX_EVIDENCE) {
            val k = MAX_EVIDENCE / s.n
            s = ReactionStats(s.n * k, s.valence * k, s.arousal * k)
        }
        val reactions = if (s.n <= 0.01f) p.reactions - b else p.reactions + (b to s)
        return p.copy(reactions = reactions)
    }

    private fun ReactionStats.add(r: Reaction, w: Float) =
        ReactionStats(n + w, valence + w * r.valence, arousal + w * r.arousal)

    /** Average state per band, for bands with enough answers. */
    fun readerStates(p: TasteProfile): Map<String, ReaderState> =
        p.reactions.filterValues { it.n >= MIN_ANSWERS }.mapValues { (_, s) ->
            ReaderState((s.valence / s.n).coerceIn(-1f, 1f), (s.arousal / s.n).coerceIn(-1f, 1f))
        }
}
