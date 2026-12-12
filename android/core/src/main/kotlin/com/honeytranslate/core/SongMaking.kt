package com.honeytranslate.core

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * "Hear this message as music": a short AI-made song from the summary's emotional
 * wave. An instrumental needs numbers and choices only (intensity, the summary's
 * emotion words, the chosen vibe and style, a few taste answers). A song with words
 * also sends the AI summary, its key points and a few short phrases ([SongStory]) so
 * the server can write lyrics. Never the messages. Mirrors backend `SongRequest`.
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
    /** The summary's own reading of the message; the song starts here when present. */
    @SerialName("message_point") val messagePoint: SongPoint? = null,
    val language: String? = null,
    /** Sing words that retell the message (needs [story] and the reader's OK). */
    val words: Boolean = false,
    val story: SongStory? = null,
)

/** The AI summary bits a song with words is written from. Names are only used to keep them out. */
@Serializable
data class SongStory(
    val summary: String,
    @SerialName("key_points") val keyPoints: List<String> = emptyList(),
    val phrases: List<String> = emptyList(),
    val names: List<String> = emptyList(),
    val voice: String = "",
)

@Serializable
data class SongPoint(val valence: Float, val arousal: Float)

@Serializable
data class SongOptions(
    val available: Boolean = false,
    @SerialName("instrumental_available") val instrumentalAvailable: Boolean = true,
    @SerialName("lyrics_available") val lyricsAvailable: Boolean = false,
    /** Whether made songs may be sold as downloads (server switch, per kind). */
    @SerialName("sell_instrumental") val sellInstrumental: Boolean = false,
    @SerialName("sell_sung") val sellSung: Boolean = false,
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
    val words: Boolean = false,
    val lyrics: String? = null,
    @SerialName("personal_use") val personalUse: Boolean = false,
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
    /** The sung words, if it's a song with words (shown with the AI label). */
    val lyrics: String? = null,
    /** Made with words from the message (the reader's opt-in): for personal use only. */
    val personalUse: Boolean = false,
    /** Where the bought copy was saved (content Uri), once it was bought and saved. */
    val savedUri: String? = null,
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

    /**
     * Words or instrumental, so a tired reader never has to decide: words by default
     * when the server can sing (that's the song Lucian wants people to hear), unless
     * the reader said "No words" in the pop-up or picked Instrumental in Change.
     * [consent]: null = not asked yet, true = OK, false = no words. [choice]: an explicit
     * pick from the Change sheet (null = none).
     */
    fun wantsWords(options: SongOptions?, consent: Boolean?, choice: Boolean? = null): Boolean {
        if (options?.lyricsAvailable != true) return false
        if (!options.instrumentalAvailable) return true
        return choice ?: (consent != false)
    }

    /** Words are wanted but the reader hasn't said OK yet: show the one-time pop-up first. */
    fun needsWordsConsent(options: SongOptions?, consent: Boolean?, choice: Boolean? = null): Boolean =
        wantsWords(options, consent, choice) && consent != true

    /** Builds the request. Taste answers ride along only while personalization is on. */
    fun request(
        result: SummaryResult,
        taste: TasteProfile,
        vibe: String?,
        style: String,
        words: Boolean = false,
        names: List<String> = emptyList(),
        /** "Use words from the message" is on; otherwise songs never carry the sender's words. */
        messageWords: Boolean = false,
    ): SongRequest {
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
            messagePoint = result.emotionalState.let { s ->
                val v = s.valence
                val a = s.arousal
                if (v != null && a != null) SongPoint(v.coerceIn(-1f, 1f), a.coerceIn(-1f, 1f)) else null
            },
            language = result.language.takeIf { it.isNotBlank() },
            words = words,
            story = if (words) {
                SongStory(
                    summary = result.summary.take(2000),
                    keyPoints = result.keyPoints.take(6).map { it.take(200) },
                    phrases = if (messageWords) result.songPhrases.take(2).map { it.take(80) } else emptyList(),
                    names = names.map { it.trim() }.filter { it.isNotBlank() && it != "Me" }.distinct().take(4),
                    voice = result.senderVoice.take(120),
                )
            } else null,
        )
    }

    /** No song when the summary flagged a safety concern: that moment isn't for music. */
    fun allowed(result: SummaryResult): Boolean = !result.mentionsSafetyConcern && result.safetyNote == null
}
