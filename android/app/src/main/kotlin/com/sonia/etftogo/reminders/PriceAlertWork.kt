package com.sonia.etftogo.reminders

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.sonia.etftogo.account.KeystoreCipher
import com.sonia.etftogo.billing.BillingRepository
import com.sonia.etftogo.billing.EntitlementCache
import com.sonia.etftogo.billing.FileMemberOpenVault
import com.sonia.etftogo.billing.MembershipStore
import com.sonia.etftogo.core.models.AlertEngine
import com.sonia.etftogo.core.models.MemberFeature
import com.sonia.etftogo.core.models.MemberOpenDays
import com.sonia.etftogo.core.models.PriceAlert
import com.sonia.etftogo.data.AppData
import com.sonia.etftogo.data.ProcessRecords
import com.sonia.etftogo.data.AppSettings
import com.sonia.etftogo.data.market.FileFugleKeyStore
import com.sonia.etftogo.data.market.MarketData
import com.sonia.etftogo.data.market.MarketSnapshot
import com.sonia.etftogo.data.market.PublicHttp
import com.sonia.etftogo.net.HttpClient
import java.io.File
import java.time.Duration
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * 到價提醒's background check (iPhone `PriceAlertMonitor.scheduleNext` / `runInBackground`, BGAppRefreshTask
 * `tw.sonia.etftogo.alerts` asked for an hour later): while a member has an alert switched on, WorkManager runs
 * [PriceAlertWorker] about every hour when the phone is online; otherwise the request is taken back. The run is
 * [PriceAlertMonitor.check] itself: membership read every time (a lapsed member's alerts never fire), the prices
 * refreshed, what is due saved switched off first and only then notified. As on iPhone the system decides the real
 * time (Doze, battery saver); the checks on opening the app remain.
 *
 * Checked 2026-12-12: https://developer.android.com/develop/background-work/background-tasks/persistent/getting-started/define-work
 * (PeriodicWorkRequestBuilder with a one-hour interval, minimum 15 minutes; Constraints with a NetworkType) and
 * https://developer.android.com/develop/background-work/background-tasks/persistent/how-to/manage-work
 * (enqueueUniquePeriodicWork with ExistingPeriodicWorkPolicy.KEEP keeps a request already queued; cancelUniqueWork).
 * Version: gradle/libs.versions.toml `work`.
 */
object PriceAlertWork {
    /** The unique work's name (iPhone's task identifier is `tw.sonia.etftogo.alerts`). */
    const val name = "price-alerts"
    /** iPhone `PriceAlertMonitor.interval`: an hour. */
    val interval: Duration = Duration.ofHours(1)
    /** How long a run in a fresh process waits for Google Play's answer before judging membership (iPhone `memberNow`). */
    val answerWait: Duration = Duration.ofSeconds(20)

    /** iPhone `scheduleNext`'s condition: a member (who may use 到價提醒) with an alert switched on. */
    fun wanted(alerts: List<PriceAlert>, isMember: Boolean): Boolean = AlertEngine.watching(alerts, isMember)

    /** The request: hourly, only with a network (a check with no network cannot ask for prices). */
    fun request() = PeriodicWorkRequestBuilder<PriceAlertWorker>(interval)
        .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
        .build()

    /** Asks for the hourly check, or takes it back (iPhone `scheduleNext`). KEEP: a request already waiting keeps its time. */
    fun schedule(context: Context, wanted: Boolean) {
        val work = WorkManager.getInstance(context.applicationContext)
        if (wanted) work.enqueueUniquePeriodicWork(name, ExistingPeriodicWorkPolicy.KEEP, request())
        else work.cancelUniqueWork(name)
    }

    /** The open app's own records, prices and membership, used by a run while the app is alive (one copy of each). */
    class Host(val data: AppData, val market: MarketData, val membership: MembershipStore)
    @Volatile internal var host: Host? = null
        private set

    /**
     * From `AppStore.start`: the running app lends its store to the runs, and the request follows the alerts and the
     * membership. Nothing in UI tests (as on iPhone). The returned handle ends both when the app's store goes away.
     */
    fun attach(context: Context, data: AppData, market: MarketData, membership: MembershipStore, scope: CoroutineScope,
               testing: Boolean): AutoCloseable {
        if (testing) return AutoCloseable { }
        val app = context.applicationContext
        val lent = Host(data, market, membership)
        host = lent
        val job = scope.launch {
            combine(data.alerts, membership.access) { alerts, access -> wanted(alerts, access.has(MemberFeature.PRICE_ALERTS)) }
                .distinctUntilChanged()
                .collect { runCatching { schedule(app, it) } }
        }
        return AutoCloseable { job.cancel(); if (host === lent) host = null }
    }
}

/** One background run (iPhone `runInBackground`): membership, the check, then the request kept or taken back. */
class PriceAlertWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext
        val lent = PriceAlertWork.host
        if (lent != null) {
            PriceAlertMonitor.check(app, lent.data, lent.market, lent.membership)
            return Result.success()
        }
        // No app in this process: prices and membership are opened for this run only. The records are the process's one
        // copy (ProcessRecords), so an app opened during the run saves into the same records instead of beside them.
        val scope = CoroutineScope(SupervisorJob())
        try {
            val settings = AppSettings(app)
            val data = ProcessRecords.get(app)
            val snapshot = runCatching { app.assets.open("market-data.json").use { MarketSnapshot(it.readBytes()) } }.getOrNull()
            val market = MarketData(app.filesDir, PublicHttp(HttpClient()),
                FileFugleKeyStore(File(app.noBackupFilesDir, "fugle/key.bin"), KeystoreCipher("etftogo.fugle.key")), data, bundled = snapshot)
            val billing = BillingRepository(app, scope, cache = EntitlementCache(settings))
            val membership = MembershipStore(billing, scope)
            // The 7 days as recorded; never started from here.
            membership.attach(MemberOpenDays(FileMemberOpenVault(File(app.noBackupFilesDir, "member-open.json")), starts = false, catchUp = false))
            billing.start()
            // Google Play is heard first: a fresh process has no answer yet (iPhone `memberNow`).
            withTimeoutOrNull(PriceAlertWork.answerWait.toMillis()) {
                combine(billing.entitlement, billing.gaveUp) { e, gaveUp -> e.answered || gaveUp }.first { it }
            }
            // The access is derived on the scope: wait until it carries that answer before judging with it.
            withTimeoutOrNull(2_000) { membership.access.first { it.entitlement == billing.entitlement.value } }
            PriceAlertMonitor.check(app, data, market, membership)
            // A fired alert is switched off; with nothing left to watch (or the membership gone) the request is taken
            // back. Only on Play's own answer: a run that never heard it (or an account with 開發者帳號, not known here)
            // keeps the request, and the app sets it again on its next launch either way.
            if (billing.entitlement.value.answered &&
                !PriceAlertWork.wanted(data.alerts.value, membership.access.value.has(MemberFeature.PRICE_ALERTS))) {
                PriceAlertWork.schedule(app, false)
            }
            return Result.success()
        } finally {
            scope.cancel()
        }
    }
}
