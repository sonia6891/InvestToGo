package com.sonia.etftogo.core.sync

import com.sonia.etftogo.core.game.Battle
import com.sonia.etftogo.core.game.BattleRecord
import com.sonia.etftogo.core.game.CardTraining
import com.sonia.etftogo.core.game.GameState
import com.sonia.etftogo.core.game.QuizAnswer
import com.sonia.etftogo.core.game.YearMonth
import com.sonia.etftogo.core.game.mergeCoins
import com.sonia.etftogo.core.models.AlertEngine
import com.sonia.etftogo.core.models.Portfolio
import com.sonia.etftogo.core.models.PriceAlert
import com.sonia.etftogo.core.support.AppDataError
import com.sonia.etftogo.core.support.CoreJson
import com.sonia.etftogo.core.support.KeyValueStore
import com.sonia.etftogo.core.support.SwiftDate
import com.sonia.etftogo.core.support.SwiftUUID
import com.sonia.etftogo.core.support.uuidString
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Required
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.buildClassSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonEncoder
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonObject
import java.time.Duration
import java.time.Instant
import java.util.Base64
import java.util.UUID

// 雲端同步 (docs/superpowers/specs/2026-12-04-account-login-and-cloud-sync-design.md §4): what one account keeps in
// the cloud, how it is made from this phone's records and settings, and how two copies are put together.
// Pure: no network, no keystore, no files. The app reads and writes the records and settings around it.

/** One setting kept in the settings store, with the kind of value the app stores under it. */
data class SyncSetting(val key: String, val kind: Kind) {
    enum class Kind { BOOL, INT, DOUBLE, STRING, DATA }
}

/**
 * A setting's value as it travels. Typed, so a Bool never comes back as 1 and a Double never as an Int. JSON is Swift's
 * synthesized enum coding: `{"bool":{"_0":true}}`, data as base64 text. Swift's `Int` is 64 bits, so `Long`.
 */
@Serializable(with = SettingValueSerializer::class)
sealed class SettingValue {
    data class Bool(val value: Boolean) : SettingValue()
    data class Int(val value: Long) : SettingValue()
    data class Double(val value: kotlin.Double) : SettingValue()
    data class Str(val value: String) : SettingValue()
    data class Data(val value: ByteArray) : SettingValue() {
        override fun equals(other: Any?): Boolean = other is Data && value.contentEquals(other.value)
        override fun hashCode(): kotlin.Int = value.contentHashCode()
    }
}

object SettingValueSerializer : KSerializer<SettingValue> {
    override val descriptor: SerialDescriptor = buildClassSerialDescriptor("com.sonia.etftogo.core.sync.SettingValue")

    override fun serialize(encoder: Encoder, value: SettingValue) {
        val (case, payload) = when (value) {
            is SettingValue.Bool -> "bool" to JsonPrimitive(value.value)
            is SettingValue.Int -> "int" to JsonPrimitive(value.value)
            is SettingValue.Double -> "double" to JsonPrimitive(value.value)
            is SettingValue.Str -> "string" to JsonPrimitive(value.value)
            is SettingValue.Data -> "data" to JsonPrimitive(Base64.getEncoder().encodeToString(value.value))
        }
        (encoder as JsonEncoder).encodeJsonElement(JsonObject(mapOf(case to JsonObject(mapOf("_0" to payload)))))
    }

    override fun deserialize(decoder: Decoder): SettingValue {
        val obj = (decoder as JsonDecoder).decodeJsonElement() as? JsonObject ?: throw SerializationException("setting is not an object")
        if (obj.size != 1) throw SerializationException("setting must have one case")
        val (case, body) = obj.entries.first()
        val value: JsonElement = (body as? JsonObject)?.get("_0") ?: throw SerializationException("setting has no value")
        return when (case) {
            "bool" -> SettingValue.Bool(CoreJson.decode(Boolean.serializer(), value))
            "int" -> SettingValue.Int(CoreJson.decode(Long.serializer(), value))
            "double" -> SettingValue.Double(CoreJson.decode(kotlin.Double.serializer(), value))
            "string" -> SettingValue.Str(CoreJson.decode(String.serializer(), value))
            "data" -> SettingValue.Data(
                try { Base64.getDecoder().decode(CoreJson.decode(String.serializer(), value)) } catch (e: IllegalArgumentException) {
                    throw SerializationException("not base64", e)
                }
            )
            else -> throw SerializationException("unknown setting kind $case")
        }
    }
}

object SyncSettings {
    private fun s(key: String, kind: SyncSetting.Kind) = SyncSetting(key, kind)

    /** Every setting that is the viewer's own choice (§4 「設定」). Not here, on purpose: see `neverSynced`. */
    val all: List<SyncSetting> = listOf(
        s("appearance", SyncSetting.Kind.STRING),
        s("hideAmounts", SyncSetting.Kind.BOOL),
        s("readNotices", SyncSetting.Kind.STRING),
        s("goalMonthlyIncome", SyncSetting.Kind.DOUBLE),
        s("goalAssumedYield", SyncSetting.Kind.DOUBLE),
        s("goalCapital", SyncSetting.Kind.DOUBLE),
        // 存錢目標反推's four fields, kept as typed.
        s("goalPlanner.target", SyncSetting.Kind.STRING),
        s("goalPlanner.years", SyncSetting.Kind.STRING),
        s("goalPlanner.current", SyncSetting.Kind.STRING),
        s("goalPlanner.return", SyncSetting.Kind.STRING),
        s("backtest.symbols", SyncSetting.Kind.STRING),
        s("backtest.weights", SyncSetting.Kind.STRING),
        s("backtest.monthly", SyncSetting.Kind.STRING),
        s("backtest.years", SyncSetting.Kind.INT),
        s("backtest.reinvest", SyncSetting.Kind.BOOL),
        s("reportShowDividends", SyncSetting.Kind.BOOL),
        s("reportSeenMonth", SyncSetting.Kind.STRING),
        // 怪獸月報's 費用比較 estimates (`FeeSavings`), so a new phone's report has them too.
        s("report.feeSavings", SyncSetting.Kind.DATA),
        s("onboarded", SyncSetting.Kind.BOOL),
        s("onboarding.monthly", SyncSetting.Kind.INT),
        s("onboarding.symbol", SyncSetting.Kind.STRING),
        s("onboarding.debitDay", SyncSetting.Kind.INT),
        s("onboarding.remind", SyncSetting.Kind.BOOL),
        s("onboarding.remindMinutes", SyncSetting.Kind.INT),
        s("onboarding.remindEve", SyncSetting.Kind.BOOL),
        s("dcaReminder.showAmount", SyncSetting.Kind.BOOL),
        // 配息提醒's switch; the app schedules the reminders again after a sync turns it on.
        s("dividendReminders", SyncSetting.Kind.BOOL),
        // 除息提醒's switch; the app schedules them again after a sync turns it on.
        s("exDividendReminders", SyncSetting.Kind.BOOL),
        s("pocket.skin", SyncSetting.Kind.STRING),
        s("pocket.sound", SyncSetting.Kind.BOOL),
        s("netMarketValue", SyncSetting.Kind.BOOL),
        s("brokerFeeRates", SyncSetting.Kind.DATA),
        // The broker app the lobby's 「打開我的券商」 opens: its key only.
        s("brokerApp.chosen", SyncSetting.Kind.STRING),
    )

    /** Never synced, whatever is added to `all` later: a test holds the two lists apart. */
    val neverSynced: Set<String> = setOf(
        "appLock.on", "appLock.faceID", "appLock.backoff", "appLock.pattern",
        "usageStats.on", "usageStats.queue", "usageStats.firstOpenQueued", "usageStats.lastDailyDay",
        "review.asked", "review.days", "review.firstDay", "review.lastDay",
    )

    /**
     * The settings this store holds, by key; a key never set is left out. The store holds text: booleans as
     * "true"/"false", numbers as their text, data as base64 (as iPhone's `UserDefaults` reads, unreadable text reads as
     * false or 0).
     */
    fun read(store: KeyValueStore): Map<String, SettingValue> {
        val found = linkedMapOf<String, SettingValue>()
        for (setting in all) {
            val text = store.getString(setting.key) ?: continue
            found[setting.key] = when (setting.kind) {
                SyncSetting.Kind.BOOL -> SettingValue.Bool(text == "true")
                SyncSetting.Kind.INT -> SettingValue.Int(text.toLongOrNull() ?: 0)
                SyncSetting.Kind.DOUBLE -> SettingValue.Double(text.toDoubleOrNull() ?: 0.0)
                SyncSetting.Kind.STRING -> SettingValue.Str(text)
                SyncSetting.Kind.DATA -> SettingValue.Data(try { Base64.getDecoder().decode(text) } catch (_: IllegalArgumentException) { continue })
            }
        }
        return found
    }

    /**
     * Writes the values for known keys whose kind matches; anything else (a key this build does not know, a value of the
     * wrong kind) is skipped, so a newer phone's settings can never break an older one.
     */
    fun write(values: Map<String, SettingValue>, store: KeyValueStore) {
        for (setting in all) {
            val value = values[setting.key] ?: continue
            when {
                setting.kind == SyncSetting.Kind.BOOL && value is SettingValue.Bool -> store.putBool(setting.key, value.value)
                setting.kind == SyncSetting.Kind.INT && value is SettingValue.Int -> store.putString(setting.key, value.value.toString())
                setting.kind == SyncSetting.Kind.DOUBLE && value is SettingValue.Double && value.value.isFinite() -> store.putDouble(setting.key, value.value)
                setting.kind == SyncSetting.Kind.STRING && value is SettingValue.Str -> store.putString(setting.key, value.value)
                setting.kind == SyncSetting.Kind.DATA && value is SettingValue.Data -> store.putString(setting.key, Base64.getEncoder().encodeToString(value.value))
                else -> continue
            }
        }
    }
}

/** Everything one account keeps in the cloud. */
@Serializable
data class SyncPayload(
    @Required val schema: Int = 1,
    /**
     * The records: holdings, trades, dividends, favourites, comparison, combo, quick DCA, game, legacy data, fees,
     * imported fund holdings, and 到價提醒 in `alerts` (as in a backup). Never quotes, price histories or the holdings
     * history: caches that are fetched again.
     */
    @Required val records: Portfolio,
    @Required val settings: Map<String, SettingValue>,
    /**
     * Holdings, dividends and trades deleted on a phone, so putting two copies together does not bring them back
     * (`SyncMerge.merge`). Absent in copies written before it existed; older versions skip it.
     */
    val deleted: List<SyncDeletion>? = null,
) {
    fun encoded(): ByteArray {
        val bytes = CoreJson.json.encodeToString(serializer(), this).toByteArray()
        if (bytes.size > byteLimit) throw SyncError.TooLarge
        return bytes
    }

    /** Whether there is anything of the viewer's own in it: the first sign-in asks only when both sides have some. */
    val hasContent: Boolean get() =
        records.holdings.isNotEmpty() || records.dividends.isNotEmpty() || !(records.trades ?: emptyList()).isEmpty() ||
            records.favorites.isNotEmpty() || !(records.alerts ?: emptyList()).isEmpty() || !(records.game?.isFresh ?: true)

    companion object {
        /** Over this, nothing is uploaded: the same limit as a backup. */
        const val byteLimit = 5_000_000

        /** The payload for these records, alerts and settings, with the caches taken out. */
        fun make(records: Portfolio, alerts: List<PriceAlert>, settings: Map<String, SettingValue>): SyncPayload =
            SyncPayload(records = records.copy(quotes = emptyMap(), histories = null, componentHistory = null, alerts = alerts.ifEmpty { null }),
                settings = settings)

        /** A payload from the cloud, checked the way a backup is: anything the records' own checks refuse is refused. */
        fun decode(bytes: ByteArray): SyncPayload {
            if (bytes.size > byteLimit) throw SyncError.TooLarge
            val payload = try { CoreJson.decode(serializer(), bytes) } catch (_: Exception) { throw SyncError.Unreadable }
            if (payload.schema != 1) throw SyncError.NewerSchema
            try { Portfolio.decodeBackup(payload.records.encode()) } catch (_: Exception) { throw SyncError.Unreadable }
            return payload
        }
    }
}

/**
 * A record (holding, dividend or trade, by its id) deleted on one phone, and when: a copy that still has it does not
 * bring it back. Kept [SyncMerge.deletionsKept], then forgotten. JSON as iPhone's: `{"id":"<UUID>","at":<seconds since 2001>}`.
 */
@Serializable
data class SyncDeletion(@Required val id: SwiftUUID, @Required val at: SwiftDate)

sealed class SyncError(text: String) : AppDataError(text) {
    data object TooLarge : SyncError("資料超過 5 MB 上限，這次沒有同步；手機上的資料沒有變。")
    data object Unreadable : SyncError("雲端的資料無法讀取，這次沒有同步；手機上的資料沒有變。")
    data object NewerSchema : SyncError("雲端的資料來自較新版本的 App，請先更新 App 再同步。")
}

/**
 * The answers to the first sign-in when the phone and the cloud both have records (§3). [FRESH]: the records on this
 * phone are another account's and are not wanted: this account starts from its own cloud copy, or from nothing.
 */
enum class FirstSyncChoice { MERGE, KEEP_CLOUD, KEEP_PHONE, FRESH }

object SyncMerge {
    /**
     * What the first sign-in does without asking: nothing to choose when one side is empty, nor when both hold the same
     * holdings, dividends and trades (signing in again with the account this phone already had: owner 2026-12-17, the
     * question showed two identical sides). Then they are put together (MERGE), which loses nothing (iPhone).
     */
    fun automaticChoice(phone: SyncPayload, cloud: SyncPayload?): FirstSyncChoice? {
        if (cloud == null || !cloud.hasContent) return FirstSyncChoice.KEEP_PHONE
        if (!phone.hasContent) return FirstSyncChoice.KEEP_CLOUD
        return if (sameRecords(phone, cloud)) FirstSyncChoice.MERGE else null
    }

    /**
     * The same holdings, dividends and trades on both sides: the same ids, each record with the same content. With none
     * on either side any two accounts would match, so then the 自選 and the price alerts must be the same, and not both
     * empty (game progress alone tells nothing): another account's favourites, coins and cards are not put into this
     * one without asking.
     */
    fun sameRecords(a: SyncPayload, b: SyncPayload): Boolean {
        if (!(same(a.records.holdings, b.records.holdings, { it.id }) && same(a.records.dividends, b.records.dividends, { it.id }) &&
                same(a.records.trades.orEmpty(), b.records.trades.orEmpty(), { it.id }))) return false
        val none = a.records.holdings.isEmpty() && a.records.dividends.isEmpty() && a.records.trades.orEmpty().isEmpty()
        val alerts = a.records.alerts.orEmpty().map { it.id }.toSet()
        return !none || ((a.records.favorites.isNotEmpty() || alerts.isNotEmpty()) && a.records.favorites == b.records.favorites &&
            alerts == b.records.alerts.orEmpty().map { it.id }.toSet())
    }

    private fun <T> same(a: List<T>, b: List<T>, id: (T) -> Any): Boolean {
        if (a.size != b.size) return false
        val left = a.associateBy(id)
        val right = b.associateBy(id)
        return left.size == a.size && right.size == b.size && left == right
    }

    /**
     * The two copies together, as importing a backup puts them together: records matched by their stable ids (the
     * phone's copy of a record both have wins), lists joined, the phone's settings kept and the cloud's added where the
     * phone has none. Game progress is put together field by field (`game`). A holding, dividend or trade either side
     * lists as deleted (`deleted`) stays deleted: a holding sold off on one phone never comes back from the other next
     * to its 賣出 record.
     */
    /**
     * [kept]: records this phone added or brought back since its last sync (a backup restored, same ids). They win over a
     * deletion either side lists, and that deletion is dropped (as on the iPhone).
     */
    fun merge(phone: SyncPayload, cloud: SyncPayload, now: Instant = Instant.now(), kept: Set<UUID> = emptySet()): SyncPayload {
        val mine = phone.records
        val other = cloud.records
        val deleted = deletions(phone.deleted, cloud.deleted, now)?.filter { it.id !in kept }?.ifEmpty { null }
        val gone = deleted.orEmpty().map { it.id }.toSet()
        val trades = joined(mine.trades ?: emptyList(), other.trades ?: emptyList()) { it.id }.filter { it.id !in gone }
        // 到價提醒: the phone's first, then the cloud's it does not have, while there is room.
        val alerts = (mine.alerts ?: emptyList()).toMutableList()
        for (item in other.alerts ?: emptyList()) {
            if (alerts.none { it.id == item.id } && alerts.size < AlertEngine.limit) alerts += item
        }
        val next = mine.copy(
            holdings = joined(mine.holdings, other.holdings) { it.id }.filter { it.id !in gone },
            dividends = joined(mine.dividends, other.dividends) { it.id }.filter { it.id !in gone },
            trades = trades.ifEmpty { null },
            favorites = mine.favorites + other.favorites,
            comparison = mine.comparison ?: other.comparison,
            combo = mine.combo ?: other.combo,
            quickDCA = mine.quickDCA ?: other.quickDCA,
            legacyPlan = mine.legacyPlan ?: other.legacyPlan,
            legacyPrices = filled(mine.legacyPrices, other.legacyPrices),
            legacyDividends = filled(mine.legacyDividends, other.legacyDividends),
            components = filled(mine.components, other.components),
            fees = filled(mine.fees, other.fees),
            alerts = alerts.ifEmpty { null },
            game = game(mine.game, other.game),
        )
        val settings = cloud.settings.toMutableMap().apply { putAll(phone.settings) }
        return SyncPayload(records = next, settings = settings, deleted = deleted)
    }

    /** How long a deletion is remembered: a phone that has not synced for longer than this may bring the record back. */
    val deletionsKept: Duration = Duration.ofDays(365)

    private fun remembered(item: SyncDeletion, now: Instant) = Duration.between(item.at, now) < deletionsKept

    /** The ids a deletion can name: the holdings, dividends and trades. */
    fun recordIDs(records: Portfolio): Set<UUID> =
        records.holdings.map { it.id }.toSet() + records.dividends.map { it.id } + (records.trades ?: emptyList()).map { it.id }

    /**
     * The deletions a phone sends with its records: those of the copy it last synced ([kept]) less any record it has
     * again, and every record of that copy ([known], its ids) the records no longer have, deleted [now]. Null when none.
     */
    fun deletions(kept: List<SyncDeletion>?, known: Set<UUID>?, records: Portfolio, now: Instant): List<SyncDeletion>? {
        val present = recordIDs(records)
        val list = kept.orEmpty().filter { it.id !in present && remembered(it, now) }.toMutableList()
        val listed = list.map { it.id }.toSet()
        val removed = known.orEmpty() - present - listed
        list += removed.sortedBy { it.uuidString }.map { SyncDeletion(it, now) }
        return list.ifEmpty { null }
    }

    /** Both sides' deletions once each (the later time), without those older than [deletionsKept]. */
    private fun deletions(mine: List<SyncDeletion>?, theirs: List<SyncDeletion>?, now: Instant): List<SyncDeletion>? {
        val at = linkedMapOf<UUID, Instant>()
        for (item in mine.orEmpty() + theirs.orEmpty()) {
            if (!remembered(item, now)) continue
            at[item.id] = at[item.id]?.let { maxOf(it, item.at) } ?: item.at
        }
        return at.map { SyncDeletion(it.key, it.value) }.sortedWith(compareBy({ it.at }, { it.id.uuidString })).ifEmpty { null }
    }

    /** The payload the first sign-in leaves on both sides. */
    fun resolve(choice: FirstSyncChoice, phone: SyncPayload, cloud: SyncPayload?): SyncPayload = when (choice) {
        FirstSyncChoice.KEEP_PHONE -> phone
        FirstSyncChoice.KEEP_CLOUD -> cloud ?: phone
        FirstSyncChoice.MERGE -> cloud?.let { merge(phone, it) } ?: phone
        FirstSyncChoice.FRESH -> cloud ?: SyncPayload.make(Portfolio(), emptyList(), emptyMap())
    }

    private fun <T> joined(mine: List<T>, theirs: List<T>, id: (T) -> UUID): List<T> {
        val ids = mine.map(id).toSet()
        return mine + theirs.filter { id(it) !in ids }
    }

    private fun <V> filled(mine: Map<String, V>?, theirs: Map<String, V>?): Map<String, V>? {
        if (theirs.isNullOrEmpty()) return mine
        return theirs + (mine ?: emptyMap())
    }

    /**
     * Two phones' game progress put together field by field (contract §A.18), for every sync that merges; a backup
     * import still keeps one side whole (`GameState.afterImport`). Every rule is a union or a maximum, never a sum, so a
     * reward both phones paid is paid once. `mine` (this phone) wins every tie.
     */
    fun game(mine: GameState?, theirs: GameState?): GameState? {
        if (theirs == null) return mine
        val other = theirs.checkedForAdoption()
        if (mine == null) return other
        return combined(mine, other).checkedForAdoption()
    }

    private fun <V> union(a: Map<String, V>, b: Map<String, V>, both: (V, V) -> V): Map<String, V> {
        val out = a.toMutableMap()
        for ((key, value) in b) out[key] = a[key]?.let { both(it, value) } ?: value
        return out
    }

    private fun combined(a: GameState, b: GameState): GameState {
        // The side with more experience gives the figures that only make sense together with it.
        val aLeads = a.xp >= b.xp
        val xp = maxOf(a.xp, b.xp)
        val dcaMonths = a.dcaMonths + b.dcaMonths
        // Each month's larger figure, unless together they come to more than the experience kept: then the leading
        // side's months, which add up with its total.
        val months = union(a.xpByMonth, b.xpByMonth) { x, y -> maxOf(x, y) }
        val monthsTotal = months.values.fold(0.0) { t, v -> t + v }
        val g = a.copy(
            xp = xp,
            dcaMonths = dcaMonths,
            longestStreak = maxOf(a.longestStreak, b.longestStreak, longestRun(dcaMonths)),
            // Not in iPhone's merge yet (企劃 2 came later on another branch): the union, as for every set of months.
            dcaBackfills = a.dcaBackfills + b.dcaBackfills,
            // The earliest date: when the card or achievement was first had, on either phone.
            collected = union(a.collected, b.collected) { x, y -> minOf(x, y) },
            unlocked = union(a.unlocked, b.unlocked) { x, y -> minOf(x, y) },
            questsDone = union(a.questsDone, b.questsDone) { x, y -> x + y },
            habit = a.habit ?: b.habit,
            faceToFaceNickname = a.faceToFaceNickname ?: b.faceToFaceNickname,
            counts = union(a.counts, b.counts) { x, y -> maxOf(x, y) },
            celebratedLevel = maxOf(a.celebratedLevel, b.celebratedLevel),
            lastAward = if (aLeads) a.lastAward else b.lastAward,
        ).mergeCoins(a, b).copy(
            celebratedAchievements = a.celebratedAchievements + b.celebratedAchievements,
            rewardKeys = a.rewardKeys + b.rewardKeys,
            xpByMonth = if (monthsTotal <= xp.toDouble()) months else if (aLeads) a.xpByMonth else b.xpByMonth,
            migration = maxOf(a.migration, b.migration),
            migratedAt = listOfNotNull(a.migratedAt, b.migratedAt).minOrNull(),
            trainingLedger = union(a.trainingLedger, b.trainingLedger) { x, y -> maxOf(x, y) },
            cardTraining = union(a.cardTraining, b.cardTraining, ::preferred),
            battleHistory = battles(a.battleHistory, b.battleHistory),
            battleWonSeries = a.battleWonSeries + b.battleWonSeries,
            lastQuiz = later(a.lastQuiz, b.lastQuiz),
            // 兩支手機上較早的「第一次打開」月份（大廳的「試試」任務，iPhone `featuresTried` 合併規則）。
            featuresTried = union(a.featuresTried, b.featuresTried) { x, y -> minOf(x, y) },
        )
        return g
    }

    /** The longest run of consecutive months in `months`. */
    fun longestRun(months: Set<YearMonth>): Int {
        var best = 0
        for (month in months) {
            if (month.previous() in months) continue
            var run = 1
            var m = month.next()
            while (m in months) { run += 1; m = m.next() }
            best = maxOf(best, run)
        }
        return best
    }

    /**
     * One card trained on two phones: the higher level; then the later 重新分配 month; then the one with more points
     * handed out, or with its level-10 choice made; then this phone's.
     */
    private fun preferred(mine: CardTraining, theirs: CardTraining): CardTraining {
        if (mine.level != theirs.level) return if (mine.level > theirs.level) mine else theirs
        if (mine.respecMonth != theirs.respecMonth) return if ((theirs.respecMonth ?: "") > (mine.respecMonth ?: "")) theirs else mine
        if (mine.alloc.total != theirs.alloc.total) return if (theirs.alloc.total > mine.alloc.total) theirs else mine
        if (mine.lv10 == null && theirs.lv10 != null) return theirs
        return mine
    }

    /** Both phones' battles once each (by id), seen when either phone has seen it, newest first, at most the limit. */
    private fun battles(mine: List<BattleRecord>, theirs: List<BattleRecord>): List<BattleRecord> {
        val byID = linkedMapOf<String, BattleRecord>()
        for (record in theirs) byID[record.id] = record
        for (record in mine) byID[record.id] = if (byID[record.id]?.seen == true) record.copy(seen = true) else record
        return byID.values.sortedWith(BattleRecord.newestFirst).take(Battle.historyLimit)
    }

    /** The daily question answered last ("yyyy-MM-dd" days compare as text); this phone's on the same day. */
    private fun later(mine: QuizAnswer?, theirs: QuizAnswer?): QuizAnswer? {
        if (theirs == null) return mine
        if (mine == null) return theirs
        return if (theirs.day > mine.day) theirs else mine
    }
}

/** Where this phone stands with the cloud copy: the version it last saw, and whether it has changes not yet sent. */
@Serializable
data class SyncState(@Required val version: Int = 0, @Required val pending: Boolean = false) {
    enum class Step {
        /** Nothing to do. */
        NONE,
        /** Send this phone's records, telling the cloud the version they were based on. */
        UPLOAD,
        /** Take the cloud's copy: this phone has nothing new. */
        DOWNLOAD,
        /** Both changed since the last sync: merge, then upload the merge. */
        MERGE_THEN_UPLOAD,
    }

    /** What to do given the cloud's version (null: the account has no cloud copy yet). */
    fun step(cloudVersion: Int?): Step {
        if (cloudVersion == null) return Step.UPLOAD
        if (cloudVersion > version) return if (pending) Step.MERGE_THEN_UPLOAD else Step.DOWNLOAD
        return if (pending) Step.UPLOAD else Step.NONE
    }
}
