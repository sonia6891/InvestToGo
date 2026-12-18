package com.sonia.etftogo.telemetry

import android.app.Application
import android.content.Context
import android.os.Bundle
import com.facebook.FacebookSdk
import com.facebook.appevents.AppEventsConstants
import com.facebook.appevents.AppEventsLogger
import com.sonia.etftogo.BuildConfig
import java.math.BigDecimal

/**
 * Meta (Facebook) App Events, the iPhone's App/Telemetry/MetaEvents.swift on Android. The SDK logs installs, launches
 * and Google Play purchases by itself (`com.facebook.sdk.AutoLogAppEventsEnabled` in the manifest); [subscribe] is sent
 * by hand when a membership purchase succeeds, and [firstRecord] once, when the user saves a first record. No
 * advertising id is collected and its permission is taken out of the manifest.
 *
 * Off until 存股獸's Meta app has Android added: the app id and client token come from the build (`META_APP_ID` /
 * `META_CLIENT_TOKEN`, empty today), and without both nothing starts and nothing is sent. Also off in UI tests.
 */
object MetaEvents {
    @Volatile private var logger: AppEventsLogger? = null
    @Volatile private var context: Context? = null
    private const val prefsName = "meta-events"

    /** Called from MainActivity.onCreate. Starts the SDK once, and only with a real app id and client token. */
    fun start(app: Application, testing: Boolean) {
        val config = MetaEventsConfig.make(BuildConfig.META_APP_ID, BuildConfig.META_CLIENT_TOKEN, testing) ?: return
        synchronized(this) {
            if (logger != null) return
            FacebookSdk.setApplicationId(config.appId)
            FacebookSdk.setClientToken(config.clientToken)
            // The manifest's FacebookInitProvider is removed, so the SDK starts here. With automatic logging on,
            // starting it also tracks launches (activate app) and Google Play purchases.
            @Suppress("DEPRECATION")
            FacebookSdk.sdkInitialize(app)
            context = app.applicationContext
            logger = AppEventsLogger.newLogger(app)
        }
    }

    /**
     * A membership purchase has succeeded (BillingRepository's listener, Play said PURCHASED). [price] and [currency]
     * are Play's own, read off the plan bought. The product id and purchase token go along under the SDK's own keys
     * (`fb_iap_product_id`, `fb_iap_purchase_token`), its default keys for pairing a hand-sent purchase event with the
     * one it logged itself (InAppPurchaseDedupeConfig), so Meta can count the purchase once.
     *
     * In release builds this is the only purchase event: the SDK's own purchase logging finds Play Billing by class name
     * (`InAppPurchaseUtils.getClass`, `Class.forName("com.android.billingclient.api.BillingClient")`), and R8 renames
     * those classes (checked in the release mapping, 2026-12-18), so it finds nothing and logs nothing.
     */
    fun subscribe(price: BigDecimal, currency: String, productId: String, purchaseToken: String) {
        val log = logger ?: return
        log.logEvent(AppEventsConstants.EVENT_NAME_SUBSCRIBE, price.toDouble(),
            bundle(MetaEventValues.subscribe(currency, productId, purchaseToken)))
    }

    /**
     * The user has saved their first record on this phone: a buy (新增持有, 記一筆定投, 新增交易紀錄) or a dividend
     * (記一筆配息). Sent once per install as Meta's standard 完成教學 event (`fb_mobile_tutorial_completion`), as on the
     * iPhone. Later records, edits, imports and restores never send it.
     */
    fun firstRecord() {
        val log = logger ?: return
        val prefs = context?.getSharedPreferences(prefsName, Context.MODE_PRIVATE) ?: return
        if (!MetaEventValues.claimFirstRecord(prefs.getBoolean(MetaEventValues.firstRecordKey, false))) return
        prefs.edit().putBoolean(MetaEventValues.firstRecordKey, true).apply()
        log.logEvent(AppEventsConstants.EVENT_NAME_COMPLETED_TUTORIAL, bundle(MetaEventValues.firstRecord))
    }

    /**
     * Records already on the phone at launch (an update from a build without this event, or records back from the
     * cloud): this person is not new, so 記下第一筆 is never sent for them (iPhone `Onboarding.adoptExisting`).
     */
    fun recordsAtLaunch(app: Context) {
        app.getSharedPreferences(prefsName, Context.MODE_PRIVATE).edit().putBoolean(MetaEventValues.firstRecordKey, true).apply()
    }

    private fun bundle(values: Map<String, String>) = Bundle().apply { values.forEach { (key, value) -> putString(key, value) } }
}

/** The values Meta starts with, as plain values so tests read them without the SDK (iPhone `MetaEventsConfig`). */
data class MetaEventsConfig(val appId: String, val clientToken: String) {
    companion object {
        /** Null (Meta stays off) when either value is blank, the app id is not Meta's decimal id, or in UI tests. */
        fun make(appId: String?, clientToken: String?, testing: Boolean): MetaEventsConfig? {
            val id = appId?.trim().orEmpty()
            val token = clientToken?.trim().orEmpty()
            if (testing || token.isEmpty() || !isAppId(id)) return null
            return MetaEventsConfig(id, token)
        }

        fun isAppId(text: String) = text.isNotEmpty() && text.all { it in '0'..'9' }
    }
}

/** What the hand-sent events carry, as plain strings (iPhone `MetaEventValues`). */
object MetaEventValues {
    /** The flag that keeps 記下第一筆 to one event per install. */
    const val firstRecordKey = "meta-first-record-sent-v1"

    /** `fb_content_id` names what was done; `fb_success` 1 is Meta's way of saying it finished. */
    val firstRecord: Map<String, String> = mapOf("fb_content_id" to "first_record", "fb_success" to "1")

    fun subscribe(currency: String, productId: String, purchaseToken: String): Map<String, String> =
        mapOf("fb_currency" to currency, "fb_iap_product_id" to productId, "fb_iap_purchase_token" to purchaseToken)

    /** True only when it has not been sent yet. */
    fun claimFirstRecord(alreadySent: Boolean) = !alreadySent
}
