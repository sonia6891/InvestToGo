import Foundation

/// How far a collected dex card has grown (使用者 2026-12-09, design/dex-check/stages.png). Opening a fund's page puts
/// its card in the book as a shadow; holding the fund lights it; holding it for `DexStage.foilDays` makes it a foil
/// card. The fund's facts are never hidden: only the card's picture and character name wait to be lit.
enum DexCardStage: Int, Comparable, CaseIterable {
    /// In the book, never held: a dark outline and 「？？？」.
    case shadow = 1
    /// Held now, or bought at some time (a buy or a broker import on record): the card in colour.
    case lit = 2
    /// Held continuously for `DexStage.foilDays` or more: the gold rim that shines.
    case foil = 3

    static func < (a: DexCardStage, b: DexCardStage) -> Bool { a.rawValue < b.rawValue }
}

enum DexStage {
    /// Days a fund must be held for its card to become a foil card.
    static let foilDays = 90

    /// The card's stage for this player, or nil while it is not in the book (`collected`). A card is lit by holding
    /// the fund or by a buy on record, so selling later never darkens it again; a foil card needs a holding that is
    /// still there and was bought `foilDays` or more ago.
    static func stage(_ code: String, collected: [String: Date], portfolio: Portfolio, now: Date) -> DexCardStage? {
        guard collected[code] != nil else { return nil }
        if let since = heldSince(code, portfolio: portfolio),
           let cutoff = GameRules.taipei.date(byAdding: .day, value: -foilDays, to: now), since <= cutoff {
            return .foil
        }
        return everHeld(code, portfolio: portfolio) ? .lit : .shadow
    }

    /// The fund is held now, or a buy or broker import of it is on record.
    static func everHeld(_ code: String, portfolio: Portfolio) -> Bool {
        portfolio.holdings.contains { $0.symbol == code }
            || (portfolio.trades ?? []).contains { $0.symbol == code && ($0.action == .buy || $0.action == .brokerImport) }
    }

    /// When the current holding of `code` began: the earliest purchase date of its holdings, else the earliest buy or
    /// import on record. Nil when it is not held, or when neither date is known.
    static func heldSince(_ code: String, portfolio: Portfolio) -> Date? {
        let holdings = portfolio.holdings.filter { $0.symbol == code }
        guard !holdings.isEmpty else { return nil }
        if let bought = holdings.compactMap(\.purchaseDate).min() { return bought }
        return (portfolio.trades ?? [])
            .filter { $0.symbol == code && ($0.action == .buy || $0.action == .brokerImport) }
            .map(\.date).min()
    }

    /// The stage whose reveal has not been shown yet, or nil. A card collected before stages existed counts its
    /// shadow as shown, so only lighting it and turning it foil play again.
    static func pendingReveal(_ code: String, stage: DexCardStage?, shown: [String: Int]) -> DexCardStage? {
        guard let stage else { return nil }
        let seen = shown[code] ?? DexCardStage.shadow.rawValue
        return stage.rawValue > seen ? stage : nil
    }
}
