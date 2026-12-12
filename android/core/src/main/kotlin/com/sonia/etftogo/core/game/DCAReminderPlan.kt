package com.sonia.etftogo.core.game

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** What the schedule depends on; any change means the pending reminders must be replaced. */
data class DCAReminderInputs(
    val day: Int,
    val minutes: Int,
    val dayBefore: Boolean,
    val showAmount: Boolean,
    val amount: Long?,
    val symbol: String?,
    /** `YearMonth.of(now).key`, so a new month is a new task id. */
    val month: String,
    val loggedThisMonth: Boolean,
)

data class DCAReminderRequest(
    val id: String,
    val fire: Instant,
    val title: String,
    val body: String,
    val userInfo: Map<String, String>,
)

/** Twelve months of one-shot reminders; this month is skipped once its DCA is logged. */
object DCAReminderPlan {
    const val prefix = "dca-reminder"
    /** Ids of the old repeating reminders, removed when the one-shot schedule takes over. */
    val legacyIDs = listOf("dca-reminder", "dca-reminder-eve")

    /**
     * One month's two reminders (the debit day and the day before), e.g. for "2026-12". Once the month is logged both are
     * taken out of the notification centre too, so an old one cannot be tapped into a second buy.
     */
    fun ids(month: String): List<String> = listOf("$prefix-$month", "$prefix-eve-$month")

    fun requests(inputs: DCAReminderInputs, now: Instant, zone: ZoneId = GameRules.taipei): List<DCAReminderRequest> {
        val current = YearMonth.of(now, zone)
        // A debit day past the month's end (e.g. 31 in February) falls on its last day.
        fun debit(month: YearMonth): Instant {
            val first = LocalDate.of(month.year, month.month, 1)
            val day = inputs.day.coerceIn(1, first.lengthOfMonth())
            // Hours and minutes past their range roll over, as iPhone's calendar does.
            return first.withDayOfMonth(day).atStartOfDay().plusHours((inputs.minutes / 60).toLong())
                .plusMinutes((inputs.minutes % 60).toLong()).atZone(zone).toInstant()
        }
        var start = current
        if (inputs.loggedThisMonth || debit(current) <= now) start = current.next()

        val known = inputs.amount != null && inputs.symbol != null
        val amount = inputs.amount?.let(QuickDCA::amountText) ?: ""
        // Only the debit day's reminder opens 記一筆: the one the day before would open it dated a day early
        // (QUICKDCA-FOLLOWUPS M2), so its tap just opens the app.
        val route = mapOf("route" to "quickDCA")
        val eveInfo = emptyMap<String, String>()
        val dayTitle: String
        val dayBody: String
        val eveTitle = "定期定額提醒"
        val eveBody: String
        if (known && inputs.showAmount) {
            dayTitle = "今天扣款日"
            dayBody = "每月 $amount 元・${inputs.symbol ?: ""}，記一筆讓連續定投接下去"
            eveBody = "明天扣款日，帳戶記得留 $amount 元"
        } else if (known) {
            dayTitle = "今天扣款日"
            dayBody = "記得確認定期定額"
            eveBody = "明天扣款日，記得確認定期定額"
        } else {
            dayTitle = "定期定額提醒"
            dayBody = "今天是每月 ${inputs.day} 日的扣款日，記得確認定期定額。"
            eveBody = "明天是每月 ${inputs.day} 日的扣款日。"
        }

        val out = mutableListOf<DCAReminderRequest>()
        var month = start
        repeat(12) {
            val fire = debit(month)
            if (fire > now) out += DCAReminderRequest("$prefix-${month.key}", fire, dayTitle, dayBody, route)
            if (inputs.dayBefore) {
                val eve = fire.atZone(zone).minusDays(1).toInstant()
                if (eve > now) out += DCAReminderRequest("$prefix-eve-${month.key}", eve, eveTitle, eveBody, eveInfo)
            }
            month = month.next()
        }
        return out.sortedBy { it.fire }
    }
}
