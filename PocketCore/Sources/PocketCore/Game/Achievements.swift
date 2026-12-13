import Foundation

// Goals are counts, never money (spec 6.5: no "存到 50 萬"). Source for all: spec 6.5 / 2026-11-11 doc section 8.
/// Consecutive months with a paid dividend. Source: spec 6.5 連續領息 (controller ruling).
let dividendStreakGoal = 6
/// A holding kept this many days counts as an anniversary. Source: spec 6.5 持有週年紀念 (one year).
let anniversaryDays = 365
let holdingAnniversaryGoal = 1
/// Months with a recorded DCA. Source: spec 6.5 定期定額打卡 (Task 4 brief: 12).
let dcaPunchCardGoal = 12
/// Held a year with no sells in that year. Source: spec 6.5 一年不亂動.
let steadyYearGoal = 1
/// Reconciliations completed. Source: spec 6.5 對帳達人 (controller ruling).
let reconcileMasterGoal = 5
/// Fee comparisons made. Source: spec 6.5 省費達人 (controller ruling).
let feeSaverGoal = 3
/// Checkups finished. Source: spec 6.5 體檢完成.
let checkupDoneGoal = 1
/// Dex cards collected. Source: spec 6.5 ETF 圖鑑 (controller ruling).
let dexCollectorGoal = 10
/// Ex-dividend season theme unlocked. Source: spec 6.5 除息季限定外觀主題.
let exDividendSkinGoal = 1
/// Year reports opened. Source: spec 6.5 怪獸年報.
let yearReportGoal = 1
/// Number of paid dividend records (a count, not an amount). Source: spec 6.5 累計領息里程碑 (controller ruling).
let dividendMilestoneGoal = 12

struct Achievement: Identifiable {
    let id: String
    let title: String
    /// The goal as it stands without a player (the wall's count before progress is known). A series' real goal moves
    /// with the catalogue: read `goal(for:)`.
    let goal: Int
    /// The feature that would count toward it is not in the app yet: the wall shows 「即將推出」 instead of a
    /// progress bar stuck at 0, and it never unlocks (ruling R31).
    var comingSoon = false
    /// How to earn it, in one short line for the wall's detail sheet.
    var detail: String
    /// Current value toward `goal`, evaluated at `now`.
    let progress: (GameState, Portfolio, Date) -> Int
    /// A goal that follows the player's state (a series' members); nil for a fixed `goal`.
    private var moving: ((GameState) -> Int)? = nil

    init(id: String, title: String, goal: Int, comingSoon: Bool = false, detail: String = "",
         progress: @escaping (GameState, Portfolio, Date) -> Int) {
        self.id = id; self.title = title; self.goal = goal; self.comingSoon = comingSoon; self.detail = detail; self.progress = progress
    }

    /// The same achievement with a goal read from the state. (A builder rather than an init parameter, so the
    /// trailing `progress` closure stays the only closure argument at every call.)
    func movingGoal(_ compute: @escaping (GameState) -> Int) -> Achievement {
        var copy = self
        copy.moving = compute
        return copy
    }

    /// The goal for `game`: what unlocking and the wall's 「x / goal」 use.
    func goal(for game: GameState) -> Int { moving?(game) ?? self.goal }
}

enum Achievements {
    /// The id of 除息季限定外觀主題, spelled once for skins.json and Swift.
    static let exDividendSkinID = "exDividendSkin"

    /// Longest run of consecutive months that have at least one paid dividend.
    static func longestDividendRun(_ p: Portfolio) -> Int {
        let months = Set(p.dividends.filter { $0.status == .paid }.map { YearMonth($0.date) })
        var best = 0
        for m in months where !months.contains(m.previous()) {
            var n = 0, x = m
            while months.contains(x) { n += 1; x = x.next() }
            best = max(best, n)
        }
        return best
    }

    private static func cutoff(_ now: Date) -> Date {
        GameRules.taipei.date(byAdding: .day, value: -anniversaryDays, to: now) ?? now
    }
    static func hasAnniversary(_ p: Portfolio, now: Date) -> Bool {
        let c = cutoff(now)
        return p.holdings.contains { ($0.purchaseDate ?? .distantFuture) <= c }
    }
    static func steady(_ p: Portfolio, now: Date) -> Bool {
        let c = cutoff(now)
        return hasAnniversary(p, now: now) && !(p.trades ?? []).contains { $0.action == .sell && $0.date > c }
    }

    static let all: [Achievement] = base + DexSeries.allCases.map(seriesComplete) + battle

    private static let base: [Achievement] = [
        Achievement(id: "dividendStreak", title: "連續領息", goal: dividendStreakGoal,
                    detail: "連續 \(dividendStreakGoal) 個月，每個月都有一筆已入帳的配息。") { _, p, _ in longestDividendRun(p) },
        Achievement(id: "holdingAnniversary", title: "持有週年紀念", goal: holdingAnniversaryGoal,
                    detail: "任一檔持有滿 \(anniversaryDays) 天。") { _, p, now in hasAnniversary(p, now: now) ? 1 : 0 },
        Achievement(id: "dcaPunchCard", title: "定期定額打卡", goal: dcaPunchCardGoal,
                    detail: "累計 \(dcaPunchCardGoal) 個月記到定期定額。") { g, _, _ in g.dcaMonths.count },
        Achievement(id: "steadyYear", title: "一年不亂動", goal: steadyYearGoal,
                    detail: "持有一檔滿 \(anniversaryDays) 天，而且這一年沒有賣出。") { _, p, now in steady(p, now: now) ? 1 : 0 },
        Achievement(id: "reconcileMaster", title: "對帳達人", goal: reconcileMasterGoal,
                    detail: "匯入券商對帳單完成對帳，累計 \(reconcileMasterGoal) 個月。") { g, _, _ in g.counter(.reconciled) },
        Achievement(id: "feeSaver", title: "省費達人", goal: feeSaverGoal,
                    detail: "用「費用比較」比較至少兩檔，累計 \(feeSaverGoal) 天。") { g, _, _ in g.counter(.feeCompared) },
        // Counted by 組合體檢 (會員＋AI, App/AI/CheckupView.swift) each time the model answers a checkup.
        Achievement(id: "checkupDone", title: "體檢完成", goal: checkupDoneGoal,
                    detail: "用「組合體檢」完成一次體檢（會員＋AI）。") { g, _, _ in g.counter(.checkup) },
        Achievement(id: "dexCollector", title: "ETF 圖鑑", goal: dexCollectorGoal,
                    detail: "在圖鑑收集 \(dexCollectorGoal) 張卡。") { g, _, _ in g.collected.count },
        Achievement(id: "exDividendSkin", title: "除息季限定外觀主題", goal: exDividendSkinGoal,
                    detail: "記一筆 7–9 月發放的配息。") { g, _, _ in g.counter(.exDividendSeason) },
        // 年報 is in the app (怪獸月報's 年報 tab): opening a finished year's report counts (`recordYearReport`).
        Achievement(id: "yearReport", title: "怪獸年報", goal: yearReportGoal,
                    detail: "打開一份已經過完那一年的怪獸年報。") { g, _, _ in g.counter(.yearReport) },
        Achievement(id: "dividendMilestone", title: "累計領息里程碑", goal: dividendMilestoneGoal,
                    detail: "累計記到 \(dividendMilestoneGoal) 筆已入帳的配息。") { _, p, _ in p.dividends.filter { $0.status == .paid }.count }
    ]

    /// 「對戰」 (contract §A.16). Counted from battles recorded on this phone; coins and training are paid by
    /// `recordBattle`, never by these.
    private static let battle: [Achievement] = [
        Achievement(id: "battleFirst", title: "第一場對戰", goal: 1, detail: "打完第一場對戰。") { g, _, _ in g.counter(.battlePlayed) },
        Achievement(id: "battleFirstWin", title: "第一次獲勝", goal: 1, detail: "贏得第一場對戰。") { g, _, _ in g.counter(.battleWon) },
        Achievement(id: "battleAllSeries", title: "四個系列都贏過", goal: 4,
                    detail: "牌組裡同一系列有 3 張以上並且獲勝，四個系列各一次。") { g, _, _ in
            g.battleWonSeries.filter { DexSeries(key: $0) != nil }.count
        },
        Achievement(id: "battleWins10", title: "贏 10 場", goal: 10, detail: "累計贏 10 場對戰。") { g, _, _ in g.counter(.battleWon) },
    ]

    /// The 「對戰」 group's ids, for the wall's grouping.
    static var battleIDs: [String] { battle.map(\.id) }

    /// 收齊一個系列 (spec 6.4): every card the series holds for this player, the same membership the dex book shows
    /// (`GameState.seriesMembers`): the funds listed now plus collected cards no longer listed, so a delisting never
    /// makes it impossible and a new listing counts. `goal` is the bundled catalogue's count; the moving goal is the
    /// one that unlocks. Without the catalogue (the widget) it never unlocks.
    static func seriesId(_ s: DexSeries) -> String {
        switch s {
        case .marketCap: return "dexSeriesMarketCap"
        case .highDividend: return "dexSeriesHighDividend"
        case .bond: return "dexSeriesBond"
        case .theme: return "dexSeriesTheme"
        }
    }

    private static func seriesComplete(_ s: DexSeries) -> Achievement {
        let total = DexSeries.bundledCodes[s]?.count ?? 0
        return Achievement(id: seriesId(s), title: "\(s.rawValue)系列收齊", goal: max(total, 1), comingSoon: total == 0,
                           detail: "收集\(s.rawValue)系列的每一張卡。") { g, _, _ in
            g.seriesCollected(s)
        }
        .movingGoal { g in max(g.seriesMembers(s).count, 1) }
    }

    /// The achievements on the wall and in its count. One whose feature is not in the app yet (`comingSoon`) can
    /// never be reached, so it is left off while `Upcoming.visible` is false.
    static func shown(upcoming: Bool = Upcoming.visible) -> [Achievement] {
        upcoming ? all : all.filter { !$0.comingSoon }
    }
}

extension GameState {
    /// Achievements unlocked since the last LEVEL×UP was accepted, in catalog order.
    var achievementsSinceCelebration: [String] {
        Achievements.all.map(\.id).filter { unlocked[$0] != nil && !celebratedAchievements.contains($0) }
    }

    /// Unlocks every achievement whose goal is met and returns the newly unlocked ids (catalog order).
    mutating func refreshAchievements(_ p: Portfolio, now: Date) -> [String] {
        var fresh: [String] = []
        for a in Achievements.all where !a.comingSoon && unlocked[a.id] == nil && a.progress(self, p, now) >= a.goal(for: self) {
            unlocked[a.id] = now
            fresh.append(a.id)
        }
        return fresh
    }
}

extension GameState {
    /// A member opened the 年報 of `year`, a year already over: counts toward 怪獸年報 once per year. True only the
    /// first time for that year.
    @discardableResult mutating func recordYearReport(year: Int) -> Bool {
        guard rewardKeys.insert("yearReport|\(year)").inserted else { return false }
        count(.yearReport)
        return true
    }
}
