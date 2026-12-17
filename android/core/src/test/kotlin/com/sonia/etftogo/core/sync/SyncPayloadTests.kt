package com.sonia.etftogo.core.sync

import com.sonia.etftogo.core.game.CosmeticSlot
import com.sonia.etftogo.core.game.GameState
import com.sonia.etftogo.core.game.YearMonth
import com.sonia.etftogo.core.game.buyCosmetic
import com.sonia.etftogo.core.game.equipCosmetic
import com.sonia.etftogo.core.game.equipped
import com.sonia.etftogo.core.models.AlertEngine
import com.sonia.etftogo.core.models.Dividend
import com.sonia.etftogo.core.models.DividendStatus
import com.sonia.etftogo.core.models.Holding
import com.sonia.etftogo.core.models.Portfolio
import com.sonia.etftogo.core.models.PriceAlert
import com.sonia.etftogo.core.models.Quote
import com.sonia.etftogo.core.models.Strategy
import com.sonia.etftogo.core.models.Trade
import com.sonia.etftogo.core.models.TradeAction
import com.sonia.etftogo.core.support.CoreJson
import com.sonia.etftogo.core.support.DataChecks
import com.sonia.etftogo.core.support.KeyValueStore
import com.sonia.etftogo.core.support.MemoryKeyValueStore
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.time.Instant
import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Port of SyncPayloadTests.swift. iPhone reads and writes `UserDefaults`; Android's settings store is a text
 * `KeyValueStore`, so where the Swift test calls `set(_:forKey:)` with a Bool, Int, Double or Data this one stores the
 * same value the way `SyncSettings` keeps it: "true"/"false", the number as text, data as base64.
 */
class SyncPayloadTests {
    private fun holding(symbol: String) = Holding(symbol = symbol, name = "測試", shares = 100.0, unitCost = 10.0, broker = "", strategy = Strategy.SAVING)
    private fun dividend(symbol: String) = Dividend(symbol = symbol, date = Instant.ofEpochSecond(1_790_000_000), amount = 120.0, status = DividendStatus.PAID)
    private fun game(xp: Int) = GameState(xp = xp, dcaMonths = setOf(YearMonth(2026, 11)))
    private fun defaults(): KeyValueStore = MemoryKeyValueStore()
    private fun encode(payload: SyncPayload): ByteArray = CoreJson.json.encodeToString(SyncPayload.serializer(), payload).toByteArray()

    // §4: the caches are left out, the alerts travel in the records.
    @Test fun makeDropsCachesAndCarriesAlerts() {
        val records = Portfolio(
            holdings = listOf(holding("0050")),
            quotes = mapOf("0050" to Quote(symbol = "0050", price = 100.0, changePercent = 0.5, date = DataChecks.day(), fetchedAt = Instant.now())),
            histories = emptyMap(),
            componentHistory = emptyMap(),
        )
        val alert = PriceAlert(symbol = "0050", above = true, price = 120.0)
        val payload = SyncPayload.make(records, listOf(alert), emptyMap())
        assertTrue(payload.records.quotes.isEmpty())
        assertNull(payload.records.histories)
        assertNull(payload.records.componentHistory)
        assertEquals(listOf(alert), payload.records.alerts)
        assertEquals(listOf("0050"), payload.records.holdings.map { it.symbol })
        val back = SyncPayload.decode(payload.encoded())
        assertEquals(payload.records.holdings.map { it.id }, back.records.holdings.map { it.id })
        assertEquals(listOf(alert), back.records.alerts)
    }

    // Security data never travels, whatever is added later.
    @Test fun neverSyncedKeysAreNotSynced() {
        val synced = SyncSettings.all.map { it.key }.toSet()
        assertTrue(synced.intersect(SyncSettings.neverSynced).isEmpty())
        assertEquals(SyncSettings.all.size, synced.size, "a key is listed twice")
    }

    /**
     * GOAL-PERSIST: every reminder switch is either synced or held back on purpose, and the goal planner's fields and
     * the report's fee estimates travel.
     */
    @Test fun reminderAndGoalPlannerSettingsAreListed() {
        val synced = SyncSettings.all.map { it.key }.toSet()
        for (key in listOf("dividendReminders", "onboarding.remind", "onboarding.remindEve", "onboarding.remindMinutes", "dcaReminder.showAmount")) {
            assertTrue(key in synced || key in SyncSettings.neverSynced, key)
        }
        for (key in listOf("dividendReminders", "exDividendReminders", "goalPlanner.target", "goalPlanner.years", "goalPlanner.current", "goalPlanner.return", "report.feeSavings")) {
            assertTrue(key in synced, key)
        }
        val phone = defaults()
        phone.putBool("dividendReminders", true)
        phone.putString("goalPlanner.target", "5000000")
        val values = SyncSettings.read(phone)
        assertEquals(SettingValue.Bool(true), values["dividendReminders"])
        assertEquals(SettingValue.Str("5000000"), values["goalPlanner.target"])
    }

    @Test fun settingsRoundTripKeepsKinds() {
        val phone = defaults()
        phone.putString("appearance", "dark")
        phone.putBool("hideAmounts", true)
        phone.putString("onboarding.monthly", "5000")
        phone.putDouble("goalAssumedYield", 5.5)
        phone.putString("brokerFeeRates", Base64.getEncoder().encodeToString(byteArrayOf(1, 2, 3)))
        phone.putBool("appLock.on", true)
        val values = SyncSettings.read(phone)
        assertEquals(SettingValue.Str("dark"), values["appearance"])
        assertEquals(SettingValue.Bool(true), values["hideAmounts"])
        assertEquals(SettingValue.Int(5000), values["onboarding.monthly"])
        assertEquals(SettingValue.Double(5.5), values["goalAssumedYield"])
        assertEquals(SettingValue.Data(byteArrayOf(1, 2, 3)), values["brokerFeeRates"])
        assertNull(values["appLock.on"])
        assertNull(values["pocket.skin"], "a key never set stays unset")

        val other = defaults()
        SyncSettings.write(values, other)
        assertEquals("dark", other.getString("appearance"))
        assertTrue(other.getBool("hideAmounts"))
        assertEquals(5000L, other.getString("onboarding.monthly")?.toLongOrNull())
        assertEquals(5.5, other.getDouble("goalAssumedYield"))
        assertNull(other.getString("appLock.on"))
    }

    // A newer build's unknown key, or a value of the wrong kind, is skipped.
    @Test fun writeSkipsUnknownKeysAndWrongKinds() {
        val store = defaults()
        SyncSettings.write(mapOf("future.key" to SettingValue.Bool(true), "hideAmounts" to SettingValue.Str("yes"),
            "goalCapital" to SettingValue.Double(Double.NaN), "pocket.skin" to SettingValue.Str("harvest")), store)
        assertNull(store.getString("future.key"))
        assertNull(store.getString("hideAmounts"))
        assertNull(store.getString("goalCapital"))
        assertEquals("harvest", store.getString("pocket.skin"))
    }

    @Test fun decodeRefusesNewerSchemaAndBadRecords() {
        val payload = SyncPayload.make(Portfolio(), emptyList(), emptyMap()).copy(schema = 2)
        assertEquals(SyncError.NewerSchema, assertFailsWith<SyncError> { SyncPayload.decode(encode(payload)) })
        val bad = Portfolio(holdings = listOf(holding("0050").copy(shares = -1.0)))
        val broken = SyncPayload(records = bad, settings = emptyMap())
        assertEquals(SyncError.Unreadable, assertFailsWith<SyncError> { SyncPayload.decode(encode(broken)) })
        assertEquals(SyncError.Unreadable, assertFailsWith<SyncError> { SyncPayload.decode("{".toByteArray()) })
    }

    // §3 第一次登入: only both sides with records asks.
    @Test fun automaticChoice() {
        val empty = SyncPayload.make(Portfolio(), emptyList(), emptyMap())
        val some = Portfolio(holdings = listOf(holding("0050")))
        val full = SyncPayload.make(some, emptyList(), emptyMap())
        assertEquals(FirstSyncChoice.KEEP_PHONE, SyncMerge.automaticChoice(full, null))
        assertEquals(FirstSyncChoice.KEEP_PHONE, SyncMerge.automaticChoice(full, empty))
        assertEquals(FirstSyncChoice.KEEP_CLOUD, SyncMerge.automaticChoice(empty, full))
        // The same records on both sides (signing in again): put together without asking.
        assertEquals(FirstSyncChoice.MERGE, SyncMerge.automaticChoice(full, full))
        // Different records, or the same holding with other shares: the person chooses.
        assertNull(SyncMerge.automaticChoice(full, SyncPayload.make(Portfolio(holdings = listOf(holding("0056"))), emptyList(), emptyMap())))
        val edited = some.copy(holdings = some.holdings.map { it.copy(shares = it.shares + 1) })
        assertNull(SyncMerge.automaticChoice(full, SyncPayload.make(edited, emptyList(), emptyMap())))
        // No records on either side: only the same 自選 is the same account; another account's favourites ask first.
        val mine = SyncPayload.make(Portfolio(favorites = setOf("0050")), emptyList(), emptyMap())
        assertEquals(FirstSyncChoice.MERGE, SyncMerge.automaticChoice(mine, mine))
        assertNull(SyncMerge.automaticChoice(mine, SyncPayload.make(Portfolio(favorites = setOf("00878")), emptyList(), emptyMap())))
        // Only game progress on both sides: nothing shows it is the same account.
        val played = SyncPayload.make(Portfolio(game = com.sonia.etftogo.core.game.GameState(xp = 30)), emptyList(), emptyMap())
        assertNull(SyncMerge.automaticChoice(played, played))
    }

    @Test fun mergeKeepsEveryRecordAndPhoneWinsTies() {
        val shared = holding("0050")
        val mine = shared.copy(shares = 200.0)
        val phoneRecords = Portfolio(
            holdings = listOf(mine, holding("00878")),
            dividends = listOf(dividend("0050")),
            favorites = setOf("0050"),
            game = game(50),
        )
        val cloudRecords = Portfolio(
            holdings = listOf(shared, holding("006208")),
            dividends = listOf(dividend("00878")),
            trades = listOf(Trade.of(TradeAction.BUY, holding("006208"), Instant.now())),
            favorites = setOf("00919"),
            game = game(300),
        )
        val phone = SyncPayload(records = phoneRecords, settings = mapOf("pocket.skin" to SettingValue.Str("voxel")))
        val cloud = SyncPayload(records = cloudRecords, settings = mapOf("pocket.skin" to SettingValue.Str("stitch"), "hideAmounts" to SettingValue.Bool(true)))

        val merged = SyncMerge.merge(phone, cloud)
        assertEquals(setOf("0050", "00878", "006208"), merged.records.holdings.map { it.symbol }.toSet())
        assertEquals(200.0, merged.records.holdings.first { it.id == shared.id }.shares, "the phone's copy wins")
        assertEquals(2, merged.records.dividends.size)
        assertEquals(1, merged.records.trades?.size)
        assertEquals(setOf("0050", "00919"), merged.records.favorites)
        assertEquals(300, merged.records.game?.xp, "more progress wins")
        assertEquals(SettingValue.Str("voxel"), merged.settings["pocket.skin"])
        assertEquals(SettingValue.Bool(true), merged.settings["hideAmounts"])
    }

    @Test fun mergeNeverLetsAFreshGameWin() {
        val phoneRecords = Portfolio(game = game(10))
        val cloudRecords = Portfolio(game = GameState())
        val merged = SyncMerge.merge(SyncPayload(records = phoneRecords, settings = emptyMap()), SyncPayload(records = cloudRecords, settings = emptyMap()))
        assertEquals(10, merged.records.game?.xp)
    }

    @Test fun mergeAlertsPhoneFirstWithinLimit() {
        val mine = (0 until AlertEngine.limit).map { PriceAlert(symbol = "0050", above = true, price = 100.0) }
        val same = mine[0].copy(price = 999.0)
        val phoneRecords = Portfolio(alerts = mine)
        val cloudRecords = Portfolio(alerts = listOf(same, PriceAlert(symbol = "00878", above = false, price = 20.0)))
        val merged = SyncMerge.merge(SyncPayload(records = phoneRecords, settings = emptyMap()), SyncPayload(records = cloudRecords, settings = emptyMap()))
        assertEquals(AlertEngine.limit, merged.records.alerts?.size)
        assertEquals(100.0, merged.records.alerts?.first()?.price)
    }

    @Test fun resolve() {
        val a = Portfolio(holdings = listOf(holding("0050")))
        val b = Portfolio(holdings = listOf(holding("00878")))
        val phone = SyncPayload(records = a, settings = emptyMap())
        val cloud = SyncPayload(records = b, settings = emptyMap())
        assertEquals(listOf("0050"), SyncMerge.resolve(FirstSyncChoice.KEEP_PHONE, phone, cloud).records.holdings.map { it.symbol })
        assertEquals(listOf("00878"), SyncMerge.resolve(FirstSyncChoice.KEEP_CLOUD, phone, cloud).records.holdings.map { it.symbol })
        assertEquals(2, SyncMerge.resolve(FirstSyncChoice.MERGE, phone, cloud).records.holdings.size)
        assertEquals(listOf("0050"), SyncMerge.resolve(FirstSyncChoice.KEEP_CLOUD, phone, null).records.holdings.map { it.symbol })
        // 從空白開始: this account's own copy, or nothing at all; never the phone's.
        assertEquals(listOf("00878"), SyncMerge.resolve(FirstSyncChoice.FRESH, phone, cloud).records.holdings.map { it.symbol })
        val blank = SyncMerge.resolve(FirstSyncChoice.FRESH, phone, null)
        assertEquals(false, blank.hasContent)
        assertEquals(emptyMap(), blank.settings)
    }

    @Test fun syncStateSteps() {
        assertEquals(SyncState.Step.UPLOAD, SyncState(version = 0, pending = true).step(null))
        assertEquals(SyncState.Step.NONE, SyncState(version = 3, pending = false).step(3))
        assertEquals(SyncState.Step.UPLOAD, SyncState(version = 3, pending = true).step(3))
        assertEquals(SyncState.Step.DOWNLOAD, SyncState(version = 3, pending = false).step(5))
        assertEquals(SyncState.Step.MERGE_THEN_UPLOAD, SyncState(version = 3, pending = true).step(5))
    }

    // 金幣商店: what either side bought comes through the whole payload merge, paid once and never refunded.
    @Test fun mergeCarriesTheShop() {
        val start = game(2000).copy(coins = 2000)
        val phoneGame = start.buyCosmetic("frame.aurora", Instant.ofEpochSecond(1_790_000_000)).first.equipCosmetic("frame.aurora").first
        val cloudGame = start.buyCosmetic("decor.bunting", Instant.ofEpochSecond(1_790_000_100)).first.equipCosmetic("decor.bunting").first
        val phoneRecords = Portfolio(game = phoneGame)
        val cloudRecords = Portfolio(game = cloudGame)
        val merged = SyncMerge.merge(SyncPayload(records = phoneRecords, settings = emptyMap()), SyncPayload(records = cloudRecords, settings = emptyMap()))
        assertEquals(setOf("frame.aurora", "decor.bunting"), merged.records.game?.cosmetics?.keys)
        assertEquals(0, merged.records.game?.coins, "2,000 earned, 1,500 and 500 spent")
        assertEquals("frame.aurora", merged.records.game?.equipped(CosmeticSlot.CARD_FRAME)?.id)
        assertEquals("decor.bunting", merged.records.game?.equipped(CosmeticSlot.LOBBY_DECOR)?.id)
    }

    private fun trade(action: TradeAction, symbol: String, at: Instant) =
        Trade(date = at, action = action, symbol = symbol, name = "測試", shares = 100.0, unitCost = 15.0, broker = "", amount = 1500.0)

    // A holding sold off on one phone (its 賣出 logged) does not come back from the other phone's copy, which would
    // count its shares twice; the same for a dividend or a trade deleted on either side.
    // A record brought back on this phone since its last sync (a backup restored, same id) is kept, although the cloud
    // still lists it as deleted, and that deletion is dropped (as on the iPhone).
    @Test fun aRecordBroughtBackHereWinsOverTheCloudsDeletion() {
        val now = Instant.ofEpochSecond(1_800_000_000)
        val restored = holding("0050"); val other = holding("00878")
        val phone = SyncPayload(records = Portfolio(holdings = listOf(restored)), settings = emptyMap())
        val cloud = SyncPayload(records = Portfolio(holdings = listOf(other)), settings = emptyMap(),
            deleted = listOf(SyncDeletion(restored.id, now), SyncDeletion(java.util.UUID.randomUUID(), now)))
        val merged = SyncMerge.merge(phone, cloud, now, setOf(restored.id))
        assertEquals(setOf(restored.id, other.id), merged.records.holdings.map { it.id }.toSet())
        assertEquals(1, merged.deleted?.size)
        assertTrue(merged.deleted.orEmpty().none { it.id == restored.id })
        assertEquals(listOf(other.id), SyncMerge.merge(phone, cloud, now).records.holdings.map { it.id }, "Without it, the cloud's deletion applies")
    }

    @Test fun mergeKeepsWhatEitherSideDeleted() {
        val now = Instant.ofEpochSecond(1_800_000_000)
        val sold = holding("00878"); val kept = holding("0050"); val droppedOnCloud = holding("006208")
        val paid = dividend("0050"); val bought = trade(TradeAction.BUY, "0050", now); val sale = trade(TradeAction.SELL, "00878", now)
        val phoneRecords = Portfolio(holdings = listOf(kept, droppedOnCloud), dividends = listOf(paid), trades = listOf(sale))
        val cloudRecords = Portfolio(holdings = listOf(kept, sold), dividends = listOf(paid), trades = listOf(bought))
        val old = SyncDeletion(kept.id, now.minus(SyncMerge.deletionsKept).minusSeconds(60))
        val phone = SyncPayload(records = phoneRecords, settings = emptyMap(),
            deleted = listOf(SyncDeletion(sold.id, now), SyncDeletion(bought.id, now), old))
        val cloud = SyncPayload(records = cloudRecords, settings = emptyMap(),
            deleted = listOf(SyncDeletion(droppedOnCloud.id, now), SyncDeletion(paid.id, now.minusSeconds(60))))

        val merged = SyncMerge.merge(phone, cloud, now)
        assertEquals(listOf("0050"), merged.records.holdings.map { it.symbol }, "neither the sold holding nor the one deleted on the cloud's phone comes back")
        assertTrue(merged.records.dividends.isEmpty())
        assertEquals(listOf(sale.id), merged.records.trades?.map { it.id }, "the 賣出 stays, the deleted 買進 does not come back")
        assertEquals(setOf(sold.id, bought.id, droppedOnCloud.id, paid.id), merged.deleted?.map { it.id }?.toSet(),
            "both sides' deletions travel on; one older than a year is forgotten")
        val other = SyncMerge.merge(cloud, phone, now)
        assertEquals(setOf(kept.id), other.records.holdings.map { it.id }.toSet())
        assertEquals(merged.deleted?.map { it.id }?.toSet(), other.deleted?.map { it.id }?.toSet())
        // Copies without deletions (older versions) merge as before.
        assertNull(SyncMerge.merge(SyncPayload(records = phoneRecords, settings = emptyMap()), SyncPayload(records = cloudRecords, settings = emptyMap()), now).deleted)
    }

    // What a phone lists as deleted: the records of the copy it last synced that it no longer has, plus that copy's
    // deletions, less one it has again (restored from a backup) and those older than a year.
    @Test fun deletionsComeFromTheCopyLastSynced() {
        val now = Instant.ofEpochSecond(1_800_000_000)
        val a = holding("0050"); val b = holding("00878"); val c = dividend("0056")
        val restored = holding("006208"); val recent = java.util.UUID.randomUUID(); val stale = java.util.UUID.randomUUID()
        val records = Portfolio(holdings = listOf(a, restored))
        val earlier = listOf(SyncDeletion(recent, now.minusSeconds(86_400)),
            SyncDeletion(stale, now.minus(SyncMerge.deletionsKept).minusSeconds(1)),
            SyncDeletion(restored.id, now.minusSeconds(86_400)))
        val list = SyncMerge.deletions(earlier, setOf(a.id, b.id, c.id), records, now).orEmpty()
        assertEquals(setOf(recent, b.id, c.id), list.map { it.id }.toSet())
        assertEquals(now, list.first { it.id == b.id }.at, "deleted since the last sync: dated now")
        assertEquals(now.minusSeconds(86_400), list.first { it.id == recent }.at, "an earlier one keeps its date")
        assertNull(SyncMerge.deletions(null, null, records, now), "nothing known yet: nothing deleted")
        assertNull(SyncMerge.deletions(null, setOf(a.id), records, now))
        assertEquals(setOf(a.id, restored.id), SyncMerge.recordIDs(records))
    }

    // The deletions are an optional field: a copy from an older version (none) reads, an older version reads a copy that
    // has them (unknown keys are skipped), and the JSON is iPhone's (SyncPayloadTests.swift testDeletedIsReadBothWays).
    @Test fun deletedIsReadBothWaysAsIPhoneWritesIt() {
        val gone = SyncDeletion(java.util.UUID.randomUUID(), Instant.ofEpochSecond(1_800_000_000))
        val records = Portfolio(holdings = listOf(holding("0050")))
        val bytes = SyncPayload(records = records, settings = mapOf("hideAmounts" to SettingValue.Bool(true)), deleted = listOf(gone)).encoded()
        assertEquals(listOf(gone), SyncPayload.decode(bytes).deleted)
        val item = CoreJson.json.parseToJsonElement(String(bytes)).jsonObject["deleted"]!!.jsonArray.single().jsonObject
        assertEquals(gone.id.toString().uppercase(), item["id"]!!.jsonPrimitive.content)
        assertEquals(1_800_000_000.0 - 978_307_200.0, item["at"]!!.jsonPrimitive.double, "seconds since 2001, as Swift's JSONEncoder writes a Date")

        val older = CoreJson.decode(OlderPayload.serializer(), bytes)
        assertEquals(listOf("0050"), older.records.holdings.map { it.symbol })

        val plain = SyncPayload.make(records, emptyList(), emptyMap()).encoded()
        assertNull(CoreJson.json.parseToJsonElement(String(plain)).jsonObject["deleted"], "no deletions: no key")
        assertNull(SyncPayload.decode(plain).deleted)
        // A payload as iPhone writes it, deletions included.
        val swift = """{"schema":1,"records":{"schema":1,"holdings":[],"dividends":[],"favorites":[],"quotes":{}},"settings":{},""" +
            """"deleted":[{"id":"${gone.id.toString().uppercase()}","at":821692800}]}"""
        assertEquals(listOf(gone), SyncPayload.decode(swift.toByteArray()).deleted)
    }
}

/** [SyncPayload] as versions before the deletions read it. */
@kotlinx.serialization.Serializable
private data class OlderPayload(val schema: Int, val records: Portfolio, val settings: Map<String, SettingValue>)
