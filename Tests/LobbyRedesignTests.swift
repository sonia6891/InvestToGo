import SwiftUI
import XCTest
@testable import ETFToGo

/// The lobby as redesigned on 2026-12-07 (使用者: 「基本上都可以」): the big 記一筆 button and the line under it, the
/// bubble over the mascot's head, the streak plate's words, and the quest chips.
final class LobbyRedesignTests: XCTestCase {
    private let now = GameRules.taipei.date(from: DateComponents(year: 2026, month: 11, day: 12, hour: 12))!
    private var month: YearMonth { YearMonth(now) }
    private var dca: Int { GameRules.xp[.monthlyDCA] ?? 0 }
    private var quest: Int { GameRules.xp[.questDone] ?? 0 }

    /// `count` months on record, ending with `last`.
    private func months(_ count: Int, endingIn last: YearMonth) -> Set<YearMonth> {
        var result: Set<YearMonth> = [], m = last
        for _ in 0..<count { result.insert(m); m = m.previous() }
        return result
    }

    private func buy(on date: Date) -> Trade {
        Trade(date: date, action: .buy, holding: Holding(symbol: "0050", name: "元大台灣50", shares: 10, unitCost: 180, broker: "", strategy: .saving))
    }

    // MARK: 記一筆本月定投

    /// Twelve months up to last month, nothing this month yet: the button invites, the line says what the rules pay
    /// (the month's DCA and the 本月定投 quest, not a made-up number) and the thirteenth month, and the bubble shows.
    func testAnUnloggedMonthInvitesWithTheRealReward() {
        var game = GameState()
        game.dcaMonths = months(12, endingIn: month.previous())
        game.habit = .dca
        var records = Portfolio()
        records.game = game
        let call = LobbyDCACall.of(game, records: records, now: now)
        XCTAssertFalse(call.logged)
        XCTAssertEqual(call.streak, 12)
        XCTAssertEqual(call.next, 13)
        XCTAssertTrue(Quests.forMonth(month, habit: .dca, isNewbie: false).contains { $0.trigger == .dcaLogged })
        XCTAssertEqual(call.reward, dca + quest)
        XCTAssertEqual(call.title, "＋ 記一筆本月定投")
        XCTAssertEqual(call.note, "完成後 +\(dca + quest) XP・連續第 13 個月")
        XCTAssertEqual(call.bubble(locked: false), "這個月還沒定投喔！")
        XCTAssertNil(call.bubble(locked: true), "Locked records read as empty: no bubble over them")
        XCTAssertEqual(game.xp, 0, "Working out the reward saves nothing")
    }

    /// This month on record (its buy still stands): the calm done state, no bubble, and a second buy earns nothing.
    func testALoggedMonthIsCalm() {
        var game = GameState()
        game.dcaMonths = months(13, endingIn: month)
        game.questsDone[month.key] = [Quests.dcaLogged.id]
        var records = Portfolio()
        records.trades = [buy(on: now)]
        records.game = game
        let call = LobbyDCACall.of(game, records: records, now: now)
        XCTAssertTrue(call.logged)
        XCTAssertEqual(call.streak, 13)
        XCTAssertEqual(call.reward, 0, "A top-up in a month already paid earns nothing")
        XCTAssertEqual(call.title, "本月已定投 ✓")
        XCTAssertEqual(call.note, "連續 13 個月・加碼也能再記一筆")
        XCTAssertNil(call.bubble(locked: false))
    }

    /// A newbie's first DCA: the month, 設定第一筆定投 and 本月定投 all pay, and it starts the first month.
    func testANewbiesFirstDCA() {
        let call = LobbyDCACall.of(GameState(), records: Portfolio(), now: now)
        XCTAssertFalse(call.logged)
        XCTAssertEqual(call.streak, 0)
        XCTAssertEqual(call.next, 1)
        XCTAssertEqual(call.reward, dca + 2 * quest)
        XCTAssertEqual(call.note, "完成後 +\(dca + 2 * quest) XP・連續第 1 個月")
        XCTAssertNotNil(call.bubble(locked: false))
    }

    /// This month's only buy was deleted: the month no longer stands, so the bubble is back, but adding it again pays
    /// nothing twice, and the line says only the streak.
    func testADeletedBuyAsksAgainWithoutPayingTwice() {
        var game = GameState()
        game.dcaMonths = months(2, endingIn: month)
        game.questsDone[month.key] = [Quests.dcaLogged.id]
        var records = Portfolio()
        records.game = game
        let call = LobbyDCACall.of(game, records: records, now: now)
        XCTAssertFalse(call.logged)
        XCTAssertEqual(call.streak, 1)
        XCTAssertEqual(call.next, 2)
        XCTAssertEqual(call.reward, 0)
        XCTAssertEqual(call.note, "完成後連續第 2 個月")
        XCTAssertEqual(call.bubble(locked: false), LobbyDCACall.reminder)
    }

    // MARK: Top bar

    func testTheStreakPlateNeverShowsABareZero() {
        var running = GameState()
        running.dcaMonths = months(12, endingIn: month)
        XCTAssertEqual(LobbyHero.of(running, now: now).plate, "連續 12 個月")
        XCTAssertEqual(LobbyHero.of(GameState(), now: now).plate, "今天開始")
        var broken = GameState()
        broken.dcaMonths = [YearMonth(year: 2026, month: 3)]
        broken.longestStreak = 1
        XCTAssertEqual(LobbyHero.of(broken, now: now).plate, "今天開始")
    }

    // MARK: Bubble

    /// The line over the head stays inside the stage's zone, above the side columns.
    func testTheBubbleStaysAtTheTopOfTheStage() {
        XCTAssertGreaterThanOrEqual(LobbyBubble.top, 0)
        XCTAssertLessThanOrEqual(LobbyBubble.top + LobbyBubble.height, LobbyShortcut.top)
        XCTAssertLessThan(LobbyBubble.top + LobbyBubble.height, LobbyStage.height / 4)
        let rect = CGRect(x: 0, y: 0, width: LobbyBubble.tail.width, height: LobbyBubble.tail.height)
        XCTAssertEqual(BubbleTail().path(in: rect).boundingRect, rect)
        XCTAssertEqual(BubbleTail(open: true).path(in: rect).boundingRect, rect)
    }

    // MARK: Quest chips

    func testEveryQuestHasAShortDistinctChip() {
        let titles = Quests.pool.map(QuestChip.title)
        XCTAssertEqual(Set(titles).count, titles.count)
        XCTAssertTrue(titles.allSatisfy { !$0.isEmpty && $0.count <= 7 }, "\(titles)")
        XCTAssertTrue(zip(Quests.pool, titles).allSatisfy { $1.count < $0.title.count }, "each chip is shorter than its quest's title")
        XCTAssertEqual(QuestChip.title(Quests.dcaLogged), "定投")
        XCTAssertEqual(QuestChip.title(Quests.dividendsViewed), "看配息")
        XCTAssertEqual(QuestChip.title(Quests.newETFResearched), "研究新 ETF")
    }
}
