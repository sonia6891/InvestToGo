package com.sonia.etftogo.ai

import com.sonia.etftogo.core.models.Dividend
import com.sonia.etftogo.core.models.DividendSource
import com.sonia.etftogo.core.support.DataChecks
import com.sonia.etftogo.core.support.plainNumber
import com.sonia.etftogo.core.support.swiftRounded
import com.sonia.etftogo.core.support.typedNumber
import com.sonia.etftogo.data.QuickDCADraft
import java.time.Instant
import java.util.Locale

/**
 * What 語音記帳 made of a sentence, for the person to check (iPhone `VoiceDraft`): every field is editable text, and nothing
 * is saved before 「記好了」. A buy is saved as 記一筆 saves one (`logQuickDCA`), a dividend as the 配息 form saves one
 * (`saveDividend`). A sale is never saved from here: 新增交易紀錄 works out what it realised.
 */
data class VoiceDraft(
    /** Null until it is known (the model could not tell, or heard a sale). */
    val kind: Kind? = null,
    /** The model heard a sale. */
    val sold: Boolean = false,
    val symbol: String = "",
    val shares: String = "",
    /** A buy's price per share, or a dividend's amount per share. */
    val price: String = "",
    /** A buy's total paid, or a dividend's amount received. */
    val amount: String = "",
    val date: Instant,
    /** What the model says to check, shown as it is. */
    val note: String = "",
) {
    enum class Kind(val label: String) { BUY("買進"), DIVIDEND("配息") }

    val code: String get() = symbol.trim().uppercase(Locale.ROOT)

    /** Whole shares, as 記一筆 takes them. */
    val shareCount: Long? get() {
        val value = number(shares) ?: return null
        if (!(value > 0 && value < 1e10 && value == swiftRounded(value))) return null
        return value.toLong()
    }

    /** What the buy cost in all, in whole dollars: the amount said, else shares × price. */
    val buyAmount: Long? get() {
        val said = number(amount)
        val count = shareCount
        val unit = number(price)
        val total = when {
            said != null && said > 0 -> swiftRounded(said)
            count != null && unit != null && unit > 0 -> swiftRounded(count.toDouble() * unit)
            else -> return null
        }
        if (!(total >= 1 && total < 1e12)) return null
        return total.toLong()
    }

    /** The buy as 記一筆 saves it: what was paid in all is the debit (the buy's cost) and next time's amount. */
    fun quickDCA(broker: String): QuickDCADraft = QuickDCADraft(code, buyAmount, shareCount, buyAmount, date, broker, null)

    /**
     * The dividend record: what was received (the amount said, else shares × per-share amount). With shares and the
     * per-share amount it also keeps them, and the gap to what was received as the deduction. A payment date still ahead
     * is filed as announced (投信公告), otherwise as received (證券帳務).
     */
    fun dividend(now: Instant): Dividend? {
        val count = number(shares)?.takeIf { it > 0 && it < 1e10 }
        val unit = number(price)?.takeIf { it > 0 && it < 1e6 }
        val said = number(amount)?.takeIf { it > 0 && it < 1e12 }
        val gross = if (count != null && unit != null) swiftRounded(count * unit) else null
        val received = said ?: gross ?: return null
        if (!(received > 0)) return null
        val source = if (date > now) DividendSource.ANNOUNCEMENT else DividendSource.BROKER
        val keepsDetails = count != null && unit != null && gross != null && gross >= received
        return Dividend(symbol = code, date = date, amount = received, status = source.status, source = source.rawValue,
            shares = if (keepsDetails) count else null, perShare = if (keepsDetails) unit else null,
            deduction = if (keepsDetails) gross!! - received else null)
    }

    /** Why 「記好了」 can't save yet, in the screen's words; null when it can. */
    fun problem(knows: (String) -> Boolean, now: Instant): String? {
        val kind = kind ?: return if (sold) "賣出不從這裡記，請到「新增交易紀錄」記。" else "看不出是買進還是配息，請選一個。"
        if (code.isEmpty()) return "還沒有 ETF 代號，請填入。"
        if (!knows(code)) return "找不到 $code 這檔 ETF，請確認代號。"
        return when (kind) {
            Kind.BUY -> when {
                shareCount == null -> "請填成交股數（整數）。"
                buyAmount == null -> "請填成交金額，或每股價格。"
                date > now -> "買進的日期不能在未來。"
                else -> null
            }
            Kind.DIVIDEND -> if (dividend(now) == null) "請填領到的金額，或股數與每股配息。" else null
        }
    }

    companion object {
        /** The model's answer as a draft. Today (or no date) is now; another day is its noon in Taiwan, and a buy is never later than now. */
        fun make(entry: AIVoiceEntry, now: Instant): VoiceDraft {
            val kind = when (entry.kind) { AIVoiceEntry.Action.BUY -> Kind.BUY; AIVoiceEntry.Action.DIVIDEND -> Kind.DIVIDEND; else -> null }
            return VoiceDraft(
                kind = kind,
                sold = entry.kind == AIVoiceEntry.Action.SELL,
                symbol = entry.code.uppercase(Locale.ROOT),
                // Plain numbers in the region's decimal mark, read back by [number] (iPhone `VoiceDraft.plain`).
                shares = if (entry.shares > 0) plainNumber(entry.shares) else "",
                price = if (entry.price > 0) plainNumber(entry.price) else "",
                amount = if (entry.amount > 0) plainNumber(entry.amount) else "",
                date = day(entry.date, now, buy = kind == Kind.BUY),
                note = entry.note,
            )
        }

        fun day(text: String, now: Instant, buy: Boolean): Instant {
            if (text.isEmpty() || text == DataChecks.day(now)) return now
            val midnight = DataChecks.date(text) ?: return now
            val noon = midnight.plusSeconds(12 * 3600)
            return if (buy && noon > now) now else noon
        }

        /** What is in a field, read with the phone region's decimal separator ("150,5" is 150.5 in de-DE). */
        fun number(text: String): Double? = typedNumber(text)
    }
}
