package com.sonia.etftogo

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.sonia.etftogo.billing.BillingRepository
import com.sonia.etftogo.billing.Entitlement
import com.sonia.etftogo.data.AppData
import com.sonia.etftogo.data.AppSettings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File

/**
 * The app's ViewModel: one per activity, shared by every screen (`val store: AppStore = viewModel()` once in
 * MainActivity, then passed down or read with `LocalAppStore.current`). It owns
 * - [data]: the records, alerts, fund list, settings and the worn 外觀主題 ([AppData]; read its StateFlows, call its
 *   update functions);
 * - [billing]: Google Play's answer about membership ([entitlement]);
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

    /**
     * After the 3 days without a plan, only the plan page shows (iPhone `MembershipStore.paywalled`,
     * docs/superpowers/specs/2026-12-08-three-days-then-paywall-design.md). TODO(member-open port): the 3-day rule
     * (`Models/MemberOpen.swift`) is not in :core yet, so this is false until it is; then derive it from
     * [entitlement] and the open period here, and the shell's paywall branch already follows it.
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
        if (launch.has("--reset")) { settings.remove(AppSettings.Keys.skin); settings.remove(AppSettings.Keys.onboarded) }
        data = AppData(root, settings)
        launch.value("--skin")?.takeIf { launch.testing }?.let(data::selectSkin)
        _onboarded.value = settings.getBool(AppSettings.Keys.onboarded) || data.portfolio.value.holdings.isNotEmpty() ||
            (launch.testing && launch.value("--open") != null)
        billing = BillingRepository(app, viewModelScope, demoMember = launch.demoMember)
        entitlement = billing.entitlement
        paywalled = billing.entitlement.map { false }.stateIn(viewModelScope, SharingStarted.Eagerly, false)
        billing.start()
    }

    /** Onboarding's 「開始」 (iPhone `onboarded = true`). */
    fun finishOnboarding() {
        data.settings.putBool(AppSettings.Keys.onboarded, true)
        _onboarded.value = true
    }

    /** Back in front: Play is asked again (a subscription that simply ran out sends no update). */
    fun returnedToFront() {
        if (started) viewModelScope.launch { billing.refresh() }
    }
}
