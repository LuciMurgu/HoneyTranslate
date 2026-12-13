package com.honeytranslate.app

import android.content.Context
import com.honeytranslate.core.CheckIns
import com.honeytranslate.core.HoneyApi
import com.honeytranslate.core.Listening
import com.honeytranslate.core.Reaction
import com.honeytranslate.core.SongPick
import com.honeytranslate.core.SongSignal
import com.honeytranslate.core.TasteHints
import com.honeytranslate.core.TasteLearner
import com.honeytranslate.core.TasteProfile
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The listener's music taste, kept only on this phone (app-private storage; the app
 * turns Android backups off). Shared by the screens and the notification
 * listener, which runs in the same process.
 */
class TasteStore private constructor(context: Context) {
    private val prefs = context.getSharedPreferences("honey_taste", Context.MODE_PRIVATE)
    private val _profile = MutableStateFlow(load())
    val profile: StateFlow<TasteProfile> = _profile.asStateFlow()

    private fun load(): TasteProfile = TasteProfile.fromJson(prefs.getString(KEY, null))

    @Synchronized
    fun update(change: (TasteProfile) -> TasteProfile) {
        val next = change(_profile.value)
        if (next == _profile.value) return
        prefs.edit().putString(KEY, next.toJson()).apply()
        _profile.value = next
    }

    fun saveAnswers(era: String?, artists: List<String>, afterGoal: String?) =
        update { TasteLearner.withAnswers(it, era, artists, afterGoal) }

    fun setNeed(goal: String) = update { it.copy(afterGoal = goal.takeIf { g -> g in TasteLearner.GOALS }) }

    fun skipOnboarding() = update { it.copy(onboardingSeen = true) }

    fun record(slot: String, song: SongPick, signal: SongSignal) = update { TasteLearner.record(it, slot, song, signal) }

    /** The reader's check-in for one summary changed from [old] to [new] (null = none). */
    fun checkIn(intensity: Int, old: Reaction?, new: Reaction?) = update { CheckIns.record(it, intensity, old, new) }

    fun setAskCheckIn(ask: Boolean) = update { it.copy(askCheckIn = ask) }

    /** Remembers the style picked for a made song, so next time is one tap. */
    fun setSongStyle(style: String) = update { it.copy(songStyle = style) }

    /** Remembers the whole sound picked in "Change": style, pace and singer (null = any). */
    fun setSongSound(style: String, pace: String?, voice: String?) =
        update { it.copy(songStyle = style, songPace = pace, songVoice = voice) }

    fun setEnabled(enabled: Boolean) = update { it.copy(enabled = enabled) }

    /** Forgets everything learned and every answer; onboarding is not shown again. */
    fun reset() = update {
        TasteProfile(
            onboardingSeen = true, enabled = it.enabled, askCheckIn = it.askCheckIn,
            listening = it.listening.copy(youtube = emptyMap(), youtubeAt = null, youtubeSongs = 0, played = emptyMap()),
        )
    }

    // --- optional listening sources (see core Listening) ---------------------------

    fun saveYouTube(artists: List<String>) =
        update { it.copy(listening = Listening.withYouTube(it.listening, artists, System.currentTimeMillis())) }

    fun clearYouTube() = update { it.copy(listening = Listening.withoutYouTube(it.listening)) }

    /** Turning it off also forgets what was learned from plays. */
    fun setNowPlaying(on: Boolean) = update {
        it.copy(listening = it.listening.copy(nowPlaying = on, played = if (on) it.listening.played else emptyMap()))
    }

    /** A song was heard in a music app. Ignored unless both learning and this source are on. */
    fun recordPlay(artist: String) = update {
        if (!it.enabled || !it.listening.nowPlaying) it
        else it.copy(listening = Listening.withPlay(it.listening, artist, System.currentTimeMillis()))
    }

    /** What goes with the next summary request (null = nothing). */
    fun hints(): TasteHints? = TasteLearner.hints(_profile.value)

    companion object {
        private const val KEY = "profile"
        @Volatile private var instance: TasteStore? = null

        fun get(context: Context): TasteStore =
            instance ?: synchronized(this) {
                instance ?: TasteStore(context.applicationContext).also { instance = it }
            }
    }
}
