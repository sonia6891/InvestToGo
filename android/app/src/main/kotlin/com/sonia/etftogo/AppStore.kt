package com.sonia.etftogo

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.sonia.etftogo.billing.BillingRepository
import com.sonia.etftogo.billing.BlockStoreDeviceCopy
import com.sonia.etftogo.billing.Entitlement
import com.sonia.etftogo.billing.FileMemberOpenVault
import com.sonia.etftogo.billing.MemberOpenDeviceCopy
import com.sonia.etftogo.billing.MemberOpenRecovery
import com.sonia.etftogo.billing.MembershipStore
import com.sonia.etftogo.core.models.MemberOpenDays
import com.sonia.etftogo.core.models.MemberOpenRecord
import com.sonia.etftogo.core.models.MemoryMemberOpenVault
import com.sonia.etftogo.data.AppData
import com.sonia.etftogo.data.AppSettings
import com.sonia.etftogo.data.MarketCloses
import com.sonia.etftogo.data.checkIn
import com.sonia.etftogo.data.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File
import java.time.Instant

/**
 * The app's ViewModel: one per activity, shared by every screen (`val store: AppStore = viewModel()` once in
 * MainActivity, then passed down or read with `LocalAppStore.current`). It owns
 * - [data]: the records, alerts, fund list, settings and the worn 外觀主題 ([AppData]; read its StateFlows, call its
 *   update functions);
 * - [billing]: Google Play's answer about membership ([entitlement]);
 * - [membership]: that answer with this phone's 前 3 天全開 ([MembershipStore.access]: who may use what);
 * - the launch flow state the shell reads ([onboarded], [paywalled]).
 */
class AppStore(app: Application) : AndroidViewModel(app) {
    /** Set by MainActivity before anything reads [data] (the Intent's `--ui-testing --reset` must apply first). */
    var args: LaunchArgs = LaunchArgs(emptyList())
        private set

    lateinit var data: AppData
        private set
    lateinit var billing: BillingRepository
        private set
    lateinit var entitlement: StateFlow<Entitlement>
        private set

    private val _onboarded = MutableStateFlow(false)
    /** The first-launch flow is done (iPhone `@AppStorage(Onboarding.doneKey)`). */
    val onboarded: StateFlow<Boolean> = _onboarded.asStateFlow()

    lateinit var membership: MembershipStore
        private set

    /**
     * After the 3 days without a plan, only the plan page shows (iPhone `MembershipStore.paywalled`,
     * docs/superpowers/specs/2026-12-08-three-days-then-paywall-design.md); [MembershipStore] decides it.
     */
    lateinit var paywalled: StateFlow<Boolean>
        private set

    private var started = false

    fun start(launch: LaunchArgs) {
        if (started) return
        started = true
        args = launch
        val app = getApplication<Application>()
        val settings = AppSettings(app)
        // UI tests: their own records file and a fresh start with --reset (never the real records).
        val root = if (launch.testing) File(app.filesDir, "ui-test").also { if (launch.has("--reset")) it.deleteRecursively() } else app.filesDir
        if (launch.has("--reset")) {
            settings.remove(AppSettings.Keys.skin)
            // A fresh install: onboarding shows again and remembers nothing; the lobby replays nothing; no broker.
            AppSettings.Keys.onboardingKeys.forEach(settings::remove)
            settings.remove(AppSettings.Keys.lobbyShown); settings.remove(AppSettings.Keys.brokerApp)
        }
        data = AppData(root, settings, closesLoader = { runCatching { MarketCloses(app.assets.open("market-data.json").use { it.readBytes() }) }.getOrNull() })
        launch.value("--skin")?.takeIf { launch.testing }?.let(data::selectSkin)
        // Records already on the phone mean the person has started (iPhone `Onboarding.adoptExisting`).
        val p = data.portfolio.value
        if (p.holdings.isNotEmpty() || p.dividends.isNotEmpty() || !p.trades.isNullOrEmpty()) settings.putBool(AppSettings.Keys.onboarded, true)
        _onboarded.value = settings.getBool(AppSettings.Keys.onboarded) ||
            (launch.testing && (launch.has("--skip-onboarding") || (launch.value("--open") != null && launch.value("--open") !in listOf("splash", "onboarding"))))
        // The game's one-time migrations and today's check-in (iPhone ETFToGoApp.init, RootView.checkIn).
        data.launch()
        billing = BillingRepository(app, viewModelScope, demoMember = launch.demoMember)
        entitlement = billing.entitlement
        membership = MembershipStore(billing, viewModelScope, skipsAnswer = launch.testing)
        paywalled = membership.paywalled
        billing.start()
        startMemberOpen(app, launch)
    }

    /**
     * 前 3 天全開's record (iPhone `MemberOpenDays.forLaunch`). UI tests keep it in memory, off unless
     * `--member-open <day>` sets the day. A real launch reads the file in `noBackupFilesDir` after putting back this
     * phone's Block Store copy when the file is missing (a reinstall), so deleting the app does not give 3 new days
     * (see billing/MemberOpenStorage.kt).
     */
    private fun startMemberOpen(app: Application, launch: LaunchArgs) {
        if (launch.testing) {
            val vault = MemoryMemberOpenVault()
            MemberOpenDays.uiTestDay(launch.list)?.let { vault.record = MemberOpenRecord(start = MemberOpenDays.uiTestStart(it, Instant.now())) }
            membership.attach(MemberOpenDays(vault, starts = false, catchUp = false))
            return
        }
        val device = MemberOpenDeviceCopy.deviceTag(BlockStoreDeviceCopy.androidId(app))
        val copy = BlockStoreDeviceCopy(app)
        val file = FileMemberOpenVault(File(app.noBackupFilesDir, "member-open.json")) { record ->
            copy.write(MemberOpenDeviceCopy.encode(record, device))
        }
        viewModelScope.launch {
            MemberOpenRecovery.prepare(file, copy, device)
            membership.attach(MemberOpenDays(file))
        }
    }

    /** Onboarding's 「開始」 (iPhone `onboarded = true`). */
    fun finishOnboarding() {
        data.settings.putBool(AppSettings.Keys.onboarded, true)
        _onboarded.value = true
    }

    /** Back in front: Play is asked again (a subscription that simply ran out sends no update). */
    fun returnedToFront() {
        if (!started) return
        membership.refreshOpen()
        // A new day while the app was away: its check-in (iPhone RootView's return to the front).
        data.checkIn()
        viewModelScope.launch { billing.refresh() }
    }
}
