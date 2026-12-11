package com.honeytranslate.core

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * "Hear this message as music": a short AI-made instrumental from the summary's
 * emotional wave. The phone sends numbers and choices only (intensity, the summary's
 * emotion words, the chosen vibe and style, a few taste answers), never messages.
 * Mirrors backend `SongRequest`.
 */
@Serializable
data class SongRequest(
    val intensity: Int,
    val emotions: List<String> = emptyList(),
    /** null = take the vibe from the message. */
    val vibe: String? = null,
    val style: String = SongMaking.DEFAULT_STYLE,
    val era: String? = null,
    @SerialName("after_goal") val afterGoal: String? = null,
    @SerialName("reader_state") val readerState: ReaderState? = null,
    @SerialName("song_point") val songPoint: SongPoint? = null,
    val language: String? = null,
)

@Serializable
data class SongPoint(val valence: Float, val arousal: Float)

@Serializable
data class SongOptions(
    val available: Boolean = false,
    val vibes: List<String> = emptyList(),
    val styles: List<String> = emptyList(),
    val label: String = "",
)

@Serializable
data class SongResponse(
    @SerialName("audio_b64") val audioB64: String,
    val mime: String = "audio/mpeg",
    @SerialName("duration_s") val durationS: Int = 60,
    val label: String,
    val describe: String = "",
    val vibe: String = "",
    @SerialName("landing_vibe") val landingVibe: String = "",
    val style: String = "",
    val bpm: Int = 0,
    val key: String = "",
    val model: String = "",
    val seed: Long? = null,
)

/** What the phone remembers about a made song; the audio file sits next to the history. */
@Serializable
data class MadeSong(
    val file: String,
    val label: String,
    val describe: String,
    val style: String,
    val vibe: String,
    val createdAt: Long,
)

object SongMaking {
    const val DEFAULT_STYLE = "piano"

    /** Vibe choices; null is "From the message". Same names as the song vibes. */
    val VIBES: List<String?> = listOf(null, "love", "heat", "ache", "balance")

    val STYLES = listOf("piano", "lofi", "acoustic", "orchestral", "ambient", "synth", "jazz")

    fun vibeLabel(vibe: String?): String = when (vibe) {
        null -> "From the message"
        "love" -> "Love"
        "heat" -> "Heat"
        "ache" -> "Ache"
        "balance" -> "Balance"
        else -> vibe.replaceFirstChar { it.uppercase() }
    }

    fun styleLabel(style: String): String = when (style) {
        "lofi" -> "Lo-fi"
        "synth" -> "Synth"
        else -> style.replaceFirstChar { it.uppercase() }
    }

    /** Styles that suit each era, used until the listener picks one themselves. */
    private val ERA_STYLE = mapOf(
        "1960s" to "jazz",
        "1970s" to "acoustic",
        "1980s" to "synth",
        "1990s" to "lofi",
        "2000s" to "acoustic",
        "2010s" to "piano",
        "2020s" to "lofi",
    )

    /** Pre-filled style: the last one they picked, else one that fits their era. */
    fun defaultStyle(taste: TasteProfile): String =
        taste.songStyle?.takeIf { it in STYLES }
            ?: (if (taste.enabled) ERA_STYLE[taste.era] else null)
            ?: DEFAULT_STYLE

    /** Builds the request. Taste answers ride along only while personalization is on. */
    fun request(result: SummaryResult, taste: TasteProfile, vibe: String?, style: String): SongRequest {
        val intensity = result.intensity.coerceIn(0, 10)
        val emotions = (listOf(result.emotionalState.primary) + result.emotionalState.secondary)
            .map { it.trim() }
            .filter { it.isNotBlank() && it.length <= 40 }
            .distinct()
            .take(4)
        val song = result.music?.messageSong
        val personal = taste.enabled
        return SongRequest(
            intensity = intensity,
            emotions = emotions,
            vibe = vibe?.takeIf { it in VIBES },
            style = style.takeIf { it in STYLES } ?: DEFAULT_STYLE,
            era = if (personal) taste.era else null,
            afterGoal = if (personal) taste.afterGoal else null,
            readerState = if (personal) CheckIns.readerStates(taste)[CheckIns.band(intensity)] else null,
            songPoint = song?.let { SongPoint(it.valence, it.arousal) },
            language = result.language.takeIf { it.isNotBlank() },
        )
    }

    /** No song when the summary flagged a safety concern: that moment isn't for music. */
    fun allowed(result: SummaryResult): Boolean = !result.mentionsSafetyConcern && result.safetyNote == null
}
