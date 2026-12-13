import XCTest
@testable import ETFToGo

/// The shell's small rules (package D, 2026-12-06): which notices count as unread, what 設定 and 資料更新 say about the
/// cloud and the quote feed, what 資產總覽 still needs for its chart, the lobby's plates and quest rows, when the
/// lobby's ambient motion rests, how the bottom bar names a screen, and the replay's 「+N 訓練點」.
final class ShellHelpersTests: XCTestCase {
    // MARK: Notices (STALE-NOTICES)

    private func notice(_ id: String, day: String) -> AppNotice {
        AppNotice(id: id, kind: "App 重要通知", art: .pocketIcon, text: "測試", day: day, route: nil)
    }

    func testReadIDsReadTheStoredList() {
        XCTAssertEqual(AppNotice.readIDs(""), [])
        XCTAssertEqual(AppNotice.readIDs("a,b"), ["a", "b"])
        XCTAssertEqual(AppNotice.readIDs(AppNotice.stored(["x", "y"], live: ["x"])), ["x", "y"])
    }

    func testAppNewsFromBeforeTheStartIsNotUnread() {
        let old = notice("app-2026-12-01-news", day: "2026-12-01"), same = notice("app-2026-12-06-news", day: "2026-12-06")
        XCTAssertFalse(AppNotice.isUnread(old, read: [], startedDay: "2026-12-06"), "News from before this phone started was never missed")
        XCTAssertTrue(AppNotice.isUnread(same, read: [], startedDay: "2026-12-06"))
        XCTAssertTrue(AppNotice.isUnread(old, read: [], startedDay: nil), "Phones onboarded before the day was kept see it")
        XCTAssertFalse(AppNotice.isUnread(same, read: [same.id], startedDay: nil), "Read stays read")
        let paid = AppNotice(id: "paid-1", kind: "配息入帳通知", art: .dividends, text: "測試", day: "2026-11-01", route: nil)
        XCTAssertTrue(AppNotice.isUnread(paid, read: [], startedDay: "2026-12-06"), "Only the app's own news is dated out")
    }

    func testStartedDayIsReadFromOnboarding() throws {
        let suite = "shell-started-\(UUID().uuidString)"
        let defaults = try XCTUnwrap(UserDefaults(suiteName: suite))
        defer { defaults.removePersistentDomain(forName: suite) }
        XCTAssertNil(AppNotice.startedDay(defaults))
        defaults.set("2026-12-06", forKey: Onboarding.startedDayKey)
        XCTAssertEqual(AppNotice.startedDay(defaults), "2026-12-06")
        XCTAssertTrue(Onboarding.keys.contains(Onboarding.startedDayKey), "A reset forgets it with the rest of onboarding")
    }

    func testAppNewsIsCurrentAndDated() {
        XCTAssertFalse(AppNotice.appNews.isEmpty)
        let ids = AppNotice.appNews.map(\.id)
        XCTAssertEqual(Set(ids).count, ids.count)
        XCTAssertFalse(ids.contains("app-2026-10-16"), "The October notice is gone")
        XCTAssertFalse(ids.contains("tip-yield"))
        for item in AppNotice.appNews {
            XCTAssertTrue(item.id.hasPrefix("app-"), item.id)
            XCTAssertNotNil(DataChecks.date(item.day), item.id)
            XCTAssertFalse(item.text.contains("NT$"), "No amounts in app news")
        }
    }

    // MARK: 設定 › 帳號 (SYNC-STATUS-ROW)

    func testSyncRowSaysWhereTheCloudStands() {
        XCTAssertEqual(SyncRow.of(provider: nil, status: .idle, pending: false, synced: false), SyncRow(text: "未登入", tone: .normal))
        XCTAssertEqual(SyncRow.of(provider: "Apple", status: .syncing, pending: true, synced: false).text, "已用 Apple 登入・同步中…")
        XCTAssertEqual(SyncRow.of(provider: "Apple", status: .failed("x"), pending: true, synced: true), SyncRow(text: "已用 Apple 登入・同步失敗", tone: .failed))
        XCTAssertEqual(SyncRow.of(provider: "Google", status: .waiting("離線"), pending: true, synced: false),
                       SyncRow(text: "已用 Google 登入・有變更尚未同步", tone: .waiting))
        XCTAssertEqual(SyncRow.of(provider: "Apple", status: .idle, pending: true, synced: true).tone, .waiting, "A change not sent yet")
        XCTAssertEqual(SyncRow.of(provider: "Apple", status: .idle, pending: false, synced: true).text, "已用 Apple 登入・已同步")
        XCTAssertEqual(SyncRow.of(provider: "Apple", status: .synced, pending: false, synced: false).text, "已用 Apple 登入・已同步")
        XCTAssertEqual(SyncRow.of(provider: "Apple", status: .idle, pending: false, synced: false).text, "已用 Apple 登入・自動同步")
    }

    // MARK: 資料更新 › 市場報價 (LIVE-STATUS)

    func testQuoteFeedRowFollowsTheFeed() {
        var status = LiveStatus()
        XCTAssertEqual(QuoteFeedRow.of(hasKey: false, status: status), QuoteFeedRow(status: "每日收盤", tone: .info, note: nil))
        XCTAssertEqual(QuoteFeedRow.of(hasKey: true, status: status).status, "收盤後", "A key alone is not 盤中即時")
        status.marketOpen = true
        XCTAssertEqual(QuoteFeedRow.of(hasKey: true, status: status).status, "未連線")
        status.connecting = true
        XCTAssertEqual(QuoteFeedRow.of(hasKey: true, status: status), QuoteFeedRow(status: "連線中", tone: .waiting, note: nil))
        status.running = true
        XCTAssertEqual(QuoteFeedRow.of(hasKey: true, status: status), QuoteFeedRow(status: "盤中即時", tone: .ok, note: nil))
        status.note = "金鑰已在其他裝置使用"
        XCTAssertEqual(QuoteFeedRow.of(hasKey: true, status: status), QuoteFeedRow(status: "連線提醒", tone: .alert, note: "金鑰已在其他裝置使用"))
        XCTAssertEqual(QuoteFeedRow.of(hasKey: false, status: status).status, "每日收盤", "Without a key there is no feed to report")
    }

    // MARK: 資產總覽 (OVERVIEW-PAGE)

    func testOverviewNamesWhatTheChartStillNeeds() {
        var data = Portfolio()
        data.holdings = [Holding(symbol: "0050", name: "元大台灣50", shares: 100, unitCost: 100, broker: "", strategy: .saving),
                         Holding(symbol: "0050", name: "元大台灣50", shares: 50, unitCost: 120, broker: "國泰", strategy: .saving),
                         Holding(symbol: "00878", name: "國泰永續高股息", shares: 100, unitCost: 20, broker: "", strategy: .income)]
        XCTAssertEqual(OverviewTrend.missing(data), ["0050", "00878"])
        data.quotes["0050"] = Quote(symbol: "0050", price: 180, changePercent: nil, date: "2026-12-04", fetchedAt: Date(), currency: "TWD")
        data.histories = ["0050": PriceHistory(symbol: "0050", adjusted: true,
                                               points: [PricePoint(date: "2026-12-03", close: 179), PricePoint(date: "2026-12-04", close: 180)],
                                               fetchedDay: "2026-12-04", source: "測試")]
        XCTAssertEqual(OverviewTrend.missing(data), ["00878"], "Each code once, and only the ones still missing")
        data.quotes["00878"] = Quote(symbol: "00878", price: 22, changePercent: nil, date: "2026-12-04", fetchedAt: Date(), currency: "USD")
        data.histories?["00878"] = PriceHistory(symbol: "00878", adjusted: true,
                                                points: [PricePoint(date: "2026-12-03", close: 21.9), PricePoint(date: "2026-12-04", close: 22)],
                                                fetchedDay: "2026-12-04", source: "測試")
        XCTAssertEqual(OverviewTrend.missing(data), ["00878"], "A price not in NT$ cannot be added up")
        data.quotes["00878"]?.currency = "TWD"
        XCTAssertEqual(OverviewTrend.missing(data), [])
    }

    // MARK: Lobby plates (LOBBY-PLATES)

    func testLevelInfoReadsTheRules() {
        XCTAssertEqual(LevelInfo.ways.count, 5)
        XCTAssertTrue(LevelInfo.ways.allSatisfy { $0.points > 0 })
        XCTAssertEqual(LevelInfo.ways.first?.points, GameRules.xp[.monthlyDCA])
        let start = LevelInfo.progress(xp: 50)
        XCTAssertEqual(start.level, 1)
        XCTAssertEqual(start.title, "存股新手")
        XCTAssertEqual(start.into, 50)
        XCTAssertEqual(start.needed, 100)
        XCTAssertEqual(start.left, 50)
        XCTAssertEqual(start.fraction, 0.5, accuracy: 0.0001)
        XCTAssertEqual(LevelInfo.progress(xp: 0).fraction, 0)
        XCTAssertEqual(LevelInfo.progress(xp: 450).level, 4)
        XCTAssertEqual(LevelInfo.progress(xp: 450).into, 0)
    }

    func testLevelInfoNamesTheNextTitle() {
        XCTAssertEqual(LevelInfo.nextTitle(after: 1)?.level, 5)
        XCTAssertEqual(LevelInfo.nextTitle(after: 1)?.title, "存股學員")
        XCTAssertEqual(LevelInfo.nextTitle(after: 5)?.level, 10)
        XCTAssertEqual(LevelInfo.nextTitle(after: 29)?.title, "存股大師")
        XCTAssertNil(LevelInfo.nextTitle(after: 30), "The last title worn: nothing further promised")
    }

    func testCoinInfoPointsToTheShop() {
        XCTAssertEqual(CoinInfo.ways.count, 2)
        XCTAssertTrue(CoinInfo.ways[1].note.contains("\(Battle.winCoins)"))
        XCTAssertTrue(CoinInfo.spending.contains("金幣商店"), "The sheet says where coins go")
        XCTAssertFalse(CoinInfo.spending.contains("還不能"), "The shop is open: nothing says coins buy nothing")
        XCTAssertEqual(LobbyInfo.level.id, "level")
        XCTAssertEqual(LobbyInfo.coins.id, "coins")
    }

    func testLobbyHeroCountsTheMonthsAsTheRecordsStand() {
        let now = Date()
        var game = GameState()
        game.dcaMonths = [YearMonth(now), YearMonth(now).previous()]
        XCTAssertEqual(LobbyHero.of(game, now: now).value, 2)
        // This month's only buy was deleted: the month no longer stands.
        XCTAssertEqual(LobbyHero.of(game, now: now, records: Portfolio()).value, 1)
        var records = Portfolio()
        records.trades = [Trade(date: now, action: .buy, holding: Holding(symbol: "0050", name: "元大台灣50", shares: 10, unitCost: 180, broker: "", strategy: .saving))]
        let hero = LobbyHero.of(game, now: now, records: records)
        XCTAssertEqual(hero.value, 2)
        XCTAssertEqual(hero.label, "連續定投 2 個月")
    }

    // MARK: Quest rows (QUEST-ROWS)

    func testEveryQuestLeadsWhereItIsDone() {
        XCTAssertNil(QuestPlace.of(.dcaLogged), "本月定投 has its own 記一筆")
        XCTAssertEqual(QuestPlace.of(.dividendsViewed), .feature(.dividends))
        XCTAssertEqual(QuestPlace.of(.newETFResearched), .feature(.find))
        XCTAssertEqual(QuestPlace.of(.firstDexCard), .feature(.find))
        XCTAssertEqual(QuestPlace.of(.reminderSet), .screen(.tools, .reminders))
        XCTAssertEqual(QuestPlace.of(.firstPlanSet), .screen(.tools, .reminders))
        XCTAssertEqual(QuestPlace.of(.reconciled), .screen(.tools, .broker))
    }

    // MARK: Ambient motion (AMBIENT-COVERED)

    func testAmbientMotionRestsUnderAnyCover() {
        XCTAssertFalse(LobbyCover.hides(covered: false, locked: false, sheet: false, note: false, info: false))
        XCTAssertTrue(LobbyCover.hides(covered: true, locked: false, sheet: false, note: false, info: false))
        XCTAssertTrue(LobbyCover.hides(covered: false, locked: true, sheet: false, note: false, info: false))
        XCTAssertTrue(LobbyCover.hides(covered: false, locked: false, sheet: true, note: false, info: false))
        XCTAssertTrue(LobbyCover.hides(covered: false, locked: false, sheet: false, note: true, info: false))
        XCTAssertTrue(LobbyCover.hides(covered: false, locked: false, sheet: false, note: false, info: true))
    }

    // MARK: Bottom bar (LOBBY-BAR-TITLE, FORM-DISCARD)

    func testLobbyScreensOpenOnTheirOwn() {
        let testing = ["--ui-testing", "--open"]
        XCTAssertEqual(AppRoute.launchStack(testing + ["settings"]), [.settings])
        XCTAssertEqual(AppRoute.launchStack(testing + ["notices"]), [.notices])
        XCTAssertEqual(AppRoute.launchStack(testing + ["battle"]), [.battleHome])
        XCTAssertEqual(AppRoute.launchStack(testing + ["trades"]), [.feature(.tools), .trades])
        XCTAssertNil(AppRoute.launchStack(["--open", "settings"]), "Test-only stacks need --ui-testing")
        XCTAssertEqual(AppRoute.settings.barTitle, "設定")
        XCTAssertEqual(AppRoute.notices.barTitle, "通知中心")
        XCTAssertEqual(AppRoute.feature(.find).barTitle, Feature.find.title)
        XCTAssertEqual(AppRoute.deckBuilder(preselect: nil, challenge: nil).barTitle, "對戰")
        // 面對面對戰 sits above 對戰首頁, under the same bar name.
        XCTAssertEqual(AppRoute.launchStack(testing + ["faceToFace"]), [.battleHome, .faceToFace])
        XCTAssertNil(AppRoute.launchStack(["--open", "faceToFace"]), "Test-only stacks need --ui-testing")
        XCTAssertEqual(AppRoute.faceToFace.barTitle, "對戰")
        // 訓練's cards to pick, as 對戰首頁's 「訓練卡片」 opens them (使用者 2026-12-13).
        XCTAssertEqual(AppRoute.launchStack(testing + ["trainingPicker"]), [.battleHome, .trainingPicker])
        XCTAssertNil(AppRoute.launchStack(["--open", "trainingPicker"]), "Test-only stacks need --ui-testing")
        XCTAssertEqual(AppRoute.trainingPicker.barTitle, "訓練")
    }

    /// Every screen added for the 2026-12 release has an `--open` hook, as the app reaches it, and only for UI tests.
    func testNewScreensOpenForUITests() {
        let testing = ["--ui-testing", "--open"]
        let month = YearMonth(Date())
        let expected: [String: [AppRoute]] = [
            "comparison": [.feature(.tools), .comparison],
            "coinShop": [.feature(.tools), .coinShop],
            "stockLookup": [.feature(.tools), .member, .stockLookup],
            "industry": [.feature(.tools), .member, .industry],
            "valueAnalysis": [.feature(.tools), .member, .valueAnalysis],
            "fundValue": [.feature(.find), .fundValue("0050")],
            "dcaHistory": [.dcaHistory],
            "tradesMonth": [.dcaHistory, .tradesMonth(month)],
            "askPocket": [.feature(.tools), .askPocket],
            "checkup": [.feature(.tools), .checkup],
            "pocketNarrative": [.feature(.tools), .pocketNarrative(month.previous())],
            "memberAI": [.feature(.tools), .memberAI],
            "dividendExplain": [.feature(.find), .fundDetail("0050"), .dividendExplain("0050")],
            "prospectus": [.feature(.tools), .prospectus],
            "voiceEntry": [.feature(.tools), .voiceEntry],
            "holdingsPDF": [.feature(.tools), .backup, .holdingsPDF],
            "holdingDividends": [.feature(.pocket), .holdingDetail(DemoArguments.heldID), .holdingDividends(DemoArguments.heldID)],
        ]
        for (name, stack) in expected {
            XCTAssertEqual(AppRoute.launchStack(testing + [name]), stack, name)
            XCTAssertNil(AppRoute.launchStack(["--open", name]), "\(name) needs --ui-testing")
        }
        XCTAssertEqual(AppRoute.launchStack(testing + ["fundValue", "--symbol", "00878"]), [.feature(.find), .fundValue("00878")])
        XCTAssertEqual(AppRoute.dcaHistory.barTitle, "定投紀錄")
    }

    func testFormsHideTheBar() {
        for form in [AppRoute.holdingForm(id: nil, symbol: nil), .dividendForm(id: nil, symbol: nil, officialEx: nil), .tradeForm, .comboSettings] {
            XCTAssertTrue(form.hidesGameBar, "\(form)")
        }
        for screen in [AppRoute.settings, .notices, .overview, .trades, .reminders] {
            XCTAssertFalse(screen.hidesGameBar, "\(screen)")
        }
    }

    // MARK: Replay (contract §D.4)

    func testTrainingFloatsWithTheBarOrOnItsOwn() throws {
        let alone = LobbyReplay(newQuests: [], coinsFrom: 10, coinsTo: 10, xpFrom: 10, xpTo: 10, levelFrom: 1, levelTo: 1,
                                trainingFrom: 0, trainingTo: 3)
        let plan = LobbyReplayPlan.of(alone, lead: 0.3)
        XCTAssertNil(plan.barAt, "No experience: the bar stays")
        XCTAssertEqual(try XCTUnwrap(plan.trainingAt), 0.3, accuracy: 0.0001)
        XCTAssertEqual(plan.total, 0.3 + LobbyReplayPlan.float, accuracy: 0.0001, "The replay lasts while it floats")

        let withBar = LobbyReplay(newQuests: [], coinsFrom: 10, coinsTo: 40, xpFrom: 10, xpTo: 40, levelFrom: 1, levelTo: 1,
                                  trainingFrom: 2, trainingTo: 5)
        let both = LobbyReplayPlan.of(withBar)
        XCTAssertEqual(both.trainingAt, both.barAt, "「+N 訓練點」 rises with 「+N XP」")
        XCTAssertGreaterThan(try XCTUnwrap(both.barAt), try XCTUnwrap(both.coinsAt))

        let none = LobbyReplayPlan.of(LobbyReplay(newQuests: [], coinsFrom: 10, coinsTo: 40, xpFrom: 10, xpTo: 40, levelFrom: 1, levelTo: 1))
        XCTAssertNil(none.trainingAt)
    }
}
