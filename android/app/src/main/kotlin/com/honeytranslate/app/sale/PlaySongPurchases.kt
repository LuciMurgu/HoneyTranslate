package com.honeytranslate.app.sale

import android.app.Activity
import android.content.Context
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingClientStateListener
import com.android.billingclient.api.BillingFlowParams
import com.android.billingclient.api.BillingResult
import com.android.billingclient.api.ConsumeParams
import com.android.billingclient.api.PendingPurchasesParams
import com.android.billingclient.api.ProductDetails
import com.android.billingclient.api.Purchase
import com.android.billingclient.api.PurchasesUpdatedListener
import com.android.billingclient.api.QueryProductDetailsParams
import com.android.billingclient.api.QueryPurchasesParams
import com.honeytranslate.core.Bought
import com.honeytranslate.core.BuyResult
import com.honeytranslate.core.SongPurchases
import com.honeytranslate.core.SongSale
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine

/**
 * Google Play Billing for "Keep this song": one consumable one-time product,
 * [SongSale.PRODUCT_ID], bought once per download. The song's history id travels as
 * the obfuscated profile id, so a purchase that finishes later still finds its song.
 *
 * Test phase: the purchase is checked on the phone (Play's purchase state). Before a
 * public launch, verify tokens on the server with the Play Developer API (docs/song-sales.md).
 */
class PlaySongPurchases(context: Context) : SongPurchases {
    private var waiting: CompletableDeferred<Pair<BillingResult, List<Purchase>?>>? = null

    private val listener = PurchasesUpdatedListener { result, purchases ->
        waiting?.complete(result to purchases)
    }

    private val client: BillingClient = BillingClient.newBuilder(context.applicationContext)
        .setListener(listener)
        .enablePendingPurchases(PendingPurchasesParams.newBuilder().enableOneTimeProducts().build())
        .enableAutoServiceReconnection()
        .build()

    private val connectLock = Mutex()
    private var details: ProductDetails? = null

    private suspend fun connected(): Boolean = connectLock.withLock {
        if (client.isReady) return@withLock true
        suspendCancellableCoroutine { cont ->
            client.startConnection(object : BillingClientStateListener {
                override fun onBillingSetupFinished(result: BillingResult) {
                    if (cont.isActive) cont.resume(result.responseCode == BillingClient.BillingResponseCode.OK)
                }

                override fun onBillingServiceDisconnected() {
                    if (cont.isActive) cont.resume(false)
                }
            })
        }
    }

    private suspend fun productDetails(): ProductDetails? {
        details?.let { return it }
        if (!connected()) return null
        val params = QueryProductDetailsParams.newBuilder()
            .setProductList(
                listOf(
                    QueryProductDetailsParams.Product.newBuilder()
                        .setProductId(SongSale.PRODUCT_ID)
                        .setProductType(BillingClient.ProductType.INAPP)
                        .build()
                )
            )
            .build()
        return suspendCancellableCoroutine { cont ->
            client.queryProductDetailsAsync(params) { result, found ->
                val d = if (result.responseCode == BillingClient.BillingResponseCode.OK) {
                    found.productDetailsList.firstOrNull()
                } else null
                details = d
                if (cont.isActive) cont.resume(d)
            }
        }
    }

    override suspend fun price(): String? = productDetails()?.oneTimePurchaseOfferDetails?.formattedPrice

    override suspend fun buy(host: Any, songId: String): BuyResult {
        val activity = host as? Activity ?: return BuyResult.Failed("Couldn't open Google Play.")
        val d = productDetails() ?: return BuyResult.Failed("Downloads aren't available right now.")
        val flow = BillingFlowParams.newBuilder()
            .setProductDetailsParamsList(listOf(BillingFlowParams.ProductDetailsParams.newBuilder().setProductDetails(d).build()))
            .setObfuscatedProfileId(songId)
            .build()
        val done = CompletableDeferred<Pair<BillingResult, List<Purchase>?>>()
        waiting = done
        val launched = client.launchBillingFlow(activity, flow)
        if (launched.responseCode != BillingClient.BillingResponseCode.OK) {
            waiting = null
            return BuyResult.Failed("Google Play couldn't start the purchase.")
        }
        val (result, purchases) = done.await()
        waiting = null
        return when (result.responseCode) {
            BillingClient.BillingResponseCode.OK -> {
                val p = purchases?.firstOrNull { songId == it.accountIdentifiers?.obfuscatedProfileId } ?: purchases?.firstOrNull()
                when {
                    p == null -> BuyResult.Failed("Google Play didn't confirm the purchase.")
                    p.purchaseState == Purchase.PurchaseState.PURCHASED -> BuyResult.Paid(Bought(songId, p.purchaseToken))
                    else -> BuyResult.Pending
                }
            }
            BillingClient.BillingResponseCode.USER_CANCELED -> BuyResult.Cancelled
            BillingClient.BillingResponseCode.ITEM_ALREADY_OWNED -> BuyResult.Failed("A previous download is still being finished. Try again in a moment.")
            else -> BuyResult.Failed("The purchase didn't go through. You weren't charged.")
        }
    }

    override suspend fun unfinished(): List<Bought> {
        if (!connected()) return emptyList()
        val params = QueryPurchasesParams.newBuilder().setProductType(BillingClient.ProductType.INAPP).build()
        return suspendCancellableCoroutine { cont ->
            client.queryPurchasesAsync(params) { result, purchases ->
                val list = if (result.responseCode == BillingClient.BillingResponseCode.OK) {
                    purchases.filter { it.purchaseState == Purchase.PurchaseState.PURCHASED }.mapNotNull { p ->
                        p.accountIdentifiers?.obfuscatedProfileId?.let { Bought(it, p.purchaseToken) }
                    }
                } else emptyList()
                if (cont.isActive) cont.resume(list)
            }
        }
    }

    override suspend fun finish(bought: Bought): Boolean {
        if (!connected()) return false
        val params = ConsumeParams.newBuilder().setPurchaseToken(bought.token).build()
        return suspendCancellableCoroutine { cont ->
            client.consumeAsync(params) { result, _ ->
                if (cont.isActive) cont.resume(result.responseCode == BillingClient.BillingResponseCode.OK)
            }
        }
    }
}
