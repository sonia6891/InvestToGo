package com.sonia.etftogo.data

import com.sonia.etftogo.core.analytics.SellCosts
import com.sonia.etftogo.core.game.DCAStreak
import com.sonia.etftogo.core.game.GameState
import com.sonia.etftogo.core.game.QuickDCA
import com.sonia.etftogo.core.game.QuickDCAPreset
import com.sonia.etftogo.core.game.YearMonth
import com.sonia.etftogo.core.game.celebrate
import com.sonia.etftogo.core.game.checkIn
import com.sonia.etftogo.core.game.checkedIn
import com.sonia.etftogo.core.game.gameDay
import com.sonia.etftogo.core.game.logBuy
import com.sonia.etftogo.core.game.logDividend
import com.sonia.etftogo.core.game.markBackfill
import com.sonia.etftogo.core.game.migrate
import com.sonia.etftogo.core.game.recordDividendSeason
import com.sonia.etftogo.core.models.Dividend
import com.sonia.etftogo.core.models.DividendSource
import com.sonia.etftogo.core.models.DividendStatus
import com.sonia.etftogo.core.models.Holding
import com.sonia.etftogo.core.models.Portfolio
import com.sonia.etftogo.core.models.Quote
import com.sonia.etftogo.core.models.Strategy
import com.sonia.etftogo.core.models.Trade
import com.sonia.etftogo.core.models.TradeAction
import com.sonia.etftogo.core.support.AppDataError
import com.sonia.etftogo.core.support.DataChecks
import com.sonia.etftogo.core.support.decimal
import com.sonia.etftogo.core.support.swiftTrimAll
import java.time.Instant
import java.time.ZoneId
import kotlin.math.max
import kotlin.math.abs
import kotlin.math.min

// The reward-carrying flows of iPhone `PortfolioStore` (App/Models.swift, App/Harvest.swift, App/Lobby/QuickDCADraft.swift),
// each one write through [AppData.update] / [AppData.updateGame]: null when saved, else the text to show.

// MARK: Launch

/**
 * What the iPhone does once the records are read at launch: the game's one-time migrations (DCA months backfilled from
 * the records, 除息季) and today's check-in (contract §D.7: opening the app is enough). Nothing when the file could not
 * be read.
 */
fun AppData.launch() {
    if (readFailure) return
    updateGame { it.migrate(portfolio.value, now()) }
    checkIn()
}

/** Today's check-in (iPhone `RootView.checkIn`, `DailyCard.checkIn`): nothing when already done today. */
fun AppData.checkIn(): String? {
    if (readFailure) return null
    val now = now()
    if ((portfolio.value.game ?: GameState()).checkedIn(gameDay(now))) return null
    return updateGame { it.checkIn(now).first }
}

/** LEVEL×UP's 收下 (iPhone `RootView.accept`): saved as celebrated, so it never shows again. */
fun AppData.acceptLevelUp(level: Int): String? = updateGame { it.celebrate(level) }

// MARK: 除息季 and dividends

/** 除息季: a dividend paid in July to September, saved by any flow, unlocks 收成 in the same write (no experience). */
internal fun withDividendSeason(next: Portfolio, now: Instant): Portfolio {
    val (game, changed) = (next.game ?: GameState()).recordDividendSeason(next, now)
    return if (changed) next.copy(game = game) else next
}

/**
 * A record that becomes received is the viewer logging that dividend: the 記一筆配息 experience and the month's training
 * points within `GameState.logDividend`'s limits (iPhone `rewardPaid`). Returns the records and the experience earned.
 */
private fun rewardPaid(dividend: Dividend, next: Portfolio, now: Instant): Pair<Portfolio, Int> {
    val before = next.game ?: GameState()
    val held = next.holdings.any { it.symbol == dividend.symbol }
    val game = before.logDividend(dividend.symbol, dividend.date, held, now).first
    if (game == before) return next to 0
    return next.copy(game = game) to (game.xp - before.xp)
}

/** Marks a record as received (iPhone `markPaid`); one not received before earns the 記一筆配息 experience. */
fun AppData.markPaid(dividend: Dividend): String? {
    var earned = 0
    val now = now()
    val result = update { p ->
        val i = p.dividends.indexOfFirst { it.id == dividend.id }
        if (i < 0) return@update p
        val wasPaid = p.dividends[i].status == DividendStatus.PAID
        val paid = p.dividends[i].copy(status = DividendStatus.PAID)
        var next = p.copy(dividends = p.dividends.toMutableList().also { it[i] = paid })
        if (!wasPaid) rewardPaid(paid, next, now).let { next = it.first; earned = it.second }
        withDividendSeason(next, now)
    }
    if (result == null) addPendingReward(earned)
    return result
}

/**
 * Saves a dividend record (iPhone `saveDividend(_:rewardNew:)`). With [rewardNew] (「記一筆配息」) a new record earns the
 * flat 記一筆配息 experience; an edit earns only when it turns the record into a received one.
 */
fun AppData.saveDividend(dividend: Dividend, rewardNew: Boolean = false): String? {
    if (dividend.symbol.isEmpty() || !dividend.amount.isFinite() || dividend.amount <= 0 || !dividend.detailsValid) {
        return "請填寫代號、股數與每股配息；扣繳後的入帳金額必須大於 0。"
    }
    var earned = 0
    val now = now()
    val result = update { p ->
        var next = p
        val i = p.dividends.indexOfFirst { it.id == dividend.id }
        if (i >= 0) {
            val wasPaid = p.dividends[i].status == DividendStatus.PAID
            next = p.copy(dividends = p.dividends.toMutableList().also { it[i] = dividend })
            if (!wasPaid && dividend.status == DividendStatus.PAID) rewardPaid(dividend, next, now).let { next = it.first; earned = it.second }
        } else {
            next = p.copy(dividends = p.dividends + dividend)
            if (rewardNew) rewardPaid(dividend, next, now).let { next = it.first; earned = it.second }
        }
        withDividendSeason(next, now)
    }
    if (result == null) addPendingReward(earned)
    if (result == null && rewardNew) com.sonia.etftogo.telemetry.MetaEvents.firstRecord()
    return result
}

/** 確認入帳 (iPhone `confirmPaid`): received, from the broker's statement; a payment date still ahead becomes today. */
fun AppData.confirmPaid(dividend: Dividend, zone: ZoneId = ZoneId.systemDefault()): String? {
    var earned = 0
    val now = now()
    val result = update { p ->
        val i = p.dividends.indexOfFirst { it.id == dividend.id }
        if (i < 0) return@update p
        val old = p.dividends[i]
        val wasPaid = old.status == DividendStatus.PAID
        val date = if (old.date > now) now.atZone(zone).toLocalDate().atStartOfDay(zone).toInstant() else old.date
        val paid = old.copy(status = DividendStatus.PAID, source = DividendSource.BROKER.rawValue, date = date)
        var next = p.copy(dividends = p.dividends.toMutableList().also { it[i] = paid })
        if (!wasPaid) rewardPaid(paid, next, now).let { next = it.first; earned = it.second }
        withDividendSeason(next, now)
    }
    if (result == null) addPendingReward(earned)
    return result
}

// MARK: Trades

/** Kinds whose holding change can be undone or edited: the ones [applyTrade] makes (iPhone `undoable`). */
fun undoable(action: TradeAction): Boolean = action == TradeAction.BUY || action == TradeAction.SELL

/**
 * A buy adds to the holding of the same ETF and broker (re-averaging its cost) or creates one; a sell reduces it at its
 * average cost, records the realised result and removes it at zero (iPhone `applyTrade`). With [logBuy] a buy also
 * records the DCA month and its capped experience; [quickDCA] is remembered as 記一筆's next start.
 */
fun AppData.applyTrade(
    action: TradeAction, symbol: String, date: Instant, shares: Double, amount: Double, broker: String,
    logBuy: Boolean = false, quickDCA: QuickDCAPreset? = null,
): String? {
    if (action != TradeAction.BUY && action != TradeAction.SELL) return null
    val now = now()
    return update { p ->
        val (applied, trade) = applied(action, symbol, date, shares, amount, broker, p)
        var next = applied.log(trade)
        if (logBuy && action == TradeAction.BUY) next = next.copy(game = (next.game ?: GameState()).logBuy(date, now).first)
        if (quickDCA != null) next = next.copy(quickDCA = quickDCA)
        next
    }.also { if (it == null && logBuy && action == TradeAction.BUY) com.sonia.etftogo.telemetry.MetaEvents.firstRecord() }
}

/**
 * A 賣出 of the same ETF and broker logged after [buy] (a later day, or later in the log on the same day). Taking the
 * 買進 out of the holding then, or changing its shares or amount, would leave the average cost wrong: that 賣出 took
 * its cost at the average the 買進 was part of (buy 1,000 @100 and 1,000 @120, sell 500, then undo the second buy:
 * 500 @90 instead of 500 @100). iPhone `hasLaterSell`.
 */
internal fun hasLaterSell(buy: Trade, trades: List<Trade>): Boolean {
    if (buy.action != TradeAction.BUY) return false
    val at = trades.indexOfFirst { it.id == buy.id }
    return trades.withIndex().any { (i, t) ->
        t.id != buy.id && t.action == TradeAction.SELL && t.symbol == buy.symbol && t.broker == buy.broker &&
            (t.date > buy.date || (t.date == buy.date && i > at))
    }
}

const val laterSellUndo = "這筆買進之後還有同一檔的賣出紀錄，自動還原會讓平均成本不準。請選「只刪除紀錄」，再到持有明細修改股數與成本。"
const val laterSellEdit = "這筆買進之後還有同一檔的賣出紀錄，改股數、金額或代號會讓平均成本不準。請刪除這筆紀錄（不還原持有）後重新記一筆，再到持有明細修改成本。"

/** 交易明細's 「刪除紀錄」; with [restoreHolding] a 買進 or 賣出 is undone on the holdings in the same write. No game change. */
fun AppData.removeTrade(trade: Trade, restoreHolding: Boolean = false): String? = update { p ->
    val stored = p.trades?.firstOrNull { it.id == trade.id } ?: trade
    if (restoreHolding && hasLaterSell(stored, p.trades.orEmpty())) throw AppDataError(laterSellUndo)
    val next = if (restoreHolding) reverse(stored, p).first else p
    next.copy(trades = next.trades?.filter { it.id != trade.id })
}

/** 交易明細's 「編輯」: the logged trade undone and the edited one applied in its place, keeping its id and place. */
fun AppData.replaceTrade(old: Trade, action: TradeAction, symbol: String, date: Instant, shares: Double, amount: Double, broker: String): String? {
    if (!undoable(old.action) || !undoable(action)) return "只有買進與賣出可以編輯。"
    return update { p ->
        val index = p.trades?.indexOfFirst { it.id == old.id } ?: -1
        if (index < 0) throw AppDataError("找不到這筆交易紀錄，可能已刪除。")
        val stored = p.trades!![index]
        // Only the date (or nothing) changed: the holding's shares and cost stay as they are.
        val sameAmounts = action == stored.action && symbol == stored.symbol && broker == stored.broker &&
            shares == stored.shares && abs(amount - stored.total) < 0.005
        if (!sameAmounts && hasLaterSell(stored, p.trades!!)) throw AppDataError(laterSellEdit)
        // A later 賣出 may have left fewer shares than this 買進, so undoing it would fail: only the record's date moves.
        if (sameAmounts && hasLaterSell(stored, p.trades!!)) {
            return@update p.copy(trades = p.trades!!.toMutableList().also { it[index] = stored.copy(date = date) })
        }
        val (reversed, removed) = reverse(stored, p)
        val next = reversed.copy(trades = reversed.trades!!.toMutableList().also { it.removeAt(index) })
        val before = next.holdings.map { it.id }.toSet()
        val (applied, trade) = applied(action, symbol, date, shares, amount, broker, next,
            fallbackName = removed?.takeIf { it.symbol == symbol }?.name)
        // Editing the only 買進 of a holding takes the holding away and makes it again: it stays the same holding (its id,
        // so its 配息 stay on it; its name, 策略, account and purchase date, the date following the edited 買進's) (iPhone).
        var holdings = applied.holdings
        val made = holdings.indexOfFirst { it.id !in before }
        if (removed != null && made >= 0 && holdings[made].symbol == removed.symbol && holdings[made].broker == removed.broker) {
            val zone = ZoneId.systemDefault()
            val kept = removed.purchaseDate?.takeIf { it.atZone(zone).toLocalDate() != stored.date.atZone(zone).toLocalDate() }
            holdings = holdings.toMutableList().also {
                it[made] = it[made].copy(id = removed.id, name = removed.name, strategy = removed.strategy,
                    sourceAccount = removed.sourceAccount, purchaseDate = kept ?: it[made].purchaseDate)
            }
        }
        val list = (applied.trades ?: emptyList()).toMutableList()
        list.add(min(index, list.size), trade.copy(id = stored.id))
        applied.copy(holdings = holdings, trades = list)
    }
}

/**
 * Applies a 買進 or 賣出 to the holdings of [p] and returns them with the trade to log (iPhone `applied`).
 * [fallbackName]: the name of the holding an edit took away, for a code no longer on the list (an older non-ETF one).
 */
private fun AppData.applied(action: TradeAction, symbol: String, date: Instant, shares: Double, amount: Double, broker: String, p: Portfolio,
                            fallbackName: String? = null): Pair<Portfolio, Trade> {
    if (action != TradeAction.BUY && action != TradeAction.SELL) throw AppDataError("只有買進與賣出會改動持有。")
    if (!DataChecks.code(symbol)) throw AppDataError("請輸入正確的 ETF 代號。")
    if (!(shares.isFinite() && shares > 0 && shares <= 1e10 && amount.isFinite() && amount >= 0 && amount <= 1e12)) throw AppDataError("請填寫股數與成交金額。")
    val held = p.holdings
    val same = held.indices.filter { held[it].symbol == symbol }
    val target: Int? = if (broker.isEmpty()) (if (same.size == 1) same.first() else same.firstOrNull { held[it].broker.isEmpty() })
        else same.firstOrNull { held[it].broker == broker }
    val fundName = funds.firstOrNull { it.id == symbol }?.name ?: fallbackName
    val holdings = held.toMutableList()
    var realized: Double? = null
    if (action == TradeAction.BUY) {
        if (target != null) {
            val total = holdings[target].cost + amount
            val count = holdings[target].shares + shares
            holdings[target] = holdings[target].copy(shares = count, unitCost = total / count)
        } else {
            if (fundName == null) throw AppDataError("清單沒有這檔，請先用「新增持有」填寫名稱。")
            val strategy = funds.firstOrNull { it.id == symbol }?.strategy ?: Strategy.UNCLASSIFIED
            holdings += Holding(symbol = symbol, name = fundName, shares = shares, unitCost = amount / shares, broker = broker, strategy = strategy, purchaseDate = date)
        }
    } else {
        if (target == null) throw AppDataError(if (same.size > 1) "這檔在多個券商都有持有，請填寫券商。" else "找不到這檔的持有，無法賣出。")
        if (shares > holdings[target].shares + 1e-9) throw AppDataError("賣出股數超過持有（${decimal(holdings[target].shares)} 股）。")
        realized = ((amount - shares * holdings[target].unitCost) * 100).roundHalfAway() / 100
        val left = holdings[target].shares - shares
        if (left <= 1e-9) holdings.removeAt(target) else holdings[target] = holdings[target].copy(shares = left)
    }
    val holdingName = target?.let { held[it].name }
    val trade = Trade.amount(date, action, symbol, fundName ?: holdingName ?: symbol, shares, amount,
        if (broker.isEmpty()) (target?.let { held[it].broker } ?: "") else broker, realized)
    return p.copy(holdings = holdings) to trade
}

/** Swift `.rounded()`: half away from zero. */
private fun Double.roundHalfAway(): Double = if (this >= 0) Math.floor(this + 0.5) else -Math.floor(-this + 0.5)

/**
 * Undoes a logged trade on the holdings (iPhone `reverse`); other kinds change nothing. Also returns the holding a
 * reversed 買進 took away (nothing left of it), so an edit can give it back.
 */
private fun AppData.reverse(trade: Trade, p: Portfolio): Pair<Portfolio, Holding?> {
    val held = p.holdings
    val same = held.indices.filter { held[it].symbol == trade.symbol }
    val target: Int? = same.firstOrNull { held[it].broker == trade.broker } ?: if (trade.broker.isEmpty() && same.size == 1) same.first() else null
    val holdings = held.toMutableList()
    var removed: Holding? = null
    when (trade.action) {
        TradeAction.BUY -> {
            if (target == null) throw AppDataError("找不到這筆買進的持有，可能已賣出或刪除；可以只刪除紀錄。")
            val left = holdings[target].shares - trade.shares
            if (left < -1e-6) throw AppDataError("目前持有比這筆買進少，可能已部分賣出；可以只刪除紀錄，或到持有明細修改。")
            if (left <= 1e-6) removed = holdings.removeAt(target)
            else {
                val cost = max(holdings[target].cost - trade.total, 0.0)
                holdings[target] = holdings[target].copy(shares = left, unitCost = cost / left)
            }
        }
        TradeAction.SELL -> {
            // Older entries have no result: the shares go back at the holding's average cost, else at the price sold.
            val basis = trade.realized?.let { trade.total - it } ?: target?.let { held[it].unitCost * trade.shares } ?: trade.total
            if (target != null) {
                val total = holdings[target].cost + max(basis, 0.0)
                val count = holdings[target].shares + trade.shares
                holdings[target] = holdings[target].copy(shares = count, unitCost = total / count)
            } else {
                val strategy = funds.firstOrNull { it.id == trade.symbol }?.strategy ?: Strategy.UNCLASSIFIED
                val unit = if (trade.shares > 0) max(basis, 0.0) / trade.shares else 0.0
                var holding = Holding(symbol = trade.symbol, name = trade.name.ifEmpty { trade.symbol }, shares = trade.shares, unitCost = unit,
                    broker = trade.broker, strategy = strategy)
                // The sale had taken the whole holding: its 配息 still point at it, so the one brought back takes its id.
                val ids = held.map { it.id }.toSet()
                p.dividends.firstOrNull { it.symbol == trade.symbol && it.holdingID != null && it.holdingID !in ids }?.holdingID
                    ?.let { holding = holding.copy(id = it) }
                holdings += holding
            }
        }
        TradeAction.ADJUST, TradeAction.REMOVE, TradeAction.BROKER_IMPORT -> return p to null
    }
    return p.copy(holdings = holdings) to removed
}

// MARK: 記一筆本月定投 (QuickDCA)

/**
 * What the 記一筆 sheet shows and edits before a quick DCA is saved (iPhone `QuickDCADraft`). [amount] is the monthly
 * budget (每月投入), kept as next time's preset and the basis of the estimate; [debit] is what the broker took for the
 * buy, fee included (實際扣款), and is saved as the buy's cost.
 */
data class QuickDCADraft(
    val symbol: String, val amount: Long?, val shares: Long?, val debit: Long?, val date: Instant, val broker: String, val closeNote: String?,
)

/** The freshest price for a code: the person's own saved quote, else the bundled last close when it is newer (iPhone `quote`). */
fun AppData.quote(symbol: String): Quote? {
    val own = portfolio.value.quotes[symbol]
    val close = closes?.close(symbol, funds.firstOrNull { it.id == symbol }?.market) ?: return own
    if (own == null) return close
    return if (own.fetchedAt.plusSeconds(3600) < close.fetchedAt) close else own
}

/** A code the app can name: in the fund list, or already held (iPhone `quickDCAKnows`). */
fun AppData.quickDCAKnows(symbol: String): Boolean = funds.any { it.id == symbol } || portfolio.value.holdings.any { it.symbol == symbol }

/**
 * The sheet's starting values: the last quick DCA, else what onboarding asked, else the latest held buy (iPhone
 * `quickDCADraft`). Shares are estimated in whole shares from the latest close with the broker's fee paid out of the
 * budget, and the debit is those shares' price plus the fee, at the person's rate for that broker.
 */
fun AppData.quickDCADraft(): QuickDCADraft {
    val monthly = settings.getString(AppSettings.Keys.monthly)?.toLongOrNull()?.takeIf { it > 0 }
    val start = QuickDCA.defaults(portfolio.value.quickDCA, settings.getString(AppSettings.Keys.symbol)?.takeIf { it.isNotEmpty() }, monthly, portfolio.value)
    val symbol = start.symbol ?: ""
    val latest = quote(symbol)
    val rate = SellCosts.rate(start.broker, settings)
    val shares = QuickDCA.estimatedShares(start.amount, latest?.price, rate)
    val debit = QuickDCA.debit(shares, latest?.price, rate)
    val note = if (shares == null) null else latest?.let { QuickDCA.closeNote(it.date) }
    return QuickDCADraft(symbol, start.amount, shares, debit, now(), start.broker, note)
}

/**
 * 記好了: the draft saved as a buy through [applyTrade] (merged into the holding, DCA month recorded) and kept as the
 * preset. The buy costs the debit (成交價金＋手續費, as brokers count cost); the budget is only the preset's amount.
 */
fun AppData.logQuickDCA(draft: QuickDCADraft): String? {
    QuickDCA.problem(quickDCAKnows(draft.symbol), draft.shares, draft.amount, draft.debit)?.let { return it.message ?: "請填寫股數與成交金額。" }
    val amount = draft.amount ?: return "請填寫股數與成交金額。"
    val shares = draft.shares ?: return "請填寫股數與成交金額。"
    val debit = draft.debit ?: return "請填寫股數與成交金額。"
    val broker = draft.broker.swiftTrimAll()
    return applyTrade(TradeAction.BUY, draft.symbol, draft.date, shares.toDouble(), debit.toDouble(), broker, logBuy = true,
        quickDCA = QuickDCAPreset(draft.symbol, amount, broker))
}

// MARK: 定投紀錄 (DCA streak and 回補)

/** Months with a buy: the trade log's buys, holdings' purchase dates and the game's DCA months (iPhone `buyMonths`). */
val AppData.buyMonths: Set<YearMonth>
    get() {
        val p = portfolio.value
        val months = (p.game ?: GameState()).dcaMonths.toMutableSet()
        p.trades.orEmpty().filter { it.action == TradeAction.BUY }.forEach { months += YearMonth.of(it.date) }
        p.holdings.mapNotNull { it.purchaseDate }.forEach { months += YearMonth.of(it) }
        return months
    }

/** The DCA streak and 回補 candidate, from the records (iPhone `dcaStreak`). */
fun AppData.dcaStreak(): DCAStreak.Report = DCAStreak.report(buyMonths, (portfolio.value.game ?: GameState()).dcaBackfills, now())

/** Marks a missed month as 回補: the game record only, no experience (iPhone `markDCABackfill`). */
fun AppData.markDCABackfill(month: YearMonth): String? {
    val now = now()
    return updateGame { game -> game.markBackfill(month, now).first }
}

