package com.sonia.etftogo.reminders

import com.sonia.etftogo.core.game.DCAReminderInputs
import com.sonia.etftogo.core.game.DCAReminderPlan
import com.sonia.etftogo.core.game.QuickDCA
import com.sonia.etftogo.core.game.YearMonth
import com.sonia.etftogo.core.game.dcaLogged
import com.sonia.etftogo.core.models.Dividend
import com.sonia.etftogo.core.models.DividendStatus
import com.sonia.etftogo.core.models.Portfolio
import com.sonia.etftogo.core.sources.OfficialDividends
import com.sonia.etftogo.core.support.DataChecks
import com.sonia.etftogo.core.support.KeyValueStore
import com.sonia.etftogo.core.support.decimal
import com.sonia.etftogo.core.support.money
import com.sonia.etftogo.data.AppSettings
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/** 「通知顯示金額」 (on unless turned off) and App 上鎖, as the notifications read them (iPhone `ExDividendReminders.privacy`). */
data class ReminderPrivacy(val showAmount: Boolean, val locked: Boolean) {
    companion object {
        fun of(settings: KeyValueStore) = ReminderPrivacy(
            showAmount = settings.getString(AppSettings.Keys.remindShowAmount)?.let { it == "true" } ?: true,
            locked = settings.getBool(AppSettings.Keys.appLockOn),
        )
    }
}

/** 定期定額扣款日提醒 (iPhone `DCAReminders`, App/Onboarding/OnboardingFlow.swift); the plan itself is core [DCAReminderPlan]. */
object DCAReminders {
    /** 「每月 6 日 09:00 通知，前一天也提醒」, or what turning it on does. */
    fun summary(on: Boolean, day: Int, minutes: Int, dayBefore: Boolean): String {
        if (!on) return "每月扣款日通知你確認定期定額"
        return "每月 $day 日 " + "%02d:%02d".format(minutes / 60, minutes % 60) + " 通知" + (if (dayBefore) "，前一天也提醒" else "")
    }

    /** The days offered (onboarding's 3…9). */
    val days = (3..9).toList()

    /** The saved day, or the first offered one before any was chosen (iPhone `shownDay`). */
    fun shownDay(saved: Int?): Int = if (saved != null && saved in days) saved else days.first()

    fun minutes(settings: KeyValueStore): Int = settings.getString(AppSettings.Keys.remindMinutes)?.toIntOrNull() ?: (9 * 60)

    /** What the schedule depends on; null when the reminder is off or has no valid day (iPhone `DCAReminders.inputs`). */
    fun inputs(p: Portfolio, settings: KeyValueStore, now: Instant): DCAReminderInputs? {
        if (!settings.getBool(AppSettings.Keys.remind)) return null
        val day = settings.getString(AppSettings.Keys.debitDay)?.toIntOrNull() ?: return null
        if (day !in days) return null
        val monthly = settings.getString(AppSettings.Keys.monthly)?.toLongOrNull()
        val known = QuickDCA.defaults(p.quickDCA, settings.getString(AppSettings.Keys.symbol), if ((monthly ?: 0) > 0) monthly else null, p)
        val month = YearMonth.of(now)
        return DCAReminderInputs(
            day = day, minutes = minutes(settings), dayBefore = settings.getBool(AppSettings.Keys.remindEve),
            showAmount = ReminderPrivacy.of(settings).showAmount, amount = known.amount, symbol = known.symbol,
            month = month.key, loggedThisMonth = p.dcaLogged(month),
        )
    }

    /** The plan as notes for [LocalReminders] (the debit day's one opens 記一筆). */
    fun notes(inputs: DCAReminderInputs?, now: Instant): List<PlannedNote> =
        inputs?.let { DCAReminderPlan.requests(it, now) }?.map { PlannedNote(it.id, it.fire.toEpochMilli(), it.title, it.body, it.userInfo["route"]) } ?: emptyList()
}

/** 配息入帳提醒 (iPhone `DividendReminders`, App/ToolsView.swift): 09:00 on the expected payment day of each unpaid record. */
object DividendReminders {
    const val key = "dividendReminders"
    /** The iPhone's share of iOS's 64 pending notifications, kept so both phones remind of the same days. */
    const val limit = 39
    const val prefix = "dividend-"

    fun paymentLimit(exOn: Boolean): Int = if (exOn) limit - ExDividendReminders.limit else limit

    /** The lock-screen text: the amount only with 「通知顯示金額」 on and App 上鎖 off; locked, not the code either. */
    fun content(symbol: String, status: DividendStatus, amount: Double, showAmount: Boolean, locked: Boolean): Pair<String, String> {
        val tail = "預計今天入帳，確認後在配息明細按「我已確認入帳」。"
        if (locked) return "配息入帳提醒" to "有一筆${status.rawValue}配息$tail"
        if (showAmount && amount > 0) return "配息入帳提醒：$symbol" to "$symbol ${status.rawValue}配息 \$${money(amount)} $tail"
        return "配息入帳提醒：$symbol" to "$symbol ${status.rawValue}配息$tail"
    }

    /** 09:00 (phone's zone, like iPhone's `Calendar.current`) on each unpaid record's day, soonest first, up to the cap. */
    fun plan(dividends: List<Dividend>, privacy: ReminderPrivacy, exOn: Boolean, now: Instant, zone: ZoneId = ZoneId.systemDefault()): List<PlannedNote> {
        val cap = paymentLimit(exOn)
        val out = mutableListOf<PlannedNote>()
        for (item in dividends.filter { it.status != DividendStatus.PAID }.sortedBy { it.date }) {
            if (out.size >= cap) break
            val fire = item.date.atZone(zone).toLocalDate().atTime(9, 0).atZone(zone).toInstant()
            if (!fire.isAfter(now)) continue
            val (title, body) = content(item.symbol, item.status, item.amount, privacy.showAmount, privacy.locked)
            out += PlannedNote(prefix + item.id.toString().uppercase(), fire.toEpochMilli(), title, body)
        }
        return out
    }

    /** What the schedule depends on (iPhone `DividendReminders.signature`). */
    fun signature(dividends: List<Dividend>, settings: KeyValueStore): String {
        val flags = ReminderPrivacy.of(settings)
        val head = "${settings.getBool(key)}|${settings.getBool(ExDividendReminders.key)}|${flags.showAmount}|${flags.locked}"
        val rows = dividends.filter { it.status != DividendStatus.PAID }
            .map { "${it.id}|${DataChecks.day(it.date)}|${it.status.rawValue}|${it.amount}|${it.symbol}" }.sorted()
        return (listOf(head) + rows).joinToString(";")
    }
}

/** One official ex-dividend day of a held or watched fund (iPhone `ExDividendEvent`). */
data class ExDividendEvent(val symbol: String, val ex: String, val amount: Double?)

/** 除息提醒 (iPhone App/ExDividendReminders.swift): 09:00 the day before an official ex-day of a held or watched fund. */
object ExDividendReminders {
    const val key = "exDividendReminders"
    const val prefix = "exdiv-"
    const val limit = 16
    const val hour = 9
    const val route = "dividendCalendar"

    /** Upcoming ex-days (after [today]) of [symbols], nearest first, without ones already recorded and without repeats. */
    fun events(official: OfficialDividends, symbols: Set<String>, recorded: List<Dividend>, today: String): List<ExDividendEvent> {
        val seen = HashSet<String>()
        val out = mutableListOf<ExDividendEvent>()
        for (symbol in symbols.sorted()) {
            for (event in official.list(symbol)) {
                if (event.ex <= today) continue
                if (!seen.add("$symbol|${event.ex}")) continue
                val known = recorded.any { it.symbol == symbol && it.exDate?.let(DataChecks::day) == event.ex }
                if (!known) out += ExDividendEvent(symbol, event.ex, event.amount)
            }
        }
        return out.sortedWith(compareBy({ it.ex }, { it.symbol }))
    }

    fun symbols(p: Portfolio): Set<String> = p.holdings.map { it.symbol }.toSet() + p.favorites

    /** The day before [ex] at 09:00 in [zone]; null for a day that does not parse. */
    fun fire(ex: String, zone: ZoneId = ZoneId.systemDefault()): Instant? =
        runCatching { LocalDate.parse(ex).minusDays(1).atTime(LocalTime.of(hour, 0)).atZone(zone).toInstant() }.getOrNull()

    /** One note per ex-day, passed times left out, at most [limit] (nearest first). */
    fun plan(events: List<ExDividendEvent>, now: Instant, showAmount: Boolean, locked: Boolean, limit: Int = this.limit,
             zone: ZoneId = ZoneId.systemDefault()): List<PlannedNote> {
        val days = events.groupBy { it.ex }
        val out = mutableListOf<PlannedNote>()
        for (ex in days.keys.sorted()) {
            if (out.size >= limit) break
            val group = days[ex].orEmpty()
            val at = fire(ex, zone) ?: continue
            if (group.isEmpty() || !at.isAfter(now)) continue
            val (title, body) = content(group, ex, showAmount, locked)
            out += PlannedNote(prefix + ex, at.toEpochMilli(), title, body, route)
        }
        return out
    }

    /** Locked: no codes, no amounts. Otherwise the codes, and per-unit amounts only with 「通知顯示金額」 on. Facts only. */
    fun content(group: List<ExDividendEvent>, ex: String, showAmount: Boolean, locked: Boolean): Pair<String, String> {
        val day = shortDay(ex)
        if (locked) return "明天有 ETF 除息" to "你持有或自選的 ETF $day 除息，打開存股獸看看。"
        val codes = group.joinToString("、") { it.symbol }
        val priced = group.mapNotNull { item -> item.amount?.takeIf { it > 0 }?.let { "${item.symbol} ${decimal(it)} 元" } }
        if (showAmount && priced.isNotEmpty()) return "$codes 明天除息" to "$day 除息，已公告每單位配息：${priced.joinToString("、")}。"
        return "$codes 明天除息" to "$day 除息，配息內容可在存股獸查看。"
    }

    /** "12/18" from "2026-12-18". */
    fun shortDay(ex: String): String {
        val parts = ex.split("-").mapNotNull { it.toIntOrNull() }
        return if (parts.size == 3) "${parts[1]}/${parts[2]}" else ex
    }
}
