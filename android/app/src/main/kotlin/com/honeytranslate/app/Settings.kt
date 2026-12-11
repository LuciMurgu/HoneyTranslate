package com.honeytranslate.app

import android.content.Context
import com.honeytranslate.app.auto.KnownApps

/** Small user settings. Message text is never stored. */
class Settings(context: Context) {
    private val prefs = context.getSharedPreferences("honey_settings", Context.MODE_PRIVATE)

    var serverUrl: String
        get() = prefs.getString(KEY_URL, DEFAULT_URL) ?: DEFAULT_URL
        set(v) = prefs.edit().putString(KEY_URL, v.trim()).apply()

    var appKey: String
        get() = prefs.getString(KEY_APP_KEY, "") ?: ""
        set(v) = prefs.edit().putString(KEY_APP_KEY, v.trim()).apply()

    /** Your own name as it appears in chats, so your messages are marked as yours. */
    var myName: String
        get() = prefs.getString(KEY_MY_NAME, "") ?: ""
        set(v) = prefs.edit().putString(KEY_MY_NAME, v.trim()).apply()

    var consentGiven: Boolean
        get() = prefs.getBoolean(KEY_CONSENT, false)
        set(v) = prefs.edit().putBoolean(KEY_CONSENT, v).apply()

    /** Automatic summaries of incoming messages (needs notification access). */
    var autoEnabled: Boolean
        get() = prefs.getBoolean(KEY_AUTO, false)
        set(v) = prefs.edit().putBoolean(KEY_AUTO, v).apply()

    /** Package names of chat apps the user allowed for automatic summaries. */
    var autoPackages: Set<String>
        get() = prefs.getStringSet(KEY_AUTO_PACKAGES, null)?.toSet() ?: KnownApps.defaults
        set(v) = prefs.edit().putStringSet(KEY_AUTO_PACKAGES, v).apply()

    companion object {
        private const val KEY_AUTO = "auto_enabled"
        private const val KEY_AUTO_PACKAGES = "auto_packages"
        // The Android emulator reaches the computer's localhost at 10.0.2.2.
        const val DEFAULT_URL = "http://10.0.2.2:8000"
        private const val KEY_URL = "server_url"
        private const val KEY_APP_KEY = "app_key"
        private const val KEY_MY_NAME = "my_name"
        private const val KEY_CONSENT = "consent_given"
    }
}
