package com.sonia.etftogo.reminders

import android.content.Context
import com.sonia.etftogo.core.game.DCAReminderPlan
import com.sonia.etftogo.core.sources.OfficialDividends
import com.sonia.etftogo.core.support.DataChecks
import com.sonia.etftogo.data.AppData
import com.sonia.etftogo.data.AppSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.launch

/**
 * Keeps the scheduled reminders matching the records and settings (iPhone `RootView`'s `.task(id:)`s on
 * `DCAReminders.inputs`, `DividendReminders.signature`, `ExDividendReminders.signature`). Each run replaces a whole group,
 * so overlapping runs end with the latest inputs. Nothing is scheduled in UI tests (as on iPhone).
 */
object ReminderSync {
    @Volatile private var active = false
    private lateinit var appContext: Context
    private lateinit var data: AppData
    private lateinit var official: StateFlow<OfficialDividends>

    /** From `AppStore.start` (one line there). */
    @OptIn(FlowPreview::class)
    fun start(context: Context, data: AppData, official: StateFlow<OfficialDividends>, scope: CoroutineScope, testing: Boolean) {
        appContext = context.applicationContext
        this.data = data
        this.official = official
        active = !testing
        if (!active) return
        LocalReminders.rearm(appContext)
        val tick = MutableStateFlow(0)
        (data.settings as? AppSettings)?.onChange { tick.value += 1 }
        scope.launch {
            combine(data.portfolio, official, tick) { _, _, _ -> }.debounce(500).collect { resyncAll() }
        }
    }

    fun resyncAll() {
        if (!active) return
        dca(); dividends(); exDividends()
    }

    /** 扣款日提醒: the twelve months' plan, or none; a month on record also loses its notes already shown. */
    fun dca() {
        if (!active) return
        val now = data.now()
        val inputs = DCAReminders.inputs(data.portfolio.value, data.settings, now)
        LocalReminders.replace(appContext, DCAReminderPlan.prefix, DCAReminders.notes(inputs, now))
        if (inputs?.loggedThisMonth == true) LocalReminders.removeDelivered(appContext, DCAReminderPlan.ids(inputs.month))
    }

    /** 配息入帳提醒; returns how many are scheduled (0 when off). UI tests plan without scheduling. */
    fun dividends(): Int {
        if (!::data.isInitialized) return 0
        if (!data.settings.getBool(DividendReminders.key)) { if (active) LocalReminders.clear(appContext, DividendReminders.prefix); return 0 }
        val notes = DividendReminders.plan(data.portfolio.value.dividends, ReminderPrivacy.of(data.settings),
            data.settings.getBool(ExDividendReminders.key), data.now())
        if (active) LocalReminders.replace(appContext, DividendReminders.prefix, notes)
        return notes.size
    }

    /** 除息提醒; returns how many days are scheduled (0 when off). */
    fun exDividends(): Int {
        if (!::data.isInitialized) return 0
        if (!data.settings.getBool(ExDividendReminders.key)) { if (active) LocalReminders.clear(appContext, ExDividendReminders.prefix); return 0 }
        val p = data.portfolio.value
        val flags = ReminderPrivacy.of(data.settings)
        val events = ExDividendReminders.events(official.value, ExDividendReminders.symbols(p), p.dividends, DataChecks.day(data.now()))
        val notes = ExDividendReminders.plan(events, data.now(), flags.showAmount, flags.locked)
        if (active) LocalReminders.replace(appContext, ExDividendReminders.prefix, notes)
        return notes.size
    }
}
