package com.sonia.etftogo.ui

import com.sonia.etftogo.core.models.Fund
import com.sonia.etftogo.core.models.Holding
import com.sonia.etftogo.core.models.Strategy
import com.sonia.etftogo.core.support.DataChecks
import com.sonia.etftogo.core.support.priceText
import com.sonia.etftogo.core.support.plainNumber
import com.sonia.etftogo.core.support.swiftRounded
import com.sonia.etftogo.core.support.typedNumber
import java.time.Instant

/**
 * The 新增持有 / 編輯持有 fields as typed; [build] is iPhone `HoldingFormView.save()`'s checks. With [existing] (編輯持有) the
 * holding keeps its id and account, and one kept from before the app was ETF-only may keep its own code.
 */
data class HoldingForm(val symbol: String, val name: String, val shares: String, val total: String, val broker: String, val existing: Holding? = null) {
    sealed interface Result {
        data class Ok(val holding: Holding) : Result
        data class Error(val text: String) : Result
    }

    val averageText: String? get() {
        val s = number(shares) ?: return null
        val t = number(total) ?: return null
        return if (s > 0 && t > 0) "平均成本 ${priceText(t / s)} 元／股" else null
    }

    /**
     * [openedDate]: the date the form opened with. A holding with no purchase date (imported, or brought back by undoing a
     * 賣出) keeps none unless the date was changed, and one whose shares and total were left alone keeps its exact average
     * cost (the field shows it to the cent) — iPhone `save()`.
     */
    fun build(funds: List<Fund>, date: Instant, openedDate: Instant? = null): Result {
        val code = symbol.trim().uppercase()
        val s = number(shares) ?: 0.0
        val t = number(total) ?: -1.0
        val fund = funds.firstOrNull { it.id == code }
        // A holding kept from before the app was ETF-only keeps its own code: it may be edited, not changed to another.
        val keepsLegacyCode = existing?.symbol == code
        if (!DataChecks.code(code) && !keepsLegacyCode) return Result.Error("請輸入正確的 ETF 代號，例如 0050、00878。")
        if (fund == null && !keepsLegacyCode) return Result.Error("目前只支援 ETF，請輸入 ETF 名單中的代號。")
        if (!(s > 0)) return Result.Error("持有股數須大於 0。")
        if (!(t >= 0)) return Result.Error("請填寫總成本（含手續費）。")
        val typed = name.trim()
        val strategy = existing?.let { if (it.symbol == code) it.strategy else fund?.strategy ?: Strategy.UNCLASSIFIED } ?: (fund?.strategy ?: Strategy.UNCLASSIFIED)
        return Result.Ok(
            Holding(
                id = existing?.id ?: java.util.UUID.randomUUID(),
                symbol = code,
                name = typed.ifEmpty { fund?.name ?: existing?.name ?: "" },
                shares = s,
                unitCost = existing?.takeIf { it.shares == s && total == of(it).total }?.unitCost ?: (t / s),
                broker = broker.trim(),
                strategy = strategy,
                sourceAccount = existing?.sourceAccount,
                purchaseDate = if (existing != null && existing.purchaseDate == null && date == openedDate) null else date,
            )
        )
    }

    companion object {
        /**
         * 編輯持有 starts from the holding: whole shares without a decimal point, the cost to the cent, as plain numbers in
         * the region's decimal mark that [number] reads back (iPhone `load`).
         */
        fun of(h: Holding): HoldingForm = HoldingForm(
            symbol = h.symbol,
            name = h.name,
            shares = plainNumber(h.shares),
            total = plainNumber(swiftRounded(h.cost * 100) / 100, 2),
            broker = h.broker,
            existing = h,
        )
    }

    /** What was typed, read with the phone region's decimal separator ("1,5" is 1.5 in de-DE). */
    private fun number(text: String): Double? = typedNumber(text)
}
