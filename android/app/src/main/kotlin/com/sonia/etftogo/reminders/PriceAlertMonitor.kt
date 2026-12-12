package com.sonia.etftogo.reminders

import android.content.Context
import com.sonia.etftogo.core.models.MemberFeature
import com.sonia.etftogo.billing.MembershipStore
import com.sonia.etftogo.core.models.AlertEngine
import com.sonia.etftogo.core.models.PriceAlert
import com.sonia.etftogo.core.models.Portfolio
import com.sonia.etftogo.core.models.fireAlerts
import com.sonia.etftogo.data.AppData
import com.sonia.etftogo.data.market.MarketData
import java.time.Duration
import java.time.Instant

/** Lets a check through at most once in [gap] (iPhone `CheckGate`). */
class CheckGate(private val gap: Duration) {
    var last: Instant? = null
        private set

    /** Whether a check may begin at [now]; when it may, [now] is remembered. A clock set back does not hold checks up. */
    fun open(now: Instant): Boolean {
        val before = last
        if (before != null && !now.isBefore(before) && Duration.between(before, now) < gap) return false
        last = now
        return true
    }
}

/**
 * 到價提醒's checks (iPhone `PriceAlertMonitor`, App/Member/PriceAlertMonitor.swift): when the app comes to the front (at
 * most once in five minutes) and right after an alert is added. Each check refreshes the watched codes' prices, judges
 * them on prices that are current (`AlertEngine.isCurrent`, never a trial match), saves the fired alerts switched off
 * first and only then posts 「到價提醒」, so an alert can never fire twice. A lapsed member's alerts are never fired.
 *
 * Not on Android yet: iPhone also asks iOS for a background refresh about hourly (BGAppRefreshTask). Android's
 * equivalent is WorkManager, a new dependency not added here.
 */
object PriceAlertMonitor {
    const val notificationPrefix = "price-alert-"
    const val route = "priceAlerts"
    val foregroundGap: Duration = Duration.ofMinutes(5)
    private val gate = CheckGate(foregroundGap)

    /** The price an alert is judged on (iPhone `alertPrice`): the newest known, unless a trial match or over a week old. */
    fun alertPrice(market: MarketData, symbol: String, now: Instant): Double? {
        val quote = market.quote(symbol) ?: return null
        if (quote.trial == true || !AlertEngine.isCurrent(quote.date, now)) return null
        return quote.price
    }

    /**
     * Judges and saves (pure apart from [save]): the alerts due at [prices] are switched off with [now], the list saved,
     * and those fired returned. Nothing is returned when the save fails.
     */
    fun fire(alerts: List<PriceAlert>, prices: Map<String, Double>, isMember: Boolean, now: Instant,
             save: (List<PriceAlert>) -> String?): List<PriceAlert> {
        val ids = AlertEngine.due(alerts, prices, isMember)
        if (ids.isEmpty()) return emptyList()
        val (book, fired) = Portfolio(alerts = alerts).fireAlerts(ids, now)
        if (fired.isEmpty() || save(book.alerts.orEmpty()) != null) return emptyList()
        return fired
    }

    suspend fun checkOnReturn(context: Context, data: AppData, market: MarketData, membership: MembershipStore) {
        if (!gate.open(data.now())) return
        check(context, data, market, membership)
    }

    suspend fun check(context: Context, data: AppData, market: MarketData, membership: MembershipStore) {
        val watched = data.alerts.value.filter { it.enabled }.map { it.symbol }.toSet()
        if (watched.isEmpty() || !membership.access.value.has(MemberFeature.PRICE_ALERTS)) return
        market.refresh(watched.sorted())
        val member = membership.access.value.has(MemberFeature.PRICE_ALERTS)
        val now = data.now()
        val prices = data.alerts.value.filter { it.enabled }.map { it.symbol }.toSet()
            .mapNotNull { s -> alertPrice(market, s, now)?.let { s to it } }.toMap()
        val fired = fire(data.alerts.value, prices, member, now) { data.saveAlerts(it) }
        for (alert in fired) {
            val price = prices[alert.symbol] ?: continue
            LocalReminders.post(context, PlannedNote(notificationPrefix + alert.id.toString().uppercase(), now.toEpochMilli(), "到價提醒",
                AlertEngine.message(alert, price), route), channelId = "priceAlerts", channelName = "到價提醒")
        }
    }
}
