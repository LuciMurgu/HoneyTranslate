package com.honeytranslate.app.sale

import com.honeytranslate.core.Bought
import com.honeytranslate.core.BuyResult
import com.honeytranslate.core.SongPurchases
import kotlinx.coroutines.delay

/** Test builds: the whole "Keep this song" flow, with no charge and no Play account. */
class TestSongPurchases : SongPurchases {
    override val isTest: Boolean = true

    override suspend fun price(): String = "$2.99"

    override suspend fun buy(host: Any, songId: String): BuyResult {
        delay(600)
        return BuyResult.Paid(Bought(songId, "test-${System.currentTimeMillis()}"))
    }

    override suspend fun unfinished(): List<Bought> = emptyList()

    override suspend fun finish(bought: Bought): Boolean = true
}
