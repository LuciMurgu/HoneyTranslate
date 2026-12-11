package com.honeytranslate.app.auto

data class ChatApp(val packageName: String, val label: String)

object KnownApps {
    val all = listOf(
        ChatApp("com.whatsapp", "WhatsApp"),
        ChatApp("com.whatsapp.w4b", "WhatsApp Business"),
        ChatApp("com.google.android.apps.messaging", "Google Messages"),
        ChatApp("com.samsung.android.messaging", "Samsung Messages"),
        ChatApp("com.facebook.orca", "Messenger"),
        ChatApp("org.telegram.messenger", "Telegram"),
        ChatApp("org.thoughtcrime.securesms", "Signal"),
        ChatApp("com.instagram.android", "Instagram"),
    )

    /** Pre-selected on first use; the user can change it. */
    val defaults: Set<String> = setOf("com.whatsapp", "com.google.android.apps.messaging")
}
