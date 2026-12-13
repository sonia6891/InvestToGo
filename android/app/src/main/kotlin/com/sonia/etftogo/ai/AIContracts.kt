package com.sonia.etftogo.ai

import com.sonia.etftogo.core.game.DexSeries
import com.sonia.etftogo.core.game.YearMonth
import com.sonia.etftogo.core.importing.PDFHoldings
import com.sonia.etftogo.core.models.ComponentSnapshot
import com.sonia.etftogo.core.models.Dividend
import com.sonia.etftogo.core.models.DividendStatus
import com.sonia.etftogo.core.models.Fund
import com.sonia.etftogo.core.models.Holding
import com.sonia.etftogo.core.models.ResearchMath
import com.sonia.etftogo.core.sources.OfficialDistribution
import com.sonia.etftogo.core.support.DataChecks
import com.sonia.etftogo.core.support.TAIPEI
import com.sonia.etftogo.core.support.money
import com.sonia.etftogo.core.support.swiftRounded
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import java.math.BigDecimal
import java.math.RoundingMode
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.time.Instant
import java.util.Locale
import java.util.UUID
import kotlin.math.abs
import kotlin.math.min

// Port of iPhone App/AI/AIContracts.swift: the JSON the app and the Edge Function `etftogo-ai` exchange (keys camelCase on
// both sides) and the lines each screen shows under 「會送出的資料」. Like the iPhone's JSONEncoder, a missing optional is left
// out (never null) and a whole number is written without a decimal point. Every output decodes leniently.

// MARK: - How much is sent

/** iPhone `AIText`: lengths in UTF-16 units, as the Edge Function (JavaScript) counts them. */
object AIText {
    /** The longest start of [text] within [limit] UTF-16 units, cut between characters. */
    fun prefix(text: String, limit: Int): String = PDFHoldings.prefixUtf16(text, limit)

    /** The length of a value's JSON in UTF-16 units (kotlinx writes it as JavaScript's JSON.stringify does). */
    fun jsonLength(value: JsonElement): Int = value.toString().length

    /** The most of [count] items that can be kept with `length(kept)` at most [limit]; 0 when even none fits. */
    fun most(count: Int, limit: Int, length: (Int) -> Int): Int {
        var low = 0
        var high = count
        while (low < high) {
            val middle = (low + high + 1) / 2
            if (length(middle) <= limit) low = middle else high = middle - 1
        }
        return low
    }

    /** The line 「會送出的資料」 shows when `fitted` left funds out. */
    fun leftOutLine(count: Int): String = "另有 $count 檔占比較小的持股沒有送出（資料太長）"
}

/** A number as the iPhone's JSONEncoder writes it: 1000 not 1000.0. */
internal fun jsonNumber(value: Double): JsonPrimitive =
    if (value.isFinite() && value == Math.rint(value) && abs(value) < 1e15) JsonPrimitive(value.toLong()) else JsonPrimitive(value)

/** iPhone `AIFormat`. */
object AIFormat {
    private val decimalFormat = ThreadLocal.withInitial {
        DecimalFormat("#,##0.###", DecimalFormatSymbols.getInstance(Locale.TAIWAN)).apply { roundingMode = RoundingMode.HALF_EVEN }
    }

    /** 0.423 → 「42%」. */
    fun percent(share: Double): String = "${swiftRounded(share * 100).toInt()}%"

    /** 1000 → 「1,000」, 12.5 → 「12.5」. */
    fun shares(value: Double): String = if (value == swiftRounded(value)) money(value) else decimal(value)

    /** Up to 3 decimals, no trailing zeros. */
    fun decimal(value: Double): String = if (value.isFinite()) decimalFormat.get().format(BigDecimal.valueOf(value)) else value.toString()
}

// MARK: - Output decoding helpers (iPhone `KeyedDecodingContainer.text/number/texts/list`)

internal object Lenient {
    fun text(o: JsonObject, key: String): String = ((o[key] as? JsonPrimitive)?.takeIf { it.isString })?.content ?: ""
    fun number(o: JsonObject, key: String): Double = ((o[key] as? JsonPrimitive)?.takeIf { !it.isString })?.doubleOrNull ?: 0.0
    /** A list of strings, or nothing when any entry is not one (Swift decodes `[String]` whole or not at all). */
    fun texts(o: JsonObject, key: String): List<String> {
        val array = o[key] as? JsonArray ?: return emptyList()
        if (!array.all { it is JsonPrimitive && it.isString }) return emptyList()
        return array.map { (it as JsonPrimitive).content }
    }
    /** A list of objects, or nothing when any entry is not one. */
    fun objects(o: JsonObject, key: String): List<JsonObject> {
        val array = o[key] as? JsonArray ?: return emptyList()
        if (!array.all { it is JsonObject }) return emptyList()
        return array.map { it as JsonObject }
    }
}

// MARK: - ask (問怪獸)

/** One line of a 問怪獸 conversation. Only `role` and `content` go to the server. */
data class AIChatMessage(val role: Role, val content: String, val id: UUID = UUID.randomUUID()) {
    enum class Role(val raw: String) { USER("user"), ASSISTANT("assistant") }
    fun json(): JsonObject = buildJsonObject { put("role", role.raw); put("content", content) }
}

/**
 * What 問怪獸 (and 組合體檢) sends about the pocket: exactly what the screen lists under 「會送出的資料」. Without amounts no
 * dollar figure is in it, only codes, names, shares and shares of the whole.
 */
data class AIPocketContext(
    /** 「2026-12-06」, Taiwan time. */
    val asOf: String,
    /** "value" when every fund has a price, else "cost". */
    val weightBasis: String,
    val funds: List<PocketFund>,
    val series: List<Slice>,
    val dividendCount12Months: Int,
    val dividends12Months: Double?,
    val dividendsByMonth: List<Month>,
    val amountsIncluded: Boolean,
    val fundsLeftOut: Int? = null,
) {
    data class PocketFund(val code: String, val name: String, val series: String, val shares: Double, val cost: Double?, val value: Double?, val weight: Double)
    data class Slice(val series: String, val weight: Double)
    data class Month(val month: String, val amount: Double)

    fun json(): JsonObject = buildJsonObject {
        put("asOf", asOf)
        put("weightBasis", weightBasis)
        putJsonArray("funds") {
            funds.forEach { f ->
                addJsonObject {
                    put("code", f.code); put("name", f.name); put("series", f.series); put("shares", jsonNumber(f.shares))
                    f.cost?.let { put("cost", jsonNumber(it)) }
                    f.value?.let { put("value", jsonNumber(it)) }
                    put("weight", jsonNumber(f.weight))
                }
            }
        }
        putJsonArray("series") { series.forEach { s -> addJsonObject { put("series", s.series); put("weight", jsonNumber(s.weight)) } } }
        put("dividendCount12Months", dividendCount12Months)
        dividends12Months?.let { put("dividends12Months", jsonNumber(it)) }
        putJsonArray("dividendsByMonth") { dividendsByMonth.forEach { m -> addJsonObject { put("month", m.month); put("amount", jsonNumber(m.amount)) } } }
        put("amountsIncluded", amountsIncluded)
        fundsLeftOut?.let { put("fundsLeftOut", it) }
    }

    /** The lines 「會送出的資料」 shows: one per fund, the series, the dividends. Nothing is sent that is not here. */
    val lines: List<String> get() {
        val out = funds.map { f ->
            var line = "${f.code} ${f.name}（${f.series}）${AIFormat.shares(f.shares)} 股，占 ${AIFormat.percent(f.weight)}"
            if (f.value != null) line += "，市值約 NT$${money(f.value)}" else if (f.cost != null) line += "，成本 NT$${money(f.cost)}"
            line
        }.toMutableList()
        fundsLeftOut?.takeIf { it > 0 }?.let { out.add(AIText.leftOutLine(it)) }
        if (series.isNotEmpty()) out.add("類型占比：" + series.joinToString("、") { "${it.series} ${AIFormat.percent(it.weight)}" })
        var dividendLine = "近 12 個月入帳配息 $dividendCount12Months 筆"
        dividends12Months?.let { dividendLine += "，共 NT$${money(it)}" }
        out.add(dividendLine)
        out.add(if (weightBasis == "value") "占比用市值計算" else "占比用成本計算（有的持股還沒有價格）")
        return out
    }

    /** The pocket as it is sent: whole when it fits; otherwise the smallest funds are left out and counted. */
    fun fitted(limit: Int = SEND_LIMIT): AIPocketContext {
        if (AIText.jsonLength(json()) <= limit) return this
        return keeping(AIText.most(funds.size, limit) { AIText.jsonLength(keeping(it).json()) })
    }

    private fun keeping(count: Int): AIPocketContext {
        val kept = funds.take(count)
        val left = (fundsLeftOut ?: 0) + funds.size - kept.size
        return copy(funds = kept, fundsLeftOut = if (left > 0) left else null)
    }

    companion object {
        /** The server's 5,000 (LIMITS.askPocket), less room for numbers JavaScript may spell longer. */
        const val SEND_LIMIT = 4_800

        private class Group(val code: String, val name: String, val series: String, var shares: Double, var cost: Double, var value: Double, var priced: Boolean)

        /**
         * The pocket as 問怪獸 and 組合體檢 send it. Lots of one code are added together. [value] is a lot's worth at the
         * latest price (null without one); [fund] names its code and series.
         */
        fun make(holdings: List<Holding>, dividends: List<Dividend>, fund: (Holding) -> Fund, value: (Holding) -> Double?,
                 amounts: Boolean, now: Instant): AIPocketContext {
            val groups = mutableListOf<Group>()
            val index = mutableMapOf<String, Int>()
            for (h in holdings) {
                val worth = value(h)
                val at = index[h.symbol]
                if (at != null) {
                    val g = groups[at]
                    g.shares += h.shares; g.cost += h.cost; g.value += worth ?: 0.0; g.priced = g.priced && worth != null
                } else {
                    val info = fund(h)
                    index[h.symbol] = groups.size
                    groups.add(Group(h.symbol, info.name, DexSeries.of(info).rawValue, h.shares, h.cost, worth ?: 0.0, worth != null))
                }
            }
            val valueTotal = groups.sumOf { it.value }
            val byValue = groups.isNotEmpty() && groups.all { it.priced } && valueTotal > 0
            val total = if (byValue) valueTotal else groups.sumOf { it.cost }
            val funds = groups.map { g ->
                val held = if (byValue) g.value else g.cost
                val part = if (total > 0) held / total else 0.0
                PocketFund(g.code, g.name, g.series, g.shares,
                    cost = if (amounts) swiftRounded(g.cost) else null,
                    value = if (amounts && g.priced) swiftRounded(g.value) else null,
                    weight = swiftRounded(part * 1000) / 1000)
            }.sortedWith { a, b -> if (a.weight == b.weight) a.code.compareTo(b.code) else b.weight.compareTo(a.weight) }

            val slices = linkedMapOf<String, Double>()
            funds.forEach { slices[it.series] = (slices[it.series] ?: 0.0) + it.weight }
            val series = slices.map { Slice(it.key, swiftRounded(it.value * 1000) / 1000) }
                .sortedWith { a, b -> if (a.weight == b.weight) a.series.compareTo(b.series) else b.weight.compareTo(a.weight) }

            val yearAgo = now.atZone(TAIPEI).minusYears(1).toInstant()
            val paid = dividends.filter { it.status == DividendStatus.PAID && it.date > yearAgo && it.date <= now }
            val months = sortedMapOf<String, Double>()
            paid.forEach { val k = YearMonth.of(it.date).key; months[k] = (months[k] ?: 0.0) + it.amount }
            return AIPocketContext(
                asOf = DataChecks.day(now),
                weightBasis = if (byValue) "value" else "cost",
                funds = funds,
                series = series,
                dividendCount12Months = paid.size,
                dividends12Months = if (amounts) swiftRounded(paid.sumOf { it.amount }) else null,
                dividendsByMonth = if (amounts) months.map { Month(it.key, swiftRounded(it.value)) } else emptyList(),
                amountsIncluded = amounts,
            )
        }
    }
}

/** The rules of a 問怪獸 request (iPhone `AskPocket`). */
object AskPocket {
    /** The longest question, in UTF-16 units (LIMITS.askQuestion). */
    const val QUESTION_LIMIT = 500
    /** The most turns sent (LIMITS.askTurns). */
    const val TURN_LIMIT = 11
    /** An earlier answer sent back is cut to this (LIMITS.askReply). */
    const val REPLY_LIMIT = 1_200
    /** All the turns sent together (LIMITS.askConversation). */
    const val CONVERSATION_LIMIT = 6_000

    /**
     * The turns sent, the way the server keeps them: the last 11, each cut to its limit, the oldest dropped while all of
     * them pass 6,000, and none kept before the person's first question.
     */
    fun history(messages: List<AIChatMessage>): List<AIChatMessage> {
        val recent = messages.takeLast(TURN_LIMIT).map { m ->
            val limit = if (m.role == AIChatMessage.Role.USER) QUESTION_LIMIT else REPLY_LIMIT
            m.copy(content = AIText.prefix(m.content, limit).trim())
        }.filter { it.content.isNotEmpty() }.toMutableList()
        var total = recent.sumOf { it.content.length }
        while (total > CONVERSATION_LIMIT && recent.isNotEmpty()) total -= recent.removeAt(0).content.length
        while (recent.firstOrNull()?.role == AIChatMessage.Role.ASSISTANT) recent.removeAt(0)
        return recent
    }

    /** Ready-made questions for an empty conversation: concepts and the person's own records, never a pick. */
    val suggestions = listOf("我的怪獸哪一類占比最高？", "近一年的配息集中在哪幾個月？", "什麼是市值型 ETF？")
}

/** The reply to 問怪獸. */
data class AIAskReply(val reply: String) {
    companion object { fun from(o: JsonObject) = AIAskReply(Lenient.text(o, "reply")) }
}

// MARK: - checkup (組合體檢)

/**
 * The figures 組合體檢 works out on the phone and sends: shares of the pocket, the published fee rates, how much the held
 * funds' holdings overlap, and the months each fund went ex-dividend in the past year. No dollar amount, no score.
 */
data class AICheckupFacts(
    val weightBasis: String,
    val funds: List<CheckupFund>,
    val series: List<AIPocketContext.Slice>,
    val overlaps: List<Pair>,
    val weightedFeePercent: Double?,
    val feeKnownWeight: Double,
    val payMonths: List<MonthCount>,
    val fundsLeftOut: Int? = null,
) {
    data class CheckupFund(val code: String, val name: String, val series: String, val weight: Double, val annualFeePercent: Double?, val payMonths: List<Int>)
    data class Pair(val a: String, val b: String, val sharedStocks: Int, val sharedWeightPercent: Double)
    data class MonthCount(val month: Int, val funds: Int)

    fun json(): JsonObject = buildJsonObject {
        put("weightBasis", weightBasis)
        putJsonArray("funds") {
            funds.forEach { f ->
                addJsonObject {
                    put("code", f.code); put("name", f.name); put("series", f.series); put("weight", jsonNumber(f.weight))
                    f.annualFeePercent?.let { put("annualFeePercent", jsonNumber(it)) }
                    putJsonArray("payMonths") { f.payMonths.forEach { add(JsonPrimitive(it)) } }
                }
            }
        }
        putJsonArray("series") { series.forEach { s -> addJsonObject { put("series", s.series); put("weight", jsonNumber(s.weight)) } } }
        putJsonArray("overlaps") {
            overlaps.forEach { p ->
                addJsonObject { put("a", p.a); put("b", p.b); put("sharedStocks", p.sharedStocks); put("sharedWeightPercent", jsonNumber(p.sharedWeightPercent)) }
            }
        }
        weightedFeePercent?.let { put("weightedFeePercent", jsonNumber(it)) }
        put("feeKnownWeight", jsonNumber(feeKnownWeight))
        putJsonArray("payMonths") { payMonths.forEach { m -> addJsonObject { put("month", m.month); put("funds", m.funds) } } }
        fundsLeftOut?.let { put("fundsLeftOut", it) }
    }

    /** The lines 「會送出的資料」 shows. */
    val lines: List<String> get() {
        val out = funds.map { f ->
            var line = "${f.code} ${f.name}（${f.series}）占 ${AIFormat.percent(f.weight)}"
            f.annualFeePercent?.let { line += "，年度總費用率 ${AIFormat.decimal(it)}%" }
            if (f.payMonths.isNotEmpty()) line += "，除息月份 " + f.payMonths.joinToString("、") { "$it 月" }
            line
        }.toMutableList()
        fundsLeftOut?.takeIf { it > 0 }?.let { out.add(AIText.leftOutLine(it)) }
        overlaps.take(5).forEach { out.add("${it.a} × ${it.b}：共同持股 ${it.sharedStocks} 檔，重疊權重約 ${AIFormat.decimal(it.sharedWeightPercent)}%") }
        weightedFeePercent?.let { out.add("有公布費用的部分（占 ${AIFormat.percent(feeKnownWeight)}）加權費用率約 ${AIFormat.decimal(it)}%") }
        return out
    }

    /** The facts as they are sent: whole when they fit; otherwise the smallest funds go, with the overlaps that name them. */
    fun fitted(limit: Int = SEND_LIMIT): AICheckupFacts {
        if (AIText.jsonLength(json()) <= limit) return this
        return keeping(AIText.most(funds.size, limit) { AIText.jsonLength(keeping(it).json()) })
    }

    private fun keeping(count: Int): AICheckupFacts {
        val kept = funds.take(count)
        val codes = kept.map { it.code }.toSet()
        val left = (fundsLeftOut ?: 0) + funds.size - kept.size
        return copy(funds = kept, overlaps = overlaps.filter { it.a in codes && it.b in codes }, fundsLeftOut = if (left > 0) left else null)
    }

    companion object {
        /** The server's 8,000 (LIMITS.checkupFacts), less room for numbers JavaScript may spell longer. */
        const val SEND_LIMIT = 7_800

        fun make(pocket: AIPocketContext, fee: (String) -> Double?, components: (String) -> ComponentSnapshot?,
                 distributions: (String) -> List<OfficialDistribution>, now: Instant): AICheckupFacts {
            val today = DataChecks.day(now)
            val yearAgo = DataChecks.day(now.atZone(TAIPEI).minusYears(1).toInstant())
            val funds = pocket.funds.map { f ->
                val months = distributions(f.code).filter { it.ex > yearAgo && it.ex <= today }.mapNotNull { month(it.ex) }.toSortedSet()
                CheckupFund(f.code, f.name, f.series, f.weight, fee(f.code), months.toList())
            }
            val pairs = mutableListOf<Pair>()
            for (i in funds.indices) for (j in funds.indices) {
                if (j <= i) continue
                val a = components(funds[i].code) ?: continue
                val b = components(funds[j].code) ?: continue
                val shared = ResearchMath.overlap(a, b)
                if (shared.isEmpty()) continue
                val weight = shared.sumOf { min(it.left, it.right) }
                pairs.add(Pair(funds[i].code, funds[j].code, shared.size, swiftRounded(weight * 10) / 10))
            }
            val sortedPairs = pairs.sortedByDescending { it.sharedWeightPercent }
            val known = funds.filter { it.annualFeePercent != null }
            val knownWeight = known.sumOf { it.weight }
            val feeSum = known.sumOf { it.weight * (it.annualFeePercent ?: 0.0) }
            val weighted = if (knownWeight > 0) feeSum / knownWeight else null
            val counts = sortedMapOf<Int, Int>()
            funds.forEach { f -> f.payMonths.forEach { counts[it] = (counts[it] ?: 0) + 1 } }
            return AICheckupFacts(
                weightBasis = pocket.weightBasis,
                funds = funds,
                series = pocket.series,
                overlaps = sortedPairs.take(10),
                weightedFeePercent = weighted?.let { swiftRounded(it * 1000) / 1000 },
                feeKnownWeight = swiftRounded(knownWeight * 1000) / 1000,
                payMonths = counts.map { MonthCount(it.key, it.value) },
                fundsLeftOut = pocket.fundsLeftOut,
            )
        }

        /** 「2026-10-21」 → 10. */
        private fun month(day: String): Int? {
            val parts = day.split("-")
            if (parts.size != 3) return null
            return parts[1].toIntOrNull()?.takeIf { it in 1..12 }
        }
    }
}

/** 組合體檢's answer: observations by topic, never a score or a ranking. */
data class AICheckupResult(val summary: String, val observations: List<Observation>) {
    enum class Topic(val raw: String, val title: String) {
        CONCENTRATION("concentration", "集中度"), OVERLAP("overlap", "成分重疊"), FEES("fees", "費用"),
        DIVIDEND_TIMING("dividendTiming", "配息時間"), OTHER("other", "其他");
        companion object { fun of(raw: String) = entries.firstOrNull { it.raw == raw } ?: OTHER }
    }
    data class Observation(val topic: String, val title: String, val body: String) { val kind: Topic get() = Topic.of(topic) }

    companion object {
        fun from(o: JsonObject) = AICheckupResult(Lenient.text(o, "summary"),
            Lenient.objects(o, "observations").map { Observation(Lenient.text(it, "topic"), Lenient.text(it, "title"), Lenient.text(it, "body")) })
    }
}

// MARK: - explain_dividend (配息公告白話解讀)

/** A fund's official distribution notices as 白話解讀 sends them: newest first, at most 8. */
data class AIDividendInput(val code: String, val name: String, val frequency: String, val announcements: List<Notice>) {
    data class Notice(val exDate: String, val payDate: String, val perShare: Double)

    fun json(): JsonObject = buildJsonObject {
        put("code", code); put("name", name); put("frequency", frequency)
        putJsonArray("announcements") {
            announcements.forEach { n -> addJsonObject { put("exDate", n.exDate); put("payDate", n.payDate); put("perShare", jsonNumber(n.perShare)) } }
        }
    }

    val lines: List<String> get() {
        val cadence = if (frequency.isEmpty()) "" else "（$frequency）"
        return listOf("$code $name$cadence") + announcements.map { n ->
            var line = "除息 ${n.exDate}"
            if (n.payDate.isNotEmpty()) line += "、發放 ${n.payDate}"
            line + if (n.perShare > 0) "，每股 ${AIFormat.decimal(n.perShare)} 元" else "，金額未公告"
        }
    }

    companion object {
        /** Null when the fund has no notice to explain. */
        fun make(code: String, name: String, frequency: String?, list: List<OfficialDistribution>): AIDividendInput? {
            val notices = list.sortedByDescending { it.ex }.take(8).map { Notice(it.ex, it.pay, it.amount ?: 0.0) }
            if (notices.isEmpty()) return null
            return AIDividendInput(code, name, frequency ?: "", notices)
        }
    }
}

data class AIDividendExplanation(val headline: String, val points: List<String>, val terms: List<Term>) {
    data class Term(val term: String, val meaning: String)
    companion object {
        fun from(o: JsonObject) = AIDividendExplanation(Lenient.text(o, "headline"), Lenient.texts(o, "points"),
            Lenient.objects(o, "terms").map { Term(Lenient.text(it, "term"), Lenient.text(it, "meaning")) })
    }
}

// MARK: - narrative (怪獸戰報)

/** A month's 怪獸月報 card as 怪獸戰報 sends it: what the person did, never what the pocket is worth. */
data class AINarrativeInput(val period: String, val card: Card) {
    data class Card(val dividends: Double?, val dcaMonths: Int, val reconciles: Int, val newDexCards: Int, val level: Int,
                    val xpEarned: Int?, val feeSavings: Int?, val notes: List<String>)

    fun json(): JsonObject = buildJsonObject {
        put("period", period)
        put("card", buildJsonObject {
            card.dividends?.let { put("dividends", jsonNumber(it)) }
            put("dcaMonths", card.dcaMonths); put("reconciles", card.reconciles); put("newDexCards", card.newDexCards); put("level", card.level)
            card.xpEarned?.let { put("xpEarned", it) }
            card.feeSavings?.let { put("feeSavings", it) }
            putJsonArray("notes") { card.notes.forEach { add(JsonPrimitive(it)) } }
        })
    }

    val lines: List<String> get() {
        val out = mutableListOf(period)
        card.dividends?.let { out.add("領息 NT$${money(it)}") }
        out.add("定期定額 ${card.dcaMonths} 個月・對帳 ${card.reconciles} 次・新圖鑑卡 ${card.newDexCards} 張")
        out.add("等級 Lv.${card.level}" + (card.xpEarned?.let { "，這段時間獲得 $it 經驗" } ?: ""))
        card.feeSavings?.let { out.add("費用比較估計一年少付約 NT$${money(it.toDouble())}") }
        out += card.notes
        return out
    }

    companion object {
        /** 費用比較 is never sent: it sets the held funds against another one, and the story must not. */
        fun make(report: com.sonia.etftogo.core.analytics.ReportCard, showDividends: Boolean) = AINarrativeInput(report.title, Card(
            dividends = if (showDividends) swiftRounded(report.dividends) else null,
            dcaMonths = report.dcaMonths, reconciles = report.reconciles, newDexCards = report.newDexCards,
            level = report.level, xpEarned = report.xpEarned, feeSavings = null, notes = report.notes))
    }
}

data class AINarrative(val title: String, val story: String) {
    companion object { fun from(o: JsonObject) = AINarrative(Lenient.text(o, "title"), Lenient.text(o, "story")) }
}

// MARK: - prospectus (說明書重點)

data class AIProspectusInput(val code: String, val name: String, val text: String) {
    fun json(): JsonObject = buildJsonObject { put("code", code); put("name", name); put("text", text) }
}

data class AIProspectusSummary(val summary: String, val sections: List<Section>, val fees: List<Fee>, val risks: List<String>) {
    data class Section(val title: String, val body: String)
    data class Fee(val item: String, val value: String)
    companion object {
        fun from(o: JsonObject) = AIProspectusSummary(Lenient.text(o, "summary"),
            Lenient.objects(o, "sections").map { Section(Lenient.text(it, "title"), Lenient.text(it, "body")) },
            Lenient.objects(o, "fees").map { Fee(Lenient.text(it, "item"), Lenient.text(it, "value")) },
            Lenient.texts(o, "risks"))
    }
}

/** What the prospectus request holds and how the screen describes it (iPhone `ProspectusInput`). */
object ProspectusInput {
    /** Read and sent at most, in UTF-16 units: the Edge Function's LIMITS.prospectusText. */
    const val TEXT_LIMIT = 24_000
    /** Fewer characters than this is no prospectus text (the Edge Function refuses it too). */
    const val MINIMUM = 50

    private val codePattern = Regex("(?<![0-9A-Z])[0-9]{4,6}[A-Z]?(?![0-9A-Z])")

    /** The listed code the text names most often in its first 20,000 characters; the first one named wins a tie. */
    fun guessCode(text: String, known: Set<String>): String? {
        val head = text.take(20_000).uppercase(Locale.ROOT)
        val counts = linkedMapOf<String, Int>()
        codePattern.findAll(head).map { it.value }.filter { it in known }.forEach { counts[it] = (counts[it] ?: 0) + 1 }
        return counts.entries.maxByOrNull { it.value }?.key
    }

    /** 「會送出的資料」. */
    fun lines(file: String, code: String, name: String, text: String, pages: Int, readPages: Int, clipped: Boolean): List<String> {
        val lines = mutableListOf("從「$file」讀出的文字：第 1 到 $readPages 頁，共 ${PDFHoldings.characters(text)} 字（只有文字，不傳檔案本身）")
        if (clipped) lines.add("說明書很長，只送前 $readPages 頁（全份 $pages 頁）；後面的內容不會整理到")
        lines.add(if (code.isEmpty()) "ETF 代號：沒有填" else "ETF 代號與名稱：$code $name")
        lines.add("不會送出：檔案、你的持股與金額、帳號名稱與 e-mail")
        return lines
    }

    /** The start of the text, to look at before sending. */
    fun peek(text: String): String = if (PDFHoldings.characters(text) > 2000) AIText.prefix(text, 2000) + "…" else text
}

/** The answer under fixed headings, so every prospectus reads the same way (iPhone `ProspectusLayout`). */
object ProspectusLayout {
    data class Block(val title: String, val lines: List<String>, val found: Boolean)

    enum class Slot(val title: String) { GOAL("投資目標"), INDEX("追蹤指數"), FEES("費用"), DIVIDEND("配息政策"), RISKS("主要風險") }

    const val MISSING = "這份文字裡沒有找到這一項。"

    fun slot(title: String): Slot? = when {
        "風險" in title -> Slot.RISKS
        "費" in title -> Slot.FEES
        "配息" in title || "分配" in title -> Slot.DIVIDEND
        "指數" in title || "追蹤" in title -> Slot.INDEX
        "目標" in title || "目的" in title -> Slot.GOAL
        else -> null
    }

    fun blocks(summary: AIProspectusSummary): List<Block> {
        val filed = mutableMapOf<Slot, MutableList<String>>()
        val extras = mutableListOf<Block>()
        for (section in summary.sections) {
            if (section.body.isEmpty()) continue
            val slot = slot(section.title)
            if (slot != null) filed.getOrPut(slot) { mutableListOf() }.add(section.body)
            else extras.add(Block(section.title, listOf(section.body), true))
        }
        filed.getOrPut(Slot.FEES) { mutableListOf() }.addAll(summary.fees.map { "${it.item}：${it.value}" })
        filed.getOrPut(Slot.RISKS) { mutableListOf() }.addAll(summary.risks)
        val fixed = Slot.entries.map { slot ->
            val lines = (filed[slot] ?: emptyList<String>()).filter { it.isNotEmpty() }
            Block(slot.title, lines.ifEmpty { listOf(MISSING) }, lines.isNotEmpty())
        }
        return fixed + extras
    }
}

// MARK: - voice_entry (語音記帳)

data class AIVoiceInput(val transcript: String, val today: String, val funds: List<FundRef>) {
    data class FundRef(val code: String, val name: String)
    fun json(): JsonObject = buildJsonObject {
        put("transcript", transcript); put("today", today)
        putJsonArray("funds") { funds.forEach { f -> addJsonObject { put("code", f.code); put("name", f.name) } } }
    }
}

data class AIVoiceEntry(val action: String, val code: String, val name: String, val shares: Double, val price: Double,
                        val amount: Double, val date: String, val note: String) {
    enum class Action { BUY, SELL, DIVIDEND, UNKNOWN }
    val kind: Action get() = when (action) { "buy" -> Action.BUY; "sell" -> Action.SELL; "dividend" -> Action.DIVIDEND; else -> Action.UNKNOWN }
    companion object {
        fun from(o: JsonObject) = AIVoiceEntry(Lenient.text(o, "action"), Lenient.text(o, "code"), Lenient.text(o, "name"),
            Lenient.number(o, "shares"), Lenient.number(o, "price"), Lenient.number(o, "amount"), Lenient.text(o, "date"), Lenient.text(o, "note"))
    }
}

/** The request and what the screen says about it (iPhone `VoiceEntry`). */
object VoiceEntry {
    /** LIMITS.voiceTranscript and voiceFunds, in UTF-16 units. */
    const val TRANSCRIPT_LIMIT = 300
    const val FUND_LIMIT = 50
    /** A fund's name is cut to this, as the server cuts it. */
    const val NAME_LIMIT = 40

    fun input(transcript: String, held: List<kotlin.Pair<String, String>>, now: Instant): AIVoiceInput {
        val seen = mutableSetOf<String>()
        val funds = mutableListOf<AIVoiceInput.FundRef>()
        for ((code, name) in held) {
            if (code.isEmpty() || !seen.add(code)) continue
            funds.add(AIVoiceInput.FundRef(code, AIText.prefix(name, NAME_LIMIT)))
            if (funds.size == FUND_LIMIT) break
        }
        val words = AIText.prefix(transcript.trim(), TRANSCRIPT_LIMIT).trim()
        return AIVoiceInput(words, DataChecks.day(now), funds)
    }

    /** 「會送出的資料」. */
    fun lines(input: AIVoiceInput): List<String> = listOf(
        if (input.transcript.isEmpty()) "你說的內容（轉成的文字）：還沒有" else "你說的內容（轉成的文字）：「${input.transcript}」",
        "今天的日期：${input.today}",
        if (input.funds.isEmpty()) "你持有的 ETF：沒有，代號要說出來" else "你持有的 ETF 代號與名稱，共 ${input.funds.size} 檔，用來對出你說的是哪一檔",
        "不會送出：錄音、股數與金額以外的怪獸資料、帳號名稱與 e-mail",
    )

    /** Words the recognizer should expect: the funds' names and codes. */
    fun hints(held: List<kotlin.Pair<String, String>>): List<String> {
        val seen = mutableSetOf<String>()
        return held.flatMap { listOf(it.second, it.first) }.filter { it.isNotEmpty() && seen.add(it) }
    }
}
