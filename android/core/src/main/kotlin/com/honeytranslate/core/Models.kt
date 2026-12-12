package com.honeytranslate.core

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Mirrors backend/honey_core/schema.py. */
@Serializable
data class ChatMessage(
    val sender: String, // "them" or "me"
    val text: String,
    @SerialName("sent_at") val sentAt: String? = null,
)

@Serializable
data class SummaryRequest(
    val messages: List<ChatMessage>,
    @SerialName("sender_name") val senderName: String? = null,
    @SerialName("output_language") val outputLanguage: String? = null,
    @SerialName("include_music") val includeMusic: Boolean = true,
    /** The listener's music taste from this phone; null sends nothing. */
    val taste: TasteHints? = null,
    /** "Use words from the message" is on (personal-use opt-in): ask for up to 2 short phrases. */
    @SerialName("song_words") val songWords: Boolean = false,
    /** "mine" = the reader's own message, to see how it reads. Default "theirs" isn't sent. */
    val whose: String = "theirs",
)

@Serializable
data class EmotionalState(
    val primary: String,
    val secondary: List<String> = emptyList(),
    val description: String,
    /** Where the message itself sits: -1 hurt/hostile .. 1 warm. Newer servers only. */
    val valence: Float? = null,
    /** Its energy: -1 drained/still .. 1 heated. Newer servers only. */
    val arousal: Float? = null,
)

/** A song the backend confirmed exists (MusicBrainz), with links to play it. */
@Serializable
data class SongPick(
    val title: String,
    val artist: String,
    val year: String? = null,
    val why: String = "",
    @SerialName("spotify_url") val spotifyUrl: String,
    @SerialName("youtube_music_url") val youtubeMusicUrl: String,
    @SerialName("source_url") val sourceUrl: String = "",
    @SerialName("recording_id") val recordingId: String? = null,
    /** What the song is about, in plain words (never lyrics). */
    val translation: String = "",
    /** The vibe it peaks in: love, heat, ache or balance. */
    val vibe: String = "balance",
    /** Share of each vibe, summing to about 1. */
    @SerialName("vibe_mix") val vibeMix: Map<String, Float> = emptyMap(),
    /** -1 dark .. 1 warm. */
    val valence: Float = 0f,
    /** -1 still .. 1 intense. */
    val arousal: Float = 0f,
    /** How energy and warmth move through the song, start to end. */
    val arc: List<ArcPoint> = emptyList(),
    /** "estimated" (AI's reading) or "measured" (audio analysis). */
    @SerialName("arc_source") val arcSource: String = "estimated",
) {
    /** The loudest moment of the arc, if there is one. */
    val peak: ArcPoint? get() = arc.maxByOrNull { it.energy }

    /** Vibes from strongest to weakest, ignoring traces under 5%. */
    val vibesRanked: List<Pair<String, Float>>
        get() = vibeMix.entries.filter { it.value >= 0.05f }.sortedByDescending { it.value }.map { it.key to it.value }
}

@Serializable
data class ArcPoint(
    val part: String,
    /** -1 still .. 1 intense. */
    val energy: Float,
    /** -1 dark .. 1 warm. */
    val warmth: Float,
)

@Serializable
data class MusicPicks(
    /** Close to what the message is trying to say. */
    @SerialName("message_song") val messageSong: SongPick? = null,
    /** Calm, contemplative song for after reading. */
    @SerialName("after_song") val afterSong: SongPick? = null,
    val note: String,
    /** "As it is": a few known songs that say what the message says (first = messageSong). */
    @SerialName("message_songs") val messageSongs: List<SongPick> = emptyList(),
    /** "Lift me": the same feeling, said warmer and gently hopeful. */
    @SerialName("gentle_songs") val gentleSongs: List<SongPick> = emptyList(),
    /** "Calm me": slow, quiet songs (first = afterSong). */
    @SerialName("calm_songs") val calmSongs: List<SongPick> = emptyList(),
) {
    /** "As it is" songs; older summaries only have the single pick. */
    val asItIs: List<SongPick> get() = messageSongs.ifEmpty { listOfNotNull(messageSong) }
    val hasKnownSongs: Boolean get() = asItIs.isNotEmpty() || gentleSongs.isNotEmpty()

    /** Songs for what the reader needs now: "calm", "feel" (as it is) or "lift". */
    fun songsFor(need: String): List<SongPick> = when (need) {
        "feel" -> asItIs
        "lift" -> gentleSongs
        else -> calmSongs.ifEmpty { listOfNotNull(afterSong) }
    }
}

@Serializable
data class SummaryResult(
    val summary: String,
    @SerialName("key_points") val keyPoints: List<String> = emptyList(),
    val intensity: Int,
    @SerialName("intensity_reason") val intensityReason: String,
    @SerialName("emotional_state") val emotionalState: EmotionalState,
    @SerialName("mentions_safety_concern") val mentionsSafetyConcern: Boolean = false,
    val language: String = "en",
    val disclaimer: String = "",
    @SerialName("is_ai_generated") val isAiGenerated: Boolean = true,
    @SerialName("advice_filtered") val adviceFiltered: Boolean = false,
    @SerialName("safety_note") val safetyNote: String? = null,
    val model: String = "",
    val music: MusicPicks? = null,
    /** How the sender writes (rhythm, tone): a description for made songs, never a quote. */
    @SerialName("sender_voice") val senderVoice: String = "",
    /**
     * Only with the reader's "Use words from the message" opt-in: up to 2 short,
     * de-identified phrases, kept with the summary for its 7 days. Empty otherwise.
     */
    @SerialName("song_phrases") val songPhrases: List<String> = emptyList(),
)

/** One screenshot of a chat, as a base64 JPEG. Sent for one request, never stored. */
@Serializable
data class ScreenshotImage(
    // No default value on purpose: the client's Json leaves out fields that equal their
    // default, and the server requires media_type (it answered 422 to every screenshot).
    @SerialName("media_type") val mediaType: String,
    val data: String,
)

/** Screenshots of one chat (any messenger), to be read and summarized on the server. */
@Serializable
data class ScreenshotRequest(
    val images: List<ScreenshotImage>,
    @SerialName("output_language") val outputLanguage: String? = null,
    @SerialName("include_music") val includeMusic: Boolean = true,
    val taste: TasteHints? = null,
    @SerialName("song_words") val songWords: Boolean = false,
)

/** The summary of screenshots, with who wrote and how many messages were read. Never the text. */
@Serializable
data class ScreenshotSummary(
    @SerialName("sender_name") val senderName: String? = null,
    @SerialName("message_count") val messageCount: Int = 0,
    val result: SummaryResult,
)

/** Which song to play in the app. Title and artist only, never message text. */
@Serializable
data class PlayRequest(
    val title: String,
    val artist: String,
    /** The phone's country (2 letters), so the server picks a video that plays there. */
    val region: String? = null,
)

/** Where to play a song inside the app (today: YouTube's embedded player). */
@Serializable
data class PlayResponse(
    val provider: String = "youtube",
    @SerialName("video_id") val videoId: String? = null,
    /** Other videos of the same song, tried in turn if YouTube's player refuses one. */
    @SerialName("backup_ids") val backupIds: List<String> = emptyList(),
    /** found | not_found | unavailable */
    val reason: String = "found",
) {
    /** The id, only if it has the shape of a real YouTube id (it goes into the player page). */
    val safeVideoId: String? get() = videoId?.takeIf { VIDEO_ID.matches(it) }

    /** Every playable id, best first, each with the shape of a real YouTube id. */
    val safeVideoIds: List<String>
        get() = (listOfNotNull(safeVideoId) + backupIds.filter { VIDEO_ID.matches(it) }).distinct().take(5)

    companion object {
        private val VIDEO_ID = Regex("^[A-Za-z0-9_-]{11}$")
    }
}

/** Videos YouTube's player refused inside the app. Video ids only. */
@Serializable
data class PlayRefused(@SerialName("video_ids") val videoIds: List<String>, val error: Int? = null)

/** A user's report that a summary was wrong or harmful. Mirrors backend SummaryReport. */
@Serializable
data class SummaryReport(
    val reason: String, // inaccurate | advice | harmful | other
    val note: String = "",
    val summary: String,
    val intensity: Int,
    val emotion: String = "",
    val model: String = "",
)

/**
 * Shown when the server's disclaimer is missing or blank. The app always shows a
 * disclaimer next to a summary, whatever the server sends.
 */
const val FALLBACK_DISCLAIMER =
    "This is an AI-generated summary. It may be inaccurate or miss context, " +
        "and it is not advice. Read the original messages for the full picture."

val SummaryResult.shownDisclaimer: String get() = disclaimer.ifBlank { FALLBACK_DISCLAIMER }
