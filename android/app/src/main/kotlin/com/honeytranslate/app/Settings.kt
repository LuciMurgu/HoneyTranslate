package com.honeytranslate.app

import android.content.Context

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

    companion object {
        // The Android emulator reaches the computer's localhost at 10.0.2.2.
        const val DEFAULT_URL = "http://10.0.2.2:8000"
        private const val KEY_URL = "server_url"
        private const val KEY_APP_KEY = "app_key"
        private const val KEY_MY_NAME = "my_name"
        private const val KEY_CONSENT = "consent_given"
    }
}
