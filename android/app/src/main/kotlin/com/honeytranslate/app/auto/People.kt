package com.honeytranslate.app.auto

/**
 * Whose messages the app may read. WhatsApp's notifications name the sender the way
 * the phone's contacts do, or show the number when the sender isn't saved, so a person
 * is matched by that name or by the number's last digits. No Contacts permission.
 */
object People {
    const val MAX = 10
    const val MAX_RECENT = 8

    fun normalize(raw: String): String {
        val t = raw.trim()
        val digits = t.filter { it.isDigit() }
        // A phone number: compare the last 9 digits, so +40 7xx and 07xx match.
        return if (digits.length >= 6 && t.all { it.isDigit() || it in "+-() ." }) digits.takeLast(9)
        else t.lowercase().replace(Regex("\\s+"), " ")
    }

    fun matches(sender: String?, people: Set<String>): Boolean {
        if (sender.isNullOrBlank()) return false
        val s = normalize(sender)
        return people.any { normalize(it) == s }
    }
}
