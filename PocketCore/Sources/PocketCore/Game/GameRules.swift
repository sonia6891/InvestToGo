import Foundation

enum XPEvent: String, Hashable, Codable { case monthlyDCA, questDone, firstDexCard, dividendLogged, reconciled }

/// Keys of `GameState.counts`; shared by `award`, later feature code (`count(_:)`) and the achievements.
enum CounterKey: String {
    case monthlyDCA, questDone, firstDexCard, dividendLogged, reconciled
    case feeCompared, checkup, exDividendSeason, yearReport
}

extension XPEvent {
    /// The counter `award` increments.
    var counterKey: CounterKey {
        switch self {
        case .monthlyDCA: return .monthlyDCA
        case .questDone: return .questDone
        case .firstDexCard: return .firstDexCard
        case .dividendLogged: return .dividendLogged
        case .reconciled: return .reconciled
        }
    }
}

enum GameRules {
    /// Months are always counted in Taipei time so a debit near midnight lands in the month the user sees.
    static let taipei: Calendar = {
        var c = Calendar(identifier: .gregorian)
        c.timeZone = TimeZone(identifier: "Asia/Taipei") ?? .current
        return c
    }()
    static let xp: [XPEvent: Int] = [.monthlyDCA: 100, .questDone: 40, .firstDexCard: 30, .dividendLogged: 20, .reconciled: 20]
    /// New dex cards that earn experience in one Taipei calendar month; later ones are collected for nothing (R34).
    static let dexXPPerMonth = 3
    /// 記一筆配息 experience paid at most this many times in one Taipei month (re-review N1), like the dex cards.
    static let dividendXPPerMonth = 3

    /// Experience at which `level` starts: front-loaded 100, 250, 450, 700, then 300 per level.
    static func xpToReach(level: Int) -> Int {
        switch level {
        case ...1: return 0
        case 2: return 100
        case 3: return 250
        case 4: return 450
        default: return level - 5 > (Int.max - 700) / 300 ? Int.max : 700 + (level - 5) * 300
        }
    }

    /// Starts at 1, no cap.
    static func level(xp: Int) -> Int {
        let x = max(0, xp)
        if x >= 700 { return 5 + (x - 700) / 300 }
        if x >= 450 { return 4 }
        if x >= 250 { return 3 }
        if x >= 100 { return 2 }
        return 1
    }

    static func progress(xp: Int) -> (into: Int, needed: Int) {
        let x = max(0, xp), level = level(xp: x)
        let start = xpToReach(level: level)
        return (x - start, level >= 5 ? 300 : xpToReach(level: level + 1) - start)
    }
}

extension GameState {
    /// Consecutive recorded months ending this month, or last month when this month's debit hasn't happened yet
    /// (a missing current month is not a break). Neither recorded -> 0.
    func streak(now: Date) -> Int {
        let this = YearMonth(now)
        var m = dcaMonths.contains(this) ? this : this.previous()
        var n = 0
        while dcaMonths.contains(m) { n += 1; m = m.previous() }
        return n
    }

    /// One monthly DCA per calendar month; a repeat in the same month earns nothing. The experience is earned
    /// `now`, the day the debit was typed in (the debit's own day when not given).
    mutating func recordDCA(on date: Date, now: Date? = nil) -> [XPEvent] {
        guard insertMonth(YearMonth(date)) else { return [] }
        award(.monthlyDCA, at: now ?? date)
        return [.monthlyDCA]
    }

    /// 把一個漏掉的月份標記為回補（企劃 2，規則見 `DCAStreak`）：那個月必須已經完全過去、而且遊戲層
    /// 沒有它自己的定投紀錄（有的話本來就算投入，不用補）。只記在 `dcaBackfills`，不給經驗；
    /// 回傳有沒有真的新增，重複標記或不符合條件時為 false。
    @discardableResult mutating func markBackfill(_ month: YearMonth, now: Date) -> Bool {
        guard month < YearMonth(now), !dcaMonths.contains(month) else { return false }
        return dcaBackfills.insert(month).inserted
    }

    /// Adds a DCA month without any reward and keeps `longestStreak` up to date; false when it was already there.
    @discardableResult mutating func insertMonth(_ month: YearMonth) -> Bool {
        guard dcaMonths.insert(month).inserted else { return false }
        // The run that contains this month (a backfilled month can join two runs).
        var run = 1
        var m = month.previous(); while dcaMonths.contains(m) { run += 1; m = m.previous() }
        m = month.next(); while dcaMonths.contains(m) { run += 1; m = m.next() }
        longestStreak = max(longestStreak, run)
        return true
    }

    /// One coin per XP point; coins only accumulate for now. The one place experience is added: the points also
    /// go into `xpByMonth` under the Taipei month of `date`, the moment they were earned.
    mutating func award(_ e: XPEvent, at date: Date = Date()) {
        let gain = GameRules.xp[e] ?? 0
        let credited = min(gain, Int.max - max(0, xp))
        xp = max(0, xp) + credited
        coins = min(max(coins, 0), Int.max - gain) + gain
        if credited > 0 {
            let key = YearMonth(date).key
            xpByMonth[key] = min(max(0, xpByMonth[key] ?? 0), Int.max - credited) + credited
        }
        lastAward = e
        count(e.counterKey)
    }

    /// The level to celebrate with LEVEL×UP, or nil: the current level once experience has crossed a whole level
    /// above the last one celebrated. Several levels crossed at once are celebrated together, as the highest.
    var levelUpDue: Int? {
        let level = GameRules.level(xp: xp)
        return level > celebratedLevel ? level : nil
    }

    /// Coins earned since the last LEVEL×UP was accepted.
    var coinsSinceCelebration: Int {
        guard coins > celebratedCoins else { return 0 }
        let (delta, overflow) = coins.subtractingReportingOverflow(celebratedCoins)
        return overflow ? Int.max : delta
    }

    /// Records that LEVEL×UP for `level` was accepted (the level never goes back down), with the coins and
    /// achievements it showed.
    mutating func celebrate(_ level: Int) {
        celebratedLevel = max(celebratedLevel, level)
        celebratedCoins = coins
        celebratedAchievements = Set(unlocked.keys)
    }
}
