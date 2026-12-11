package com.honeytranslate.core

import kotlinx.serialization.Serializable
import kotlin.math.roundToInt

/**
 * Pulse around one summary, read from a watch through Health Connect. Kept with the
 * summary on the phone (deleted with it after 7 days) and never sent anywhere.
 *
 * Pulse shows how activated the body was, not which emotion was felt. Movement,
 * caffeine and heat raise it too, so the app only ever describes it, never interprets it.
 */
@Serializable
data class PulseSnapshot(
    /** Median heart rate from 10 minutes before to 20 minutes after the message arrived. */
    val messageBpm: Int? = null,
    /** Average heart rate over the 3 days before, as the reference point. */
    val usualBpm: Int? = null,
    /** Median heart rate in the 10 minutes after a song was opened. */
    val listeningBpm: Int? = null,
    /** Heart rate variability (RMSSD, ms) near the message, if the watch records it. */
    val hrvMs: Int? = null,
    val readAt: Long = 0,
) {
    val hasData: Boolean get() = messageBpm != null || listeningBpm != null || hrvMs != null
}

/** A heart rate sample: epoch millis and beats per minute. */
data class BpmSample(val time: Long, val bpm: Int)

object PulseMath {
    const val BEFORE_MS = 10 * 60_000L
    const val AFTER_MS = 20 * 60_000L
    const val LISTEN_MS = 10 * 60_000L
    const val USUAL_MS = 3 * 24 * 60 * 60_000L

    /** Readings outside this range are sensor glitches. */
    private val PLAUSIBLE = 30..230

    fun median(samples: List<BpmSample>, from: Long, to: Long): Int? {
        val v = samples.filter { it.time in from..to && it.bpm in PLAUSIBLE }.map { it.bpm }.sorted()
        if (v.isEmpty()) return null
        return if (v.size % 2 == 1) v[v.size / 2] else ((v[v.size / 2 - 1] + v[v.size / 2]) / 2.0).roundToInt()
    }

    /** How the pulse compares with usual, in plain words. Describes, never interprets. */
    fun describe(bpm: Int, usual: Int?): String {
        if (usual == null) return "$bpm bpm"
        val d = bpm - usual
        val how = when {
            d >= 15 -> "well above"
            d >= 7 -> "above"
            d <= -7 -> "below"
            else -> "close to"
        }
        return "$bpm bpm, $how your usual $usual"
    }
}
