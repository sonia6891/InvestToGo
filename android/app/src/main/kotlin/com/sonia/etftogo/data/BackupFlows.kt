package com.sonia.etftogo.data

import com.sonia.etftogo.core.game.GameState
import com.sonia.etftogo.core.game.reconcile
import com.sonia.etftogo.core.importing.BackupImport
import com.sonia.etftogo.core.models.Portfolio
import com.sonia.etftogo.core.models.mergeAlerts
import com.sonia.etftogo.core.support.AppDataError
import com.sonia.etftogo.core.support.DataChecks
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * 備份與雲端's file flows (iPhone `PortfolioStore.export`, `importBackup`, `recoveryCopies`, `restoreRecovery`,
 * App/Models.swift; `RecoveryCopies`, App/RecoveryCopies.swift). The bytes go out and come in through the Storage Access
 * Framework in the screen; everything here is plain files and records, unit-tested on a temp folder.
 */
object Backups {
    /** 「存股獸備份-2026-12-06.json」. */
    fun name(at: Instant): String = "存股獸備份-${DataChecks.day(at)}.json"

    const val done = "匯入完成，匯入前資料已保存於復原副本。"
    const val gameKept = "遊戲進度沒有匯入：這支手機已經有進度。"
    fun message(gameSkipped: Boolean): String = if (gameSkipped) done + gameKept else done

    const val subtitle = "匯出或匯入持有、配息、交易、收藏、到價提醒、成分股紀錄、試算設定、遊戲進度與已取得報價；不含行情金鑰與可重新取得的歷史走勢"

    /** 「持有 3 筆・配息 12 筆・收藏 2 檔・投入成本 $12,000」 for the import preview. */
    fun preview(p: Portfolio): String =
        "持有 ${p.holdings.size} 筆・配息 ${p.dividends.size} 筆・收藏 ${p.favorites.size} 檔・投入成本 \$${com.sonia.etftogo.core.support.money(p.holdings.sumOf { it.cost })}"
}

/** A 復原副本 (iPhone `RecoveryCopy`). */
data class RecoveryCopy(val file: File, val date: Instant, val label: String, val counts: Counts) {
    data class Counts(val holdings: Int = 0, val dividends: Int = 0, val trades: Int = 0)

    companion object {
        /** The label for "before-<kind>-<UUID>.json". */
        fun label(fileName: String): String {
            var kind = if (fileName.endsWith(".json")) fileName.dropLast(5) else fileName
            if (kind.startsWith("before-")) kind = kind.drop(7)
            if (kind.length > 37) kind = kind.dropLast(37)
            return when (kind) {
                "import" -> "匯入前"
                "cloud-sync" -> "同步前的手機資料"
                "cloud-copy" -> "同步前的雲端資料"
                else -> "復原副本"
            }
        }
    }
}

/** The words for one copy (iPhone `RecoveryCopies`). */
object RecoveryCopies {
    const val cap = 20
    fun summary(c: RecoveryCopy.Counts): String = "持有 ${c.holdings} 筆・配息 ${c.dividends} 筆・交易 ${c.trades} 筆"
    fun dateText(at: Instant, zone: ZoneId = ZoneId.systemDefault()): String =
        DateTimeFormatter.ofPattern("yyyy/MM/dd HH:mm").format(at.atZone(zone))
    fun confirmMessage(copy: RecoveryCopy): String =
        "${copy.label}・${dateText(copy.date)}\n${summary(copy.counts)}\n合併會更新相同的紀錄、保留其他現有紀錄；還原前會先把目前的資料存成新的復原副本。"
}

/**
 * The backup's bytes (iPhone `export`): the records with 到價提醒 and without price histories; when the holdings history
 * makes it over 5 MB, fewer days of each ETF are kept. A records file that could not be read is never exported as empty.
 */
fun AppData.exportBackup(): ByteArray {
    if (readFailure) throw AppDataError("紀錄檔讀不到，請先處理後再匯出。")
    val p = portfolio.value
    val list = alerts.value
    var records = p.copy(histories = null, alerts = list.ifEmpty { null })
    var bytes = records.encode()
    for (days in listOf(6, 3, 1, 0)) {
        if (bytes.size <= 5_000_000) break
        records = records.copy(componentHistory = p.componentHistory?.mapValues { (_, v) -> v.sortedByDescending { it.date }.take(days) }?.filterValues { it.isNotEmpty() })
        bytes = records.encode()
    }
    return bytes
}

/** Reads a backup for the preview (any format `BackupImport` knows: this app, the older native app, the PWA). */
fun decodeBackupFile(bytes: ByteArray): Portfolio = BackupImport.decode(bytes)

/** What is here now, kept as a 復原副本 before an import (iPhone `saveRecovery`). */
fun AppData.saveImportRecovery() {
    if (readFailure) throw AppDataError("紀錄檔讀不到，請先處理後再匯入。")
    saveRecoveryCopy(portfolio.value.copy(alerts = alerts.value.ifEmpty { null }), "import")
}

/**
 * 合併匯入 (iPhone `importBackup`): incoming records update the ones with the same id and others stay; favourites join;
 * settings-like fields take the backup's when it has them; game progress is taken whole only by a phone with none.
 * Returns the message to show.
 */
fun AppData.importBackup(bytes: ByteArray): String {
    val incoming = BackupImport.decode(bytes)
    var next = portfolio.value
    val holdings = next.holdings.toMutableList()
    incoming.holdings.forEach { item -> holdings.indexOfFirst { it.id == item.id }.let { if (it >= 0) holdings[it] = item else holdings += item } }
    val dividends = next.dividends.toMutableList()
    incoming.dividends.forEach { item -> dividends.indexOfFirst { it.id == item.id }.let { if (it >= 0) dividends[it] = item else dividends += item } }
    var trades = next.trades?.toMutableList()
    incoming.trades.orEmpty().forEach { item ->
        if (trades == null) trades = mutableListOf()
        trades!!.indexOfFirst { it.id == item.id }.let { if (it >= 0) trades!![it] = item else trades!! += item }
    }
    val quotes = next.quotes.toMutableMap()
    incoming.quotes.forEach { (symbol, quote) -> if (symbol !in quotes) quotes[symbol] = quote }
    val game = GameState.afterImport(next.game, incoming.game)
    next = next.copy(
        holdings = holdings, dividends = dividends, trades = trades, favorites = next.favorites + incoming.favorites,
        combo = incoming.combo ?: next.combo, comparison = incoming.comparison ?: next.comparison, quickDCA = incoming.quickDCA ?: next.quickDCA,
        legacyPlan = incoming.legacyPlan ?: next.legacyPlan,
        legacyPrices = next.legacyPrices.orEmpty() + incoming.legacyPrices.orEmpty(),
        legacyDividends = next.legacyDividends.orEmpty() + incoming.legacyDividends.orEmpty(),
        components = next.components.orEmpty() + incoming.components.orEmpty(),
        histories = next.histories.orEmpty() + incoming.histories.orEmpty(),
        fees = next.fees.orEmpty() + incoming.fees.orEmpty(),
        quotes = quotes, game = game.game,
    )
    incoming.componentHistory.orEmpty().values.flatten().forEach { next = next.remember(it) }
    next = withDividendSeason(next, now())
    saveImportRecovery()
    update { next }?.let { throw AppDataError(it) }
    // The backup's progress is taken as it is: nothing is celebrated for it, and the lobby does not replay it.
    clearPendingUnlocks()
    settings.remove(AppSettings.Keys.lobbyShown)
    val merged = Portfolio(alerts = alerts.value).mergeAlerts(incoming.alerts.orEmpty()).alerts.orEmpty()
    if (merged != alerts.value) saveAlerts(merged)?.let { throw AppDataError(it) }
    return Backups.message(game.skipped)
}

/** The copies on this phone, newest first, at most [limit]; a file that cannot be read back is left out. */
fun AppData.recoveryCopies(limit: Int = RecoveryCopies.cap): List<RecoveryCopy> {
    val files = recoveryFolder.listFiles { f -> f.extension == "json" }.orEmpty().sortedByDescending { it.lastModified() }
    val out = mutableListOf<RecoveryCopy>()
    for (f in files) {
        if (out.size >= limit) break
        val records = runCatching { BackupImport.decode(f.readBytes()) }.getOrNull() ?: continue
        out += RecoveryCopy(f, Instant.ofEpochMilli(f.lastModified()), RecoveryCopy.label(f.name),
            RecoveryCopy.Counts(records.holdings.size, records.dividends.size, records.trades?.size ?: 0))
    }
    return out
}

/** 合併還原: the copy imported like a backup, what is here now saved as a new copy first. */
fun AppData.restoreRecovery(copy: RecoveryCopy): String = importBackup(copy.file.readBytes())

/**
 * 券商持有資料's import (iPhone `importBroker`, App/BrokerImport.swift): with [replaceAccount] the account's earlier
 * holdings not in this statement go (a skipped row's code stays as last imported); each holding is added or updated with
 * a 匯入 line; a statement with holdings is a reconciliation (對帳 once a Taipei month, and its quest). What is here now
 * is kept as a 復原副本 first.
 */
fun AppData.importBroker(preview: com.sonia.etftogo.core.importing.BrokerPreview, replaceAccount: Boolean) {
    val now = now()
    var next = portfolio.value
    if (replaceAccount) next = next.copy(holdings = next.holdings.filterNot { it.sourceAccount == preview.sourceAccount && it.symbol !in preview.skippedCodes })
    for (holding in preview.holdings) {
        val list = next.holdings.toMutableList()
        val i = list.indexOfFirst { it.id == holding.id }
        if (i >= 0) list[i] = holding else list += holding
        next = next.copy(holdings = list).log(com.sonia.etftogo.core.models.TradeAction.BROKER_IMPORT, holding, date = now)
    }
    if (preview.holdings.isNotEmpty()) {
        val game = (next.game ?: GameState()).reconcile(now).first
        next = next.copy(game = game)
    }
    saveImportRecovery()
    update { next }?.let { throw AppDataError(it) }
}
