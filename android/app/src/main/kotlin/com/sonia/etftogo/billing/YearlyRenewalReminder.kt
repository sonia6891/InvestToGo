package com.sonia.etftogo.billing

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.sonia.etftogo.MainActivity
import com.sonia.etftogo.R
import com.sonia.etftogo.core.support.KeyValueStore
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId

/**
 * 年繳續訂提醒 (iPhone App/Membership/YearlyRenewalReminder.swift; 擁有者 2026-12-12「年繳前提醒…做啊？」): one
 * notification at 09:00, 7 days before a yearly plan renews, saying when it renews and where to cancel. None for a plan
 * that will not renew (cancelled, lapsed, on hold) or a monthly one. Like the iPhone it never asks for notification
 * permission itself: with notifications off it is simply not set.
 *
 * Play Billing's `Purchase` has no renewal date, so the date comes from Google through etftogo-member "renewal"
 * (`expiryTime` of an auto-renewing plan is when it renews; Google has no separate "next renewal" field,
 * developers.google.com/android-publisher/api-ref/rest/v3/purchases.subscriptionsv2).
 */
object YearlyRenewalReminder {
    const val daysBefore = 7L
    const val hour = 9
    const val channel = "membership"
    const val notificationId = 7_0001
    /** A tapped reminder opens 會員, where 管理訂閱 is. */
    const val routeExtra = "route"
    const val routeMember = "member"

    data class Renewal(val product: String, val date: Instant)
    data class Request(val fire: Instant, val title: String, val body: String)

    // Planning (pure, unit-tested) ---------------------------------------------------------------------------------

    /** The soonest renewal into a yearly plan. */
    fun pick(renewals: List<Renewal>): Renewal? = renewals.filter { it.product in MembershipProducts.yearly }.minByOrNull { it.date }

    /**
     * 09:00 on the day 7 days before the renewal, in [zone]; null when there is no yearly renewal or that time has
     * passed (a renewal less than 7 days away gets no late note). Texts as the iPhone's.
     */
    fun plan(renewal: Renewal?, now: Instant, zone: ZoneId = ZoneId.systemDefault()): Request? {
        if (renewal == null || renewal.product !in MembershipProducts.yearly) return null
        val renews = renewal.date.atZone(zone)
        val fire = renews.toLocalDate().minusDays(daysBefore).atTime(LocalTime.of(hour, 0)).atZone(zone).toInstant()
        if (!fire.isAfter(now) || !fire.isBefore(renewal.date)) return null
        // Turning renewal off at least a day before is the safe advice (as on the iPhone): the last day is the day before.
        val cancelBy = renews.toLocalDate().minusDays(1)
        val name = if (renewal.product in MembershipProducts.ai) "會員＋AI" else "怪獸會員"
        return Request(
            fire,
            title = "年繳方案 $daysBefore 天後自動續訂",
            body = "你的${name}年繳會在 ${renews.monthValue}/${renews.dayOfMonth} 自動續訂一年。" +
                "不想續訂的話，請在 ${cancelBy.monthValue}/${cancelBy.dayOfMonth} 前到「會員」按「管理訂閱」取消；" +
                "要繼續用就不用做任何事。",
        )
    }

    // Scheduling ----------------------------------------------------------------------------------------------------

    private const val keyFire = "renewalReminder.fire"
    private const val keyTitle = "renewalReminder.title"
    private const val keyBody = "renewalReminder.body"
    private const val actionFire = "com.sonia.etftogo.RENEWAL_REMINDER"

    /** Sets the reminder (replacing the one before), or takes it out when there is nothing to remind of. */
    fun sync(context: Context, settings: KeyValueStore, request: Request?) {
        val alarms = context.getSystemService(AlarmManager::class.java) ?: return
        alarms.cancel(pending(context))
        if (request == null || !NotificationManagerCompat.from(context).areNotificationsEnabled()) {
            settings.remove(keyFire); settings.remove(keyTitle); settings.remove(keyBody)
            return
        }
        settings.putString(keyFire, request.fire.toEpochMilli().toString())
        settings.putString(keyTitle, request.title)
        settings.putString(keyBody, request.body)
        arm(context, alarms, request.fire)
    }

    /** After a restart the phone has forgotten its alarms: the kept one is set again. */
    fun rearm(context: Context, settings: KeyValueStore) {
        val fire = settings.getString(keyFire)?.toLongOrNull()?.let(Instant::ofEpochMilli) ?: return
        if (!fire.isAfter(Instant.now())) return
        context.getSystemService(AlarmManager::class.java)?.let { arm(context, it, fire) }
    }

    // Inexact on purpose: no exact-alarm permission; a few minutes either way is fine for a note a week ahead.
    private fun arm(context: Context, alarms: AlarmManager, fire: Instant) =
        alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, fire.toEpochMilli(), pending(context))

    private fun pending(context: Context): PendingIntent = PendingIntent.getBroadcast(
        context, 0, Intent(context, RenewalReminderReceiver::class.java).setAction(actionFire),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    internal fun post(context: Context, settings: KeyValueStore) {
        val title = settings.getString(keyTitle) ?: return
        val body = settings.getString(keyBody) ?: return
        settings.remove(keyFire); settings.remove(keyTitle); settings.remove(keyBody)
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        manager.createNotificationChannel(NotificationChannel(channel, "會員", NotificationManager.IMPORTANCE_DEFAULT))
        val open = PendingIntent.getActivity(
            context, 1,
            Intent(context, MainActivity::class.java).putExtra(routeExtra, routeMember).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
                .putExtra(com.sonia.etftogo.ui.opening.OpeningLaunch.extra, true),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val note = NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        runCatching { NotificationManagerCompat.from(context).notify(notificationId, note) }
    }

    internal const val fireAction = actionFire
}

/** Posts the reminder when its alarm goes off, and sets the alarm again after the phone restarts. */
class RenewalReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val settings = com.sonia.etftogo.data.AppSettings(context)
        when (intent.action) {
            YearlyRenewalReminder.fireAction -> YearlyRenewalReminder.post(context, settings)
            Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED -> YearlyRenewalReminder.rearm(context, settings)
        }
    }
}

/**
 * Asks the server about each yearly plan held (its token from Play), keeps the paid-up date for [EntitlementCache],
 * and sets or takes out the reminder. No answer leaves the reminder as it was.
 */
class RenewalSync(
    private val api: MemberServerApi,
    private val cache: EntitlementCache?,
    private val apply: (YearlyRenewalReminder.Request?) -> Unit,
    private val now: () -> Instant = Instant::now,
) {
    suspend fun sync(entitlement: Entitlement, token: suspend () -> String) {
        if (!entitlement.answered || entitlement.cached) return
        val yearly = entitlement.tokens.filterKeys { it in MembershipProducts.yearly }
        if (yearly.isEmpty()) { apply(null); return }
        val renewals = mutableListOf<YearlyRenewalReminder.Renewal>()
        for ((product, purchase) in yearly) {
            val answer = try { api.renewal(token(), product, purchase) } catch (_: Exception) { return } ?: continue
            if (answer.paidUp) cache?.paidUntil(answer.expiryTime)
            if (answer.renews) renewals += YearlyRenewalReminder.Renewal(answer.productId, answer.expiryTime)
        }
        apply(YearlyRenewalReminder.plan(YearlyRenewalReminder.pick(renewals), now()))
    }
}
