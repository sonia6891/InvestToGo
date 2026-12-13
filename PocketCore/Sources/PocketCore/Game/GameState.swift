import Foundation

/// A calendar month in Taipei time; the unit the DCA streak counts in.
struct YearMonth: Codable, Hashable, Comparable {
    var year: Int
    var month: Int
    init(_ date: Date, calendar: Calendar = GameRules.taipei) {
        let c = calendar.dateComponents([.year, .month], from: date)
        year = c.year ?? 1970; month = c.month ?? 1
    }
    func next() -> YearMonth { month == 12 ? YearMonth(year: year + 1, month: 1) : YearMonth(year: year, month: month + 1) }
    func previous() -> YearMonth { month == 1 ? YearMonth(year: year - 1, month: 12) : YearMonth(year: year, month: month - 1) }
    /// "2026-11", the key used by `GameState.questsDone`.
    var key: String { String(format: "%04d-%02d", year, month) }
    /// Reads a `key` back; nil for anything else.
    init?(key: String) {
        let parts = key.split(separator: "-", omittingEmptySubsequences: false)
        guard parts.count == 2, parts[0].utf8.count == 4, parts[1].utf8.count == 2,
              key.utf8.allSatisfy({ $0 == UInt8(ascii: "-") || (UInt8(ascii: "0")...UInt8(ascii: "9")).contains($0) }),
              let year = Int(parts[0]), let month = Int(parts[1]), (1...12).contains(month) else { return nil }
        self.init(year: year, month: month)
    }
    static func < (a: YearMonth, b: YearMonth) -> Bool { (a.year, a.month) < (b.year, b.month) }
    init(year: Int, month: Int) { self.year = year; self.month = month }
}

/// Everything the game layer remembers; lives in `Portfolio.game` (nil in files written before it existed).
struct GameState: Codable, Equatable {
    var xp = 0
    var coins = 0
    var dcaMonths: Set<YearMonth> = []
    var longestStreak = 0
    /// 已標記回補的月份（企劃 2）：使用者自己說「那個月其實有投入、只是沒記到買入」的月份，見 `DCAStreak`。
    /// 只影響連勝顯示（會標示含回補次數），不給經驗、不進 `dcaMonths`，所以補不出等級與獎勵。
    var dcaBackfills: Set<YearMonth> = []
    /// Dex card id -> when it was collected.
    var collected: [String: Date] = [:]
    /// Achievement id -> when it was unlocked.
    var unlocked: [String: Date] = [:]
    /// "2026-11" -> ids of that month's finished quests.
    var questsDone: [String: Set<String>] = [:]
    /// The habit picked in onboarding; nil until then (callers use `habit ?? .dca`).
    var habit: Habit? = nil
    /// The nickname shown to a face-to-face opponent; lives on this phone, nil until chosen.
    var faceToFaceNickname: String? = nil
    /// Event counters for achievements whose data source has no record of its own (see `count(_:)`).
    var counts: [String: Int] = [:]
    /// The highest level whose LEVEL×UP has been shown (spec 5.12). Saved, so each level is celebrated once.
    var celebratedLevel = 1
    /// The experience event that came last; the LEVEL×UP screen names it as the reason.
    var lastAward: XPEvent? = nil
    /// Coins held when the last LEVEL×UP was accepted, less what the shop took since; the next one lists the coins
    /// earned since (`coins - celebratedCoins`). A purchase lowers both by its price (`buyCosmetic`), so spending never
    /// shrinks that list; this can therefore go below 0.
    var celebratedCoins = 0
    /// Achievements already shown, or held, at the last LEVEL×UP; the next one lists the others. Kept until 收下, so
    /// a celebration replayed after the app was closed still lists them.
    var celebratedAchievements: Set<String> = []
    /// Rewards already paid, by key (「dividend|00878|2026-11」, 「reconciled|2026-11」, 「feeCompared|2026-11-12」…),
    /// so deleting a record and adding it again, or repeating an action, earns nothing (ruling R34).
    var rewardKeys: Set<String> = []
    /// Experience earned in each Taipei month, "2026-11" -> points, from the day this was first recorded (`award`);
    /// months before that have no entry, so 怪獸月報 leaves the figure out rather than showing 0.
    var xpByMonth: [String: Int] = [:]
    /// The one-time migrations already run on this progress (`GameMigration.current`); 0 in saves made before them.
    var migration = 0
    /// When the migrations first ran on this phone: dividends paid before it are history typed in, and earn nothing.
    var migratedAt: Date? = nil
    /// Training points earned, ledger key -> points (contract §A.11). Kept apart from `rewardKeys` so that a check-in
    /// on a new phone does not make it look used (`isFresh`): signing in can still take the cloud's progress whole.
    var trainingLedger: [String: Int] = [:]
    /// Each card's training, by its code.
    var cardTraining: [String: CardTraining] = [:]
    /// Finished battles, newest first, at most `Battle.historyLimit`.
    var battleHistory: [BattleRecord] = []
    /// The series (`DexSeries.key`) won with, for 「四個系列都贏過」.
    var battleWonSeries: Set<String> = []
    /// The last daily question answered.
    var lastQuiz: QuizAnswer? = nil
    /// 金幣商店: the looks bought, item id -> what it cost and when (`Cosmetics`). Looks only: the battle rules never
    /// read this. What was spent is their prices added up (`coinsSpent`).
    var cosmetics: [String: CosmeticPurchase] = [:]
    /// The look worn in each slot, `CosmeticSlot.rawValue` -> item id; `Cosmetics.emptySlot` for a slot emptied on
    /// purpose, no key for one never chosen. Read it through `equipped(_:)`.
    var equippedCosmetics: [String: String] = [:]
    /// The highest `DexCardStage` whose reveal each card has shown, code -> raw value; no key for a card collected
    /// before stages existed (`DexStage.pendingReveal` takes its shadow as shown).
    var dexShown: [String: Int] = [:]
    /// The lobby's 試試 quest (`TryFeature`): each feature opened, raw value -> `YearMonth.key` of the month it was
    /// first opened. Unknown names (from a later build) are kept and ignored.
    var featuresTried: [String: String] = [:]

    mutating func count(_ key: CounterKey) { counts[key.rawValue, default: 0] += 1 }
    func counter(_ key: CounterKey) -> Int { counts[key.rawValue, default: 0] }

    /// Spec 5.3: a newbie is someone who has not started a DCA yet.
    var isNewbie: Bool { dcaMonths.isEmpty }

    /// Nothing has been earned yet: no experience, no 定期定額 month, no card collected, no reward paid. A phone that
    /// was just set up is like this, and only then may a backup's progress take this one's place.
    var isFresh: Bool { xp == 0 && dcaMonths.isEmpty && collected.isEmpty && rewardKeys.isEmpty }

    /// The progress to keep when a backup is imported, and whether the backup's was left out. A fresh game (or
    /// none) takes the backup's whole: level, streak, cards and the months 月報 and 年報 are made from. A game that
    /// already has progress stays exactly as it is. The two are never merged: adding one phone's experience to
    /// another's would be a way to earn it twice.
    static func afterImport(local: GameState?, incoming: GameState?) -> (game: GameState?, skipped: Bool) {
        guard let incoming else { return (local, false) }
        guard let local, !local.isFresh else { return (incoming.checkedForAdoption(), false) }
        // The same progress, or a backup with none: nothing was left out that is worth a word.
        return (local, incoming != local && !incoming.isFresh)
    }

    /// A backup's progress as it is taken over: the totals are never negative, and the experience by month never
    /// adds up to more than the experience there is (a file that says otherwise loses the months, not the total).
    func checkedForAdoption() -> GameState {
        var game = self
        game.xp = max(0, game.xp)
        game.coins = max(0, game.coins)
        let months = game.xpByMonth.values
        if months.contains(where: { $0 < 0 }) || months.reduce(0.0, { $0 + Double($1) }) > Double(game.xp) { game.xpByMonth = [:] }
        // Training as it can be used: no ledger entry worth nothing or less, levels 1...10, stat points that fit the
        // level (otherwise handed back to be spent again), a level-10 choice only at level 10.
        game.trainingLedger = game.trainingLedger.filter { $0.value > 0 }
        for code in Array(game.cardTraining.keys) {
            guard var card = game.cardTraining[code] else { continue }
            card.level = min(max(card.level, 1), Training.maxLevel)
            if !card.alloc.fits(level: card.level) { card.alloc = StatAllocation() }
            if card.level < Training.maxLevel { card.lv10 = nil }
            game.cardTraining[code] = card
        }
        if game.battleHistory.count > Battle.historyLimit {
            game.battleHistory.sort { $0.playedAt != $1.playedAt ? $0.playedAt > $1.playedAt : $0.id > $1.id }
            game.battleHistory = Array(game.battleHistory.prefix(Battle.historyLimit))
        }
        // The shop: no negative price, and a slot only wears a look that is owned.
        game.checkCosmetics()
        return game
    }
}

/// Every field falls back to its default so progress saved by an older build never fails to decode
/// when a field is added. (In an extension to keep the memberwise `GameState()`; encode stays synthesized.)
extension GameState {
    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        xp = try c.decodeIfPresent(Int.self, forKey: .xp) ?? 0
        coins = try c.decodeIfPresent(Int.self, forKey: .coins) ?? 0
        dcaMonths = try c.decodeIfPresent(Set<YearMonth>.self, forKey: .dcaMonths) ?? []
        longestStreak = try c.decodeIfPresent(Int.self, forKey: .longestStreak) ?? 0
        dcaBackfills = try c.decodeIfPresent(Set<YearMonth>.self, forKey: .dcaBackfills) ?? []
        collected = try c.decodeIfPresent([String: Date].self, forKey: .collected) ?? [:]
        unlocked = try c.decodeIfPresent([String: Date].self, forKey: .unlocked) ?? [:]
        questsDone = try c.decodeIfPresent([String: Set<String>].self, forKey: .questsDone) ?? [:]
        habit = try c.decodeIfPresent(Habit.self, forKey: .habit)
        faceToFaceNickname = try c.decodeIfPresent(String.self, forKey: .faceToFaceNickname)
        counts = try c.decodeIfPresent([String: Int].self, forKey: .counts) ?? [:]
        // Progress saved before celebrations were recorded: the levels already held are not new.
        celebratedLevel = try c.decodeIfPresent(Int.self, forKey: .celebratedLevel) ?? GameRules.level(xp: xp)
        // An event a later build added reads as unknown rather than failing the whole file.
        lastAward = (try? c.decodeIfPresent(XPEvent.self, forKey: .lastAward)) ?? nil
        celebratedCoins = try c.decodeIfPresent(Int.self, forKey: .celebratedCoins) ?? coins
        celebratedAchievements = try c.decodeIfPresent(Set<String>.self, forKey: .celebratedAchievements) ?? Set(unlocked.keys)
        rewardKeys = try c.decodeIfPresent(Set<String>.self, forKey: .rewardKeys) ?? []
        xpByMonth = try c.decodeIfPresent([String: Int].self, forKey: .xpByMonth) ?? [:]
        migration = try c.decodeIfPresent(Int.self, forKey: .migration) ?? 0
        migratedAt = try c.decodeIfPresent(Date.self, forKey: .migratedAt)
        trainingLedger = try c.decodeIfPresent([String: Int].self, forKey: .trainingLedger) ?? [:]
        cardTraining = try c.decodeIfPresent([String: CardTraining].self, forKey: .cardTraining) ?? [:]
        // One battle that can not be read should not make the whole progress unreadable.
        battleHistory = (try? c.decodeIfPresent([BattleRecord].self, forKey: .battleHistory)) ?? []
        battleWonSeries = try c.decodeIfPresent(Set<String>.self, forKey: .battleWonSeries) ?? []
        lastQuiz = (try? c.decodeIfPresent(QuizAnswer.self, forKey: .lastQuiz)) ?? nil
        // Saves from before the shop own nothing and wear the default looks; the coins they hold stay as they are.
        cosmetics = (try? c.decodeIfPresent([String: CosmeticPurchase].self, forKey: .cosmetics)) ?? [:]
        equippedCosmetics = (try? c.decodeIfPresent([String: String].self, forKey: .equippedCosmetics)) ?? [:]
        dexShown = (try? c.decodeIfPresent([String: Int].self, forKey: .dexShown)) ?? [:]
        featuresTried = (try? c.decodeIfPresent([String: String].self, forKey: .featuresTried)) ?? [:]
    }
}
