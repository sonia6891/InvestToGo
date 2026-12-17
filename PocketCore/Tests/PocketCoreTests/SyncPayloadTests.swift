import XCTest
@testable import PocketCore

final class SyncPayloadTests: XCTestCase {
    private func holding(_ symbol: String) -> Holding {
        Holding(symbol: symbol, name: "測試", shares: 100, unitCost: 10, broker: "", strategy: .saving)
    }
    private func dividend(_ symbol: String) -> Dividend {
        Dividend(symbol: symbol, date: Date(timeIntervalSince1970: 1_790_000_000), amount: 120, status: .paid)
    }
    private func game(xp: Int) -> GameState { var g = GameState(); g.xp = xp; g.dcaMonths = [YearMonth(year: 2026, month: 11)]; return g }
    private func defaults() -> UserDefaults {
        let name = "sync-\(UUID().uuidString)"
        let store = UserDefaults(suiteName: name)!
        store.removePersistentDomain(forName: name)
        return store
    }

    // §4: the caches are left out, the alerts travel in the records.
    func testMakeDropsCachesAndCarriesAlerts() throws {
        var records = Portfolio()
        records.holdings = [holding("0050")]
        records.quotes = ["0050": Quote(symbol: "0050", price: 100, changePercent: 0.5, date: DataChecks.day(), fetchedAt: Date())]
        records.histories = [:]
        records.componentHistory = [:]
        let alert = PriceAlert(symbol: "0050", above: true, price: 120)
        let payload = SyncPayload.make(records: records, alerts: [alert], settings: [:])
        XCTAssertTrue(payload.records.quotes.isEmpty)
        XCTAssertNil(payload.records.histories)
        XCTAssertNil(payload.records.componentHistory)
        XCTAssertEqual(payload.records.alerts, [alert])
        XCTAssertEqual(payload.records.holdings.map(\.symbol), ["0050"])
        let back = try SyncPayload.decode(payload.encoded())
        XCTAssertEqual(back.records.holdings.map(\.id), payload.records.holdings.map(\.id))
        XCTAssertEqual(back.records.alerts, [alert])
    }

    // Security data never travels, whatever is added later.
    func testNeverSyncedKeysAreNotSynced() {
        let synced = Set(SyncSettings.all.map(\.key))
        XCTAssertTrue(synced.isDisjoint(with: SyncSettings.neverSynced))
        XCTAssertEqual(synced.count, SyncSettings.all.count, "a key is listed twice")
    }

    /// GOAL-PERSIST: every reminder switch is either synced or held back on purpose, and the goal planner's fields and
    /// the report's fee estimates travel.
    func testReminderAndGoalPlannerSettingsAreListed() {
        let synced = Set(SyncSettings.all.map(\.key))
        for key in ["dividendReminders", "onboarding.remind", "onboarding.remindEve", "onboarding.remindMinutes", "dcaReminder.showAmount"] {
            XCTAssertTrue(synced.contains(key) || SyncSettings.neverSynced.contains(key), key)
        }
        for key in ["dividendReminders", "exDividendReminders", "goalPlanner.target", "goalPlanner.years", "goalPlanner.current", "goalPlanner.return", "report.feeSavings"] {
            XCTAssertTrue(synced.contains(key), key)
        }
        let phone = defaults()
        phone.set(true, forKey: "dividendReminders")
        phone.set("5000000", forKey: "goalPlanner.target")
        let values = SyncSettings.read(from: phone)
        XCTAssertEqual(values["dividendReminders"], .bool(true))
        XCTAssertEqual(values["goalPlanner.target"], .string("5000000"))
    }

    func testSettingsRoundTripKeepsKinds() {
        let phone = defaults()
        phone.set("dark", forKey: "appearance")
        phone.set(true, forKey: "hideAmounts")
        phone.set(5000, forKey: "onboarding.monthly")
        phone.set(5.5, forKey: "goalAssumedYield")
        phone.set(Data([1, 2, 3]), forKey: "brokerFeeRates")
        phone.set(true, forKey: "appLock.on")
        let values = SyncSettings.read(from: phone)
        XCTAssertEqual(values["appearance"], .string("dark"))
        XCTAssertEqual(values["hideAmounts"], .bool(true))
        XCTAssertEqual(values["onboarding.monthly"], .int(5000))
        XCTAssertEqual(values["goalAssumedYield"], .double(5.5))
        XCTAssertEqual(values["brokerFeeRates"], .data(Data([1, 2, 3])))
        XCTAssertNil(values["appLock.on"])
        XCTAssertNil(values["pocket.skin"], "a key never set stays unset")

        let other = defaults()
        SyncSettings.write(values, to: other)
        XCTAssertEqual(other.string(forKey: "appearance"), "dark")
        XCTAssertTrue(other.bool(forKey: "hideAmounts"))
        XCTAssertEqual(other.integer(forKey: "onboarding.monthly"), 5000)
        XCTAssertEqual(other.double(forKey: "goalAssumedYield"), 5.5)
        XCTAssertNil(other.object(forKey: "appLock.on"))
    }

    // A newer build's unknown key, or a value of the wrong kind, is skipped.
    func testWriteSkipsUnknownKeysAndWrongKinds() {
        let store = defaults()
        SyncSettings.write(["future.key": .bool(true), "hideAmounts": .string("yes"), "goalCapital": .double(.nan), "pocket.skin": .string("harvest")], to: store)
        XCTAssertNil(store.object(forKey: "future.key"))
        XCTAssertNil(store.object(forKey: "hideAmounts"))
        XCTAssertNil(store.object(forKey: "goalCapital"))
        XCTAssertEqual(store.string(forKey: "pocket.skin"), "harvest")
    }

    func testDecodeRefusesNewerSchemaAndBadRecords() throws {
        var payload = SyncPayload.make(records: Portfolio(), alerts: [], settings: [:])
        payload.schema = 2
        XCTAssertThrowsError(try SyncPayload.decode(JSONEncoder().encode(payload))) { XCTAssertEqual($0 as? SyncError, .newerSchema) }
        var bad = Portfolio(); bad.holdings = [holding("0050")]; bad.holdings[0].shares = -1
        let broken = SyncPayload(records: bad, settings: [:])
        XCTAssertThrowsError(try SyncPayload.decode(JSONEncoder().encode(broken))) { XCTAssertEqual($0 as? SyncError, .unreadable) }
        XCTAssertThrowsError(try SyncPayload.decode(Data("{".utf8))) { XCTAssertEqual($0 as? SyncError, .unreadable) }
    }

    // §3 第一次登入: only both sides with records asks.
    func testAutomaticChoice() {
        let empty = SyncPayload.make(records: Portfolio(), alerts: [], settings: [:])
        var some = Portfolio(); some.holdings = [holding("0050")]
        let full = SyncPayload.make(records: some, alerts: [], settings: [:])
        XCTAssertEqual(SyncMerge.automaticChoice(phone: full, cloud: nil), .keepPhone)
        XCTAssertEqual(SyncMerge.automaticChoice(phone: full, cloud: empty), .keepPhone)
        XCTAssertEqual(SyncMerge.automaticChoice(phone: empty, cloud: full), .keepCloud)
        // The same records on both sides (signing in again): put together without asking.
        XCTAssertEqual(SyncMerge.automaticChoice(phone: full, cloud: full), .merge)
        // Different records: the person chooses.
        var other = Portfolio(); other.holdings = [holding("0056")]
        XCTAssertNil(SyncMerge.automaticChoice(phone: full, cloud: SyncPayload.make(records: other, alerts: [], settings: [:])))
        // The same holding with a different number of shares is not the same.
        var edited = some; edited.holdings[0].shares += 1
        XCTAssertNil(SyncMerge.automaticChoice(phone: full, cloud: SyncPayload.make(records: edited, alerts: [], settings: [:])))
        // No records on either side: only the same 自選 is the same account; another account's favourites ask first.
        var liked = Portfolio(); liked.favorites = ["0050"]
        let mine = SyncPayload.make(records: liked, alerts: [], settings: [:])
        XCTAssertEqual(SyncMerge.automaticChoice(phone: mine, cloud: mine), .merge)
        var others = Portfolio(); others.favorites = ["00878"]
        XCTAssertNil(SyncMerge.automaticChoice(phone: mine, cloud: SyncPayload.make(records: others, alerts: [], settings: [:])))
    }

    func testMergeKeepsEveryRecordAndPhoneWinsTies() {
        let shared = holding("0050")
        var phoneRecords = Portfolio()
        var mine = shared; mine.shares = 200
        phoneRecords.holdings = [mine, holding("00878")]
        phoneRecords.dividends = [dividend("0050")]
        phoneRecords.favorites = ["0050"]
        phoneRecords.game = game(xp: 50)
        var cloudRecords = Portfolio()
        cloudRecords.holdings = [shared, holding("006208")]
        cloudRecords.dividends = [dividend("00878")]
        cloudRecords.trades = [Trade(date: Date(), action: .buy, holding: holding("006208"))]
        cloudRecords.favorites = ["00919"]
        cloudRecords.game = game(xp: 300)
        let phone = SyncPayload(records: phoneRecords, settings: ["pocket.skin": .string("voxel")])
        let cloud = SyncPayload(records: cloudRecords, settings: ["pocket.skin": .string("stitch"), "hideAmounts": .bool(true)])

        let merged = SyncMerge.merge(phone: phone, cloud: cloud)
        XCTAssertEqual(Set(merged.records.holdings.map(\.symbol)), ["0050", "00878", "006208"])
        XCTAssertEqual(merged.records.holdings.first { $0.id == shared.id }?.shares, 200, "the phone's copy wins")
        XCTAssertEqual(merged.records.dividends.count, 2)
        XCTAssertEqual(merged.records.trades?.count, 1)
        XCTAssertEqual(merged.records.favorites, ["0050", "00919"])
        XCTAssertEqual(merged.records.game?.xp, 300, "more progress wins")
        XCTAssertEqual(merged.settings["pocket.skin"], .string("voxel"))
        XCTAssertEqual(merged.settings["hideAmounts"], .bool(true))
    }

    func testMergeNeverLetsAFreshGameWin() {
        var phoneRecords = Portfolio(); phoneRecords.game = game(xp: 10)
        var cloudRecords = Portfolio(); cloudRecords.game = GameState()
        let merged = SyncMerge.merge(phone: SyncPayload(records: phoneRecords, settings: [:]), cloud: SyncPayload(records: cloudRecords, settings: [:]))
        XCTAssertEqual(merged.records.game?.xp, 10)
    }

    func testMergeAlertsPhoneFirstWithinLimit() {
        let mine = (0..<AlertEngine.limit).map { _ in PriceAlert(symbol: "0050", above: true, price: 100) }
        var same = mine[0]; same.price = 999
        var phoneRecords = Portfolio(); phoneRecords.alerts = mine
        var cloudRecords = Portfolio(); cloudRecords.alerts = [same, PriceAlert(symbol: "00878", above: false, price: 20)]
        let merged = SyncMerge.merge(phone: SyncPayload(records: phoneRecords, settings: [:]), cloud: SyncPayload(records: cloudRecords, settings: [:]))
        XCTAssertEqual(merged.records.alerts?.count, AlertEngine.limit)
        XCTAssertEqual(merged.records.alerts?.first?.price, 100)
    }

    func testResolve() {
        var a = Portfolio(); a.holdings = [holding("0050")]
        var b = Portfolio(); b.holdings = [holding("00878")]
        let phone = SyncPayload(records: a, settings: [:]), cloud = SyncPayload(records: b, settings: [:])
        XCTAssertEqual(SyncMerge.resolve(.keepPhone, phone: phone, cloud: cloud).records.holdings.map(\.symbol), ["0050"])
        XCTAssertEqual(SyncMerge.resolve(.keepCloud, phone: phone, cloud: cloud).records.holdings.map(\.symbol), ["00878"])
        XCTAssertEqual(SyncMerge.resolve(.merge, phone: phone, cloud: cloud).records.holdings.count, 2)
        XCTAssertEqual(SyncMerge.resolve(.keepCloud, phone: phone, cloud: nil).records.holdings.map(\.symbol), ["0050"])
        // 從空白開始: this account's own copy, or nothing at all; never the phone's.
        XCTAssertEqual(SyncMerge.resolve(.fresh, phone: phone, cloud: cloud).records.holdings.map(\.symbol), ["00878"])
        let blank = SyncMerge.resolve(.fresh, phone: phone, cloud: nil)
        XCTAssertFalse(blank.hasContent)
        XCTAssertTrue(blank.settings.isEmpty)
    }

    func testSyncStateSteps() {
        XCTAssertEqual(SyncState(version: 0, pending: true).step(cloudVersion: nil), .upload)
        XCTAssertEqual(SyncState(version: 3, pending: false).step(cloudVersion: 3), .none)
        XCTAssertEqual(SyncState(version: 3, pending: true).step(cloudVersion: 3), .upload)
        XCTAssertEqual(SyncState(version: 3, pending: false).step(cloudVersion: 5), .download)
        XCTAssertEqual(SyncState(version: 3, pending: true).step(cloudVersion: 5), .mergeThenUpload)
    }

    // 金幣商店: what either side bought comes through the whole payload merge, paid once and never refunded.
    func testMergeCarriesTheShop() {
        var phoneGame = game(xp: 2000); phoneGame.coins = 2000
        var cloudGame = phoneGame
        phoneGame.buyCosmetic("frame.aurora", now: Date(timeIntervalSince1970: 1_790_000_000))
        phoneGame.equipCosmetic("frame.aurora")
        cloudGame.buyCosmetic("decor.bunting", now: Date(timeIntervalSince1970: 1_790_000_100))
        cloudGame.equipCosmetic("decor.bunting")
        var phoneRecords = Portfolio(); phoneRecords.game = phoneGame
        var cloudRecords = Portfolio(); cloudRecords.game = cloudGame
        let merged = SyncMerge.merge(phone: SyncPayload(records: phoneRecords, settings: [:]), cloud: SyncPayload(records: cloudRecords, settings: [:]))
        XCTAssertEqual(merged.records.game.map { Set($0.cosmetics.keys) }, ["frame.aurora", "decor.bunting"])
        XCTAssertEqual(merged.records.game?.coins, 0, "2,000 earned, 1,500 and 500 spent")
        XCTAssertEqual(merged.records.game?.equipped(.cardFrame)?.id, "frame.aurora")
        XCTAssertEqual(merged.records.game?.equipped(.lobbyDecor)?.id, "decor.bunting")
    }

    // A holding sold off on one phone (its 賣出 logged) does not come back from the other phone's copy, which would
    // count its shares twice; the same for a dividend or a trade deleted on either side.
    /// A record brought back on this phone since its last sync (a backup restored, same id) is kept, although the
    /// cloud still lists it as deleted, and that deletion is dropped.
    func testARecordBroughtBackHereWinsOverTheCloudsDeletion() {
        let now = Date(timeIntervalSince1970: 1_800_000_000)
        let restored = holding("0050"), other = holding("00878")
        var phoneRecords = Portfolio()
        phoneRecords.holdings = [restored]
        var cloudRecords = Portfolio()
        cloudRecords.holdings = [other]
        let phone = SyncPayload(records: phoneRecords, settings: [:])
        let cloud = SyncPayload(records: cloudRecords, settings: [:],
                                deleted: [SyncDeletion(id: restored.id, at: now), SyncDeletion(id: UUID(), at: now)])
        let merged = SyncMerge.merge(phone: phone, cloud: cloud, now: now, kept: [restored.id])
        XCTAssertEqual(Set(merged.records.holdings.map(\.id)), [restored.id, other.id])
        XCTAssertFalse(merged.deleted?.contains { $0.id == restored.id } ?? false)
        XCTAssertEqual(merged.deleted?.count, 1)
        XCTAssertEqual(SyncMerge.merge(phone: phone, cloud: cloud, now: now).records.holdings.map(\.id), [other.id],
                       "Without it, the cloud's deletion applies")
    }

    func testMergeKeepsWhatEitherSideDeleted() {
        let now = Date(timeIntervalSince1970: 1_800_000_000)
        let sold = holding("00878"), kept = holding("0050"), droppedOnCloud = holding("006208")
        let paid = dividend("0050"), trade = Trade(date: now, action: .buy, holding: kept)
        let sale = Trade(date: now, action: .sell, symbol: "00878", name: "測試", shares: 100, amount: 1500, broker: "")
        var phoneRecords = Portfolio()
        phoneRecords.holdings = [kept, droppedOnCloud]
        phoneRecords.dividends = [paid]
        phoneRecords.trades = [sale]
        var cloudRecords = Portfolio()
        cloudRecords.holdings = [kept, sold]
        cloudRecords.dividends = [paid]
        cloudRecords.trades = [trade]
        let old = SyncDeletion(id: kept.id, at: now.addingTimeInterval(-SyncMerge.deletionsKept - 60))
        let phone = SyncPayload(records: phoneRecords, settings: [:],
                                deleted: [SyncDeletion(id: sold.id, at: now), SyncDeletion(id: trade.id, at: now), old])
        let cloud = SyncPayload(records: cloudRecords, settings: [:],
                                deleted: [SyncDeletion(id: droppedOnCloud.id, at: now), SyncDeletion(id: paid.id, at: now.addingTimeInterval(-60))])

        let merged = SyncMerge.merge(phone: phone, cloud: cloud, now: now)
        XCTAssertEqual(merged.records.holdings.map(\.symbol), ["0050"], "neither the sold holding nor the one deleted on the cloud's phone comes back")
        XCTAssertTrue(merged.records.dividends.isEmpty)
        XCTAssertEqual(merged.records.trades?.map(\.id), [sale.id], "the 賣出 stays, the deleted 買進 does not come back")
        XCTAssertEqual(Set(merged.deleted?.map(\.id) ?? []), [sold.id, trade.id, droppedOnCloud.id, paid.id],
                       "both sides' deletions travel on; one older than a year is forgotten")
        // Swapping the sides changes nothing deleted.
        let other = SyncMerge.merge(phone: cloud, cloud: phone, now: now)
        XCTAssertEqual(Set(other.records.holdings.map(\.id)), [kept.id])
        XCTAssertEqual(Set(other.deleted?.map(\.id) ?? []), Set(merged.deleted?.map(\.id) ?? []))
        // Copies without deletions (older versions) merge as before.
        XCTAssertNil(SyncMerge.merge(phone: SyncPayload(records: phoneRecords, settings: [:]), cloud: SyncPayload(records: cloudRecords, settings: [:]), now: now).deleted)
    }

    // What a phone lists as deleted: the records of the copy it last synced that it no longer has, plus that copy's
    // deletions, less one it has again (restored from a backup) and those older than a year.
    func testDeletionsComeFromTheCopyLastSynced() {
        let now = Date(timeIntervalSince1970: 1_800_000_000)
        let a = holding("0050"), b = holding("00878"), c = dividend("0056")
        let restored = holding("006208"), recent = UUID(), stale = UUID()
        var records = Portfolio()
        records.holdings = [a, restored]
        let earlier = [SyncDeletion(id: recent, at: now.addingTimeInterval(-86_400)),
                       SyncDeletion(id: stale, at: now.addingTimeInterval(-SyncMerge.deletionsKept - 1)),
                       SyncDeletion(id: restored.id, at: now.addingTimeInterval(-86_400))]
        let list = SyncMerge.deletions(kept: earlier, known: [a.id, b.id, c.id], records: records, now: now) ?? []
        XCTAssertEqual(Set(list.map(\.id)), [recent, b.id, c.id])
        XCTAssertEqual(list.first { $0.id == b.id }?.at, now, "deleted since the last sync: dated now")
        XCTAssertEqual(list.first { $0.id == recent }?.at, now.addingTimeInterval(-86_400), "an earlier one keeps its date")
        XCTAssertNil(SyncMerge.deletions(kept: nil, known: nil, records: records, now: now), "nothing known yet: nothing deleted")
        XCTAssertNil(SyncMerge.deletions(kept: nil, known: [a.id], records: records, now: now))
        XCTAssertEqual(SyncMerge.recordIDs(records), [a.id, restored.id])
    }

    // The deletions are an optional field: a copy from an older version (none) reads, and an older version reads a copy
    // that has them (Swift's synthesized decoding skips a key it does not know).
    func testDeletedIsReadBothWays() throws {
        let gone = SyncDeletion(id: UUID(), at: Date(timeIntervalSince1970: 1_800_000_000))
        var records = Portfolio(); records.holdings = [holding("0050")]
        let payload = SyncPayload(records: records, settings: ["hideAmounts": .bool(true)], deleted: [gone])
        let bytes = try payload.encoded()
        XCTAssertEqual(try SyncPayload.decode(bytes).deleted, [gone])
        // On the wire (Android writes and reads the same): the id as text, the date in seconds since 2001.
        struct WireDeletion: Decodable { var id: String; var at: Double }
        struct Wire: Decodable { var deleted: [WireDeletion]? }
        let item = try XCTUnwrap(JSONDecoder().decode(Wire.self, from: bytes).deleted?.first)
        XCTAssertEqual(item.id, gone.id.uuidString)
        XCTAssertEqual(item.at, gone.at.timeIntervalSinceReferenceDate)

        struct OlderPayload: Decodable { var schema: Int; var records: Portfolio; var settings: [String: SettingValue] }
        let older = try JSONDecoder().decode(OlderPayload.self, from: bytes)
        XCTAssertEqual(older.records.holdings.map(\.symbol), ["0050"])
        XCTAssertEqual(older.settings["hideAmounts"], .bool(true))

        let plain = try SyncPayload.make(records: records, alerts: [], settings: [:]).encoded()
        XCTAssertNil(try JSONDecoder().decode(Wire.self, from: plain).deleted, "no deletions: no key")
        XCTAssertNil(try SyncPayload.decode(plain).deleted)
    }
}
