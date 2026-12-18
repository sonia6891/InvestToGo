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
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import com.sonia.etftogo.ui.member.MemberPage
import kotlinx.coroutines.delay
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
 * - [quotes] holds Play's price per plan once asked; nothing is priced in the app.
 * - A purchase while a plan is held replaces it ([PlanChange] picks the replacement mode).
 */
class BillingRepository(
    context: Context,
    private val scope: CoroutineScope,
    private val demoMember: Boolean = false,
    /** The last answer Play confirmed (null in UI tests): counts from launch until Play answers again. */
    private val cache: EntitlementCache? = null,
) : BillingGateway {
    private val _entitlement = MutableStateFlow(cache?.restore(demoMember) ?: Entitlement(demo = demoMember))
    override val entitlement: StateFlow<Entitlement> = _entitlement.asStateFlow()
    private val _gaveUp = MutableStateFlow(false)
    override val gaveUp: StateFlow<Boolean> = _gaveUp.asStateFlow()

    private val _products = MutableStateFlow<Map<String, ProductDetails>>(emptyMap())
    private val _quotes = MutableStateFlow<Map<String, PlanQuote>>(emptyMap())
    /** The offer each plan is sold with: the one its quote shows ([OfferPick]). */
    private var offerTokens: Map<String, String> = emptyMap()
    override val quotes: StateFlow<Map<String, PlanQuote>> = _quotes.asStateFlow()
    private val _loading = MutableStateFlow(false)
    override val loading: StateFlow<Boolean> = _loading.asStateFlow()
    private val _failed = MutableStateFlow(false)
    override val failed: StateFlow<Boolean> = _failed.asStateFlow()

    private val _message = MutableStateFlow<String?>(null)
    override val message: StateFlow<String?> = _message.asStateFlow()

    /** The product the open purchase sheet sells, for the notice once Play accepts it. */
    @Volatile private var buying: String? = null
    private val loadLock = Mutex()

    private val purchasesListener = PurchasesUpdatedListener { result, purchases ->
        val bought = buying
        // A purchase Play holds as pending (paid later, e.g. at a store) keeps its plan here, so Meta's Subscribe is
        // still sent when this listener hears it was paid.
        val pendingBuy = bought != null && result.responseCode == BillingClient.BillingResponseCode.OK &&
            purchases?.any { bought in it.products && it.purchaseState == Purchase.PurchaseState.PENDING } == true
        if (!pendingBuy) buying = null
        when (result.responseCode) {
            BillingClient.BillingResponseCode.OK -> {
                if (purchases?.any { it.purchaseState == Purchase.PurchaseState.PENDING } == true) {
                    _message.value = MemberPage.pendingMessage
                }
                // Meta's Subscribe (telemetry/MetaEvents.kt): only the plan bought from the sheet just opened, once Play
                // says it is paid. Renewals and restores never come through here with `bought` set.
                if (bought != null) {
                    val paid = purchases?.firstOrNull { bought in it.products && it.purchaseState == Purchase.PurchaseState.PURCHASED }
                    val charged = chargedPrice(bought)
                    if (paid != null && charged != null) {
                        com.sonia.etftogo.telemetry.MetaEvents.subscribe(charged.first, charged.second, bought, paid.purchaseToken)
                    }
                }
                scope.launch {
                    refresh()
                    // A change that starts at the next renewal leaves the old plan held: say it went through (iPhone).
                    bought?.let { MemberPage.changeNotice(it, _entitlement.value.owned) }?.let { _message.value = it }
                }
            }
            BillingClient.BillingResponseCode.USER_CANCELED -> Unit
            BillingClient.BillingResponseCode.ITEM_ALREADY_OWNED -> scope.launch { refresh() }
            else -> _message.value = MemberPage.purchaseFailed
        }
    }

    private val client: BillingClient = BillingClient.newBuilder(context)
        .setListener(purchasesListener)
        .enablePendingPurchases(PendingPurchasesParams.newBuilder().enableOneTimeProducts().build())
        .enableAutoServiceReconnection()
        .build()

    /** Connects, reads the purchases and the prices; call once at launch. */
    override fun start() {
        // No Google Play services (or Play never answers): after [answerWait] the kept answer decides.
        scope.launch { delay(answerWait); if (!_entitlement.value.answered) _gaveUp.value = true }
        val connecting = runCatching {
            client.startConnection(object : BillingClientStateListener {
                override fun onBillingSetupFinished(result: BillingResult) {
                    if (result.responseCode == BillingClient.BillingResponseCode.OK) scope.launch { refresh(); loadProducts() }
                    else if (!_entitlement.value.answered) _gaveUp.value = true
                }
                override fun onBillingServiceDisconnected() = Unit // enableAutoServiceReconnection reconnects on the next call.
            })
        }
        if (connecting.isFailure) _gaveUp.value = true
    }

    /** Reads the current subscriptions, acknowledges what is not yet acknowledged, and publishes the entitlement. */
    override suspend fun refresh(): Boolean {
        val (result, purchases) = try { querySubscriptions() } catch (_: Exception) { BillingResult.newBuilder().setResponseCode(BillingClient.BillingResponseCode.ERROR).build() to emptyList() }
        if (result.responseCode != BillingClient.BillingResponseCode.OK) {
            // The kept answer stays (never a paying member locked out because Play is offline).
            if (!_entitlement.value.answered) _gaveUp.value = true
            return false
        }
        val owned = purchases.map(::owned)
        Entitlement.toAcknowledge(owned).forEach { acknowledge(it.token) }
        val next = Entitlement.from(owned, demo = demoMember)
        cache?.remember(next)
        _entitlement.value = next
        _gaveUp.value = false
        return true
    }

    /** Asks Play for the four plans' details (prices). Plans Play does not return are simply not offered. */
    override suspend fun loadProducts(): Boolean = loadLock.withLock {
        _loading.value = true
        _failed.value = false
        val params = QueryProductDetailsParams.newBuilder().setProductList(MembershipProducts.all.map {
            QueryProductDetailsParams.Product.newBuilder().setProductId(it).setProductType(BillingClient.ProductType.SUBS).build()
        }).build()
        val list = suspendCancellableCoroutine { cont ->
            client.queryProductDetailsAsync(params) { result, details ->
                cont.resume(if (result.responseCode == BillingClient.BillingResponseCode.OK) details.productDetailsList else emptyList())
            }
        }
        _products.value = list.associateBy { it.productId }
        val picks = list.mapNotNull { d -> pick(d)?.let { d.productId to it } }.toMap()
        offerTokens = picks.mapValues { it.value.token }
        _quotes.value = picks.mapValues { it.value.quote }
        val ok = MembershipProducts.pocket.any { it in _quotes.value }
        _failed.value = !ok
        _loading.value = false
        ok
    }

    override suspend fun restore() {
        if (!refresh()) { _message.value = MemberPage.restoreFailed; return }
        if (!_entitlement.value.isMember) _message.value = MemberPage.nothingToRestore
    }

    /**
     * Opens Play's purchase sheet for a plan, with the offer its price shows ([OfferPick]: the new-subscriber offer
     * when Play gives this person one, the base plan otherwise). While a plan is held, the purchase replaces
     * it: `SubscriptionUpdateParams.setOldPurchaseToken` plus a per-product `SubscriptionProductReplacementParams`
     * (`SubscriptionUpdateParams`' own replacement mode is deprecated since Play Billing Library 8.1,
     * https://developer.android.com/google/play/billing/subscriptions#change).
     */
    override fun purchase(activity: Activity, productId: String): Boolean {
        val details = _products.value[productId] ?: return false
        val offer = offerTokens[productId] ?: details.subscriptionOfferDetails?.firstOrNull()?.offerToken ?: return false
        val change = PlanChange.replacement(_entitlement.value, productId)
        // A plan is held but its purchase token is unknown (the kept answer while Play has not answered): buying now
        // would start a second subscription instead of replacing the one held. Ask Play again and wait for it.
        if (change == null && PlanChange.heldWithoutToken(_entitlement.value, productId)) {
            _message.value = MemberPage.planNotConfirmed
            scope.launch { refresh() }
            return false
        }
        val product = BillingFlowParams.ProductDetailsParams.newBuilder().setProductDetails(details).setOfferToken(offer)
        if (change != null) {
            product.setSubscriptionProductReplacementParams(
                BillingFlowParams.ProductDetailsParams.SubscriptionProductReplacementParams.newBuilder()
                    .setOldProductId(change.oldProduct)
                    .setReplacementMode(change.mode)
                    .build(),
            )
        }
        val builder = BillingFlowParams.newBuilder().setProductDetailsParamsList(listOf(product.build()))
        if (change != null) {
            builder.setSubscriptionUpdateParams(BillingFlowParams.SubscriptionUpdateParams.newBuilder().setOldPurchaseToken(change.oldToken).build())
        }
        buying = productId
        val ok = client.launchBillingFlow(activity, builder.build()).responseCode == BillingClient.BillingResponseCode.OK
        if (!ok) { buying = null; _message.value = MemberPage.purchaseFailed }
        return ok
    }

    override fun clearMessage() { _message.value = null }

    companion object {
        /** How long Play may take to answer at launch before the kept answer decides. */
        const val answerWait = 10_000L
    }

    private suspend fun querySubscriptions(): Pair<BillingResult, List<Purchase>> = suspendCancellableCoroutine { cont ->
        client.queryPurchasesAsync(QueryPurchasesParams.newBuilder().setProductType(BillingClient.ProductType.SUBS).build()) { result, list ->
            cont.resume(result to list)
        }
    }

    private suspend fun acknowledge(token: String) = suspendCancellableCoroutine { cont ->
        client.acknowledgePurchase(AcknowledgePurchaseParams.newBuilder().setPurchaseToken(token).build()) { cont.resume(it) }
    }

    private fun owned(p: Purchase) = OwnedPurchase(p.products, p.purchaseState == Purchase.PurchaseState.PURCHASED, p.isAcknowledged,
        p.purchaseToken, suspended = p.isSuspended, autoRenewing = p.isAutoRenewing)

    /** What the sheet just sold charges now: the first pricing phase of the offer [purchase] opened, for Meta's Subscribe. */
    private fun chargedPrice(productId: String): Pair<java.math.BigDecimal, String>? {
        val details = _products.value[productId] ?: return null
        val token = offerTokens[productId] ?: details.subscriptionOfferDetails?.firstOrNull()?.offerToken
        val phase = details.subscriptionOfferDetails?.firstOrNull { it.offerToken == token }
            ?.pricingPhases?.pricingPhaseList?.firstOrNull() ?: return null
        return java.math.BigDecimal.valueOf(phase.priceAmountMicros, 6) to phase.priceCurrencyCode
    }

    /** The offer to show and sell, and its price (the renewing price, plus Play's new-subscriber phase when offered). */
    private fun pick(d: ProductDetails): OfferPick.Pick? = OfferPick.choose(d.subscriptionOfferDetails.orEmpty().map { o ->
        OfferPick.Offer(o.offerToken, o.pricingPhases.pricingPhaseList.map {
            OfferPick.Phase(it.formattedPrice, it.priceAmountMicros, it.priceCurrencyCode, it.billingPeriod, it.billingCycleCount, it.recurrenceMode)
        })
    })
}
