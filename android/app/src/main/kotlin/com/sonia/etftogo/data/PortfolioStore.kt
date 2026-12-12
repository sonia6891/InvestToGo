package com.sonia.etftogo.data

import com.sonia.etftogo.core.game.GameState
import com.sonia.etftogo.core.game.logBuy
import com.sonia.etftogo.core.game.refreshAchievements
import com.sonia.etftogo.core.models.AlertEngine
import com.sonia.etftogo.core.models.ComponentSnapshot
import com.sonia.etftogo.core.models.Holding
import com.sonia.etftogo.core.models.Portfolio
import com.sonia.etftogo.core.models.PriceAlert
import com.sonia.etftogo.core.models.PriceHistory
import com.sonia.etftogo.core.models.StoreError
import com.sonia.etftogo.core.models.TradeAction
import com.sonia.etftogo.core.support.AppDataError
import com.sonia.etftogo.core.support.CoreJson
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.time.Instant

/**
 * The records on disk, as on iPhone (`App/Models.swift` `PortfolioStore`, spec 7.3): `files/ETFToGo/portfolio.json`, and
 * beside it `portfolio.json.histories` (price histories, can be fetched again), `portfolio.json.holdings` (twelve days of
 * each ETF's holdings) and `portfolio.json.alerts` (到價提醒). Every file is written to a temporary file and renamed, so a
 * crash never leaves half a file. A records file that cannot be read is kept and never saved over; nothing is saved
 * until it is dealt with (`readFailure`). The records stay under 5 MB.
 *
 * Plain Kotlin on purpose (no Android types), so the unit tests run on the computer. Screens never use this directly:
 * they go through `AppStore`, which publishes every change.
 */
class PortfolioStore(root: File) {
    private val file = File(root, "ETFToGo/portfolio.json")
    private val historiesFile = File(file.path + ".histories")
    private val componentFile = File(file.path + ".holdings")
    private val alertsFile = File(file.path + ".alerts")

    /** The records. `histories` and `componentHistory` are filled from their side files; `alerts` is always null here. */
    var data: Portfolio = Portfolio()
        private set

    /** 到價提醒, from their own file (iPhone `alerts`). */
    var alerts: List<PriceAlert> = emptyList()
        private set

    /** True when a records file exists but could not be read; every save is refused until it is dealt with. */
    var readFailure: Boolean = false
        private set

    /** Achievements the last commit unlocked, for the lobby to celebrate (iPhone `pendingUnlocks`). */
    var lastUnlocks: List<String> = emptyList()
        private set

    private var historiesSaved = false
    private var componentHistorySaved = false

    init {
        loadAlerts()
        var loaded = Portfolio()
        if (file.exists()) {
            try {
                loaded = Portfolio.decodeBackup(file.readBytes(), limit = 100_000_000)
            } catch (_: Exception) {
                readFailure = true
            }
        }
        // Alerts an earlier build kept in the records move to their own file (written first, dropped by the next save).
        val inRecords = loaded.alerts.orEmpty()
        loaded = loaded.copy(alerts = null)
        if (inRecords.isNotEmpty() && !alertsFile.exists()) runCatching { writeAlerts(inRecords); alerts = inRecords }
        historiesSaved = loaded.histories.isNullOrEmpty()
        readSide(historiesFile, MapSerializer(String.serializer(), PriceHistory.serializer()))
            ?.filter { (key, value) -> key == value.symbol && runCatching { value.validate() }.isSuccess }
            ?.takeIf { it.isNotEmpty() }
            ?.let { loaded = loaded.copy(histories = loaded.histories.orEmpty() + it) }
        componentHistorySaved = loaded.componentHistory.isNullOrEmpty()
        readSide(componentFile, MapSerializer(String.serializer(), ListSerializer(ComponentSnapshot.serializer())))
            ?.filter { (key, value) -> runCatching { Portfolio.validate(value, key) }.isSuccess }
            ?.takeIf { it.isNotEmpty() }
            ?.let { loaded = loaded.copy(componentHistory = loaded.componentHistory.orEmpty() + it) }
        data = loaded
    }

    private fun <T> readSide(file: File, serializer: kotlinx.serialization.KSerializer<T>): T? =
        if (!file.exists()) null else runCatching { CoreJson.json.decodeFromString(serializer, file.readText()) }.getOrNull()

    private fun loadAlerts() {
        val list = readSide(alertsFile, ListSerializer(PriceAlert.serializer())) ?: return
        if (alertsValid(list)) alerts = list
    }

    private fun alertsValid(list: List<PriceAlert>) =
        list.size <= AlertEngine.limit && list.map { it.id }.toSet().size == list.size && list.all { it.isValid }

    private fun writeAlerts(list: List<PriceAlert>) =
        atomicWrite(alertsFile, CoreJson.json.encodeToString(ListSerializer(PriceAlert.serializer()), list).toByteArray())

    /** Saves the whole 到價提醒 list to its own file; the records are not touched (iPhone `saveAlerts`). */
    fun saveAlerts(list: List<PriceAlert>) {
        if (!alertsValid(list)) throw AppDataError("請輸入正確的代號與大於 0 的價格。")
        writeAlerts(list)
        alerts = list
    }

    /**
     * Saves [next] as the records (iPhone `commit`). When the game changed, its achievements are checked in the same
     * write; the ids it unlocks are left in [lastUnlocks].
     */
    fun commit(next: Portfolio, now: Instant = Instant.now()) {
        if (readFailure) throw StoreError.UnsupportedBackup
        var records = next.copy(alerts = null)
        var unlocked = emptyList<String>()
        val game = records.game
        if (game != null && game != data.game) {
            val (refreshed, ids) = game.refreshAchievements(records, now)
            unlocked = ids
            if (ids.isNotEmpty()) records = records.copy(game = refreshed)
        }
        val encoded = records.copy(histories = null, componentHistory = null).encode()
        if (encoded.size > 5_000_000) throw AppDataError("紀錄超過 5 MB 上限，這次變更未儲存；現有資料未變更。")
        Portfolio.decodeBackup(encoded)
        if (records.histories != data.histories || !historiesSaved) {
            atomicWrite(historiesFile, CoreJson.json.encodeToString(MapSerializer(String.serializer(), PriceHistory.serializer()), records.histories.orEmpty()).toByteArray())
            historiesSaved = true
        }
        if (records.componentHistory != data.componentHistory || !componentHistorySaved) {
            atomicWrite(componentFile, CoreJson.json.encodeToString(MapSerializer(String.serializer(), ListSerializer(ComponentSnapshot.serializer())),
                records.componentHistory.orEmpty()).toByteArray())
            componentHistorySaved = true
        }
        atomicWrite(file, encoded)
        data = records
        lastUnlocks = unlocked
    }

    /** Changes the game progress and saves it with the records; nothing is written when it does not change (iPhone `updateGame`). */
    fun updateGame(now: Instant = Instant.now(), change: (GameState) -> GameState) {
        val before = data.game ?: GameState()
        val after = change(before)
        if (after == before) return
        commit(data.copy(game = after), now)
    }

    /**
     * iPhone `save(_:logBuy:now:)`: a new holding is appended with its buy, and with [logBuy] a holding with a purchase
     * date is the user's buy, recording the DCA month in the same write. Edits log an adjustment.
     */
    fun save(holding: Holding, logBuy: Boolean = false, now: Instant = Instant.now()) {
        holding.validate()
        var next = data
        val i = next.holdings.indexOfFirst { it.id == holding.id }
        if (i >= 0) {
            val old = next.holdings[i]
            next = next.copy(holdings = next.holdings.toMutableList().also { it[i] = holding })
            if (old.symbol != holding.symbol || old.shares != holding.shares || old.unitCost != holding.unitCost || old.broker != holding.broker) {
                next = next.log(TradeAction.ADJUST, holding)
            }
        } else {
            next = next.copy(holdings = next.holdings + holding)
                .log(TradeAction.BUY, holding, date = holding.purchaseDate ?: now, amount = holding.cost)
            val bought = holding.purchaseDate
            if (logBuy && bought != null) next = next.copy(game = (next.game ?: GameState()).logBuy(bought, now).first)
        }
        commit(next, now)
    }

    /** iPhone `remove(_:)`: the holding goes, with a 移除 line in the trade log. */
    fun remove(holding: Holding) {
        val stored = data.holdings.firstOrNull { it.id == holding.id } ?: return
        commit(data.copy(holdings = data.holdings.filter { it.id != holding.id }).log(TradeAction.REMOVE, stored))
    }

    /**
     * 雲端同步's first sign-in: the copy about to be replaced (this phone's, or the cloud's), saved in the recovery folder
     * beside the records as a backup file 匯入 can read, 到價提醒 included (iPhone `saveRecoveryCopy`):
     * `ETFToGo/Recovery/before-<label>-<UUID>.json`.
     */
    fun saveRecoveryCopy(records: Portfolio, label: String): File {
        val target = File(file.parentFile, "Recovery/before-$label-${java.util.UUID.randomUUID().toString().uppercase()}.json")
        atomicWrite(target, records.encode())
        return target
    }

    private fun atomicWrite(target: File, bytes: ByteArray) {
        target.parentFile.mkdirs()
        val temp = File(target.parentFile, target.name + ".tmp")
        temp.writeBytes(bytes)
        Files.move(temp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
    }
}
