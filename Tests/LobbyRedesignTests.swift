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

    /// While the records are locked they read as empty (review): the line under the button says it is reading, not a
    /// newbie's reward and first month, and the mascot says nothing.
    func testLockedRecordsShowNoNewbieNumbers() {
        let call = LobbyDCACall.of(GameState(), records: Portfolio(), now: now)
        XCTAssertEqual(call.noteShown(locked: true), LobbyDCACall.reading)
        XCTAssertFalse(call.noteShown(locked: true).contains("XP"))
        XCTAssertFalse(call.noteShown(locked: true).contains("連續"))
        XCTAssertEqual(call.noteShown(locked: false), call.note)
        XCTAssertNil(call.bubble(locked: true))
    }

    /// 使用者 2026-12-07 (「全部吧」 on the review): someone who picked 存配息, with no streak running and no 定投 among this
    /// month's quests, is not nagged over the mascot's head; the big button still invites. A running streak, or a month
    /// whose quests ask for the DCA, brings the bubble back.
    func testTheBubbleFollowsWhetherTheDCAIsThisPlayersToKeep() {
        // A month whose 存配息 quests leave out 本月定投.
        var m = month
        while Quests.forMonth(m, habit: .dividends, isNewbie: false).contains(where: { $0.trigger == .dcaLogged }) { m = m.previous() }
        let day = GameRules.taipei.date(from: DateComponents(year: m.year, month: m.month, day: 12, hour: 12))!
        var game = GameState()
        game.habit = .dividends
        game.dcaMonths = [YearMonth(year: m.year - 2, month: m.month)]
        var records = Portfolio()
        records.game = game
        let quiet = LobbyDCACall.of(game, records: records, now: day)
        XCTAssertFalse(quiet.logged)
        XCTAssertEqual(quiet.streak, 0)
        XCTAssertFalse(quiet.asks)
        XCTAssertNil(quiet.bubble(locked: false), "No 定投 quest and no streak: no nagging")
        XCTAssertEqual(quiet.title, "＋ 記一筆本月定投", "The button still invites")

        var running = game
        running.dcaMonths = months(3, endingIn: m.previous())
        records.game = running
        let streak = LobbyDCACall.of(running, records: records, now: day)
        XCTAssertTrue(streak.asks)
        XCTAssertEqual(streak.bubble(locked: false), LobbyDCACall.reminder, "A running streak is worth a reminder")

        // A month whose 存配息 quests include 本月定投.
        var asked = month
        while !Quests.forMonth(asked, habit: .dividends, isNewbie: false).contains(where: { $0.trigger == .dcaLogged }) { asked = asked.previous() }
        let askedDay = GameRules.taipei.date(from: DateComponents(year: asked.year, month: asked.month, day: 12, hour: 12))!
        game.dcaMonths = [YearMonth(year: asked.year - 2, month: asked.month)]
        records.game = game
        XCTAssertEqual(LobbyDCACall.of(game, records: records, now: askedDay).bubble(locked: false), LobbyDCACall.reminder)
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
