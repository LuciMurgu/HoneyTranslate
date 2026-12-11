package com.honeytranslate.core

/**
 * Selling a made song as a download ("Keep this song", $2.99 as a Google Play price tier).
 *
 * Listening inside the app stays free. Buying saves the track to the phone's Music
 * folder, where it is the buyer's to keep and share after the 7-day summary is gone.
 * Each download is one purchase of a consumable one-time product ([PRODUCT_ID]), tied to
 * the song by the purchase's obfuscated profile id (the history entry id).
 *
 * The app talks to Play through [SongPurchases], so test builds can use a no-charge
 * stand-in and release builds Google Play Billing.
 */
interface SongPurchases {
    /** Localized price ("$2.99", "14,99 lei"), or null when downloads can't be sold here. */
    suspend fun price(): String?

    /** Starts the purchase for one song. [host] is the Activity that shows Play's sheet. */
    suspend fun buy(host: Any, songId: String): BuyResult

    /** Paid purchases whose song hasn't been saved yet (app closed mid-way, or a delayed payment). */
    suspend fun unfinished(): List<Bought>

    /** Marks the purchase as delivered (consumes it), so the same song can be bought again later. */
    suspend fun finish(bought: Bought): Boolean

    /** True for the no-charge stand-in used by test builds. */
    val isTest: Boolean get() = false
}

data class Bought(val songId: String, val token: String)

sealed interface BuyResult {
    data class Paid(val bought: Bought) : BuyResult
    /** Payment chosen but not done yet (e.g. cash at a shop); delivered when it clears. */
    data object Pending : BuyResult
    data object Cancelled : BuyResult
    data class Failed(val message: String) : BuyResult
}

object SongSale {
    const val PRODUCT_ID = "song_download"

    /** Server switches (see backend SongOptions). */
    fun canSell(made: MadeSong?, options: SongOptions?): Boolean {
        if (made == null || options == null) return false
        return if (made.lyrics.isNullOrBlank()) options.sellInstrumental else options.sellSung
    }

    /** "Honey Translate - Ache to balance (AI song) - 2026-12-11.mp3": says it's AI-made. */
    fun fileName(made: MadeSong, date: String): String {
        val what = made.describe.substringBefore(" · ").ifBlank { "Song" }
            .replace(Regex("""[^\p{L}\p{N} ]"""), "").trim().take(40)
        val kind = when {
            made.lyrics.isNullOrBlank() -> "AI instrumental"
            made.personalUse -> "AI song, personal use"
            else -> "AI song"
        }
        return "Honey Translate - $what ($kind) - $date.mp3"
    }
}
