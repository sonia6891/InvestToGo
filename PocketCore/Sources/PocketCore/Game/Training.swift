import Foundation

// Card training (card-battle design 4.3, contract §A.10–A.12). Training points are earned by the habits the app is
// about (checking in, the daily question, a monthly 定期定額, records kept) and never by an amount of money, so a
// bigger investment never makes a stronger card. Points are spent on any collected card, held or not.

/// One card's training. JSON keys level, alloc, lv10, respecMonth.
struct CardTraining: Codable, Equatable {
    var level = 1
    var alloc = StatAllocation()
    var lv10: Lv10Choice? = nil
    /// The Taipei month (`YearMonth.key`) of the last time the stat points were handed back; once a month per card.
    var respecMonth: String? = nil
}

/// Every field falls back to its default, and a level from a damaged file is kept to 1…10 (in an extension so the
/// memberwise initializer stays).
extension CardTraining {
    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        let level = try c.decodeIfPresent(Int.self, forKey: .level) ?? 1
        self.level = min(max(level, 1), Training.maxLevel)
        alloc = try c.decodeIfPresent(StatAllocation.self, forKey: .alloc) ?? StatAllocation()
        // A choice a later build added reads as none rather than failing the whole progress.
        lv10 = (try? c.decodeIfPresent(Lv10Choice.self, forKey: .lv10)) ?? nil
        respecMonth = try c.decodeIfPresent(String.self, forKey: .respecMonth)
    }
}

enum Training {
    static let maxLevel = 10
    /// From this level every move works in its stronger form.
    static let enhanceLevel = 5

    /// Points to go from `level` to `level + 1`: 5 × level (1→2 costs 5, 9→10 costs 45).
    static func cost(level: Int) -> Int { 5 * level }

    /// Points spent to train a card from level 1 to `level` (kept to 1…10): 5 × L × (L − 1) / 2, 225 for level 10.
    static func totalCost(toReach level: Int) -> Int {
        let l = min(max(level, 1), maxLevel)
        return 5 * l * (l - 1) / 2
    }

    /// The ISO week in Taipei time: 「2026-W49」.
    static func weekKey(_ date: Date) -> String {
        let c = GameRules.taipeiWeeks.dateComponents([.yearForWeekOfYear, .weekOfYear], from: date)
        return String(format: "%04d-W%02d", c.yearForWeekOfYear ?? 1970, c.weekOfYear ?? 1)
    }

    /// A ledger key: 「train|<source>|<period>」, then 「|<extra>」 when there is one.
    static func key(_ source: Source, _ period: String, _ extra: String? = nil) -> String {
        var key = "train|\(source.rawValue)|\(period)"
        if let extra { key += "|\(extra)" }
        return key
    }

    /// Where a ledger key's points came from; nil for 「train|demo」 and any key this build does not know.
    static func source(ofKey key: String) -> Source? {
        let parts = key.split(separator: "|", omittingEmptySubsequences: false)
        guard parts.count >= 3, parts[0] == "train" else { return nil }
        return Source(rawValue: String(parts[1]))
    }

    /// The lobby's daily card has seven dots: 0 for no streak, otherwise (streak − 1) % 7 + 1, so day 7 fills them
    /// and day 8 starts a new row of one.
    static func streakDots(_ streak: Int) -> Int {
        streak <= 0 ? 0 : (streak - 1) % 7 + 1
    }

    /// The sum of `values`, held at `Int.max` / `Int.min` instead of trapping: the numbers come from saved files, and
    /// a damaged one should read as "a lot" rather than crash the app.
    static func saturatingSum<S: Sequence>(_ values: S) -> Int where S.Element == Int {
        var total = 0
        for value in values {
            let (sum, overflow) = total.addingReportingOverflow(value)
            if overflow { return value > 0 ? Int.max : Int.min }
            total = sum
        }
        return total
    }

    /// Where training points come from (§A.11). None of them reads an amount of money.
    enum Source: String, CaseIterable {
        case checkin, quiz, battle, streak7, newcard, dca, quest, dividend, reconcile

        var points: Int {
            switch self {
            case .checkin: return 1
            case .quiz: return 1
            case .battle: return 1
            case .streak7: return 5
            case .newcard: return 2
            case .dca: return 10
            case .quest: return 3
            case .dividend: return 3
            case .reconcile: return 3
            }
        }

        var label: String {
            switch self {
            case .checkin: return "每日簽到"
            case .quiz: return "每日一題"
            case .battle: return "對戰"
            case .streak7: return "連續簽到 7 天"
            case .newcard: return "這週收集新卡"
            case .dca: return "當月定期定額"
            case .quest: return "完成每月任務"
            case .dividend: return "記錄配息"
            case .reconcile: return "對帳"
            }
        }

        var cadence: String {
            switch self {
            case .checkin, .quiz, .battle: return "每天"
            case .streak7, .newcard: return "每週"
            case .dca, .quest, .dividend, .reconcile: return "每月"
            }
        }
    }
}

extension GameRules {
    /// The ISO week calendar: weeks start on Monday and the first week has at least 4 days, in Taipei time. Built by
    /// hand rather than `Calendar(identifier: .iso8601)`, which does not behave the same everywhere (Linux).
    static let taipeiWeeks: Calendar = {
        var c = Calendar(identifier: .gregorian)
        c.timeZone = TimeZone(identifier: "Asia/Taipei") ?? .current
        c.firstWeekday = 2
        c.minimumDaysInFirstWeek = 4
        return c
    }()
}

/// Why a training action did not happen. Returned rather than thrown: `PortfolioStore.updateGame`'s closure can not
/// throw.
enum TrainingError: Error, Equatable {
    case notCollected, maxLevel, notEnoughPoints(need: Int, have: Int), noFreePoint, respecUsed, notLevel10, lv10Chosen

    var message: String {
        switch self {
        case .notCollected: return "這張卡還沒收集，先在圖鑑收集它。"
        case .maxLevel: return "已經練到最高的 10 級了。"
        case let .notEnoughPoints(need, have): return "訓練點不夠：要 \(need) 點，現在有 \(have) 點。"
        case .noFreePoint: return "沒有可以分配的素質點了，升一級就多 1 點。"
        case .respecUsed: return "這張卡這個月已經重新分配過了，下個月可以再用。"
        case .notLevel10: return "練到 10 級才能選。"
        case .lv10Chosen: return "已經選好了；重新分配素質時可以重選。"
        }
    }
}

extension GameState {
    /// Every training point earned: the ledger's values added up.
    var trainingEarned: Int { Training.saturatingSum(trainingLedger.values) }

    /// Points spent: what each card's level cost to reach.
    var trainingSpent: Int { Training.saturatingSum(cardTraining.values.map { Training.totalCost(toReach: $0.level) }) }

    /// Points left to spend, never below 0.
    var trainingBalance: Int {
        let earned = trainingEarned, spent = trainingSpent
        return earned > spent ? earned - spent : 0
    }

    /// The card's training; a card never trained is level 1 with no points handed out.
    func training(_ code: String) -> CardTraining { cardTraining[code] ?? CardTraining() }

    /// Stat points the card has earned (one a level above 1) and not handed out yet.
    func freePoints(_ code: String) -> Int {
        let t = usableTraining(code)
        return max(0, t.level - 1 - t.alloc.total)
    }

    /// The stat points can be handed back once a Taipei month per card.
    func canRespec(code: String, now: Date) -> Bool { training(code).respecMonth != YearMonth(now).key }

    /// Records `points` (when more than 0) the first time `key` is seen and returns them; a key already there earns 0.
    /// Keys are never removed, so deleting a record and adding it again earns nothing a second time.
    @discardableResult mutating func earnTraining(_ key: String, _ points: Int) -> Int {
        guard points > 0, trainingLedger[key] == nil else { return 0 }
        trainingLedger[key] = points
        return points
    }

    /// One level up, for `Training.cost(level:)` points. Any collected card can be trained, held or not; a card
    /// not collected yet can not.
    @discardableResult mutating func levelUp(code: String) -> TrainingError? {
        guard collected[code] != nil else { return .notCollected }
        var t = usableTraining(code)
        guard t.level < Training.maxLevel else { return .maxLevel }
        let need = Training.cost(level: t.level), have = trainingBalance
        guard have >= need else { return .notEnoughPoints(need: need, have: have) }
        t.level += 1
        cardTraining[code] = t
        return nil
    }

    /// Hands one free stat point to `stat`.
    @discardableResult mutating func allocate(code: String, stat: BattleStat) -> TrainingError? {
        guard freePoints(code) > 0 else { return .noFreePoint }
        var t = usableTraining(code)
        t.alloc[stat] += 1
        cardTraining[code] = t
        return nil
    }

    /// Hands every stat point back and clears the level-10 choice, once a Taipei month per card. The level stays and
    /// no training point comes back.
    @discardableResult mutating func respec(code: String, now: Date) -> TrainingError? {
        guard canRespec(code: code, now: now) else { return .respecUsed }
        var t = usableTraining(code)
        t.alloc = StatAllocation()
        t.lv10 = nil
        t.respecMonth = YearMonth(now).key
        cardTraining[code] = t
        return nil
    }

    /// The level-10 milestone: a second move or the stronger type bonus, chosen once (a respec clears it).
    @discardableResult mutating func chooseLv10(code: String, choice: Lv10Choice) -> TrainingError? {
        var t = usableTraining(code)
        guard t.level == Training.maxLevel else { return .notLevel10 }
        guard t.lv10 == nil else { return .lv10Chosen }
        t.lv10 = choice
        cardTraining[code] = t
        return nil
    }

    /// The card as it goes into a deck, always valid: the level kept to 1…10, stat points that do not fit the level
    /// dropped, no level-10 choice below level 10. Only the code, the series and the training go in: no fund data.
    func deckCard(code: String, order: Int, series: DexSeries) -> DeckCard {
        let t = usableTraining(code)
        return DeckCard(code: code, order: order, series: series, level: t.level, alloc: t.alloc, lv10: t.lv10)
    }

    /// The card's training as the rules use it, whatever a saved file says (the same clean-up `checkedForAdoption`
    /// makes): level 1…10, stat points that fit the level, a level-10 choice only at level 10.
    private func usableTraining(_ code: String) -> CardTraining {
        var t = training(code)
        t.level = min(max(t.level, 1), Training.maxLevel)
        if !t.alloc.fits(level: t.level) { t.alloc = StatAllocation() }
        if t.level < Training.maxLevel { t.lv10 = nil }
        return t
    }
}

/// The daily check-in (§A.12): opening the app is enough.
extension GameState {
    /// Checked in on that Taipei day (「2026-12-06」).
    func checkedIn(on day: String) -> Bool { trainingLedger[Training.key(.checkin, day)] != nil }

    /// Days checked in one after another, counted back from today; when today has no check-in yet it counts from
    /// yesterday (not checked in yet is not a break). None → 0.
    func checkInStreak(now: Date) -> Int {
        let calendar = GameRules.taipei
        var date = calendar.startOfDay(for: now)
        if !checkedIn(on: Self.day(date)) {
            guard let yesterday = calendar.date(byAdding: .day, value: -1, to: date) else { return 0 }
            date = yesterday
        }
        var streak = 0
        // Bounded, so a ledger made of every day there is can not keep this looping.
        for _ in 0..<10_000 {
            guard checkedIn(on: Self.day(date)) else { break }
            streak += 1
            guard let previous = calendar.date(byAdding: .day, value: -1, to: date) else { break }
            date = previous
        }
        return streak
    }

    /// Today's check-in: 1 point, and 5 more when the streak it makes is a multiple of 7. Returns the points it
    /// earned; a second check-in the same day earns 0 and changes nothing.
    @discardableResult mutating func checkIn(now: Date) -> Int {
        let today = Self.day(now)
        guard !checkedIn(on: today) else { return 0 }
        var earned = earnTraining(Training.key(.checkin, today), Training.Source.checkin.points)
        let streak = checkInStreak(now: now)
        if streak > 0, streak % 7 == 0 {
            earned += earnTraining(Training.key(.streak7, today), Training.Source.streak7.points)
        }
        return earned
    }
}
