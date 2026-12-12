package com.sonia.etftogo.data

import com.sonia.etftogo.core.game.GameState
import com.sonia.etftogo.core.models.Dividend
import com.sonia.etftogo.core.models.Fund
import com.sonia.etftogo.core.models.Holding
import com.sonia.etftogo.core.models.Portfolio
import com.sonia.etftogo.core.models.PriceAlert
import com.sonia.etftogo.core.sources.CatalogSnapshot
import com.sonia.etftogo.core.support.KeyValueStore
import com.sonia.etftogo.ui.design.AppSkin
import com.sonia.etftogo.ui.design.AppSkins
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.time.Instant

/**
 * The app's single source of truth (iPhone `PortfolioStore` in App/Models.swift plus `SkinStore`): the records, 到價提醒,
 * the fund list, the worn 外觀主題 and the settings, each as a [StateFlow] screens collect. Every change goes through one
 * of the functions below, which saves first (through [PortfolioStore]) and publishes after; nothing else writes.
 *
 * Plain Kotlin so it is unit-tested on the computer; [com.sonia.etftogo.AppStore] is the ViewModel that owns it.
 *
 * Update functions return null on success or the text to show (iPhone `store.message`), so a screen can show the
 * error where it happened. Ported here: holdings, watchlist (`favorites`), comparison, alerts, game state, settings and
 * skin. The reward-carrying flows (trades, dividends with 除息季, 記一筆, 回補, LEVEL×UP, check-in) are in
 * `RecordFlows.kt`, written on [update] and [updateGame].
 * TODO(screen porters): backup `importBackup`/`export`/recovery copies, `refreshCatalog`/`refreshOfficial`. Add each
 * as a function in the same shape (build `next`, [commit], publish) and test it like AppDataTest.
 */
class AppData(
    root: File,
    val settings: KeyValueStore,
    /** The bundled last closes (`assets/market-data.json`); null in tests that do not need prices. */
    closesLoader: () -> MarketCloses? = { null },
    private val clock: () -> Instant = Instant::now,
) {
    /** The exchanges' last closes bundled with the app (iPhone `MarketSnapshot.bundled`). */
    val closes: MarketCloses? by lazy(closesLoader)

    private val store = PortfolioStore(root)

    private val _portfolio = MutableStateFlow(store.data)
    /** The records (iPhone `store.data`). `alerts` is always null here; read [alerts]. */
    val portfolio: StateFlow<Portfolio> = _portfolio.asStateFlow()

    private val _alerts = MutableStateFlow(store.alerts)
    val alerts: StateFlow<List<PriceAlert>> = _alerts.asStateFlow()

    /** Achievements the last save unlocked, waiting for the lobby (iPhone `pendingUnlocks`). */
    private val _pendingUnlocks = MutableStateFlow<List<String>>(emptyList())
    val pendingUnlocks: StateFlow<List<String>> = _pendingUnlocks.asStateFlow()

    private val _skin = MutableStateFlow(AppSkins.named(settings.getString(AppSettings.Keys.skin)))
    /** The worn 外觀主題 (iPhone `SkinStore.skin`); the shell provides it as `LocalSkin`. */
    val skin: StateFlow<AppSkin> = _skin.asStateFlow()

    private val _pendingReward = MutableStateFlow(0)
    /**
     * 記一筆配息 experience earned but not shown yet (iPhone `pendingReward`): the root toast shows it, then calls
     * [clearPendingReward]. In memory only.
     */
    val pendingReward: StateFlow<Int> = _pendingReward.asStateFlow()
    internal fun addPendingReward(points: Int) { if (points > 0) _pendingReward.value += points }
    fun clearPendingReward() { _pendingReward.value = 0 }

    /** The moment the flows count as now (the clock tests set). */
    fun now(): Instant = clock()

    /** A records file exists but could not be read: kept, never saved over (iPhone `readFailed`). */
    val readFailure: Boolean get() = store.readFailure

    /** The bundled ETF list until the daily official refresh is ported; the six well-known funds if it cannot be read. */
    val funds: List<Fund> by lazy { CatalogSnapshot.bundled()?.funds ?: Fund.starters }

    /** iPhone `store.name(for:)`: a fund's short name, or the holding's, or the code. */
    fun name(symbol: String): String =
        funds.firstOrNull { it.id == symbol }?.name ?: portfolio.value.holdings.firstOrNull { it.symbol == symbol }?.name ?: symbol

    // MARK: Writing

    private inline fun write(block: () -> Unit): String? = try {
        block()
        _portfolio.value = store.data
        if (store.lastUnlocks.isNotEmpty()) _pendingUnlocks.value = _pendingUnlocks.value + store.lastUnlocks
        null
    } catch (error: Exception) {
        error.message ?: "無法儲存，請再試一次。"
    }

    /** Any change to the records in one write: `update { it.copy(...) }`. Prefer a named function when one exists. */
    fun update(change: (Portfolio) -> Portfolio): String? = write { store.commit(change(store.data), clock()) }

    /** 新增持有／編輯持有's 儲存 (iPhone `save(_:logBuy:)`): with [logBuy] a new holding with a date is this month's DCA. */
    fun saveHolding(holding: Holding, logBuy: Boolean = false): String? = write { store.save(holding, logBuy, clock()) }

    fun removeHolding(holding: Holding): String? = write { store.remove(holding) }

    /** 我的自選: adds or removes a code (iPhone `favorite(_:)`). */
    fun toggleFavorite(symbol: String): String? = update { p ->
        p.copy(favorites = if (symbol in p.favorites) p.favorites - symbol else p.favorites + symbol)
    }

    /** 三檔比較: up to three codes, the newest replacing the oldest (iPhone `addToComparison`). */
    fun addToComparison(symbol: String): String? = update { p ->
        val list = p.comparison.orEmpty()
        if (symbol in list) p else p.copy(comparison = (list + symbol).takeLast(3))
    }

    /** A dividend record added as it is, no experience; a July–September one unlocks 收成 (iPhone `record(_:)`, 除息季). */
    fun recordDividend(dividend: Dividend): String? = update { withDividendSeason(it.copy(dividends = it.dividends + dividend), clock()) }

    fun removeDividend(dividend: Dividend): String? = update { p -> p.copy(dividends = p.dividends.filter { it.id != dividend.id }) }

    /** 到價提醒: the whole list, saved to its own file (iPhone `saveAlerts`). */
    fun saveAlerts(list: List<PriceAlert>): String? = try {
        store.saveAlerts(list)
        _alerts.value = store.alerts
        null
    } catch (error: Exception) {
        error.message ?: "無法儲存，請再試一次。"
    }

    /** Game progress (`Portfolio.game`), saved with the records; achievements it unlocks go to [pendingUnlocks]. */
    fun updateGame(change: (GameState) -> GameState): String? {
        val before = portfolio.value.game ?: GameState()
        val result = write { store.updateGame(clock(), change) }
        // A change that unlocks achievements itself (成就's own check) is announced like those the save finds.
        if (result == null) {
            val after = portfolio.value.game ?: GameState()
            val direct = after.unlocked.keys.filter { it !in before.unlocked }.filter { it !in _pendingUnlocks.value }
            if (direct.isNotEmpty()) _pendingUnlocks.value = _pendingUnlocks.value + direct
        }
        return result
    }

    fun clearPendingUnlocks() { _pendingUnlocks.value = emptyList() }

    // MARK: Settings

    /** Wears a 外觀主題 (iPhone `SkinStore.select`); unknown ids fall back to black-gold. */
    fun selectSkin(id: String) {
        val skin = AppSkins.named(id)
        settings.putString(AppSettings.Keys.skin, skin.id)
        _skin.value = skin
    }
}
