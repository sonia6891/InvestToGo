@file:OptIn(ExperimentalSerializationApi::class, kotlinx.serialization.InternalSerializationApi::class)

package com.sonia.etftogo.core.game

import com.sonia.etftogo.core.support.CoreJson
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.KeepGeneratedSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.SerialKind
import kotlinx.serialization.descriptors.buildSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import java.time.Instant
import java.time.temporal.IsoFields
import java.util.Locale

// Card training (card-battle design 4.3, contract §A.10–A.12). Training points are earned by the habits the app is
// about (checking in, the daily question, a monthly 定期定額, records kept) and never by an amount of money, so a
// bigger investment never makes a stronger card. Points are spent on any collected card, held or not.

/** One card's training. JSON keys level, alloc, lv10, respecMonth. */
@Serializable(with = CardTrainingSerializer::class)
@KeepGeneratedSerializer
data class CardTraining(
    val level: Int = 1,
    val alloc: StatAllocation = StatAllocation(),
    val lv10: Lv10Choice? = null,
    /** The Taipei month (`YearMonth.key`) of the last time the stat points were handed back; once a month per card. */
    val respecMonth: String? = null,
) {
    /** The training as the rules use it: level 1…10, stat points that fit the level, a level-10 choice only at level 10. */
    fun usable(): CardTraining {
        val l = level.coerceIn(1, Training.maxLevel)
        return CardTraining(l, if (alloc.fits(l)) alloc else StatAllocation(), if (l < Training.maxLevel) null else lv10, respecMonth)
    }
}

/** Every field falls back to its default, a level from a damaged file is kept to 1…10, an unknown choice reads as none. */
object CardTrainingSerializer : KSerializer<CardTraining> {
    private val plain = CardTraining.generatedSerializer()
    // Not a class descriptor: `StrictShape` would refuse a mistyped lenient field before this decoder reads it as Swift's `try?` does.
    override val descriptor: SerialDescriptor = buildSerialDescriptor("com.sonia.etftogo.core.game.CardTraining", SerialKind.CONTEXTUAL)
    override fun serialize(encoder: Encoder, value: CardTraining) = plain.serialize(encoder, value)
    override fun deserialize(decoder: Decoder): CardTraining {
        val obj = (decoder as JsonDecoder).decodeJsonElement() as? JsonObject ?: throw SerializationException("training is not an object")
        fun <T> field(key: String, serializer: KSerializer<T>): T? {
            val element = obj[key] ?: return null
            if (element is JsonNull) return null
            return CoreJson.decode(serializer, element)
        }
        val level = field("level", Int.serializer()) ?: 1
        return CardTraining(
            level = level.coerceIn(1, Training.maxLevel),
            alloc = field("alloc", StatAllocation.serializer()) ?: StatAllocation(),
            // A choice a later build added reads as none rather than failing the whole progress.
            lv10 = try { field("lv10", Lv10Choice.serializer()) } catch (_: Exception) { null },
            respecMonth = field("respecMonth", String.serializer()),
        )
    }
}

object Training {
    const val maxLevel = 10
    /** From this level every move works in its stronger form. */
    const val enhanceLevel = 5

    /** Points to go from `level` to `level + 1`: 5 × level (1→2 costs 5, 9→10 costs 45). */
    fun cost(level: Int): Int = 5 * level

    /** Points spent to train a card from level 1 to `level` (kept to 1…10): 5 × L × (L − 1) / 2, 225 for level 10. */
    fun totalCost(toReach: Int): Int {
        val l = toReach.coerceIn(1, maxLevel)
        return 5 * l * (l - 1) / 2
    }

    /** The ISO week in Taipei time: 「2026-W49」. */
    fun weekKey(date: Instant): String {
        val d = date.atZone(GameRules.taipei).toLocalDate()
        return "%04d-W%02d".format(Locale.ROOT, d.get(IsoFields.WEEK_BASED_YEAR), d.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR))
    }

    /** A ledger key: 「train|<source>|<period>」, then 「|<extra>」 when there is one. */
    fun key(source: Source, period: String, extra: String? = null): String {
        var key = "train|${source.rawValue}|$period"
        if (extra != null) key += "|$extra"
        return key
    }

    /** Where a ledger key's points came from; null for 「train|demo」 and any key this build does not know. */
    fun source(ofKey: String): Source? {
        val parts = ofKey.split("|")
        if (parts.size < 3 || parts[0] != "train") return null
        return Source.entries.firstOrNull { it.rawValue == parts[1] }
    }

    /**
     * The lobby's daily card has seven dots: 0 for no streak, otherwise (streak − 1) % 7 + 1, so day 7 fills them and
     * day 8 starts a new row of one.
     */
    fun streakDots(streak: Int): Int = if (streak <= 0) 0 else (streak - 1) % 7 + 1

    /**
     * The sum of `values`, held at `Int.MAX_VALUE` / `Int.MIN_VALUE` instead of overflowing: the numbers come from saved
     * files, and a damaged one should read as "a lot" rather than wrap around.
     */
    fun saturatingSum(values: Iterable<Int>): Int {
        var total = 0
        for (value in values) {
            val sum = total.toLong() + value
            if (sum > Int.MAX_VALUE || sum < Int.MIN_VALUE) return if (value > 0) Int.MAX_VALUE else Int.MIN_VALUE
            total = sum.toInt()
        }
        return total
    }

    /** Where training points come from (§A.11). None of them reads an amount of money. */
    enum class Source(val rawValue: String, val points: Int, val label: String, val cadence: String) {
        CHECKIN("checkin", 1, "每日簽到", "每天"),
        QUIZ("quiz", 1, "每日一題", "每天"),
        BATTLE("battle", 1, "對戰", "每天"),
        STREAK7("streak7", 5, "連續簽到 7 天", "每週"),
        NEWCARD("newcard", 2, "這週收集新卡", "每週"),
        DCA("dca", 10, "當月定期定額", "每月"),
        QUEST("quest", 3, "完成每月任務", "每月"),
        DIVIDEND("dividend", 3, "記錄配息", "每月"),
        RECONCILE("reconcile", 3, "對帳", "每月"),
    }
}

/** Why a training action did not happen. Returned rather than thrown. */
sealed class TrainingError {
    data object NotCollected : TrainingError()
    data object MaxLevel : TrainingError()
    data class NotEnoughPoints(val need: Int, val have: Int) : TrainingError()
    data object NoFreePoint : TrainingError()
    data object RespecUsed : TrainingError()
    data object NotLevel10 : TrainingError()
    data object Lv10Chosen : TrainingError()

    val message: String get() = when (this) {
        NotCollected -> "這張卡還沒收集，先在圖鑑收集它。"
        MaxLevel -> "已經練到最高的 10 級了。"
        is NotEnoughPoints -> "訓練點不夠：要 $need 點，現在有 $have 點。"
        NoFreePoint -> "沒有可以分配的素質點了，升一級就多 1 點。"
        RespecUsed -> "這張卡這個月已經重新分配過了，下個月可以再用。"
        NotLevel10 -> "練到 10 級才能選。"
        Lv10Chosen -> "已經選好了；重新分配素質時可以重選。"
    }
}

/** Every training point earned: the ledger's values added up. */
val GameState.trainingEarned: Int get() = Training.saturatingSum(trainingLedger.values)

/** Points spent: what each card's level cost to reach. */
val GameState.trainingSpent: Int get() = Training.saturatingSum(cardTraining.values.map { Training.totalCost(it.level) })

/** Points left to spend, never below 0. */
val GameState.trainingBalance: Int get() {
    val earned = trainingEarned
    val spent = trainingSpent
    return if (earned > spent) earned - spent else 0
}

/** The card's training; a card never trained is level 1 with no points handed out. */
fun GameState.training(code: String): CardTraining = cardTraining[code] ?: CardTraining()

/** The card's training as the rules use it, whatever a saved file says (the same clean-up `checkedForAdoption` makes). */
internal fun GameState.usableTraining(code: String): CardTraining = training(code).usable()

/** Stat points the card has earned (one a level above 1) and not handed out yet. */
fun GameState.freePoints(code: String): Int {
    val t = usableTraining(code)
    return maxOf(0, t.level - 1 - t.alloc.total)
}

/** The stat points can be handed back once a Taipei month per card. */
fun GameState.canRespec(code: String, now: Instant): Boolean = training(code).respecMonth != YearMonth.of(now).key

/**
 * Records `points` (when more than 0) the first time `key` is seen and returns them; a key already there earns 0.
 * Keys are never removed, so deleting a record and adding it again earns nothing a second time.
 */
fun GameState.earnTraining(key: String, points: Int): Pair<GameState, Int> {
    if (points <= 0 || key in trainingLedger) return this to 0
    return copy(trainingLedger = trainingLedger + (key to points)) to points
}

/** One level up, for `Training.cost` points. Any collected card can be trained, held or not; one not collected can not. */
fun GameState.levelUp(code: String): Pair<GameState, TrainingError?> {
    if (code !in collected) return this to TrainingError.NotCollected
    val t = usableTraining(code)
    if (t.level >= Training.maxLevel) return this to TrainingError.MaxLevel
    val need = Training.cost(t.level)
    val have = trainingBalance
    if (have < need) return this to TrainingError.NotEnoughPoints(need, have)
    return copy(cardTraining = cardTraining + (code to t.copy(level = t.level + 1))) to null
}

/** Hands one free stat point to `stat`. */
fun GameState.allocate(code: String, stat: BattleStat): Pair<GameState, TrainingError?> {
    if (freePoints(code) <= 0) return this to TrainingError.NoFreePoint
    val t = usableTraining(code)
    return copy(cardTraining = cardTraining + (code to t.copy(alloc = t.alloc.with(stat, t.alloc[stat] + 1)))) to null
}

/**
 * Hands every stat point back and clears the level-10 choice, once a Taipei month per card. The level stays and no
 * training point comes back.
 */
fun GameState.respec(code: String, now: Instant): Pair<GameState, TrainingError?> {
    if (!canRespec(code, now)) return this to TrainingError.RespecUsed
    val t = usableTraining(code)
    return copy(cardTraining = cardTraining + (code to t.copy(alloc = StatAllocation(), lv10 = null, respecMonth = YearMonth.of(now).key))) to null
}

/** The level-10 milestone: a second move or the stronger type bonus, chosen once (a respec clears it). */
fun GameState.chooseLv10(code: String, choice: Lv10Choice): Pair<GameState, TrainingError?> {
    val t = usableTraining(code)
    if (t.level != Training.maxLevel) return this to TrainingError.NotLevel10
    if (t.lv10 != null) return this to TrainingError.Lv10Chosen
    return copy(cardTraining = cardTraining + (code to t.copy(lv10 = choice))) to null
}

/**
 * The card as it goes into a deck, always valid: the level kept to 1…10, stat points that do not fit the level
 * dropped, no level-10 choice below level 10. Only the code, the series and the training go in: no fund data.
 */
fun GameState.deckCard(code: String, order: Int, series: DexSeries): DeckCard {
    val t = usableTraining(code)
    return DeckCard(code, order, series, t.level, t.alloc, t.lv10)
}

// The daily check-in (§A.12): opening the app is enough.

/** Checked in on that Taipei day (「2026-12-06」). */
fun GameState.checkedIn(day: String): Boolean = Training.key(Training.Source.CHECKIN, day) in trainingLedger

/**
 * Days checked in one after another, counted back from today; when today has no check-in yet it counts from yesterday
 * (not checked in yet is not a break). None → 0.
 */
fun GameState.checkInStreak(now: Instant): Int {
    var date = now.atZone(GameRules.taipei).toLocalDate()
    if (!checkedIn(dayKey(date))) date = date.minusDays(1)
    var streak = 0
    // Bounded, so a ledger made of every day there is can not keep this looping.
    for (i in 0 until 10_000) {
        if (!checkedIn(dayKey(date))) break
        streak += 1
        date = date.minusDays(1)
    }
    return streak
}

private fun dayKey(date: java.time.LocalDate): String =
    "%04d-%02d-%02d".format(Locale.ROOT, date.year, date.monthValue, date.dayOfMonth)

/**
 * Today's check-in: 1 point, and 5 more when the streak it makes is a multiple of 7. Returns the points it earned; a
 * second check-in the same day earns 0 and changes nothing.
 */
fun GameState.checkIn(now: Instant): Pair<GameState, Int> {
    val today = gameDay(now)
    if (checkedIn(today)) return this to 0
    var (game, earned) = earnTraining(Training.key(Training.Source.CHECKIN, today), Training.Source.CHECKIN.points)
    val streak = game.checkInStreak(now)
    if (streak > 0 && streak % 7 == 0) {
        val (next, more) = game.earnTraining(Training.key(Training.Source.STREAK7, today), Training.Source.STREAK7.points)
        game = next
        earned += more
    }
    return game to earned
}

/** The level-10 milestone, one or the other: learn a second move, or raise the card's type bonus from ×1.5 to ×1.7. */
@Serializable
enum class Lv10Choice(val rawValue: String) {
    @SerialName("move") MOVE("move"),
    @SerialName("boost") BOOST("boost"),
}
