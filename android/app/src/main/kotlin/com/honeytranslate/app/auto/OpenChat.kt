package com.honeytranslate.app.auto

import android.content.Context

/**
 * "Read the original": the app never keeps message text, so the original lives only in
 * the chat app. This opens that app (WhatsApp by default), where the conversation is.
 */
object OpenChat {
    fun open(context: Context, sourceApp: String?): Boolean {
        val pm = context.packageManager
        val pkg = listOfNotNull(sourceApp, "com.whatsapp", "com.whatsapp.w4b")
            .firstOrNull { pm.getLaunchIntentForPackage(it) != null } ?: return false
        val intent = pm.getLaunchIntentForPackage(pkg) ?: return false
        return runCatching { context.startActivity(intent.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)); true }
            .getOrDefault(false)
    }

    fun label(sourceApp: String?): String =
        KnownApps.all.firstOrNull { it.packageName == sourceApp }?.label ?: "WhatsApp"
}
