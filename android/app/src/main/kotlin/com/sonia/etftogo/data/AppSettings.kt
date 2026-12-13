package com.sonia.etftogo.data

import android.content.Context
import android.content.SharedPreferences
import com.sonia.etftogo.core.support.KeyValueStore

/**
 * The small settings iPhone keeps in UserDefaults / @AppStorage, under the same key names, in one SharedPreferences
 * file. Core rules that take a [KeyValueStore] get this object. The keys screens share are named in [Keys]; a screen
 * with a setting of its own adds its key there (the iPhone key, so backups and docs line up).
 *
 * Not for secrets: 富果金鑰 and the lock's hash go to the Android Keystore (spec 7.3), never here.
 */
class AppSettings(private val prefs: SharedPreferences) : KeyValueStore {
    constructor(context: Context) : this(context.getSharedPreferences("settings", Context.MODE_PRIVATE))

    override fun getString(key: String): String? = prefs.all[key]?.toString()
    override fun putString(key: String, value: String) = prefs.edit().putString(key, value).apply()
    override fun remove(key: String) = prefs.edit().remove(key).apply()

    /** Kept here: SharedPreferences holds its listeners weakly. */
    private val listeners = mutableListOf<SharedPreferences.OnSharedPreferenceChangeListener>()

    /** Calls [block] with the key of every change (cloud sync follows the synced settings this way). */
    fun onChange(block: (String?) -> Unit) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key -> block(key) }
        listeners += listener
        prefs.registerOnSharedPreferenceChangeListener(listener)
    }

    /** iPhone UserDefaults key names. */
    object Keys {
        /** `Onboarding.doneKey`: the first-launch flow is finished. */
        const val onboarded = "onboarded"
        /** `Onboarding.startedDayKey`: "2026-12-06", the day onboarding finished. */
        const val startedDay = "onboarding.startedDay"
        const val monthly = "onboarding.monthly"
        const val symbol = "onboarding.symbol"
        const val remind = "onboarding.remind"
        const val debitDay = "onboarding.debitDay"
        const val remindMinutes = "onboarding.remindMinutes"
        const val remindEve = "onboarding.remindEve"
        /** `SkinStore.skinKey`: the worn 外觀主題's id. */
        const val skin = "pocket.skin"
        /** `SkinStore.soundKey`: feedback sounds on. */
        const val sound = "pocket.sound"
        /** `Opening.lastDayKey`: the opening plays once a day. */
        const val openingLastDay = "opening.lastDay"
        const val hideAmounts = "hideAmounts"
        const val readNotices = "readNotices"
        /** 「我的常用」 on the lobby (iPhone `lobbyFavorites`): item ids joined by commas; absent until first changed. */
        const val lobbyFavorites = "lobbyFavorites"
        const val appLockOn = "appLock.on"
        const val usageStatsOn = "usageStats.on"
        /** `DCAReminders.showAmountKey`: the debit-day reminder names the amount. */
        const val remindShowAmount = "dcaReminder.showAmount"
        /** `LobbyShownStore.key`: what the lobby last showed (JSON `LobbySnapshot`), for its replay. Never backed up. */
        const val lobbyShown = "lobby.shownSnapshot"
        /** `BrokerApps.chosenKey`: the broker 「打開我的券商」 opens. */
        const val brokerApp = "brokerApp.chosen"
        /** `ReportSettings.seenMonthKey`: the month whose 怪獸月報 the lobby last announced. */
        const val reportSeenMonth = "reportSeenMonth"
        /** `Onboarding.keys`: what `--ui-testing --reset` forgets. */
        val onboardingKeys = listOf(onboarded, monthly, symbol, debitDay, remind, remindMinutes, remindEve, remindShowAmount, startedDay)
    }
}
