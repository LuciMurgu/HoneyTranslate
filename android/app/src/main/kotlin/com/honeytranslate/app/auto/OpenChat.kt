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

    /**
     * Opens WhatsApp at one person's chat when they were chosen by a full international
     * number (+40..., 0040...), through WhatsApp's own click-to-chat link. A name can't
     * open a chat from outside, so then WhatsApp opens at its chat list.
     */
    fun openPerson(context: Context, person: String?): Boolean {
        val number = person?.trim()?.takeIf { it.startsWith("+") || it.startsWith("00") }
            ?.filter { it.isDigit() }?.removePrefix("00")?.takeIf { it.length in 8..15 }
        if (number != null) {
            val view = android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("https://wa.me/$number"))
                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
            for (pkg in listOf("com.whatsapp", "com.whatsapp.w4b")) {
                if (runCatching { context.startActivity(android.content.Intent(view).setPackage(pkg)); true }.getOrDefault(false)) return true
            }
        }
        return open(context, null)
    }

    /** [open] or [openPerson], with a short note when the chat app can't be opened. */
    fun openOrSay(context: Context, sourceApp: String?, person: String? = null) {
        val ok = if (person != null) openPerson(context, person) else open(context, sourceApp)
        if (!ok) {
            android.widget.Toast.makeText(context, "Couldn't open ${label(sourceApp)} on this phone.", android.widget.Toast.LENGTH_SHORT).show()
        }
    }

    fun label(sourceApp: String?): String =
        KnownApps.all.firstOrNull { it.packageName == sourceApp }?.label ?: "WhatsApp"
}
