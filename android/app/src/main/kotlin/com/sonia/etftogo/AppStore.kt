package com.sonia.etftogo

import com.sonia.etftogo.core.models.Quote
import android.app.Application
import android.net.ConnectivityManager
import android.net.Network
import android.os.Build
import com.sonia.etftogo.account.AccountStore
import com.sonia.etftogo.account.AppDataSyncLocal
import com.sonia.etftogo.account.CloudSync
import com.sonia.etftogo.account.CredentialManagerGoogle
import com.sonia.etftogo.account.DeveloperAccess
import com.sonia.etftogo.account.FileSessionVault
import com.sonia.etftogo.account.GoogleIdTokens
import com.sonia.etftogo.account.KeystoreCipher
import com.sonia.etftogo.account.MemorySessionVault
import com.sonia.etftogo.account.MemorySyncBackend
import com.sonia.etftogo.account.SupabaseAuthApi
import com.sonia.etftogo.account.SupabaseDeveloperApi
import com.sonia.etftogo.account.SupabaseSyncBackend
import com.sonia.etftogo.core.models.Holding
import com.sonia.etftogo.core.models.Strategy
import com.sonia.etftogo.core.models.Portfolio
import com.sonia.etftogo.core.sync.SyncPayload
import com.sonia.etftogo.core.sync.SyncSettings
import com.sonia.etftogo.net.HttpClient
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.sonia.etftogo.billing.BillingRepository
import com.sonia.etftogo.billing.BlockStoreDeviceCopy
import com.sonia.etftogo.billing.Entitlement
import com.sonia.etftogo.billing.FileMemberOpenVault
import com.sonia.etftogo.billing.MemberOpenDeviceCopy
import com.sonia.etftogo.billing.MemberOpenRecovery
import com.sonia.etftogo.billing.MembershipStore
import com.sonia.etftogo.billing.EntitlementCache
import com.sonia.etftogo.billing.MemberOpenServer
import com.sonia.etftogo.billing.MemberOpenServerSync
import com.sonia.etftogo.billing.RenewalSync
import com.sonia.etftogo.billing.SupabaseMemberServer
import com.sonia.etftogo.billing.YearlyRenewalReminder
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
 * - [membership]: that answer with this phone's 前 7 天全開 ([MembershipStore.access]: who may use what);
 * - the launch flow state the shell reads ([onboarded], [paywalled]);
 * - the account ([account], its gate and token), the cloud sync ([cloudSync]) and 開發者帳號 ([developer]).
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
     * After the 7 days without a plan, only the plan page shows (iPhone `MembershipStore.paywalled`,
     * docs/superpowers/specs/2026-12-08-three-days-then-paywall-design.md); [MembershipStore] decides it.
     */
    lateinit var paywalled: StateFlow<Boolean>
        private set

    /** The account on this phone (sign-in gate, tokens, 登出, 刪除帳號). */
    lateinit var account: AccountStore
        private set
    lateinit var cloudSync: CloudSync
        private set
    lateinit var developerAccess: DeveloperAccess
        private set
    /**
     * 開發者帳號 (iPhone `MembershipStore.developer`): the signed-in account is on the server's developer list and its
     * 「全部功能打開」 switch is on. Membership, the paywall and the AI tools treat this phone as a member while true.
     */
    lateinit var developer: StateFlow<Boolean>
        private set
    /** Sign in with Google through Credential Manager. */
    val google: GoogleIdTokens = CredentialManagerGoogle()

    private val _openMember = MutableStateFlow(false)
    /** A tapped 年繳續訂提醒 asks for 會員 (the shell opens it once and clears this). */
    val openMember: StateFlow<Boolean> = _openMember.asStateFlow()
    fun requestMember() { _openMember.value = true }
    fun memberOpened() { _openMember.value = false }

    /** The server's 7 days' start (etftogo-member "open"); null in UI tests and until the record is read. */
    private var memberOpenSync: MemberOpenServerSync? = null

    /** The ETF list, the exchanges' closes and official notices, quotes (找 ETF, ETF 詳情). */
    lateinit var market: com.sonia.etftogo.data.market.MarketData
        private set
    /** The exchanges' month files for 走勢 and 歷史績效 (cached, paced). */
    lateinit var history: com.sonia.etftogo.data.market.OfficialHistoryClient
        private set
    /** ETF holdings from the fund companies' pages (or 富果 with a key). */
    lateinit var holdings: com.sonia.etftogo.data.market.HoldingsClient
        private set
    /** The exchanges' valuation tables (價值). */
    lateinit var valuation: com.sonia.etftogo.data.market.ValuationClient
        private set

    /** 新版本提醒 (iPhone `AppVersionCheck`): what the server says about this version (`update/AppVersionCheck.kt`). */
    lateinit var appVersion: com.sonia.etftogo.update.AppVersionCheck
        private set

    /** App 上鎖 (iPhone `AppLock.shared`): its state, the passcode's vault and BiometricPrompt. */
    lateinit var lock: com.sonia.etftogo.lock.AppLock
        private set

    private var started = false

    /** Keeps the 連續定投 widget's file in step with the records ([startWidget]). */
    private lateinit var widgetSync: com.sonia.etftogo.widget.WidgetSync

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
        lock = makeLock(app, settings, launch)
        startAppVersion(settings, launch)
        // The real records are the process's one copy, shared with the background 到價提醒 run (data/ProcessRecords.kt).
        data = if (launch.testing) AppData(root, settings, closesLoader = { runCatching { MarketCloses(app.assets.open("market-data.json").use { it.readBytes() }) }.getOrNull() })
            else com.sonia.etftogo.data.ProcessRecords.get(app)
        launch.value("--skin")?.takeIf { launch.testing }?.let(data::selectSkin)
        // Records already on the phone mean the person has started (iPhone `Onboarding.adoptExisting`).
        val p = data.portfolio.value
        if (p.holdings.isNotEmpty() || p.dividends.isNotEmpty() || !p.trades.isNullOrEmpty()) {
            settings.putBool(AppSettings.Keys.onboarded, true)
            if (!launch.testing) com.sonia.etftogo.telemetry.MetaEvents.recordsAtLaunch(app)
        }
        _onboarded.value = settings.getBool(AppSettings.Keys.onboarded) ||
            (launch.testing && (launch.has("--skip-onboarding") || (launch.value("--open") != null && launch.value("--open") !in listOf("splash", "onboarding"))))
        // The game's one-time migrations and today's check-in (iPhone ETFToGoApp.init, RootView.checkIn).
        data.launch()
        // 對戰's UI-test set-up (iPhone `DemoArguments`: --demo-cards, --demo-training, --demo-battle).
        if (com.sonia.etftogo.battle.BattleDemo.wanted(launch)) data.updateGame { com.sonia.etftogo.battle.BattleDemo.seed(it, launch) }
        startWidget(app)
        startMarket(app, settings, launch)
        startAccount(app, settings, launch)
        // The last membership Play confirmed counts while Play cannot be asked (never in UI tests).
        val cache = if (launch.testing) null else EntitlementCache(settings)
        billing = BillingRepository(app, viewModelScope, demoMember = launch.demoMember, cache = cache)
        entitlement = billing.entitlement
        membership = MembershipStore(billing, viewModelScope, skipsAnswer = launch.testing, developer = developer, demoAI = launch.demoAI, settings = settings)
        paywalled = membership.paywalled
        billing.start()
        startMemberOpen(app, launch)
        if (!launch.testing) startRenewalReminder(app, settings, cache)
        // 扣款日提醒, 配息入帳提醒, 除息提醒 and 到價提醒's checks (reminders/; nothing is scheduled in UI tests).
        com.sonia.etftogo.reminders.ReminderSync.start(app, data, market.official, viewModelScope, launch.testing)
        addCloseable(com.sonia.etftogo.reminders.PriceAlertWork.attach(app, data, market, membership, viewModelScope, launch.testing))
    }

    /**
     * 新版本提醒: a kept 「請更新」 covers the app at once (offline too), then the server is asked (at most every 6 hours,
     * also on every return to the front, see [returnedToFront]). Its failures are silent. Never in UI tests.
     */
    private fun startAppVersion(settings: AppSettings, launch: LaunchArgs) {
        val timeout = com.sonia.etftogo.update.AppVersionRules.timeoutMs
        appVersion = com.sonia.etftogo.update.AppVersionCheck(settings,
            com.sonia.etftogo.update.SupabaseAppVersionApi(HttpClient(connectTimeoutMs = timeout, readTimeoutMs = timeout)),
            running = BuildConfig.VERSION_NAME, enabled = !launch.testing)
        appVersion.load()
        viewModelScope.launch { appVersion.check() }
    }

    /**
     * The 連續定投 widget's file (iPhone `WidgetSync`, written from `store.onCommit` and on every skin change): after
     * every save and every 外觀主題 change, and first right now (the first write after an update). Nothing is written
     * from records that failed to read, so the widget keeps its streak.
     */
    private fun startWidget(app: Application) {
        widgetSync = com.sonia.etftogo.widget.WidgetSync(
            com.sonia.etftogo.widget.StreakWidget.directory(app),
            reload = { com.sonia.etftogo.widget.StreakWidget.reload(app) },
            skinID = { data.skin.value.id },
            locked = { data.readFailure },
        )
        viewModelScope.launch {
            kotlinx.coroutines.flow.combine(data.portfolio, data.skin) { p, _ -> p }.collect { widgetSync.sync(it) }
        }
    }

    /**
     * 年繳續訂提醒: each answer from Play with a yearly plan asks the server for its renewal date (etftogo-member
     * "renewal") and sets or takes out the 09:00 note 7 days before (billing/YearlyRenewalReminder.kt).
     */
    private fun startRenewalReminder(app: Application, settings: AppSettings, cache: EntitlementCache?) {
        val renewals = RenewalSync(SupabaseMemberServer(HttpClient()), cache, { YearlyRenewalReminder.sync(app, settings, it) })
        viewModelScope.launch {
            billing.entitlement.collect { e -> if (account.session.value != null) renewals.sync(e) { account.accessToken() } }
        }
    }

    /**
     * 前 7 天全開's record (iPhone `MemberOpenDays.forLaunch`). UI tests keep it in memory, off unless
     * `--member-open <day>` sets the day. A real launch reads the file in `noBackupFilesDir` after putting back this
     * phone's Block Store copy when the file is missing (a reinstall), so deleting the app does not give 7 new days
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
            // Then the server's start for this account and this phone (the earlier one counts), once signed in.
            val sync = MemberOpenServerSync(
                SupabaseMemberServer(HttpClient()), file,
                MemberOpenServer.deviceKey(BlockStoreDeviceCopy.androidId(app), app.packageName),
                reattach = membership::attach, days = { MemberOpenDays(file) },
            )
            memberOpenSync = sync
            var user: String? = null
            account.session.collect { session ->
                val now = session?.userID ?: return@collect
                sync.sync({ account.accessToken() }, force = now != user)
                user = now
            }
        }
    }

    /**
     * The account, the cloud sync and 開發者帳號 (iPhone `AccountStore`, `CloudSync.attach`, `DeveloperAccess`). Under
     * `--ui-testing` nothing reaches Google or Supabase: the account is simulated (signed in and ready unless
     * `--signed-out`) and the cloud is in memory (`--cloud-has-data`: another phone's copy with one 006208 holding).
     */
    private fun startAccount(app: Application, settings: AppSettings, launch: LaunchArgs) {
        val http = HttpClient()
        val simulated = launch.testing
        val vault = if (simulated) MemorySessionVault(if (launch.has("--signed-out")) null else AccountStore.testSession)
            else FileSessionVault(File(app.noBackupFilesDir, "account/session.bin"), KeystoreCipher())
        account = AccountStore(vault, SupabaseAuthApi(http), settings, simulated, viewModelScope)
        val backend = if (simulated) MemorySyncBackend(if (launch.has("--cloud-has-data")) uiTestCloud() else null) else SupabaseSyncBackend(http)
        // A simulated launch starts with an empty in-memory cloud: a state kept by an earlier test run would read as
        // "deleted on another phone" and sign the app out.
        if (simulated) { settings.remove(CloudSync.savedKey); settings.remove(CloudSync.partedKey) }
        val local = AppDataSyncLocal(data)
        cloudSync = CloudSync(backend, account, local, settings, viewModelScope, "${Build.MANUFACTURER} ${Build.MODEL} · Android ${Build.VERSION.RELEASE}".take(80))
        account.forgetSync = cloudSync::forget
        // 「清除這支手機的資料」 also gives the 連續定投 widget a newcomer's card at once (iPhone `clearWidget`).
        account.clearPhone = { local.clearPhone(); widgetSync.clear() }
        account.deleteCloud = cloudSync::deleteCloud
        developerAccess = DeveloperAccess(settings, SupabaseDeveloperApi(http), enabled = !launch.testing)
        developerAccess.load(account.session.value?.userID)
        developer = developerAccess.developer

        // Every save of the records, the alerts or a synced setting starts the 2-second wait.
        val synced = SyncSettings.all.map { it.key }.toSet()
        viewModelScope.launch { data.portfolio.drop(1).collect { cloudSync.changed() } }
        viewModelScope.launch { data.alerts.drop(1).collect { cloudSync.changed() } }
        settings.onChange { key -> if (key == null || key in synced) cloudSync.changed() }
        viewModelScope.launch {
            account.phase.collect { phase ->
                // Another phone's settings may have brought onboarding with them (feature guide §2.3).
                if (phase == AccountStore.Phase.READY && settings.getBool(AppSettings.Keys.onboarded)) _onboarded.value = true
            }
        }
        // 開發者帳號: the kept answer at once, then the server's, for each account signed in.
        viewModelScope.launch { account.session.collect { developerAccess.refresh(account) } }
        // Back online: what waited is sent (SYNC-ONLINE-RETRY).
        if (!simulated) runCatching {
            app.getSystemService(ConnectivityManager::class.java).registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) { viewModelScope.launch { cloudSync.cameOnline() } }
            })
        }
    }

    /**
     * 找 ETF's data (iPhone `PortfolioStore` catalogue/daily/official, `OfficialHistoryClient`, `HoldingsClient`,
     * `ValuationClient`). The 富果 key is sealed in `noBackupFilesDir`; UI tests keep an empty one in memory and never
     * download by themselves.
     */
    private fun startMarket(app: Application, settings: AppSettings, launch: LaunchArgs) {
        val http = com.sonia.etftogo.data.market.PublicHttp(HttpClient())
        val keys = if (launch.testing) com.sonia.etftogo.data.market.MemoryFugleKeyStore()
            else com.sonia.etftogo.data.market.FileFugleKeyStore(File(app.noBackupFilesDir, "fugle/key.bin"), KeystoreCipher("etftogo.fugle.key"))
        val snapshot = runCatching { app.assets.open("market-data.json").use { com.sonia.etftogo.data.market.MarketSnapshot(it.readBytes()) } }.getOrNull()
        val root = if (launch.testing) File(app.filesDir, "ui-test") else app.filesDir
        market = com.sonia.etftogo.data.market.MarketData(root, http, keys, data, testing = launch.testing,
            forcedOffline = launch.testing && "--offline" in launch.list, bundled = snapshot)
        startLive(http, keys, launch)
        val cache = File(root, "market-cache")
        history = com.sonia.etftogo.data.market.OfficialHistoryClient(http, File(cache, "history"), fugleKeySaved = { keys.saved.value },
            fugleBars = { symbol, years -> market.fugle.history(symbol, years).points.map { com.sonia.etftogo.core.sources.DailyBar(it.date, it.close) } })
        holdings = com.sonia.etftogo.data.market.HoldingsClient(http, File(cache, "holdings"), settings, fugleKeySaved = { keys.saved.value },
            fugle = { market.fugle.components(it) }, deviceOffline = { market.offline.value })
        valuation = com.sonia.etftogo.data.market.ValuationClient(http, File(cache, "valuation"))
        viewModelScope.launch {
            market.ensureSideFiles()
            market.refreshCatalog(automatic = true)
            market.refreshDaily()
            // ETF splits for 怪獸's 分割 question and the yields (at most once a day; quiet offline).
            market.splits.refresh()
        }
        if (!launch.testing) runCatching {
            val connectivity = app.getSystemService(ConnectivityManager::class.java)
            market.setOffline(connectivity.activeNetwork == null)
            connectivity.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) { market.setOffline(false) }
                override fun onLost(network: Network) { market.setOffline(true) }
            })
        }
    }

    /**
     * 盤中即時 (iPhone `store.live`): with the viewer's 富果 key, streamed prices while the app is in front during the
     * session. Holdings and watchlist edits change what is subscribed; a saved or removed key starts over.
     */
    private fun startLive(http: com.sonia.etftogo.data.market.MarketHttp, keys: com.sonia.etftogo.data.market.FugleKeyStore, launch: LaunchArgs) {
        val live = com.sonia.etftogo.data.market.LiveFeed(viewModelScope, object : com.sonia.etftogo.data.market.LiveFeedHost {
            override fun targets(): List<String> {
                val p = data.portfolio.value
                val held = p.holdings.sortedByDescending { h -> market.quote(h.symbol)?.let { it.price * h.shares } ?: 0.0 }.map { it.symbol }
                return held + p.favorites.sorted()
            }
            override fun kept(): Set<String> = data.portfolio.value.let { p -> p.holdings.map { it.symbol }.toSet() + p.favorites }
            override fun saved(symbol: String): Quote? = data.portfolio.value.quotes[symbol]
            override fun save(quotes: Map<String, Quote>) { data.keepFetched(quotes) }
            override fun refreshing(): Boolean = market.refreshing.value
        }, readKey = { keys.read() }, sockets = com.sonia.etftogo.data.market.OkHttpLiveSockets(), http = http, testing = launch.testing)
        market.live = live
        viewModelScope.launch {
            data.portfolio.map { p -> p.holdings.map { it.symbol }.toSet() to p.favorites }.distinctUntilChanged().drop(1).collect { live.syncSoon() }
        }
    }

    /**
     * UI tests: in memory, starting fresh every launch; on with 123456 only under `--lock` (iPhone `AppLock.init`).
     * Otherwise the flag in the settings, the hash sealed by the Keystore in `noBackupFilesDir`.
     */
    private fun makeLock(app: Application, settings: AppSettings, launch: LaunchArgs): com.sonia.etftogo.lock.AppLock {
        if (launch.testing) {
            val memory = com.sonia.etftogo.core.support.MemoryKeyValueStore()
            val vault = com.sonia.etftogo.lock.MemoryPasscodeVault()
            val patterns = com.sonia.etftogo.lock.MemoryPasscodeVault()
            com.sonia.etftogo.lock.AppLockRules.uiTestPasscode(launch.list)?.let {
                vault.save(com.sonia.etftogo.lock.PasscodeHash.make(it))
                memory.putBool(com.sonia.etftogo.lock.AppLock.onKey, true)
            }
            com.sonia.etftogo.lock.AppLockRules.uiTestPattern(launch.list)?.let {
                patterns.save(com.sonia.etftogo.lock.PasscodeHash.make(com.sonia.etftogo.lock.LockPattern.code(it)))
                memory.putBool(com.sonia.etftogo.lock.AppLock.patternKey, true)
            }
            return com.sonia.etftogo.lock.AppLock(vault, com.sonia.etftogo.lock.UITestAuthenticator, memory, patternVault = patterns)
        }
        val cipher = com.sonia.etftogo.account.KeystoreCipher("etftogo.app-lock")
        val vault = com.sonia.etftogo.lock.FilePasscodeVault(File(app.noBackupFilesDir, "app-lock.bin"), cipher)
        val patterns = com.sonia.etftogo.lock.FilePasscodeVault(File(app.noBackupFilesDir, "app-lock-pattern.bin"), cipher)
        return com.sonia.etftogo.lock.AppLock(vault, com.sonia.etftogo.lock.BiometricAuthenticator(app), settings, patternVault = patterns)
    }

    /** Going to the background: a change still in its 2-second wait is sent now (iPhone `CloudSync.leaving`). */
    fun leftFront() {
        if (::market.isInitialized) market.live?.stop()
        if (started) cloudSync.leaving()
    }

    /** Onboarding's 「開始」 (iPhone `onboarded = true`). */
    fun finishOnboarding() {
        data.settings.putBool(AppSettings.Keys.onboarded, true)
        _onboarded.value = true
    }

    /** Back in front: Play is asked again (a subscription that simply ran out sends no update). */
    fun returnedToFront() {
        if (::market.isInitialized) market.live?.start()
        if (!started) return
        membership.refreshOpen()
        // 新版本提醒 (asks the server only when 6 hours have passed, or while 「請更新」 covers the app).
        viewModelScope.launch { appVersion.check() }
        // A new day while the app was away: its check-in (iPhone RootView's return to the front).
        data.checkIn()
        // The widget's file, and the widget asked to draw again even when nothing changed (iPhone `WidgetSync.returned`).
        widgetSync.returned(data.portfolio.value)
        viewModelScope.launch { billing.refresh() }
        memberOpenSync?.let { sync -> if (account.session.value != null) viewModelScope.launch { sync.sync({ account.accessToken() }) } }
        // Another phone's changes are fetched on the way back (at most every 30 seconds), and the developer list asked.
        cloudSync.returned()
        // The latest closes on every return (iPhone `followMarket`).
        viewModelScope.launch { market.refreshDaily() }
        viewModelScope.launch { market.splits.refresh() }
        viewModelScope.launch { developerAccess.refresh(account) }
    }
}

/** `--cloud-has-data`: the in-memory cloud starts with another phone's copy (iPhone `CloudSync.uiTestCloud`). */
private fun uiTestCloud(): SyncPayload = SyncPayload.make(
    Portfolio(holdings = listOf(Holding(symbol = "006208", name = "富邦台50", shares = 100.0, unitCost = 100.0, broker = "", strategy = Strategy.SAVING))),
    emptyList(), emptyMap(),
)
