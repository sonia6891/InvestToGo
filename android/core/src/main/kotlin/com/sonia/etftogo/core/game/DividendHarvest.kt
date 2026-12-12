package com.sonia.etftogo.core.game

import java.time.Instant
import java.time.ZoneId
import kotlin.math.floor

/**
 * 一筆已入帳的配息：股息收成模型的輸入單位。App 層只餵已入帳的配息紀錄（企劃 2：領息具現化）。髒資料（負數、NaN、無限大）
 * 一律當 0：收成寧可少算，也不要因為一筆壞資料就多算。
 */
class DividendReceipt(
    /** ETF 代號。 */
    val symbol: String,
    /** 入帳日。 */
    val date: Instant,
    amount: Double,
) {
    /** 入帳金額（台幣，扣繳後）。 */
    val amount: Double = if (amount.isFinite() && amount > 0) amount else 0.0

    override fun equals(other: Any?): Boolean = other is DividendReceipt && symbol == other.symbol && date == other.date && amount == other.amount
    override fun hashCode(): Int = listOf(symbol, date, amount).hashCode()
    override fun toString(): String = "DividendReceipt(symbol=$symbol, date=$date, amount=$amount)"
}

/**
 * 股息收成：把歷來入帳的配息畫成看得見的累積。只用已記錄的數字算，不預測未來配息、不接報價；沒有入帳紀錄就回報空狀態，UI
 * 不顯示假的 0 元進度。
 */
object DividendHarvest {
    /** 收成里程碑的固定級距：累積每滿 NT$1,000 一階。這是進度條的刻度，不是使用者的目標。 */
    const val milestoneStep = 1_000.0

    /** 一檔 ETF 對累積收成的貢獻。`fraction`：在累積收成裡的比例（0…1）；沒有收成時為 0。 */
    data class Contribution(val symbol: String, val amount: Double, val fraction: Double)

    data class Report(
        /** 有沒有任何已入帳配息。false 時 UI 顯示空狀態。 */
        val hasHarvest: Boolean,
        /** 歷來累積入帳股息（台幣）。 */
        val totalReceived: Double,
        /** 今年（台北時間）入帳的股息（台幣）。 */
        val thisYearReceived: Double,
        /** 已站上的里程碑金額：累積總額向下取到的級距倍數。 */
        val milestoneReached: Double,
        /** 下一個里程碑金額。 */
        val nextMilestone: Double,
        /** 往下一個里程碑的完成比例（0…1）；剛站上里程碑時為 0。 */
        val milestoneFraction: Double,
        /** 離下一個里程碑還差的金額。 */
        val milestoneShortfall: Double,
        /** 每檔的貢獻，金額大到小；同額按代號排序，結果固定。 */
        val contributions: List<Contribution>,
    )

    fun report(receipts: List<DividendReceipt>, now: Instant, zone: ZoneId = GameRules.taipei): Report {
        val valid = receipts.filter { it.amount > 0 && it.symbol.isNotEmpty() }
        val total = valid.fold(0.0) { sum, r -> sum + r.amount }
        val year = now.atZone(zone).year
        val thisYear = valid.filter { it.date.atZone(zone).year == year }.fold(0.0) { sum, r -> sum + r.amount }
        val reached = floor(total / milestoneStep) * milestoneStep
        val next = reached + milestoneStep
        val bySymbol = linkedMapOf<String, Double>()
        for (receipt in valid) bySymbol[receipt.symbol] = (bySymbol[receipt.symbol] ?: 0.0) + receipt.amount
        val contributions = bySymbol.map { (symbol, amount) -> Contribution(symbol, amount, if (total > 0) amount / total else 0.0) }
            .sortedWith(compareByDescending<Contribution> { it.amount }.thenBy { it.symbol })
        return Report(
            hasHarvest = total > 0,
            totalReceived = total,
            thisYearReceived = thisYear,
            milestoneReached = reached,
            nextMilestone = next,
            milestoneFraction = if (total > 0) (total - reached) / milestoneStep else 0.0,
            milestoneShortfall = next - total,
            contributions = contributions,
        )
    }
}
