package com.sonia.etftogo.reminders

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
import com.sonia.etftogo.core.support.CoreJson
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer

/**
 * The app's own scheduled notifications (iPhone `UNUserNotificationCenter` requests with a calendar trigger): 扣款日提醒,
 * 配息入帳提醒 and 除息提醒. Android has no pending-notification list, so the plan is kept here (in a SharedPreferences
 * file of its own, never synced) and one inexact alarm is set for the soonest note; when it goes off every note that is
 * due is posted and the alarm is set for the next one. A restart re-arms it (the phone forgets alarms).
 *
 * Inexact on purpose (`setAndAllowWhileIdle`, no exact-alarm permission): Android may deliver it some minutes late in
 * Doze, which is fine for a 09:00 reminder. Checked 2026-12-12 on https://developer.android.com/develop/background-work/services/alarms (inexact, runs in Doze, no exact-alarm permission; alarms are cleared on reboot, so BOOT_COMPLETED re-arms them).
 */
@Serializable
data class PlannedNote(
    /** The iPhone request id ("dca-reminder-2026-12", "dividend-<uuid>", "exdiv-2026-12-18"). */
    val id: String,
    /** Epoch milliseconds. */
    val fire: Long,
    val title: String,
    val body: String,
    /** What a tap opens (iPhone `userInfo["route"]`): "quickDCA", "dividendCalendar", "priceAlerts", or null. */
    val route: String? = null,
)

/** The plan as data (pure, unit-tested). */
object ReminderQueue {
    /** Every note under [prefix] replaced by [notes] (iPhone: remove the own ids, add the plan). */
    fun replace(list: List<PlannedNote>, prefix: String, notes: List<PlannedNote>): List<PlannedNote> =
        (list.filter { !it.id.startsWith(prefix) } + notes).sortedBy { it.fire }

    /** The notes due at [now] (with a minute's grace for an alarm that came early) and the ones still waiting. */
    fun due(list: List<PlannedNote>, now: Long): Pair<List<PlannedNote>, List<PlannedNote>> = list.partition { it.fire <= now + 60_000 }

    /** When the alarm should go off next; null with nothing waiting. */
    fun next(list: List<PlannedNote>): Long? = list.minOfOrNull { it.fire }

    /** A stable notification number for an id (posting the same id again replaces it, as on iPhone). */
    fun notificationId(id: String): Int = id.hashCode() and 0x3FFFFFFF
}

/** A tapped notification's route, waiting for the shell (iPhone `AppRouter.requestedRoute`, `quickDCARequested`). */
object NotificationRoutes {
    private val _requested = MutableStateFlow<String?>(null)
    val requested: StateFlow<String?> = _requested.asStateFlow()
    fun request(route: String?) { if (route != null) _requested.value = route }
    fun handled() { _requested.value = null }
    const val extra = "route"
}

/** Android side of [ReminderQueue]: the stored plan, the alarm and posting. */
object LocalReminders {
    const val channel = "reminders"
    private const val file = "reminders"
    private const val planKey = "planned"
    private const val action = "com.sonia.etftogo.REMINDER"
    private val serializer = ListSerializer(PlannedNote.serializer())

    private fun prefs(context: Context) = context.getSharedPreferences(file, Context.MODE_PRIVATE)

    @Synchronized fun planned(context: Context): List<PlannedNote> =
        prefs(context).getString(planKey, null)?.let { runCatching { CoreJson.json.decodeFromString(serializer, it) }.getOrNull() } ?: emptyList()

    @Synchronized private fun store(context: Context, list: List<PlannedNote>) {
        prefs(context).edit().putString(planKey, CoreJson.json.encodeToString(serializer, list)).apply()
    }

    /** Replaces the plan under [prefix] and sets the alarm for the soonest note. */
    @Synchronized fun replace(context: Context, prefix: String, notes: List<PlannedNote>) {
        val now = System.currentTimeMillis()
        val next = ReminderQueue.replace(planned(context), prefix, notes.filter { it.fire > now })
        store(context, next)
        arm(context, next)
    }

    fun clear(context: Context, prefix: String) = replace(context, prefix, emptyList())

    /** Takes notes already shown out of the notification shade (iPhone `removeDeliveredNotifications`). */
    fun removeDelivered(context: Context, ids: List<String>) {
        val manager = NotificationManagerCompat.from(context)
        ids.forEach { manager.cancel(it, ReminderQueue.notificationId(it)) }
    }

    /** Posts what is due and sets the alarm for the rest. */
    @Synchronized fun fireDue(context: Context) {
        val (due, rest) = ReminderQueue.due(planned(context), System.currentTimeMillis())
        store(context, rest)
        due.forEach { post(context, it) }
        arm(context, rest)
    }

    fun rearm(context: Context) = arm(context, planned(context))

    private fun arm(context: Context, list: List<PlannedNote>) {
        val alarms = context.getSystemService(AlarmManager::class.java) ?: return
        val pending = PendingIntent.getBroadcast(context, 10, Intent(context, ReminderReceiver::class.java).setAction(action),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        alarms.cancel(pending)
        val at = ReminderQueue.next(list) ?: return
        alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending)
    }

    /** Whether the app may post (Android 13+ asks for POST_NOTIFICATIONS; any version can have them turned off). */
    fun allowed(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return false
        return NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    /** Posts [note] now (到價提醒 posts at once; the scheduled ones when their alarm goes off). */
    fun post(context: Context, note: PlannedNote, channelId: String = channel, channelName: String = "提醒") {
        if (!allowed(context)) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        manager.createNotificationChannel(NotificationChannel(channelId, channelName, NotificationManager.IMPORTANCE_DEFAULT))
        val intent = Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
            .putExtra(com.sonia.etftogo.ui.opening.OpeningLaunch.extra, true)
        note.route?.let { intent.putExtra(NotificationRoutes.extra, it) }
        val open = PendingIntent.getActivity(context, ReminderQueue.notificationId(note.id), intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val built = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(note.title)
            .setContentText(note.body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(note.body))
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        runCatching { NotificationManagerCompat.from(context).notify(note.id, ReminderQueue.notificationId(note.id), built) }
    }

    internal const val fireAction = action
}

/** Posts due reminders when the alarm goes off; sets the alarm again after a restart or an update. */
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            LocalReminders.fireAction -> LocalReminders.fireDue(context)
            Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED -> LocalReminders.rearm(context)
        }
    }
}
