@file:OptIn(ExperimentalSerializationApi::class, InternalSerializationApi::class)

package com.sonia.etftogo.core.game

import com.sonia.etftogo.core.support.CoreJson
import com.sonia.etftogo.core.support.SwiftDate
import com.sonia.etftogo.core.support.swiftInstant
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.InternalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.KeepGeneratedSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.SetSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.SerialKind
import kotlinx.serialization.descriptors.buildSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject

/** Everything the game layer remembers; lives in `Portfolio.game` (null in files written before it existed). */
@Serializable(with = GameStateSerializer::class)
@KeepGeneratedSerializer
data class GameState(
    val xp: Int = 0,
    val coins: Int = 0,
    val dcaMonths: Set<YearMonth> = emptySet(),
    val longestStreak: Int = 0,
    /**
     * 已標記回補的月份（企劃 2）：使用者自己說「那個月其實有投入、只是沒記到買入」的月份，見 `DCAStreak`。只影響連勝顯示，
     * 不給經驗、不進 `dcaMonths`，所以補不出等級與獎勵。
     */
    val dcaBackfills: Set<YearMonth> = emptySet(),
    /** Dex card id -> when it was collected. */
    val collected: Map<String, SwiftDate> = emptyMap(),
    /** Achievement id -> when it was unlocked. */
    val unlocked: Map<String, SwiftDate> = emptyMap(),
    /** "2026-11" -> ids of that month's finished quests. */
    val questsDone: Map<String, Set<String>> = emptyMap(),
    /** The habit picked in onboarding; null until then (callers use `habit ?: Habit.DCA`). */
    val habit: Habit? = null,
    /** The nickname shown to a face-to-face opponent; lives on this phone, null until chosen. */
    val faceToFaceNickname: String? = null,
    /** Event counters for achievements whose data source has no record of its own. */
    val counts: Map<String, Int> = emptyMap(),
    /** The highest level whose LEVEL×UP has been shown. Saved, so each level is celebrated once. */
    val celebratedLevel: Int = 1,
    /** The experience event that came last; the LEVEL×UP screen names it as the reason. */
    val lastAward: XPEvent? = null,
    /**
     * Coins held when the last LEVEL×UP was accepted, less what the shop took since; the next one lists the coins
     * earned since (`coins - celebratedCoins`). A purchase lowers both by its price, so this can go below 0.
     */
    val celebratedCoins: Int = 0,
    /** Achievements already shown, or held, at the last LEVEL×UP. */
    val celebratedAchievements: Set<String> = emptySet(),
    /** Rewards already paid, by key, so repeating an action earns nothing (ruling R34). */
    val rewardKeys: Set<String> = emptySet(),
    /** Experience earned in each Taipei month, "2026-11" -> points, from the day this was first recorded. */
    val xpByMonth: Map<String, Int> = emptyMap(),
    /** The one-time migrations already run on this progress; 0 in saves made before them. */
    val migration: Int = 0,
    /** When the migrations first ran on this phone. */
    val migratedAt: SwiftDate? = null,
    /** Training points earned, ledger key -> points (contract §A.11). Kept apart from `rewardKeys` (see `isFresh`). */
    val trainingLedger: Map<String, Int> = emptyMap(),
    /** Each card's training, by its code. */
    val cardTraining: Map<String, CardTraining> = emptyMap(),
    /** Finished battles, newest first, at most `Battle.historyLimit`. */
    val battleHistory: List<BattleRecord> = emptyList(),
    /** The series (`DexSeries.key`) won with, for 「四個系列都贏過」. */
    val battleWonSeries: Set<String> = emptySet(),
    /** The last daily question answered. */
    val lastQuiz: QuizAnswer? = null,
    /** 金幣商店: the looks bought, item id -> what it cost and when. Looks only: the battle rules never read this. */
    val cosmetics: Map<String, CosmeticPurchase> = emptyMap(),
    /** The look worn in each slot, `CosmeticSlot.rawValue` -> item id; `Cosmetics.emptySlot` for a slot emptied on purpose. */
    val equippedCosmetics: Map<String, String> = emptyMap(),
    /** The highest `DexCardStage` whose reveal each card has shown, code -> raw value. */
    val dexShown: Map<String, Int> = emptyMap(),
    /**
     * 大廳的「試試」任務（[TryFeature]）：打開過的功能，raw value -> 第一次打開那個月的 `YearMonth.key`。看不懂的名稱（較新
     * 版本寫的）保留不理（iPhone `featuresTried`）。
     */
    val featuresTried: Map<String, String> = emptyMap(),
) {
    fun counter(key: CounterKey): Int = counts[key.rawValue] ?: 0
    fun count(key: CounterKey): GameState = copy(counts = counts + (key.rawValue to counter(key) + 1))

    /** A newbie is someone who has not started a DCA yet. */
    val isNewbie: Boolean get() = dcaMonths.isEmpty()

    /** Nothing has been earned yet: no experience, no 定期定額 month, no card collected, no reward paid. */
    val isFresh: Boolean get() = xp == 0 && dcaMonths.isEmpty() && collected.isEmpty() && rewardKeys.isEmpty()

    /**
     * A backup's progress as it is taken over: totals never negative, months never more than the total, training as it
     * can be used, at most `Battle.historyLimit` battles, and the shop checked.
     */
    fun checkedForAdoption(): GameState {
        var game = copy(xp = maxOf(0, xp), coins = maxOf(0, coins))
        val months = game.xpByMonth.values
        if (months.any { it < 0 } || months.fold(0.0) { a, b -> a + b } > game.xp.toDouble()) game = game.copy(xpByMonth = emptyMap())
        game = game.copy(
            trainingLedger = game.trainingLedger.filter { it.value > 0 },
            cardTraining = game.cardTraining.mapValues { it.value.usable() },
        )
        if (game.battleHistory.size > Battle.historyLimit) {
            game = game.copy(battleHistory = game.battleHistory.sortedWith(BattleRecord.newestFirst).take(Battle.historyLimit))
        }
        return game.checkCosmetics()
    }

    data class Adoption(val game: GameState?, val skipped: Boolean)

    companion object {
        /**
         * The progress to keep when a backup is imported, and whether the backup's was left out. A fresh game (or none)
         * takes the backup's whole; a game that already has progress stays exactly as it is. The two are never merged.
         */
        fun afterImport(local: GameState?, incoming: GameState?): Adoption {
            if (incoming == null) return Adoption(local, false)
            if (local == null || local.isFresh) return Adoption(incoming.checkedForAdoption(), false)
            return Adoption(local, incoming != local && !incoming.isFresh)
        }
    }
}

/**
 * Every field falls back to its default so progress saved by an older build never fails to decode; an event a later
 * build added reads as unknown, and the fields Swift reads with `try?` (battles, the daily question, the shop, the
 * dex reveals) read as empty when they can not be read. Encoding is the plain one.
 *
 * The descriptor is not a class one, so `StrictShape` leaves the object to this decoder, which checks each field
 * strictly itself (and leniently where Swift does).
 */
object GameStateSerializer : KSerializer<GameState> {
    private val plain = GameState.generatedSerializer()
    override val descriptor: SerialDescriptor = buildSerialDescriptor("com.sonia.etftogo.core.game.GameState", SerialKind.CONTEXTUAL)
    override fun serialize(encoder: Encoder, value: GameState) = plain.serialize(encoder, value)

    override fun deserialize(decoder: Decoder): GameState {
        val obj = (decoder as JsonDecoder).decodeJsonElement() as? JsonObject ?: throw SerializationException("game is not an object")
        fun <T> field(key: String, serializer: KSerializer<T>): T? {
            val element = obj[key] ?: return null
            if (element is JsonNull) return null
            return CoreJson.decode(serializer, element)
        }
        fun <T> lenient(key: String, serializer: KSerializer<T>): T? = try { field(key, serializer) } catch (_: Exception) { null }
        val dates = MapSerializer(String.serializer(), Double.serializer())
        val strings = SetSerializer(String.serializer())
        val ints = MapSerializer(String.serializer(), Int.serializer())
        val xp = field("xp", Int.serializer()) ?: 0
        val coins = field("coins", Int.serializer()) ?: 0
        val unlocked = field("unlocked", dates)?.mapValues { swiftInstant(it.value) } ?: emptyMap()
        return GameState(
            xp = xp,
            coins = coins,
            dcaMonths = field("dcaMonths", SetSerializer(YearMonth.serializer())) ?: emptySet(),
            longestStreak = field("longestStreak", Int.serializer()) ?: 0,
            dcaBackfills = field("dcaBackfills", SetSerializer(YearMonth.serializer())) ?: emptySet(),
            collected = field("collected", dates)?.mapValues { swiftInstant(it.value) } ?: emptyMap(),
            unlocked = unlocked,
            questsDone = field("questsDone", MapSerializer(String.serializer(), strings)) ?: emptyMap(),
            habit = field("habit", Habit.serializer()),
            faceToFaceNickname = field("faceToFaceNickname", String.serializer()),
            counts = field("counts", ints) ?: emptyMap(),
            // Progress saved before celebrations were recorded: the levels already held are not new.
            celebratedLevel = field("celebratedLevel", Int.serializer()) ?: GameRules.level(xp),
            lastAward = lenient("lastAward", XPEvent.serializer()),
            celebratedCoins = field("celebratedCoins", Int.serializer()) ?: coins,
            celebratedAchievements = field("celebratedAchievements", strings) ?: unlocked.keys,
            rewardKeys = field("rewardKeys", strings) ?: emptySet(),
            xpByMonth = field("xpByMonth", ints) ?: emptyMap(),
            migration = field("migration", Int.serializer()) ?: 0,
            migratedAt = field("migratedAt", Double.serializer())?.let(::swiftInstant),
            trainingLedger = field("trainingLedger", ints) ?: emptyMap(),
            cardTraining = field("cardTraining", MapSerializer(String.serializer(), CardTraining.serializer())) ?: emptyMap(),
            // One battle that can not be read should not make the whole progress unreadable.
            battleHistory = lenient("battleHistory", ListSerializer(BattleRecord.serializer())) ?: emptyList(),
            battleWonSeries = field("battleWonSeries", strings) ?: emptySet(),
            lastQuiz = lenient("lastQuiz", QuizAnswer.serializer()),
            // Saves from before the shop own nothing and wear the default looks; the coins they hold stay as they are.
            cosmetics = lenient("cosmetics", MapSerializer(String.serializer(), CosmeticPurchase.serializer())) ?: emptyMap(),
            equippedCosmetics = lenient("equippedCosmetics", MapSerializer(String.serializer(), String.serializer())) ?: emptyMap(),
            dexShown = lenient("dexShown", ints) ?: emptyMap(),
            featuresTried = lenient("featuresTried", MapSerializer(String.serializer(), String.serializer())) ?: emptyMap(),
        )
    }
}
