package com.sonia.etftogo.ui.dividends

import com.sonia.etftogo.core.analytics.EligibleShares
import com.sonia.etftogo.core.game.YearMonth
import com.sonia.etftogo.core.models.Dividend
import com.sonia.etftogo.core.models.DividendSource
import com.sonia.etftogo.core.models.DividendStatus
import com.sonia.etftogo.core.models.Holding
import com.sonia.etftogo.core.models.Portfolio
import com.sonia.etftogo.core.sources.OfficialDistribution
import com.sonia.etftogo.core.sources.OfficialDividends
import com.sonia.etftogo.core.sources.SplitEvent
import com.sonia.etftogo.core.support.DataChecks
import com.sonia.etftogo.core.support.decimal
import com.sonia.etftogo.core.support.money
import com.sonia.etftogo.core.support.shown
import com.sonia.etftogo.core.support.plainNumber
import com.sonia.etftogo.core.support.swiftDescription
import com.sonia.etftogo.core.support.swiftRounded
import com.sonia.etftogo.core.support.typedNumber
import com.sonia.etftogo.ui.records.AppNotice
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID
import kotlin.math.truncate

/** iPhone UUIDs travel in routes as their upper-case text (iPhone `uuidString`). */
internal fun UUID.routeID(): String = toString().uppercase()

/** A route's id back to a UUID, in either case; null for anything else. */
internal fun routeUUID(text: String?): UUID? = text?.let { com.sonia.etftogo.core.support.parseUUID(it) }

/** "10/22 除息・11/11 發放・每單位 1.35 元" for an official distribution (iPhone `officialSummary`). */
fun officialSummary(event: OfficialDistribution, separator: String = "・"): String {
    val ex = event.ex.takeLast(5).replace("-", "/")
    val pay = if (event.pay.isEmpty()) "" else "$separator${event.pay.takeLast(5).replace("-", "/")} 發放"
    val amount = event.amount?.let { "每單位 ${decimal(it)} 元" } ?: "金額待公布"
    return "$ex 除息$pay$separator$amount"
}

/** 入帳 / 發放 / 預估 after a record's day on the lists (iPhone `verb`). */
fun dividendVerb(item: Dividend): String = when (item.status) {
    DividendStatus.PAID -> "入帳"
    DividendStatus.ANNOUNCED -> "發放"
    DividendStatus.ESTIMATED -> "預估"
}

/** "2026年11月配息" (iPhone `dividendMonthTitle`). */
fun dividendMonthTitle(date: Instant, zone: ZoneId = ZoneId.systemDefault()): String =
    date.atZone(zone).let { "${it.year}年${it.monthValue}月配息" }

/** Official ex-days of held codes from a week back, not yet recorded, by ex-date (iPhone `officialForHoldings`). */
fun heldOfficial(p: Portfolio, official: OfficialDividends, now: Instant): List<Pair<Holding, OfficialDistribution>> =
    AppNotice.officialForHoldings(p, official, now).sortedBy { it.second.ex }

/** The shares a dividend record is for: the holding it was recorded from, else every holding of the code (iPhone `dividendShares`). */
fun dividendShares(p: Portfolio, symbol: String, holding: UUID?): Double {
    if (holding != null) p.holdings.firstOrNull { it.id == holding && it.symbol == symbol }?.let { return it.shares }
    return p.holdings.filter { it.symbol == symbol }.sumOf { it.shares }
}

/**
 * 符合資格股數 for a record (iPhone `eligibleShares`): with its ex-date known ([exDay], a Taipei day), the shares held at
 * the close before it ([EligibleShares]); without one, the shares held now ([dividendShares]).
 */
fun eligibleShares(p: Portfolio, symbol: String, holding: UUID?, exDay: String?, today: String, splits: List<SplitEvent> = emptyList(),
                   price: Pair<Double, String>? = null): Double =
    if (exDay == null) dividendShares(p, symbol, holding)
    else EligibleShares.beforeExDate(p, symbol, exDay, today, holding, splits, price?.first, price?.second)

/**
 * 配息's figures for the current year (iPhone `DividendYear`): received so far, in how many payments, the months that had
 * one, and the same period of last year. Only received (paid) records count.
 */
data class DividendYear(val total: Double = 0.0, val count: Int = 0, val months: Set<Int> = emptySet(), val previous: Double = 0.0) {
    /** 「領了 7 次 · 比去年多 1,920」; just the count when last year's same period had nothing to compare with. */
    fun tag(hidden: Boolean): String {
        val times = "領了 $count 次"
        if (!(previous > 0)) return times
        val difference = swiftRounded(total - previous)
        if (difference == 0.0) return "$times · 和去年同期一樣"
        return "$times · 比去年${if (difference > 0) "多" else "少"} ${shown(money(Math.abs(difference)), hidden)}"
    }

    companion object {
        fun of(dividends: List<Dividend>, now: Instant, zone: ZoneId = ZoneId.systemDefault()): DividendYear {
            val year = now.atZone(zone).year
            val paid = dividends.filter { it.status == DividendStatus.PAID }
            val thisYear = paid.filter { it.date.atZone(zone).year == year }
            val cutoff = now.atZone(zone).minusYears(1).toInstant()
            val lastYear = paid.filter { it.date.atZone(zone).year == year - 1 && !it.date.isAfter(cutoff) }
            return DividendYear(thisYear.sumOf { it.amount }, thisYear.size, thisYear.map { it.date.atZone(zone).monthValue }.toSet(),
                lastYear.sumOf { it.amount })
        }
    }
}

/**
 * 新手配息頁（沒有配息紀錄也沒有持有）在「記一筆配息」下面的四張卡（iPhone `DividendStarter`，2026-12-13 改版）：
 * 有紀錄的配息頁會連到的四區，順序固定，每張說明之後這裡會出現什麼，並給一個下一步。卡片裡沒有任何數字，
 * 所以新手不會看到 NT$ 0（R15）。
 */
data class DividendStarter(val kind: Kind, val title: String, val detail: String, val step: Step, val stepTitle: String) {
    enum class Kind(val rawValue: String) { CALENDAR("calendar"), RECENT("recent"), MONTH("month"), YEAR("year") }

    enum class Step {
        /** 配息行事曆：自選的代號已經標好除息、發放日。 */
        OPEN_CALENDAR,
        /** 找 ETF：先挑要看或要放進怪獸的 ETF。 */
        FIND_ETF,
        /** 新增持有（「＋ 加一檔」）。 */
        ADD_HOLDING,
        /** 記一筆配息的表單。 */
        LOG_DIVIDEND,
    }

    val id: String get() = kind.rawValue

    companion object {
        /**
         * [watching]：自選裡有沒有代號。有的話，還沒持有或記錄前行事曆就能顯示它的除息與發放日；
         * 沒有的話行事曆會是空的，所以下一步改成去找 ETF。
         */
        fun sections(watching: Boolean): List<DividendStarter> = Kind.entries.map { kind ->
            when (kind) {
                Kind.CALENDAR -> if (watching)
                    DividendStarter(kind, "配息行事曆", "你自選的 ETF，除息日與發放日會標在月曆上，一個月一頁。", Step.OPEN_CALENDAR, "打開行事曆")
                else
                    DividendStarter(kind, "配息行事曆", "自選或放進怪獸的 ETF，除息日與發放日會標在月曆上，一個月一頁。", Step.FIND_ETF, "去找 ETF")
                Kind.RECENT -> DividendStarter(kind, "近期配息",
                    "記下的配息會依已入帳、已公告、預估分好；怪獸裡的 ETF 有新的官方公告，也會列在這裡一鍵加入。", Step.ADD_HOLDING, "＋ 加一檔")
                Kind.MONTH -> DividendStarter(kind, "本月股息", "這個月已領與待領的配息，會分開加總。", Step.LOG_DIVIDEND, "記這個月的配息")
                Kind.YEAR -> DividendStarter(kind, "年度配息統計",
                    "每個月領到的配息會畫成長條圖，也能匯出 CSV；以前領過的配息也可以補記。", Step.LOG_DIVIDEND, "補記以前的配息")
            }
        }
    }
}

/**
 * A coming ex-dividend of a held ETF (iPhone `UpcomingDividend`): the day, the amount per unit and an estimate for the
 * shares held, one per code and ex-date whatever the number of brokers holding it.
 */
data class UpcomingDividend(val symbol: String, val ex: String, val perShare: Double?, val shares: Double, val holding: UUID?) {
    val id: String get() = "$symbol-$ex"

    /** Before tax and fees, so the page marks it 「≈」. */
    val estimate: Double? get() = perShare?.let { swiftRounded(it * shares) }

    companion object {
        /**
         * Announced ex-dates from [today] on, one row per code and ex-date. One already logged drops out: a record of the
         * code with that ex-date, or an announced or estimated record dated on or after the ex-date.
         */
        fun from(entries: List<Pair<Holding, OfficialDistribution>>, today: String, logged: List<Dividend> = emptyList()): List<UpcomingDividend> {
            fun isLogged(symbol: String, ex: String) = logged.any {
                it.symbol == symbol && (it.exDate?.let(DataChecks::day) == ex || (it.status != DividendStatus.PAID && DataChecks.day(it.date) >= ex))
            }
            val result = mutableListOf<UpcomingDividend>()
            for ((holding, event) in entries) {
                if (event.ex < today || isLogged(holding.symbol, event.ex)) continue
                val i = result.indexOfFirst { it.symbol == holding.symbol && it.ex == event.ex }
                if (i >= 0) {
                    val old = result[i]
                    result[i] = old.copy(shares = old.shares + holding.shares, holding = null)
                } else {
                    result += UpcomingDividend(holding.symbol, event.ex, event.amount, holding.shares, holding.id)
                }
            }
            return result.sortedWith(compareBy({ it.ex }, { it.symbol }))
        }
    }
}

/** 近期配息's records: the last 45 days, oldest first, and the four tabs (iPhone `RecentDividendsView`). */
object RecentDividends {
    val tabs = listOf("全部", "已入帳", "已公告", "預估")

    fun groups(dividends: List<Dividend>, now: Instant, zone: ZoneId = ZoneId.systemDefault()): List<List<Dividend>> {
        val from = now.atZone(zone).toLocalDate().minusDays(45).atStartOfDay(zone).toInstant()
        val all = dividends.filter { !it.date.isBefore(from) }.sortedBy { it.date }
        return listOf(all, all.filter { it.status == DividendStatus.PAID }, all.filter { it.status == DividendStatus.ANNOUNCED },
            all.filter { it.status == DividendStatus.ESTIMATED })
    }

    fun footer(official: OfficialDividends): String = "官方公告資料日 ${official.sources["twse"] ?: "內建"}，可到「設定 › 資料更新」立即更新。"
}

/** 本月股息's lists (iPhone `MonthDividendsView`). */
object MonthDividends {
    data class Lists(val paid: List<Dividend>, val pending: List<Dividend>, val history: List<Dividend>)

    fun of(dividends: List<Dividend>, month: YearMonth, zone: ZoneId = ZoneId.systemDefault()): Lists {
        val entries = dividends.filter { YearMonth.of(it.date, zone) == month }.sortedBy { it.date }
        val start = LocalDate.of(month.year, month.month, 1).atStartOfDay(zone).toInstant()
        val history = dividends.filter { it.status == DividendStatus.PAID && it.date.isBefore(start) }.sortedByDescending { it.date }.take(3)
        return Lists(entries.filter { it.status == DividendStatus.PAID }, entries.filter { it.status != DividendStatus.PAID }, history)
    }

    /** "2026年 11月" (iPhone `MonthSwitcher`). */
    fun title(month: YearMonth): String = "${month.year}年 ${month.month}月"
}

/** 年度配息統計's figures and CSV (iPhone `YearDividendsView`). */
data class YearDividends(
    val items: List<Dividend>,
    val total: Double,
    val previous: Double,
    /** Received per month, January first. */
    val months: List<Double>,
    /** This month in the current year, else the year's biggest month (1–12). */
    val highlight: Int,
) {
    /** Against the same period of last year, in percent; null without anything last year. */
    val change: Double? get() = if (previous > 0) (total / previous - 1) * 100 else null

    companion object {
        val csvHeader = listOf("入帳日期", "代號", "名稱", "除息日", "每單位配息", "股數", "扣繳費用", "入帳金額", "紀錄類型", "備註")

        fun of(dividends: List<Dividend>, year: Int, now: Instant, zone: ZoneId = ZoneId.systemDefault()): YearDividends {
            val paid = dividends.filter { it.status == DividendStatus.PAID }
            val inYear = paid.filter { it.date.atZone(zone).year == year }.sortedByDescending { it.date }
            val current = now.atZone(zone).year
            val base = if (year == current) now.atZone(zone) else LocalDate.of(year, 12, 31).atStartOfDay(zone)
            val cutoff = base.minusYears(1).toInstant()
            val previous = paid.filter { it.date.atZone(zone).year == year - 1 && !it.date.isAfter(cutoff) }.sumOf { it.amount }
            val months = (1..12).map { m -> inYear.filter { it.date.atZone(zone).monthValue == m }.sumOf { it.amount } }
            val highlight = if (year == current) now.atZone(zone).monthValue else months.indexOf(months.maxOrNull() ?: 0.0).coerceAtLeast(0) + 1
            return YearDividends(inYear, inYear.sumOf { it.amount }, previous, months, highlight)
        }

        /** 「配息紀錄-2026.csv」. */
        fun fileName(year: Int): String = "配息紀錄-$year.csv"

        /** The CSV as iPhone writes it: a BOM, quoted cells, CRLF lines, oldest first. */
        fun csv(items: List<Dividend>, name: (String) -> String): String {
            fun quote(text: String) = "\"" + text.replace("\"", "\"\"") + "\""
            val lines = mutableListOf(csvHeader.joinToString(","))
            for (x in items.sortedBy { it.date }) {
                val cells = listOf(DataChecks.day(x.date), x.symbol, name(x.symbol), x.exDate?.let(DataChecks::day) ?: "",
                    x.perShare?.let(::swiftDescription) ?: "", x.shares?.let(::swiftDescription) ?: "", swiftDescription(x.deduction ?: 0.0),
                    swiftDescription(x.amount), x.source ?: "", x.note ?: "")
                lines += cells.joinToString(",") { quote(it) }
            }
            return "﻿" + lines.joinToString("\r\n")
        }
    }
}

/** One holding's records (iPhone `HoldingDividendsView.records` / `byYear`). */
object HoldingDividends {
    data class Year(val year: Int, val items: List<Dividend>) {
        /** Only received (paid) records count, as on 配息. */
        val received: Double get() = items.filter { it.status == DividendStatus.PAID }.sumOf { it.amount }
    }

    /** Its code's records filed against it or against no holding, newest first. */
    fun records(holding: Holding, dividends: List<Dividend>): List<Dividend> =
        dividends.filter { it.symbol == holding.symbol && (it.holdingID == null || it.holdingID == holding.id) }.sortedByDescending { it.date }

    fun byYear(records: List<Dividend>, zone: ZoneId = ZoneId.systemDefault()): List<Year> =
        records.groupBy { it.date.atZone(zone).year }.entries.sortedByDescending { it.key }
            .map { (year, items) -> Year(year, items.sortedByDescending { it.date }) }
}

/** One mark on 配息行事曆 (iPhone `DividendCalendarItem`). */
data class DividendCalendarItem(
    val kind: Kind,
    val symbol: String,
    /** "2026-11-18" (Taipei). */
    val day: String,
    /** A record's amount; an announcement's amount per unit, null while not published. */
    val amount: Double?,
    /** An announcement's ex-date, which 記一筆 fills the form from; null for records. */
    val ex: String?,
    /** Whether the code is held: only those can be logged. */
    val held: Boolean,
) {
    sealed interface Kind {
        data class Record(val id: UUID, val status: DividendStatus) : Kind
        data object ExDay : Kind
        data object PayDay : Kind
    }

    val id: String get() = when (kind) {
        is Kind.Record -> "record-${kind.id.routeID()}"
        Kind.ExDay -> "ex-$symbol-${ex ?: day}"
        Kind.PayDay -> "pay-$symbol-${ex ?: day}"
    }
    val isRecord: Boolean get() = kind is Kind.Record
}

/** 配息行事曆's arithmetic (iPhone `DividendCalendar`). */
object DividendCalendar {
    val weekdays = listOf("日", "一", "二", "三", "四", "五", "六")
    private val weekdayNames = listOf("週日", "週一", "週二", "週三", "週四", "週五", "週六")

    /**
     * The marks of [month] by day: the viewer's records on their payment day and the official ex-dividend and payment
     * days of [held] and [watched] codes. An announcement already logged leaves only the record. Within a day: records,
     * then ex-dividend days, then payment days, each by code.
     */
    fun items(month: YearMonth, records: List<Dividend>, official: Map<String, List<OfficialDistribution>>,
              held: Set<String>, watched: Set<String>): Map<String, List<DividendCalendarItem>> {
        val prefix = month.key + "-"
        val result = linkedMapOf<String, MutableList<DividendCalendarItem>>()
        for (record in records) {
            val day = DataChecks.day(record.date)
            if (!day.startsWith(prefix)) continue
            result.getOrPut(day) { mutableListOf() } += DividendCalendarItem(DividendCalendarItem.Kind.Record(record.id, record.status),
                record.symbol, day, record.amount, null, record.symbol in held)
        }
        for (symbol in (held + watched).sorted()) {
            for (event in official[symbol] ?: emptyList()) {
                if (isLogged(event, symbol, records)) continue
                val isHeld = symbol in held
                if (event.ex.startsWith(prefix)) {
                    result.getOrPut(event.ex) { mutableListOf() } += DividendCalendarItem(DividendCalendarItem.Kind.ExDay, symbol, event.ex, event.amount, event.ex, isHeld)
                }
                if (event.pay.isNotEmpty() && event.pay.startsWith(prefix)) {
                    result.getOrPut(event.pay) { mutableListOf() } += DividendCalendarItem(DividendCalendarItem.Kind.PayDay, symbol, event.pay, event.amount, event.ex, isHeld)
                }
            }
        }
        return result.mapValues { (_, list) -> list.sortedWith(compareBy({ rank(it) }, { it.symbol })) }
    }

    /** The month's cells, Sunday first: empty cells before day 1, then the days. */
    fun grid(month: YearMonth): Pair<Int, Int> {
        val first = LocalDate.of(month.year, month.month, 1)
        return (first.dayOfWeek.value % 7) to first.lengthOfMonth()
    }

    /** "2026-11-08" for day 8 of November 2026. */
    fun key(month: YearMonth, day: Int): String = "%04d-%02d-%02d".format(java.util.Locale.ROOT, month.year, month.month, day)

    /** The day listed when none is picked: today in this month, else the month's first marked day. */
    fun defaultDay(marks: Map<String, List<DividendCalendarItem>>, today: String, month: YearMonth): String? =
        if (today.startsWith(month.key + "-")) today else marks.keys.sorted().firstOrNull()

    /** "11 月 18 日 週三", read from the Taipei day key. */
    fun dayTitle(day: String): String {
        val date = runCatching { LocalDate.parse(day) }.getOrNull() ?: return day
        return "${date.monthValue} 月 ${date.dayOfMonth} 日 ${weekdayNames[date.dayOfWeek.value % 7]}"
    }

    /** 已入帳 / 預計發放 / 預估 before a record's amount. */
    fun verb(status: DividendStatus): String = when (status) {
        DividendStatus.PAID -> "已入帳"
        DividendStatus.ANNOUNCED -> "預計發放"
        DividendStatus.ESTIMATED -> "預估"
    }

    /** 「每單位 1.35 元」, with the ex-date on a payment day. */
    fun announcement(item: DividendCalendarItem): String {
        val amount = item.amount?.let { "每單位 ${decimal(it)} 元" } ?: "金額待公布"
        val ex = item.ex
        if (item.kind != DividendCalendarItem.Kind.PayDay || ex == null) return amount
        return "${ex.takeLast(5).replace("-", "/")} 除息 · $amount"
    }

    /** What TalkBack reads for a day. */
    fun spoken(month: YearMonth, number: Int, items: List<DividendCalendarItem>, isToday: Boolean): String {
        val parts = mutableListOf("${month.month} 月 $number 日")
        if (isToday) parts += "今天"
        val records = items.count { it.isRecord }
        val exDays = items.count { it.kind == DividendCalendarItem.Kind.ExDay }
        val payDays = items.count { it.kind == DividendCalendarItem.Kind.PayDay }
        if (records > 0) parts += "$records 筆紀錄"
        if (exDays > 0) parts += "$exDays 檔除息"
        if (payDays > 0) parts += "$payDays 檔發放"
        return parts.joinToString("，")
    }

    /** The holding to record against when only one holds the code. */
    fun onlyHolding(holdings: List<Holding>, symbol: String): UUID? = holdings.filter { it.symbol == symbol }.singleOrNull()?.id

    private fun isLogged(event: OfficialDistribution, symbol: String, records: List<Dividend>): Boolean = records.any { record ->
        record.symbol == symbol && (record.exDate?.let(DataChecks::day) == event.ex || (event.pay.isNotEmpty() && DataChecks.day(record.date) == event.pay))
    }

    private fun rank(item: DividendCalendarItem): Int = when (item.kind) {
        is DividendCalendarItem.Kind.Record -> 0
        DividendCalendarItem.Kind.ExDay -> 1
        DividendCalendarItem.Kind.PayDay -> 2
    }
}

/**
 * 新增配息紀錄 / 編輯配息紀錄's fields as typed and its rules (iPhone `DividendFormView`'s `preview`, `load`, `apply`,
 * `fillShares` and `save`).
 */
data class DividendFormState(
    val symbol: String = "",
    val shares: String = "",
    val perShare: String = "",
    val date: Instant,
    val hasExDate: Boolean = false,
    val exDate: Instant,
    val deduction: String = "",
    val source: DividendSource = DividendSource.BROKER,
    val note: String = "",
    val total: String = "",
    val legacy: Boolean = false,
    /** 帶入 of an announcement without a payment day: the date is the viewer's to set. */
    val needsPayDate: Boolean = false,
    /** The shares text the form filled in from the holdings (not typed): a later ex-date may fill it again. */
    val filledShares: String? = null,
    /** Whether [filledShares] was counted back to the day before the ex-date and differs from the shares held now. */
    val countedBack: Boolean = false,
) {
    sealed interface Result {
        data class Ok(val dividend: Dividend) : Result
        data class Error(val text: String) : Result
    }

    val code: String get() = symbol.trim().uppercase()

    /** 「應得股息 1,350 元 − 扣繳 10 元 ＝ 實際入帳 1,340 元」, once shares and the amount per unit are in. */
    val preview: String? get() {
        // Read as 儲存 reads them ([build]), with the phone region's decimal separator: 「1,000」 股 shows its preview too.
        val s = typedNumber(shares) ?: return null
        val p = typedNumber(perShare) ?: return null
        if (!(s > 0 && p > 0)) return null
        val gross = swiftRounded(s * p)
        val ded = typedNumber(deduction) ?: 0.0
        return "應得股息 ${money(gross)} 元${if (ded > 0) " − 扣繳 ${money(ded)} 元" else ""} ＝ ${if (source == DividendSource.BROKER) "實際入帳" else "預計入帳"} ${money(gross - ded)} 元"
    }

    /** The ex-date as the Taipei day the records file it under, when the form has one. */
    val exDay: String? get() = if (hasExDate) DataChecks.day(exDate) else null

    /** The shares are still the form's own (empty, or as it filled them in), not the viewer's: they may be filled again. */
    val sharesUntouched: Boolean get() = shares.isEmpty() || shares == filledShares

    /** 「以除息日前一天持有的股數計算」 under the field: the shares shown are counted back and differ from those held now. */
    val showsCountedBack: Boolean get() = countedBack && shares == filledShares

    /**
     * 帶入: the amount, the days and the type from an announcement; shares from the holdings while still the form's own:
     * [held] at the close before the announced ex-date, [current] held now.
     */
    fun apply(event: OfficialDistribution, today: String, held: Double, current: Double = held): DividendFormState {
        var next = copy(perShare = event.amount?.let { plainNumber(it) } ?: perShare, hasExDate = true, exDate = DataChecks.date(event.ex) ?: exDate)
        val pay = DataChecks.date(event.pay)
        next = if (pay != null) next.copy(date = pay, source = if (event.pay > today) DividendSource.ANNOUNCEMENT else DividendSource.BROKER)
            else next.copy(source = DividendSource.ANNOUNCEMENT, needsPayDate = true)
        return next.refill(held, current)
    }

    /**
     * The shares from the holdings (whole shares): [held] for the record (counted back to the day before the ex-date when
     * there is one), [current] held now. Empty when neither has any (what the form filled in before is taken out); 0
     * when the shares held now were all bought on or after the ex-date.
     */
    fun fillShares(held: Double, current: Double = held): DividendFormState {
        if (!(held > 0) && !(current > 0)) {
            return if (filledShares != null && shares == filledShares) copy(shares = "", filledShares = null, countedBack = false) else this
        }
        val text = held.toLong().toString()
        return copy(shares = text, filledShares = text, countedBack = held.toLong() != current.toLong())
    }

    /** The ex-date changed (or came from 帶入): the shares follow it while they are still the form's own. */
    fun refill(held: Double, current: Double): DividendFormState = if (sharesUntouched) fillShares(held, current) else this

    fun build(existing: Dividend?, holdingID: UUID?): Result {
        if (!DataChecks.code(code)) return Result.Error("請輸入正確的 ETF 代號。")
        if (needsPayDate) return Result.Error("公告沒有發放日，請依投信公告選擇發放日期再儲存。")
        // What was typed, read with the phone region's decimal separator ("0,5" is 0.5 in de-DE).
        val ded = typedNumber(deduction) ?: 0.0
        var item = (existing ?: Dividend(symbol = code, date = date, amount = 0.0, status = source.status)).copy(
            symbol = code, date = date, status = source.status, source = source.rawValue,
            exDate = if (hasExDate) exDate else null, note = if (note.isEmpty()) null else note.take(80),
        )
        if (holdingID != null) item = item.copy(holdingID = holdingID)
        val s = typedNumber(shares)
        val p = typedNumber(perShare)
        item = if (s != null && p != null && s > 0 && p > 0) {
            item.copy(shares = s, perShare = p, deduction = ded, amount = swiftRounded(s * p) - ded)
        } else {
            val value = typedNumber(total)
            if (legacy && value != null && value > 0) item.copy(amount = value) else return Result.Error("請填寫符合資格股數與每股配息金額。")
        }
        return Result.Ok(item)
    }

    companion object {
        /** The form for an existing record (iPhone `load`). */
        fun of(item: Dividend): DividendFormState {
            val source = DividendSource.entries.firstOrNull { it.rawValue == item.source } ?: when (item.status) {
                DividendStatus.PAID -> DividendSource.BROKER
                DividendStatus.ANNOUNCED -> DividendSource.ANNOUNCEMENT
                DividendStatus.ESTIMATED -> DividendSource.ESTIMATE
            }
            val base = DividendFormState(symbol = item.symbol, date = item.date, note = item.note ?: "", source = source,
                hasExDate = item.exDate != null, exDate = item.exDate ?: Instant.now())
            val s = item.shares
            val p = item.perShare
            return if (s != null && p != null) {
                // Plain numbers in the region's decimal mark, never display text: decimal(1500) is "1.500" in de-DE.
                base.copy(shares = plainNumber(s), perShare = plainNumber(p), deduction = item.deduction?.let { plainNumber(it) } ?: "")
            } else base.copy(legacy = true, total = plainNumber(item.amount))
        }

        /** The code's latest announced distribution that has an amount. */
        fun latestOfficial(official: OfficialDividends, code: String): OfficialDistribution? = official.list(code).firstOrNull { it.amount != null }
    }
}
