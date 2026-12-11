import Foundation

/// What the lobby last showed: experience, coins and this month's ticked quests. Saved, so the next visit can
/// replay only what grew since.
struct LobbySnapshot: Codable, Equatable {
    var xp: Int
    var coins: Int
    /// `YearMonth.key` of the month `quests` belong to.
    var month: String
    var quests: Set<String>
    /// `GameState.trainingEarned`. Nil in snapshots saved before training existed: that visit replays no points.
    var training: Int? = nil

    /// The lobby's quests that are done this Taipei month, by the same list the quest card shows. A DCA whose buy was
    /// deleted does not count (`records`).
    static func of(_ game: GameState, records: Portfolio, now: Date) -> LobbySnapshot {
        let month = YearMonth(now)
        let done = Quests.forMonth(month, habit: game.habit ?? .dca, isNewbie: game.isNewbie)
            .filter { game.isDone($0, in: month, records: records) }
            .map(\.id)
        return LobbySnapshot(xp: game.xp, coins: game.coins, month: month.key, quests: Set(done), training: game.trainingEarned)
    }
}

/// The difference between what the lobby showed last time and what is true now.
struct LobbyReplay: Equatable {
    var newQuests: [String]
    var coinsFrom: Int
    var coinsTo: Int
    var xpFrom: Int
    var xpTo: Int
    var levelFrom: Int
    var levelTo: Int
    /// Training points earned (`GameState.trainingEarned`) then and now; 0 and 0 when there is nothing to replay.
    var trainingFrom = 0
    var trainingTo = 0
    var crossesLevel: Bool { levelTo > levelFrom }
    var trainingGained: Int { max(0, trainingTo - trainingFrom) }

    /// nil when there is nothing to replay: nothing shown before, numbers that went down (an older backup was
    /// restored), or nothing that grew. Quest ticks are only compared inside the same month.
    static func between(shown: LobbySnapshot?, now: LobbySnapshot, questOrder: [String] = []) -> LobbyReplay? {
        guard let shown, now.xp >= shown.xp, now.coins >= shown.coins else { return nil }
        // A snapshot from before training existed has no count: start from today's, so nothing is replayed.
        let trainingFrom = shown.training ?? now.training ?? 0
        let trainingTo = now.training ?? trainingFrom
        // Fewer points than shown: an older backup was restored, like experience or coins going down.
        guard trainingTo >= trainingFrom else { return nil }
        var fresh: [String] = []
        if shown.month == now.month {
            let added = now.quests.subtracting(shown.quests)
            fresh = questOrder.filter(added.contains) + added.subtracting(questOrder).sorted()
        }
        guard now.xp > shown.xp || now.coins > shown.coins || !fresh.isEmpty || trainingTo > trainingFrom else { return nil }
        return LobbyReplay(newQuests: fresh, coinsFrom: shown.coins, coinsTo: now.coins, xpFrom: shown.xp, xpTo: now.xp,
                           levelFrom: GameRules.level(xp: shown.xp), levelTo: GameRules.level(xp: now.xp),
                           trainingFrom: trainingFrom, trainingTo: trainingTo)
    }
}

extension LobbyReplay {
    /// What the lobby plays on arriving: the difference since `shown`, plus a LEVEL×UP still due from an earlier visit
    /// (its replay was tapped away, or the app closed over it): the bar fills to full again first. Not on a first
    /// launch or after a restore (nothing `shown`): a level reached by the new experience curve is celebrated without
    /// a fill. nil: nothing to play (a due LEVEL×UP, if any, is celebrated at once).
    static func arrival(shown: LobbySnapshot?, now: LobbySnapshot, questOrder: [String], levelUpDue: Int?, celebratedLevel: Int) -> LobbyReplay? {
        var replay = between(shown: shown, now: now, questOrder: questOrder)
        guard shown != nil, levelUpDue != nil else { return replay }
        if var grown = replay {
            grown.levelFrom = min(grown.levelFrom, celebratedLevel)
            replay = grown
        } else {
            replay = LobbyReplay(newQuests: [], coinsFrom: now.coins, coinsTo: now.coins, xpFrom: now.xp, xpTo: now.xp,
                                 levelFrom: celebratedLevel, levelTo: GameRules.level(xp: now.xp))
        }
        return replay
    }
}
