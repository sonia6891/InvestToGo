package com.sonia.etftogo.ui.dex

import com.sonia.etftogo.core.game.BattleMove
import com.sonia.etftogo.core.game.BattleMoves
import com.sonia.etftogo.core.game.BattleStat
import com.sonia.etftogo.core.game.DeckCard
import com.sonia.etftogo.core.game.Dex
import com.sonia.etftogo.core.game.DexCardStage
import com.sonia.etftogo.core.game.DexCharacters
import com.sonia.etftogo.core.game.DexFacts
import com.sonia.etftogo.core.game.DexSeries
import com.sonia.etftogo.core.game.DexSnapshot
import com.sonia.etftogo.core.game.DexStats
import com.sonia.etftogo.core.game.FundVisit
import com.sonia.etftogo.core.game.GameRules
import com.sonia.etftogo.core.game.GameState
import com.sonia.etftogo.core.game.MonsterGrowth
import com.sonia.etftogo.core.game.MonsterHoldingSummary
import com.sonia.etftogo.core.game.MonsterStage
import com.sonia.etftogo.core.game.Training
import com.sonia.etftogo.core.game.counters
import com.sonia.etftogo.core.game.deckCard
import com.sonia.etftogo.core.models.Dividend
import com.sonia.etftogo.core.models.DividendStatus
import com.sonia.etftogo.core.models.Fund
import com.sonia.etftogo.core.models.Holding
import com.sonia.etftogo.core.models.assetClass
import com.sonia.etftogo.core.models.assetKind
import com.sonia.etftogo.core.models.isActive
import com.sonia.etftogo.core.models.issuer
import com.sonia.etftogo.core.models.region
import com.sonia.etftogo.core.models.riskLevel
import com.sonia.etftogo.core.models.riskSentence
import com.sonia.etftogo.core.models.structure
import com.sonia.etftogo.core.sources.AnnualExpense
import com.sonia.etftogo.core.support.DataChecks
import com.sonia.etftogo.core.support.decimal
import com.sonia.etftogo.core.support.money
import com.sonia.etftogo.data.DexRevealItem
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.roundToLong

// The dex's view state, kept apart from the screens so it is tested without Compose (iPhone App/Dex/DexStore.swift,
// DexBookView.swift DexBook, DexCardView.swift DexPager/DexCardPanel/DexBattleInfo, DexRevealView.swift DexReveal).

// MARK: - Wiring (iPhone DexStore.swift)

object DexWiring {
    /** Every fact the five bars rank on, for the whole catalogue (iPhone `dexFacts`): published fees, listing days, snapshot. */
    fun facts(funds: List<Fund>, fees: Map<String, AnnualExpense>?, snapshot: DexSnapshot? = DexSnapshot.bundled): DexFacts {
        val listed = LinkedHashMap<String, Instant>()
        for (fund in funds) fund.listingDate?.let { DataChecks.date(it) }?.let { listed[fund.id] = it }
        val facts = DexFacts(feeRate = fees?.mapValues { it.value.total } ?: emptyMap(), listed = listed)
        return snapshot?.applied(facts) ?: facts
    }

    /**
     * The fund's monster growth (iPhone `monsterGrowth(for:)`): shares, 市值 (at cost where there is no price) and the paid
     * dividends of [symbol]; estimated and announced ones are not food.
     */
    fun growthSummary(symbol: String, holdings: List<Holding>, dividends: List<Dividend>, value: (Holding) -> Double?): MonsterHoldingSummary {
        val mine = holdings.filter { it.symbol == symbol }
        return MonsterHoldingSummary(
            shares = mine.sumOf { it.shares },
            marketValue = mine.sumOf { value(it) ?: it.cost },
            totalDividendsReceived = dividends.filter { it.symbol == symbol && it.status == DividendStatus.PAID }.sumOf { it.amount },
        )
    }

    fun growth(symbol: String, holdings: List<Holding>, dividends: List<Dividend>, value: (Holding) -> Double?): MonsterGrowth.Progress =
        MonsterGrowth.progress(growthSummary(symbol, holdings, dividends, value))
}

// MARK: - 收藏冊 (iPhone DexBookView.swift)

/** One card slot in the 收藏冊. [number] is its place in its series from the unfiltered order: a search never renumbers. */
data class DexBookSlot(
    val fund: Fund,
    val number: Int,
    val collected: Boolean,
    /** Collected, but the catalogue no longer lists it: marked 「已下市」. */
    val delisted: Boolean,
    /** How far a collected card has grown; null for a card not collected. */
    val stage: DexCardStage? = null,
) {
    val id: String get() = fund.id
}

/** One series' shelf: every slot it holds and how many are collected. */
data class DexBookShelf(val series: DexSeries, val slots: List<DexBookSlot>) {
    val got: Int get() = slots.count { it.collected }
    /** Cards lit (held at some time) or foil. */
    val lit: Int get() = slots.count { (it.stage ?: DexCardStage.SHADOW).rawValue >= DexCardStage.LIT.rawValue }
    val foil: Int get() = slots.count { it.stage == DexCardStage.FOIL }
    val total: Int get() = slots.size
    /** Every card on the shelf collected; an empty shelf never is. */
    val complete: Boolean get() = total > 0 && got == total
}

object DexBook {
    /** Each series' slots in code order, numbered in it. A delisted card's fund comes from [fund] (the remembered name). */
    fun shelves(
        funds: List<Fund>,
        collected: Map<String, Instant>,
        stage: (String) -> DexCardStage? = { null },
        fund: (String) -> Fund,
    ): List<DexBookShelf> {
        val listed = LinkedHashMap<String, Fund>()
        for (f in funds) if (f.id !in listed) listed[f.id] = f
        return DexSeries.entries.map { series ->
            val codes = DexSeries.members(series, funds, collected).sorted()
            DexBookShelf(series, codes.mapIndexed { index, code ->
                val known = listed[code]
                val got = code in collected
                DexBookSlot(known ?: fund(code), index + 1, got, known == null, if (got) (stage(code) ?: DexCardStage.SHADOW) else null)
            })
        }
    }

    /** 「已收集 got / total」 over every series (the 「我的圖鑑」 link). */
    fun count(funds: List<Fund>, collected: Map<String, Instant>): Pair<Int, Int> {
        var got = 0
        var total = 0
        for (series in DexSeries.entries) {
            val members = DexSeries.members(series, funds, collected)
            total += members.size
            got += members.count { it in collected }
        }
        return got to total
    }

    /**
     * Whether [slot] answers [query]: its code or fund name always, its character's name once collected (a card not
     * collected keeps its character a surprise). Case and surrounding spaces are ignored; empty keeps everything.
     */
    fun matches(slot: DexBookSlot, query: String): Boolean {
        val wanted = query.trim().lowercase(Locale.ROOT)
        if (wanted.isEmpty()) return true
        if (slot.fund.id.lowercase(Locale.ROOT).contains(wanted) || slot.fund.name.lowercase(Locale.ROOT).contains(wanted)) return true
        if (!slot.collected) return false
        val name = DexCharacters.name(slot.fund.id) ?: return false
        return name.lowercase(Locale.ROOT).contains(wanted)
    }

    /** The slots of [shelf] the chips and the search keep. */
    fun visible(shelf: DexBookShelf, onlyCollected: Boolean, query: String): List<DexBookSlot> =
        shelf.slots.filter { (!onlyCollected || it.collected) && matches(it, query) }

    /** The empty shelf's line. */
    fun emptyText(onlyCollected: Boolean): String = if (onlyCollected) "這個系列還沒有收集的卡。" else "這個系列目前沒有 ETF。"

    fun countText(got: Int, total: Int): String = "已收集 $got / $total"
    fun litText(lit: Int, foil: Int): String = "點亮 $lit・閃卡 $foil"
    fun slotNumber(number: Int): String = "No." + String.format(Locale.ROOT, "%03d", number)
    fun linkText(got: Int, total: Int): String = "我的圖鑑 $got / $total　›"

    const val noMatch = "找不到符合的卡。"
    const val searchPrompt = "搜尋代號、名稱或角色"
    val footnote: String = "打開一檔 ETF 的詳情就會收進圖鑑，先是剪影；持有後卡片點亮，持有滿 ${com.sonia.etftogo.core.game.DexStage.foilDays} 天變成閃卡。收齊一個系列會解鎖成就。系列依名稱與基金類型歸類。"
}

// MARK: - The card's words (iPhone DexText)

/** One of the card's five bars: 1–10 blocks, 0 when the fact is missing. testTag "dex-bar-<id>". */
data class DexBar(val id: String, val title: String, val blocks: Int, val value: String)

/** One line of the 「特技」 tab. testTag "dex-skill-<id>". */
data class DexFactRow(val id: String, val title: String, val value: String)

/** Facts only: no total score, no recommendation (spec G5). */
object DexText {
    fun bars(stats: DexStats, fund: Fund, facts: DexFacts, now: Instant = Instant.now()): List<DexBar> {
        fun shown(blocks: Int, text: String?): String = if (blocks > 0) (text ?: "—") else "—"
        val listedDay = facts.listed[fund.id]
        val listed = listedDay?.let {
            val years = ChronoUnit.YEARS.between(it.atZone(GameRules.taipei), now.atZone(GameRules.taipei))
            if (years >= 1) "$years 年" else "未滿 1 年"
        }
        val young = listedDay?.let { ChronoUnit.DAYS.between(it.atZone(GameRules.taipei), now.atZone(GameRules.taipei)) < 365 } ?: false
        fun yearly(blocks: Int, text: String?): String = if (blocks == 0 && young) "未滿 1 年" else shown(blocks, text)
        return listOf(
            DexBar("fee", "低費用", stats.fee, shown(stats.fee, facts.feeRate[fund.id]?.let { "${decimal(it)}%" })),
            DexBar("size", "規模", stats.size, shown(stats.size, facts.aum[fund.id]?.let(::size))),
            DexBar("yield", "殖利率", stats.yield, yearly(stats.yield, facts.yield[fund.id]?.let { "${decimal(it)}%" })),
            DexBar("volatility", "波動", stats.volatility, yearly(stats.volatility, facts.volatility[fund.id]?.let { "${decimal(it)}%" })),
            DexBar("history", "上市時間", stats.history, shown(stats.history, listed)),
        )
    }

    /** 規模 in 億元 as the card shows it: 2.63 兆, 7,703 億, 44 億, 0.5 億. */
    fun size(yi: Double): String {
        if (yi >= 10_000) return String.format(Locale.ROOT, "%.2f 兆", yi / 10_000)
        if (yi >= 10) return "${money(Math.round(yi).toDouble())} 億"
        return "${decimal((yi * 10).roundToLong() / 10.0)} 億"
    }

    /** 特技: one plain line from the fund's type and its published fee. What it holds, never who should buy it. */
    fun skill(fund: Fund, fee: AnnualExpense?): String {
        var kind = when {
            fund.structure == "槓桿型" -> "每天追蹤指數漲跌的倍數，漲跌都會放大"
            fund.structure == "反向型" -> "每天追蹤指數的反向漲跌，和指數走反方向"
            else -> when (DexSeries.of(fund)) {
                DexSeries.BOND -> "以債券為主，價格主要跟著利率變動"
                DexSeries.HIGH_DIVIDEND -> "挑選配息較高的股票，一次買進一籃"
                DexSeries.MARKET_CAP -> "依市值挑選大型公司，一次買進一籃股票"
                DexSeries.THEME -> if (fund.assetKind == "商品") "追蹤商品或期貨價格，不是一籃股票" else "集中買進同一主題的一籃股票"
            }
        }
        if (fund.isActive) kind = "由經理人主動挑選持股；$kind"
        val cost = fee?.let { "${it.year} 年總費用率 ${decimal(it.total)}%" } ?: "年度費用尚未公布"
        return "$kind；$cost。"
    }

    /** The 「特技」 tab's facts: how it is run, what and where it holds, fee parts, holders, listing day, fund house, risk. */
    fun skillFacts(fund: Fund, fee: AnnualExpense?, holders: Int?, asOf: String?): List<DexFactRow> {
        val noun = holdingNoun(fund)
        val rows = mutableListOf(
            DexFactRow("style", "操作方式", if (fund.isActive) "主動式：由經理人挑選$noun" else "被動式：照指數的規則配置$noun"),
            DexFactRow("asset", "投資標的", fund.assetClass),
            DexFactRow("region", "投資地區", fund.region),
        )
        if (fund.structure != "一般型") rows += DexFactRow("structure", "結構", fund.structure)
        rows += DexFactRow("fee", "年度費用", fee?.let(::feeParts) ?: "年度費用尚未公布")
        if (holders != null && holders > 0) {
            val day = asOf?.let { "（截至 $it）" } ?: ""
            rows += DexFactRow("holders", "受益人數", "${money(holders.toDouble())} 人$day")
        }
        val listed = fund.listingDate
        if (listed != null && DataChecks.date(listed) != null) rows += DexFactRow("listed", "上市日期", listed.replace("-", "/"))
        fund.issuer?.let { rows += DexFactRow("issuer", "發行投信", it) }
        rows += DexFactRow("risk", "風險", "依資產類型粗估，" + fund.riskSentence)
        return rows
    }

    /** What the fund buys, for the 操作方式 row. */
    fun holdingNoun(fund: Fund): String {
        if (fund.structure != "一般型") return "投資部位"
        return when (fund.assetKind) {
            "債券" -> "債券"
            "商品" -> "期貨部位"
            else -> "持股"
        }
    }

    /** 「2025 年總費用率 0.22%（經理費 0.11%、保管費 0.03%、交易成本與其他 0.08%）」; the rest left out when it rounds to nothing. */
    fun feeParts(fee: AnnualExpense): String {
        val parts = mutableListOf("經理費 ${decimal(fee.management)}%", "保管費 ${decimal(fee.custody)}%")
        val rest = fee.total - fee.management - fee.custody
        if (rest >= 0.005) parts += "交易成本與其他 ${decimal(rest)}%"
        return "${fee.year} 年總費用率 ${decimal(fee.total)}%（" + parts.joinToString("、") + "）"
    }

    /** 星等 as a labelled fact: the rough risk level by asset type, out of five. */
    fun riskStars(fund: Fund): Int = when (fund.riskLevel) {
        "高" -> 5
        "中高" -> 4
        "中" -> 3
        else -> 0
    }

    /** What a bar says to TalkBack. */
    fun barSpoken(bar: DexBar): String = if (bar.blocks > 0) "${bar.title} ${bar.blocks} 格，共 10 格" else "${bar.title} 沒有資料"
}

/** The series' own colour on its cards (0xRRGGBB), the same in every 外觀主題. */
val DexSeries.hue: Long get() = when (this) {
    DexSeries.MARKET_CAP -> 0x4C8DF0
    DexSeries.HIGH_DIVIDEND -> 0xF06A3C
    DexSeries.BOND -> 0x22B3A0
    DexSeries.THEME -> 0x9A6BEE
}

// MARK: - The card screen (iPhone DexCardView.swift)

/** The deck the card screen swipes through, and its ‹ › (iPhone `dexDeck`, `DexPager`). */
object DexPager {
    /** The collected cards in code order, plus the opened card and the one on screen even when not saved as collected. */
    fun deck(collected: Set<String>, opened: String, showing: String): List<String> = (collected + opened + showing).sorted()

    /** ‹ and ›: the deck stops at its first and last card (it does not wrap). */
    fun arrows(index: Int, count: Int): Pair<Boolean, Boolean> = (index > 0) to (index < count - 1)

    /** The card [step] away from [current], or null past either end (no wrap). */
    fun step(deck: List<String>, current: String, step: Int): String? {
        val i = deck.indexOf(current)
        if (i < 0) return null
        return deck.getOrNull(i + step)
    }

    fun pageText(index: Int, count: Int): String = "第 ${index + 1} 張，共 $count 張"

    /** The series' collected share for the header's bar, 0 while the series has nothing to collect. */
    fun collected(got: Int, total: Int): Double = if (total <= 0) 0.0 else (got.toDouble() / total).coerceIn(0.0, 1.0)

    /** A horizontal drag that moves the deck: more than 60 dp and more sideways than down; -1 back, 1 on, 0 nothing. */
    fun swipe(dx: Float, dy: Float): Int = if (Math.abs(dx) > 60 && Math.abs(dx) > Math.abs(dy)) (if (dx < 0) 1 else -1) else 0
}

/** The three tabs under the card. */
enum class DexCardPanel(val rawValue: String, val title: String) {
    STORY("story", "特質"), SKILL("skill", "特技"), BATTLE("battle", "對戰數值");

    companion object {
        /** A fund listed after this bundle was built has no character, so no story yet. */
        const val noStory = "這檔 ETF 比這版圖鑑新，還沒有自己的角色，卡上先畫它系列的圖案。"
    }
}

object DexCardText {
    /** How the bars are made and where the numbers come from (spec G5: facts only). */
    fun footnote(snapshot: DexSnapshot?): String {
        val data = snapshot?.let { "規模、受益人數、殖利率（近一年配息 ÷ 收盤價）與波動（近一年每日漲跌的年化標準差）取自證交所與櫃買中心公開資料，截至 ${it.asOf}。" } ?: ""
        return "能力條把官方數據換算成 1–10 格：費用越低、上市越久、規模越大、殖利率越高、波動越大，格數越多；規模與上市時間在全部 ETF 裡排，殖利率與波動在同類型裡排。" +
            data + "缺資料顯示「—」。只描述事實，不是評分或推薦。"
    }

    /** 「再存多少進化」: every path still open to the next stage. */
    fun growthHint(growth: MonsterGrowth.Progress, next: MonsterStage): String {
        if (growth.stage == MonsterStage.UNHELD) return "買進第一股，這隻怪獸就會醒來，跟著你一起存。"
        val paths = mutableListOf<String>()
        if (growth.sharesShortfall > 0) paths += "再存 ${decimal(growth.sharesShortfall)} 股湊滿一張"
        if (growth.valueShortfall > 0) paths += "市值再累積約 ${money(growth.valueShortfall)} 元"
        if (growth.dividendsShortfall > 0) paths += "再領約 ${money(growth.dividendsShortfall)} 元配息"
        if (paths.isEmpty()) return "就差一點點了。"
        return paths.joinToString("，或") + "，就進化到「${next.label}」階段。"
    }

    const val grownFully = "已是完全體：這隻怪獸被你存到最大了。"

    fun seriesHeader(series: DexSeries): String = "${series.rawValue}系列"

    /** The character grows with its stage (企劃 1). */
    fun growthScale(stage: MonsterStage?): Float = when (stage) {
        null, MonsterStage.UNHELD -> 1f
        MonsterStage.SEEDLING -> 0.96f
        MonsterStage.GROWING -> 1.02f
        MonsterStage.MATURE -> 1.09f
        MonsterStage.ULTIMATE -> 1.17f
    }

    /** The series glow under the character, stronger the further the monster has grown. */
    fun glowOpacity(stage: MonsterStage?): Float = if (stage == null) 0.55f else 0.4f + 0.1f * stage.rawValue

    /** 「市值型 001 / 50」 at the card's foot. */
    fun footer(series: DexSeries, number: Int?, count: Int): String =
        "${series.rawValue} ${number?.let { String.format(Locale.ROOT, "%03d", it) } ?: "—"} / $count"
}

/** What the 對戰數值 tab shows: the card as the battle rules take it into a deck, and whether it is collected. */
data class DexBattleInfo(val card: DeckCard, val collected: Boolean) {
    /** Its own move, plus the second at level 10 when it learnt it. */
    val moves: List<BattleMove> get() = BattleMoves.moves(card)
    val enhanced: Boolean get() = card.level >= Training.enhanceLevel

    companion object {
        /** Null when the card cannot fight: only listed funds with a valid code go into a deck. */
        fun make(code: String, game: GameState, listed: Boolean, series: DexSeries): DexBattleInfo? {
            if (!listed || !DataChecks.code(code)) return null
            return DexBattleInfo(game.deckCard(code, 1, series), code in game.collected)
        }

        fun beatenBy(series: DexSeries): DexSeries = DexSeries.entries.firstOrNull { it.counters == series } ?: series

        fun typeLine(series: DexSeries): String =
            "${series.rawValue}剋${series.counters.rawValue}、被${beatenBy(series).rawValue}剋。剋到對方傷害 ×1.5，被剋 ×0.75。"

        /** A stat's value as a share of the most it can reach. */
        fun fraction(stat: BattleStat, value: Int): Double {
            val most = stat.base + stat.perPoint * (Training.maxLevel - 1)
            if (most <= 0) return 0.0
            return (value.toDouble() / most).coerceIn(0.0, 1.0)
        }

        /** 「拿去對戰」 and 「訓練」 show for a collected card only. */
        fun showsButtons(collected: Map<String, Instant>, code: String): Boolean = code in collected

        const val notCollected = "還沒收集這張卡：收集後才能訓練、放進牌組。下面是 Lv1 的起始數值。"
        const val unavailable = "這張卡沒有對戰數值：只有目前 ETF 清單上的卡能放進牌組。"
    }
}

/** The foil card's rim glint: once round in the first 45% of every 4 seconds, then it rests (iPhone `DexFoilGlint.phase`). */
object DexFoil {
    fun phase(seconds: Double): Double {
        val cycle = (seconds % 4.0) / 4.0
        return minOf(1.0, cycle / 0.45)
    }
}

// MARK: - The reveal (iPhone DexRevealView.swift)

/** How far the reveal has got: back, face, reward, then the button. */
enum class DexRevealPhase { BACK, FACE, REWARD, BUTTONS }

object DexRevealText {
    /** UI tests open on the final state; reduced motion skips the back and the flip. */
    fun start(reduceMotion: Boolean, uiTesting: Boolean): DexRevealPhase = when {
        uiTesting -> DexRevealPhase.BUTTONS
        reduceMotion -> DexRevealPhase.FACE
        else -> DexRevealPhase.BACK
    }

    /** The experience paid, or just the fact it was collected once the month's cap is spent. */
    fun rewardText(visit: FundVisit): String = if (visit.cardXP > 0) "+${visit.cardXP} 經驗" else "收進圖鑑"

    fun spoken(fund: Fund, visit: FundVisit): String {
        val head = "收進圖鑑：${fund.id} ${fund.name}"
        return if (visit.cardXP > 0) "$head，${rewardText(visit)}" else head
    }

    /** A card that grew says so (點亮, 閃卡); a first visit names the experience. */
    fun rewardText(item: DexRevealItem): String {
        if (!item.upgrade) return rewardText(item.visit)
        return if (item.stage == DexCardStage.FOIL) "升級成閃卡" else "點亮了"
    }

    fun spoken(fund: Fund, item: DexRevealItem): String {
        if (!item.upgrade) return spoken(fund, item.visit)
        return "${rewardText(item)}：${fund.id} ${fund.name}"
    }

    const val accept = "收進圖鑑"
}
