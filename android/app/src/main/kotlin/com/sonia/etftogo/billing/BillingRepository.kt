package com.sonia.etftogo.billing

import android.app.Activity
import android.content.Context
import com.android.billingclient.api.AcknowledgePurchaseParams
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingClientStateListener
import com.android.billingclient.api.BillingFlowParams
import com.android.billingclient.api.BillingResult
import com.android.billingclient.api.PendingPurchasesParams
import com.android.billingclient.api.ProductDetails
import com.android.billingclient.api.Purchase
import com.android.billingclient.api.PurchasesUpdatedListener
import com.android.billingclient.api.QueryProductDetailsParams
import com.android.billingclient.api.QueryPurchasesParams
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/**
 * Google Play Billing (spec 7.9; iPhone `MembershipStore` on StoreKit 2), Play Billing Library 9.2.1.
 *
 * - Connects at launch with automatic service reconnection, and reads the current purchases then and on every return
 *   to the front ([refresh]), so renewals, cancellations and refunds show without a server.
 * - Acknowledges every purchase as soon as it is seen (in the purchase callback and again at each [refresh]): Play
 *   refunds a purchase not acknowledged within 3 days.
 * - [entitlement] is the one answer screens read: which plans this Google account holds right now.
 * - [products] holds Play's product details (price text per plan) once asked; nothing is priced in the app.
 *
 * No paywall UI here yet: the 會員 page (`AppRoute.Member`) will call [loadProducts] and [launchPurchase].
 */
class BillingRepository(context: Context, private val scope: CoroutineScope, private val demoMember: Boolean = false) {
    private val _entitlement = MutableStateFlow(Entitlement(demo = demoMember))
    val entitlement: StateFlow<Entitlement> = _entitlement.asStateFlow()

    private val _products = MutableStateFlow<Map<String, ProductDetails>>(emptyMap())
    val products: StateFlow<Map<String, ProductDetails>> = _products.asStateFlow()

    /** The last thing to tell the person (iPhone `MembershipStore.message`), e.g. a pending purchase. */
    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    private val purchasesListener = PurchasesUpdatedListener { result, purchases ->
        when (result.responseCode) {
            BillingClient.BillingResponseCode.OK -> {
                if (purchases?.any { it.purchaseState == Purchase.PurchaseState.PENDING } == true) {
                    _message.value = "購買等待確認中，完成後會自動解鎖。"
                }
                scope.launch { refresh() }
            }
            BillingClient.BillingResponseCode.USER_CANCELED -> Unit
            BillingClient.BillingResponseCode.ITEM_ALREADY_OWNED -> scope.launch { refresh() }
            else -> _message.value = "購買沒有完成，請稍後再試一次。"
        }
    }

    private val client: BillingClient = BillingClient.newBuilder(context)
        .setListener(purchasesListener)
        .enablePendingPurchases(PendingPurchasesParams.newBuilder().enableOneTimeProducts().build())
        .enableAutoServiceReconnection()
        .build()

    /** Connects and reads the purchases; call once at launch. */
    fun start() {
        client.startConnection(object : BillingClientStateListener {
            override fun onBillingSetupFinished(result: BillingResult) {
                if (result.responseCode == BillingClient.BillingResponseCode.OK) scope.launch { refresh() }
            }
            override fun onBillingServiceDisconnected() = Unit // enableAutoServiceReconnection reconnects on the next call.
        })
    }

    /** Reads the current subscriptions, acknowledges what is not yet acknowledged, and publishes the entitlement. */
    suspend fun refresh() {
        val (result, purchases) = querySubscriptions()
        if (result.responseCode != BillingClient.BillingResponseCode.OK) return
        val owned = purchases.map(::owned)
        Entitlement.toAcknowledge(owned).forEach { acknowledge(it.token) }
        _entitlement.value = Entitlement.from(owned, demo = demoMember)
    }

    /** Asks Play for the four plans' details (prices). Plans Play does not return are simply not offered. */
    suspend fun loadProducts(): Boolean {
        val params = QueryProductDetailsParams.newBuilder().setProductList(MembershipProducts.all.map {
            QueryProductDetailsParams.Product.newBuilder().setProductId(it).setProductType(BillingClient.ProductType.SUBS).build()
        }).build()
        val list = suspendCancellableCoroutine { cont ->
            client.queryProductDetailsAsync(params) { result, details ->
                cont.resume(if (result.responseCode == BillingClient.BillingResponseCode.OK) details.productDetailsList else emptyList())
            }
        }
        _products.value = list.associateBy { it.productId }
        return MembershipProducts.pocket.any { it in _products.value }
    }

    /**
     * Opens Play's purchase sheet for a plan (its only base plan's offer). [replacing] is the purchase token of a plan held
     * now, for 月繳 ↔ 年繳 or 怪獸會員 ↔ 會員＋AI; the replacement mode is decided with the 會員 page port.
     */
    fun launchPurchase(activity: Activity, productId: String, replacing: String? = null): Boolean {
        val details = _products.value[productId] ?: return false
        val offer = details.subscriptionOfferDetails?.firstOrNull()?.offerToken ?: return false
        val builder = BillingFlowParams.newBuilder().setProductDetailsParamsList(listOf(
            BillingFlowParams.ProductDetailsParams.newBuilder().setProductDetails(details).setOfferToken(offer).build(),
        ))
        if (replacing != null) {
            builder.setSubscriptionUpdateParams(BillingFlowParams.SubscriptionUpdateParams.newBuilder().setOldPurchaseToken(replacing).build())
        }
        return client.launchBillingFlow(activity, builder.build()).responseCode == BillingClient.BillingResponseCode.OK
    }

    fun clearMessage() { _message.value = null }

    private suspend fun querySubscriptions(): Pair<BillingResult, List<Purchase>> = suspendCancellableCoroutine { cont ->
        client.queryPurchasesAsync(QueryPurchasesParams.newBuilder().setProductType(BillingClient.ProductType.SUBS).build()) { result, list ->
            cont.resume(result to list)
        }
    }

    private suspend fun acknowledge(token: String) = suspendCancellableCoroutine { cont ->
        client.acknowledgePurchase(AcknowledgePurchaseParams.newBuilder().setPurchaseToken(token).build()) { cont.resume(it) }
    }

    private fun owned(p: Purchase) = OwnedPurchase(p.products, p.purchaseState == Purchase.PurchaseState.PURCHASED, p.isAcknowledged, p.purchaseToken)
}
