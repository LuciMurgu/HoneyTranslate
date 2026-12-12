package com.honeytranslate.app

import android.content.Context
import com.honeytranslate.app.auto.KnownApps
import com.honeytranslate.core.HoneyApi
import com.honeytranslate.core.TokenStore

/** Small user settings. Message text is never stored. */
class Settings(context: Context) {
    private val connectivity = context.applicationContext.getSystemService(android.net.ConnectivityManager::class.java)
    private val prefs = context.getSharedPreferences("honey_settings", Context.MODE_PRIVATE)

    var serverUrl: String
        get() = prefs.getString(KEY_URL, null)?.takeIf { it.isNotBlank() } ?: DEFAULT_URL
        set(v) = prefs.edit().putString(KEY_URL, v.trim()).apply()

    var appKey: String
        get() = prefs.getString(KEY_APP_KEY, null)?.takeIf { it.isNotBlank() } ?: BuildConfig.DEFAULT_APP_KEY
        set(v) = prefs.edit().putString(KEY_APP_KEY, v.trim()).apply()

    /** Your own name as it appears in chats, so your messages are marked as yours. */
    var myName: String
        get() = prefs.getString(KEY_MY_NAME, "") ?: ""
        set(v) = prefs.edit().putString(KEY_MY_NAME, v.trim()).apply()

    var consentGiven: Boolean
        get() = prefs.getBoolean(KEY_CONSENT, false)
        set(v) = prefs.edit().putBoolean(KEY_CONSENT, v).apply()

    /** The short first-run flow was finished (people from before it existed count as done). */
    var onboardingDone: Boolean
        get() = prefs.getBoolean(KEY_ONBOARDING, consentGiven)
        set(v) = prefs.edit().putBoolean(KEY_ONBOARDING, v).apply()

    /** The one-time "make it yours" invitation was answered (opened or declined for good). */
    var improveInviteDone: Boolean
        get() = prefs.getBoolean(KEY_IMPROVE, false)
        set(v) = prefs.edit().putBoolean(KEY_IMPROVE, v).apply()

    /** "More about each message and song": thumbs, key points, song options, check-in. */
    var extras: Boolean
        get() = prefs.getBoolean("extras_on", false)
        set(v) = prefs.edit().putBoolean("extras_on", v).apply()

    /** Automatic summaries of incoming messages (needs notification access). */
    var autoEnabled: Boolean
        get() = prefs.getBoolean(KEY_AUTO, false)
        set(v) = prefs.edit().putBoolean(KEY_AUTO, v).apply()

    /** Package names of chat apps the user allowed for automatic summaries. */
    var autoPackages: Set<String>
        get() = prefs.getStringSet(KEY_AUTO_PACKAGES, null)?.toSet() ?: KnownApps.defaults
        set(v) = prefs.edit().putStringSet(KEY_AUTO_PACKAGES, v).apply()

    /**
     * The people whose long messages are read, by name as the phone shows it or by number.
     * Messages from anyone else are ignored the moment they arrive.
     */
    var people: Set<String>
        get() = prefs.getStringSet("people", null)?.toSet() ?: emptySet()
        set(v) = prefs.edit().putStringSet("people", v.take(com.honeytranslate.app.auto.People.MAX).toSet()).apply()

    /**
     * Notifications already read once ("key@postTime", no text), so the catch-up on
     * connecting never summarizes the same waiting message twice. Newest 300 kept.
     */
    var readNotifications: List<String>
        get() = prefs.getString("read_notifications", null)?.split('\n')?.filter { it.isNotEmpty() } ?: emptyList()
        set(v) = prefs.edit().putString("read_notifications", v.takeLast(300).joinToString("\n")).apply()

    /** Read one-to-one chats from everyone instead of only [people]. Off by default. */
    var everyone: Boolean
        get() = prefs.getBoolean("people_everyone", false)
        set(v) = prefs.edit().putBoolean("people_everyone", v).apply()

    /**
     * Names (never text) of the last few senders who were ignored, so they can be picked
     * with one tap. Stays on this phone; cleared when automatic summaries are turned off.
     */
    var recentSenders: List<String>
        get() = prefs.getString("recent_senders", null)?.split('\n')?.filter { it.isNotBlank() } ?: emptyList()
        set(v) = prefs.edit().putString("recent_senders", v.take(com.honeytranslate.app.auto.People.MAX_RECENT).joinToString("\n")).apply()

    fun noteRecentSender(name: String) {
        val clean = name.replace('\n', ' ').trim().take(60)
        if (clean.isBlank()) return
        recentSenders = (listOf(clean) + recentSenders.filterNot { it.equals(clean, ignoreCase = true) })
    }

    /** Optional pulse from a watch through Health Connect. Off by default. */
    var pulseEnabled: Boolean
        get() = prefs.getBoolean(KEY_PULSE, false)
        set(v) = prefs.edit().putBoolean(KEY_PULSE, v).apply()

    /**
     * Songs with words: null = not asked yet, true = the reader said OK to the pop-up
     * (the summary goes to the AI for lyrics, the lyrics to the music service),
     * false = "No words", so songs stay instrumental.
     */
    var songWords: Boolean?
        get() = if (prefs.contains(KEY_SONG_WORDS)) prefs.getBoolean(KEY_SONG_WORDS, false) else null
        set(v) = prefs.edit().apply { if (v == null) remove(KEY_SONG_WORDS) else putBoolean(KEY_SONG_WORDS, v) }.apply()

    /**
     * "Use words from the message" for made songs: off by default. On only after the
     * reader agreed (their choice, personal use, what goes where). While on, summaries
     * keep up to 2 short de-identified phrases for songs.
     */
    var messageWords: Boolean
        get() = prefs.getBoolean(KEY_MESSAGE_WORDS, false)
        set(v) = prefs.edit().putBoolean(KEY_MESSAGE_WORDS, v).apply()

    /**
     * The anonymous install token from the server, remembered per server address so
     * switching servers gets a fresh one. Never leaves the device except to that server.
     */
    val tokenStore: TokenStore = object : TokenStore {
        override fun load(): String? {
            val saved = prefs.getString(KEY_TOKEN, null) ?: return null
            val (server, token) = saved.split("\n", limit = 2).takeIf { it.size == 2 } ?: return null
            return token.takeIf { server == serverUrl }
        }

        override fun save(token: String?) {
            prefs.edit().apply {
                if (token == null) remove(KEY_TOKEN) else putString(KEY_TOKEN, serverUrl + "\n" + token)
            }.apply()
        }
    }

    fun api(): HoneyApi = HoneyApi(serverUrl, appKey, tokenStore, isOnline = ::isOnline)

    /** Any network that claims internet. Not "validated": a slow or captive network still gets a try. */
    private fun isOnline(): Boolean = runCatching {
        val cm = connectivity ?: return true
        val caps = cm.getNetworkCapabilities(cm.activeNetwork ?: return false) ?: return false
        caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }.getOrDefault(true)

    companion object {
        private const val KEY_TOKEN = "install_token"
        private const val KEY_ONBOARDING = "onboarding_done"
        private const val KEY_IMPROVE = "improve_invite_done"
        private const val KEY_AUTO = "auto_enabled"
        private const val KEY_PULSE = "pulse_enabled"
        private const val KEY_SONG_WORDS = "song_words"
        private const val KEY_MESSAGE_WORDS = "message_words"
        private const val KEY_AUTO_PACKAGES = "auto_packages"
        // The Android emulator reaches the computer's localhost at 10.0.2.2.
        // Release builds bake in the deployed server (honey.serverUrl in gradle.properties).
        val DEFAULT_URL: String = BuildConfig.DEFAULT_SERVER_URL
        private const val KEY_URL = "server_url"
        private const val KEY_APP_KEY = "app_key"
        private const val KEY_MY_NAME = "my_name"
        private const val KEY_CONSENT = "consent_given"
    }
}
