package com.sonia.etftogo.data.market

import com.sonia.etftogo.core.models.PriceHistory
import com.sonia.etftogo.core.support.priceText
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.abs
import kotlin.math.roundToInt

/** Market data is dated in Taiwan time. */
val TAIPEI: ZoneId = ZoneId.of("Asia/Taipei")

/** A formatter in Taiwan time (iPhone `taipeiFormat`). */
fun taipeiFormat(pattern: String): DateTimeFormatter = DateTimeFormatter.ofPattern(pattern).withZone(TAIPEI)

/** "2026/10/15" from "2026-10-15" (iPhone `slashDay`). */
fun slashDay(day: String): String = day.replace("-", "/")

/** One point of a line chart (iPhone `ValuePoint`). */
data class ValuePoint(val date: LocalDate, val value: Double)

/** The chart ranges (iPhone `ChartRange`). */
enum class ChartRange(val label: String) {
    WEEK("1週"), MONTH("1月"), QUARTER("3月"), YEAR("1年"), THREE_YEARS("3年"), FIVE_YEARS("5年"), ALL("全部");

    fun start(end: LocalDate): LocalDate? = when (this) {
        WEEK -> end.minusDays(7)
        MONTH -> end.minusMonths(1)
        QUARTER -> end.minusMonths(3)
        YEAR -> end.minusYears(1)
        THREE_YEARS -> end.minusYears(3)
        FIVE_YEARS -> end.minusYears(5)
        ALL -> null
    }
}

/** iPhone `TrendMath`: a history as chart points, and a range of them. */
object TrendMath {
    fun points(history: PriceHistory): List<ValuePoint> =
        history.points.mapNotNull { p -> runCatching { ValuePoint(LocalDate.parse(p.date), p.close) }.getOrNull() }

    fun slice(points: List<ValuePoint>, range: ChartRange): List<ValuePoint> {
        val last = points.lastOrNull() ?: return points
        val start = range.start(last.date) ?: return points
        return points.filter { it.date >= start }
    }
}

/** The words and colour role of a price move (iPhone `SkinChange`). */
object ChangeText {
    enum class Tone { UP, DOWN, FLAT }

    /** Two decimals, with -0.00 folded into 0. */
    fun rounded(percent: Double): Double {
        val value = Math.round(percent * 100) / 100.0
        return if (value == 0.0) 0.0 else value
    }

    fun tone(percent: Double): Tone = rounded(percent).let { if (it > 0) Tone.UP else if (it < 0) Tone.DOWN else Tone.FLAT }

    private fun two(value: Double) = String.format(java.util.Locale.US, "%.2f", value)

    /** "▲ 0.75%", "▼ 1.25 (-0.75%)", "－ 0.00%". */
    fun text(percent: Double, amount: Double?, format: (Double) -> String = ::priceText): String {
        val value = rounded(percent)
        val arrow = if (value > 0) "▲" else if (value < 0) "▼" else "－"
        if (amount == null || !amount.isFinite()) return "$arrow ${two(abs(value))}%"
        val signed = if (value == 0.0) "0.00" else (if (value > 0) "+" else "-") + two(abs(value))
        return "$arrow ${format(abs(amount))} ($signed%)"
    }

    /** What TalkBack reads: "上漲 0.75%", "下跌 1.25 元，1.50%", "持平 0.00%". */
    fun spoken(percent: Double, amount: Double?, format: (Double) -> String = ::priceText): String {
        val value = rounded(percent)
        val word = if (value > 0) "上漲" else if (value < 0) "下跌" else "持平"
        val size = "${two(abs(value))}%"
        if (amount == null || !amount.isFinite()) return "$word $size"
        return "$word ${format(abs(amount))} 元，$size"
    }
}

/** How [com.sonia.etftogo.ui.market.SkinTrendLine] lays out its values. */
object TrendLineMath {
    /** Pixel steps: evenly spaced samples, always keeping the last day (iPhone `SkinTrendLine.thinned`). */
    fun <T> thinned(points: List<T>, count: Int): List<T> {
        if (points.size <= count || count <= 1) return points
        val step = (points.size - 1).toDouble() / (count - 1)
        return (0 until count).map { points[(it * step).roundToInt()] }
    }

    /** The value range drawn: low and high padded by max(12% of the spread, 0.2% of the high, 0.01). */
    fun bounds(values: List<Double>): Pair<Double, Double> {
        val low = values.minOrNull() ?: 0.0
        val high = values.maxOrNull() ?: 1.0
        val pad = maxOf((high - low) * 0.12, abs(high) * 0.002, 0.01)
        return (low - pad) to (high + pad)
    }
}

/** The offline strip's and the load-failure card's words (iPhone `OfflineBar.text`, `LoadFailed.stamp`). */
object OfflineText {
    fun bar(at: Instant?, timed: Boolean = true): String =
        if (at == null) "離線中 · 顯示上次的資料" else "離線中 · 顯示 ${taipeiFormat(if (timed) "MM/dd HH:mm" else "MM/dd").format(at)} 的資料"

    fun stamp(fetched: Instant?, day: String? = null): String? =
        fetched?.let { taipeiFormat("yyyy/MM/dd HH:mm").format(it) } ?: day?.let(::slashDay)
}

/** The move in price units: the quote's own, else worked out from the percentage (iPhone `Quote.changeAmount`). */
val com.sonia.etftogo.core.models.Quote.changeAmount: Double?
    get() {
        change?.let { return it }
        val percent = changePercent ?: return null
        if (percent <= -100) return null
        return price * percent / (100 + percent)
    }
