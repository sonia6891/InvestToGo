package com.sonia.etftogo.core.game

import com.sonia.etftogo.core.models.Fund
import com.sonia.etftogo.core.models.Strategy
import com.sonia.etftogo.core.sources.CatalogSnapshot
import com.sonia.etftogo.core.support.CoreJson
import com.sonia.etftogo.core.support.CoreResources
import com.sonia.etftogo.core.support.DataChecks
import com.sonia.etftogo.core.support.epochSeconds
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import java.time.Instant
import kotlin.math.ceil

/** The four collection-book shelves. Raw values are the labels the dex screen shows. */
enum class DexSeries(val rawValue: String) {
    MARKET_CAP("市值型"), HIGH_DIVIDEND("高股息"), BOND("債券"), THEME("主題");

    companion object {
        /**
         * Precedence: bond, then high dividend, then market cap; everything else (including leveraged / inverse /
         * unclassified funds) is a theme.
         */
        fun of(fund: Fund): DexSeries {
            if ((fund.fundType ?: "").contains("債") || fund.name.contains("債")) return BOND
            if (fund.strategy == Strategy.INCOME || listOf("高股息", "高息", "優息").any { fund.name.contains(it) }) return HIGH_DIVIDEND
            if (fund.strategy == Strategy.SAVING || tracksBroadMarket(fund)) return MARKET_CAP
            return THEME
        }

        /** The series with this English `key`; null for any other text. */
        fun fromKey(key: String): DexSeries? = entries.firstOrNull { it.key == key }

        /**
         * Index funds of a whole market's large companies (台灣50, 中型100, MSCI 台灣, S&P 500, 日經 225, NASDAQ-100, 滬深
         * 300…), by the words their names carry. Not: leveraged or inverse, futures (期…), active funds, and the
         * growth / tech / small-cap / property slices of those indexes.
         */
        val broadMarketWords = listOf("台灣50", "台50", "中型100", "摩台", "MSCI台灣", "臺灣加權", "台灣加權", "富櫃50", "公司治理",
            "台精彩50", "S&P500", "標普500", "日經225", "日本東證", "富邦日本", "歐洲50", "富邦歐洲", "道瓊",
            "NASDAQ", "上証", "上證50", "滬深", "深100", "中國A50", "MSCI中國", "恒生國企", "印度", "越南",
            "KOSPI", "世界股票", "全球藍籌", "美國50", "新興市場")
        val sliceWords = listOf("正2", "反1", "槓桿", "反向", "成長", "生技", "精選", "科技", "地產", "中小", "NASDAQxT")

        fun tracksBroadMarket(fund: Fund): Boolean {
            val name = fund.name.replace(" ", "")
            if (name.startsWith("期") || fund.id.endsWith("A") || name.contains("主動")) return false
            return broadMarketWords.any { name.contains(it) } && sliceWords.none { name.contains(it) }
        }

        /** The bundled catalogue's funds, one per code. Empty when the catalogue is not bundled. */
        val bundledFunds: List<Fund> by lazy {
            val seen = mutableSetOf<String>()
            (CatalogSnapshot.bundled()?.funds ?: emptyList()).filter { seen.add(it.id) }
        }

        /** The bundled catalogue's codes per series: the series achievements' fixed `goal`. */
        val bundledCodes: Map<DexSeries, Set<String>> by lazy {
            bundledFunds.groupBy { of(it) }.mapValues { (_, funds) -> funds.map { it.id }.toSet() }
        }

        /** The bundled catalogue's series by code: where a collected card that the live catalogue no longer lists sits. */
        val bundledSeries: Map<String, DexSeries> by lazy { codes(bundledFunds) }

        /** Series by code for `funds`; a code listed twice keeps its first entry. */
        fun codes(funds: List<Fund>): Map<String, DexSeries> {
            val out = linkedMapOf<String, DexSeries>()
            for (fund in funds) if (fund.id !in out) out[fund.id] = of(fund)
            return out
        }

        // One definition of what a series holds, shared by the dex book and the series achievements: the funds listed
        // now, plus every collected card the listing has dropped. The listing is the live catalogue the app shows,
        // handed over with `useListing`; until then, and where there is none (tests), the bundled one.
        @Volatile private var liveListing: Map<String, DexSeries>? = null

        /** The series of every fund listed now. */
        val listing: Map<String, DexSeries> get() = liveListing ?: bundledSeries

        /** The codes listed now. */
        val listedCodes: Set<String> get() = listing.keys

        /**
         * The app hands over the catalogue its dex book shows, at launch and whenever the catalogue is replaced. An empty
         * list is ignored: a catalogue that failed to load must not empty every series.
         */
        fun useListing(funds: List<Fund>) {
            if (funds.isEmpty()) return
            liveListing = codes(funds)
        }

        /**
         * The codes of series `s`: those `funds` lists, plus collected codes it no longer lists, placed by the bundled
         * catalogue's series (a card neither knows has no series to sit in).
         */
        fun members(s: DexSeries, funds: List<Fund>, collected: Map<String, Instant>): Set<String> = members(s, codes(funds), collected)

        /** The same from a listing of series by code (`DexSeries.listing` for the current one). */
        fun members(s: DexSeries, listing: Map<String, DexSeries>, collected: Map<String, Instant>): Set<String> {
            val out = listing.filter { it.value == s }.keys.toMutableSet()
            for (code in collected.keys) if (code !in listing && bundledSeries[code] == s) out += code
            return out
        }
    }
}

/**
 * The 規模, 殖利率 and 波動 facts of every ETF from one day's official open data (Scripts/build_dex_facts.py). 規模 is in
 * 億元; 殖利率 is the last 365 days' cash distributions over the latest close; 波動 is the year's annualised volatility.
 */
@Serializable
data class DexSnapshot(
    val asOf: String,
    /** The month of the TPEx size report ("202611"). */
    val sizeMonth: String,
    val tradingDays: Int,
    val funds: Map<String, Row>,
) {
    @Serializable
    data class Row(val aum: Double? = null, val holders: Int? = null, val yield: Double? = null, val volatility: Double? = null)

    val valid: Boolean get() {
        if (DataChecks.date(asOf) == null || funds.isEmpty() || tradingDays < 200) return false
        fun within(value: Double?, limit: Double): Boolean = value == null || (value.isFinite() && value >= 0 && value < limit)
        for ((code, row) in funds) {
            if (!(DataChecks.code(code) && within(row.aum, 1_000_000.0) && within(row.yield, 60.0) && within(row.volatility, 400.0) &&
                    (row.holders ?: 0) >= 0)) return false
        }
        return true
    }

    /** The snapshot's 規模, 殖利率 and 波動 put into `facts`. */
    fun applied(to: DexFacts): DexFacts {
        val aum = to.aum.toMutableMap()
        val holders = to.holders.toMutableMap()
        val yields = to.yield.toMutableMap()
        val volatility = to.volatility.toMutableMap()
        for ((code, row) in funds) {
            row.aum?.let { aum[code] = it }
            row.holders?.let { holders[code] = it }
            row.yield?.let { yields[code] = it }
            row.volatility?.let { volatility[code] = it }
        }
        return to.copy(aum = aum, holders = holders, yield = yields, volatility = volatility)
    }

    companion object {
        val bundled: DexSnapshot? by lazy {
            try {
                CoreJson.decode(serializer(), CoreResources.read("dex-facts.json")).takeIf { it.valid }
            } catch (_: Exception) {
                null
            }
        }
    }
}

/** Five 1-10 bars, 0 when the fact is missing (the screen shows "—"). Facts only: no total, no recommendation. */
data class DexStats(val fee: Int, val size: Int, val yield: Int, val volatility: Int, val history: Int)

/** The raw facts per fund id. Any of them may be missing for a fund. */
data class DexFacts(
    val feeRate: Map<String, Double> = emptyMap(),
    val aum: Map<String, Double> = emptyMap(),
    val yield: Map<String, Double> = emptyMap(),
    val volatility: Map<String, Double> = emptyMap(),
    val listed: Map<String, Instant> = emptyMap(),
    /** 受益人數 (listed ETFs only), shown beside 規模. */
    val holders: Map<String, Int> = emptyMap(),
)

object Dex {
    /**
     * `band = ceil(rank / count * 10)` with `rank` = how many values are <= this fund's (a tie shares the HIGHEST
     * rank of its group). Non-finite values are treated as missing: 0 bars and left out of `count`.
     * Fee is reversed (lower fee -> more bars) and history ranks by age (older -> more bars).
     * Size and history rank across `among`; yield and volatility only within the fund's own series.
     */
    fun stats(fund: Fund, among: List<Fund>, facts: DexFacts): DexStats {
        val seen = mutableSetOf<String>()
        val all = (among + fund).filter { seen.add(it.id) }
        val series = DexSeries.of(fund)
        val sameSeries = all.filter { DexSeries.of(it) == series }
        return DexStats(
            fee = band(fund, all) { f -> facts.feeRate[f.id]?.let { -it } },
            size = band(fund, all) { f -> facts.aum[f.id] },
            yield = band(fund, sameSeries) { f -> facts.yield[f.id] },
            volatility = band(fund, sameSeries) { f -> facts.volatility[f.id] },
            history = band(fund, all) { f -> facts.listed[f.id]?.let { -it.epochSeconds() } },
        )
    }

    private fun band(fund: Fund, funds: List<Fund>, value: (Fund) -> Double?): Int {
        val mine = value(fund)?.takeIf { it.isFinite() } ?: return 0
        val values = funds.mapNotNull(value).filter { it.isFinite() }
        val rank = values.count { it <= mine }
        return minOf(10, maxOf(1, ceil(rank.toDouble() / values.size.toDouble() * 10).toInt()))
    }
}

/**
 * Collects the card the first time it is viewed and returns the experience it earned: `[FIRST_DEX_CARD]` for the
 * first `GameRules.dexXPPerMonth` new cards of the Taipei calendar month, `[]` after that (the card is still
 * collected) and for a card already held (ruling R34). Awards itself, so callers must not award again. The week's
 * new-card training points are paid even when the month's card experience is used up (§A.11).
 */
fun GameState.collect(symbol: String, now: Instant): Pair<GameState, List<XPEvent>> {
    if (symbol in collected) return this to emptyList()
    val month = YearMonth.of(now)
    val earlier = collected.values.count { YearMonth.of(it) == month }
    val game = copy(collected = collected + (symbol to now))
        .earnTraining(Training.key(Training.Source.NEWCARD, Training.weekKey(now)), Training.Source.NEWCARD.points).first
    if (earlier >= GameRules.dexXPPerMonth) return game to emptyList()
    return game.award(XPEvent.FIRST_DEX_CARD, now) to listOf(XPEvent.FIRST_DEX_CARD)
}

/** Series `s` as the book `funds` shows it: how many of its members are collected, and how many members there are. */
fun GameState.seriesProgress(s: DexSeries, funds: List<Fund>): Pair<Int, Int> {
    val members = DexSeries.members(s, funds, collected)
    return members.count { it in collected } to members.size
}

/** The codes series `s` holds for this player now: listed now, plus collected cards no longer listed. */
fun GameState.seriesMembers(s: DexSeries): Set<String> = DexSeries.members(s, DexSeries.listing, collected)

/** Members of series `s` collected: the series achievement's progress, always reachable. */
fun GameState.seriesCollected(s: DexSeries): Int = seriesMembers(s).count { it in collected }

/** Cards of the bundled catalogue's series `s` collected. */
fun GameState.collectedInBundled(s: DexSeries): Int = (DexSeries.bundledCodes[s] ?: emptySet()).count { it in collected }

/** Why a character looks the way it does (`why`, one or two sentences) and three short tags of its fund's facts. */
@Serializable
data class CharacterStory(val why: String, val traits: List<String>)

/**
 * Where a character stands in its square render (dex-character-frames.json): the box around it in fractions of the
 * square's side, and the render's backdrop near its top and at its foot (0xRRGGBB).
 */
data class CharacterFrame(
    val left: Double,
    val top: Double,
    val right: Double,
    val bottom: Double,
    val topColour: Long,
    val footColour: Long,
) {
    companion object {
        /** The renders' side in pixels; the measured boxes are in these. */
        const val side = 1024
    }
}

/** Every ETF's game character: its name by code; the art is the asset "Characters/<code>". */
object DexCharacters {
    val names: Map<String, String> by lazy {
        try {
            CoreJson.decode(MapSerializer(String.serializer(), String.serializer()), CoreResources.read("dex-characters.json"))
        } catch (_: Exception) {
            emptyMap()
        }
    }

    fun name(code: String): String? = names[code]

    /** The asset name of `code`'s character, null when it has none. */
    fun asset(code: String): String? = if (names[code] == null) null else "Characters/$code"

    @Serializable
    private data class Measured(val box: List<Int>, val bg: List<String>)

    val frames: Map<String, CharacterFrame> by lazy {
        val measured = try {
            CoreJson.decode(MapSerializer(String.serializer(), Measured.serializer()), CoreResources.read("dex-character-frames.json"))
        } catch (_: Exception) {
            emptyMap()
        }
        val out = linkedMapOf<String, CharacterFrame>()
        for ((code, m) in measured) {
            if (m.box.size != 4 || m.bg.size != 2) continue
            val top = parseColour(m.bg[0]) ?: continue
            val foot = parseColour(m.bg[1]) ?: continue
            val side = CharacterFrame.side.toDouble()
            out[code] = CharacterFrame(m.box[0] / side, m.box[1] / side, m.box[2] / side, m.box[3] / side, top, foot)
        }
        out
    }

    /** Swift `UInt32(text, radix: 16)`: hexadecimal digits only (an optional leading `+`), fitting 32 bits. */
    private fun parseColour(text: String): Long? {
        val digits = text.removePrefix("+")
        if (digits.isEmpty() || !digits.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) return null
        val value = digits.toBigInteger(16)
        return if (value.bitLength() <= 32) value.toLong() else null
    }

    /** Where `code`'s character stands in its render; null when it has none. */
    fun frame(code: String): CharacterFrame? = frames[code]

    /** Each character's story: which of its looks come from which of the fund's facts, and three tags of those facts. */
    val stories: Map<String, CharacterStory> by lazy {
        try {
            CoreJson.decode(MapSerializer(String.serializer(), CharacterStory.serializer()), CoreResources.read("dex-character-stories.json"))
        } catch (_: Exception) {
            emptyMap()
        }
    }

    /** `code`'s character's story; null when it has none. */
    fun story(code: String): CharacterStory? = stories[code]
}

/**
 * Lays a square character render in a window of any shape so its head and as much of it as `Fit` asks show, at about
 * one size on every card. See the iPhone's `CharacterFraming` for the whole reasoning.
 */
object CharacterFraming {
    const val fill = 0.9
    const val breadth = 0.75
    const val wide = 0.92
    /** The share of each side of the square that fades into the painted backdrop. */
    const val fade = 0.14
    /** The share of a card's picture window its code plate covers at the foot. */
    const val cardFoot = 0.2

    /** How much of the character a window shows. */
    data class Fit(
        /** The share of the character's height, from its top, that shows above the foot. */
        val upper: Double,
        /** How far a small character may be blown up, in heights of the space above the foot. */
        val zoom: Double,
    ) {
        companion object {
            /** The whole character: the battle tiles and the 收藏冊. */
            val whole = Fit(1.0, 1.6)
            /** Head to about the hips, big: the dex card. */
            val upperBody = Fit(0.6, 2.2)
        }
    }

    /** The square's side and its top-left corner in the window, in the window's units. */
    data class Placement(val side: Double, val x: Double, val y: Double)

    fun place(frame: CharacterFrame, width: Double, height: Double, foot: Double = 0.0, fit: Fit = Fit.whole): Placement {
        val room = maxOf(height - foot, 1.0)
        val tallness = maxOf(frame.bottom - frame.top, 0.01)
        val breadthNeeded = breadth * (frame.right - frame.left)
        val shown = maxOf(fit.upper * tallness, breadthNeeded, 0.01)
        val side = minOf(fill * room / shown, wide * width / maxOf(frame.right - frame.left, 0.01), fit.zoom * room)
        var x = width / 2 - (frame.left + frame.right) / 2 * side
        var y = if (tallness * side <= fill * room + 0.000001) {
            room / 2 - (frame.top + frame.bottom) / 2 * side
        } else {
            (1 - fill) / 2 * room - frame.top * side
        }
        if (side >= width) x = minOf(maxOf(x, width - side), 0.0)
        if (side >= height) y = minOf(maxOf(y, height - side), 0.0)
        // Hiding the square's edges never pushes the character (its shown part) out of its space.
        val shownBottom = frame.top + fit.upper * tallness
        x = minOf(maxOf(x, -frame.left * side), width - frame.right * side)
        y = minOf(maxOf(y, -frame.top * side), room - shownBottom * side)
        return Placement(side, x, y)
    }
}
