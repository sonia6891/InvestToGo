import Foundation

// 金幣商店 (使用者 2026-12-06): coins buy looks and nothing else — card frames, card backs and lobby decorations.
// Nothing here is read by the battle rules (`Battle`, `BattleMoves`, `Training`), so a look never makes a card
// stronger, and nothing turns coins back into money or training points. Coins already held are kept as they are.
//
// Pricing, against how coins come in today (`GameState.award`: one coin per experience point; a battle win +10, five
// paid wins a day): a steady saver who logs the monthly DCA and the month's quests earns about 200–300 coins a month,
// so the cheapest look is about a month of habits and the dearest about half a year.

/// Where a look is worn. The raw value is the key of `GameState.equippedCosmetics` and travels in saves and syncs:
/// never rename one.
enum CosmeticSlot: String, CaseIterable, Codable, Hashable {
    case cardFrame, cardBack, lobbyDecor

    var title: String {
        switch self {
        case .cardFrame: return "卡框"
        case .cardBack: return "卡背"
        case .lobbyDecor: return "大廳裝飾"
        }
    }
}

/// One look the shop sells. `id` is saved in progress and synced between phones, so it never changes once shipped;
/// the app draws each look from its id (App/Shop/CosmeticRendering.swift), in the current skin's own colours.
struct CosmeticItem: Equatable, Hashable, Identifiable {
    let id: String
    let slot: CosmeticSlot
    let name: String
    /// One short line under the name.
    let summary: String
    /// In coins.
    let price: Int
}

/// A look that was bought: what it cost then and when. Kept per item, so a merge of two phones can tell an item
/// bought on both from two different items (`GameState.mergeCoins`).
struct CosmeticPurchase: Codable, Equatable {
    var price: Int
    var at: Date
}

/// A purchase from a damaged or partial file reads as free and as bought at the reference date, rather than failing
/// the whole progress (in an extension, so the memberwise initializer stays).
extension CosmeticPurchase {
    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        price = max(0, (try? c.decodeIfPresent(Int.self, forKey: .price)) ?? 0)
        at = (try? c.decodeIfPresent(Date.self, forKey: .at)) ?? Date(timeIntervalSinceReferenceDate: 0)
    }
}

enum Cosmetics {
    /// The catalogue, by slot and then by price. Six frames, four backs, four decorations; 300 to 1,500 coins.
    static let all: [CosmeticItem] = [
        CosmeticItem(id: "frame.dots", slot: .cardFrame, name: "點點框", summary: "一圈小圓點，簡單又可愛。", price: 300),
        CosmeticItem(id: "frame.double", slot: .cardFrame, name: "雙線框", summary: "內外兩條細線，像精裝書的封面。", price: 400),
        CosmeticItem(id: "frame.ribbon", slot: .cardFrame, name: "緞帶框", summary: "斜紋緞帶繞卡片一圈。", price: 500),
        CosmeticItem(id: "frame.checker", slot: .cardFrame, name: "格紋框", summary: "一格一格的棋盤邊。", price: 700),
        CosmeticItem(id: "frame.vine", slot: .cardFrame, name: "藤蔓框", summary: "細細的藤蔓繞一圈，長出小葉子。", price: 900),
        CosmeticItem(id: "frame.aurora", slot: .cardFrame, name: "極光框", summary: "顏色會慢慢流動的光邊。", price: 1500),
        CosmeticItem(id: "back.plaid", slot: .cardBack, name: "格紋卡背", summary: "交錯的格紋布。", price: 400),
        CosmeticItem(id: "back.starry", slot: .cardBack, name: "星空卡背", summary: "滿天的小星星。", price: 600),
        CosmeticItem(id: "back.rings", slot: .cardBack, name: "漣漪卡背", summary: "一圈一圈往外擴散。", price: 800),
        CosmeticItem(id: "back.sunburst", slot: .cardBack, name: "放射卡背", summary: "從中間放射出去的光芒。", price: 1100),
        CosmeticItem(id: "decor.bunting", slot: .lobbyDecor, name: "彩旗串", summary: "台子上方掛起一串小旗子。", price: 500),
        CosmeticItem(id: "decor.meadow", slot: .lobbyDecor, name: "小花園", summary: "台子後面冒出小花小草。", price: 700),
        CosmeticItem(id: "decor.rainbow", slot: .lobbyDecor, name: "彩虹", summary: "存股獸背後一道淡淡的彩虹。", price: 1000),
        CosmeticItem(id: "decor.meteors", slot: .lobbyDecor, name: "流星雨", summary: "偶爾有流星劃過天空。", price: 1300),
    ]

    /// The catalogue's item with this id; nil for an id this build does not sell (one a newer build added).
    static func item(_ id: String) -> CosmeticItem? { all.first { $0.id == id } }

    /// One slot's items, cheapest first.
    static func items(in slot: CosmeticSlot) -> [CosmeticItem] {
        all.filter { $0.slot == slot }.sorted { $0.price != $1.price ? $0.price < $1.price : $0.id < $1.id }
    }

    /// What `GameState.equippedCosmetics` holds for a slot emptied on purpose: the default look. Kept (rather than the
    /// key removed) so a merge with another phone keeps this phone's choice of none.
    static let emptySlot = ""
}

/// Why a shop action did not happen. Returned rather than thrown, like `TrainingError`: `PortfolioStore.updateGame`'s
/// closure can not throw.
enum CosmeticError: Error, Equatable {
    case unknown, owned, notOwned, notEnoughCoins(need: Int, have: Int)

    var message: String {
        switch self {
        case .unknown: return "找不到這個造型，更新 App 後再試試。"
        case .owned: return "已經買過了，直接換上就好。"
        case .notOwned: return "還沒有這個造型，買下來才能換上。"
        case let .notEnoughCoins(need, have): return "金幣不夠：要 \(need) 枚，現在有 \(have) 枚。"
        }
    }
}

extension GameState {
    /// Every coin spent in the shop: the prices of the looks owned. Derived, so it can never disagree with them.
    var coinsSpent: Int { Training.saturatingSum(cosmetics.values.map { max(0, $0.price) }) }

    /// Every coin earned: what is held plus what was spent. Spending moves coins from one to the other and never
    /// changes this, so it is what a merge compares (as it compares experience).
    var coinsEarned: Int { Training.saturatingSum([coins, coinsSpent]) }

    func owns(_ id: String) -> Bool { cosmetics[id] != nil }

    /// The look worn in a slot: a catalogue item of that slot that is owned; nil for the default look (nothing worn,
    /// emptied on purpose, or an id this build does not know).
    func equipped(_ slot: CosmeticSlot) -> CosmeticItem? {
        guard let id = equippedCosmetics[slot.rawValue], let item = Cosmetics.item(id), item.slot == slot, owns(id) else { return nil }
        return item
    }

    /// Buys a look for its price. The coins earned since the last LEVEL×UP (`coinsSinceCelebration`, which is
    /// `coins - celebratedCoins`) stay what they were: `celebratedCoins` goes down with the balance, so LEVEL×UP keeps
    /// listing the coins earned, never the balance after shopping. It is not worn yet (`equipCosmetic`).
    @discardableResult mutating func buyCosmetic(_ id: String, now: Date = Date()) -> CosmeticError? {
        guard let item = Cosmetics.item(id) else { return .unknown }
        guard !owns(id) else { return .owned }
        let have = max(0, coins)
        guard have >= item.price else { return .notEnoughCoins(need: item.price, have: have) }
        coins -= item.price
        // Saturating: a damaged save's extreme figure must not trap here.
        let (lowered, overflow) = celebratedCoins.subtractingReportingOverflow(item.price)
        celebratedCoins = overflow ? Int.min : lowered
        cosmetics[id] = CosmeticPurchase(price: item.price, at: now)
        return nil
    }

    /// Wears an owned look in its slot, in place of whatever was there.
    @discardableResult mutating func equipCosmetic(_ id: String) -> CosmeticError? {
        guard let item = Cosmetics.item(id) else { return .unknown }
        guard owns(id) else { return .notOwned }
        equippedCosmetics[item.slot.rawValue] = id
        return nil
    }

    /// Back to the default look in this slot. The look stays owned and can be worn again for free.
    mutating func unequipCosmetic(_ slot: CosmeticSlot) {
        equippedCosmetics[slot.rawValue] = Cosmetics.emptySlot
    }

    /// The shop's part of putting two phones' progress together (`SyncMerge.game`). The rule:
    /// - coins earned (`coinsEarned`, the balance plus what was spent) take the larger of the two, as experience does:
    ///   both phones count the same rewards, so adding them would pay a reward twice;
    /// - purchases are a union by item id; an item bought on both phones counts once, as the earlier purchase;
    /// - the balance is what was earned less what the union cost. So a purchase on either phone stays paid (taking the
    ///   larger balance would hand back what one phone spent), and one item is never paid for twice;
    /// - if both phones spent the same coins before they met (two different items, each phone offline), both items
    ///   are kept and the balance stops at 0 rather than going below it;
    /// - the coins LEVEL×UP lists (`coins - celebratedCoins`) are the coins earned since the later celebration on either
    ///   phone, never fewer than 0;
    /// - the look worn in each slot is this phone's (`a`) choice, including a slot emptied on purpose; the other
    ///   phone's fills a slot this one never chose.
    mutating func mergeCoins(_ a: GameState, _ b: GameState) {
        let earned = max(a.coinsEarned, b.coinsEarned)
        // Each phone's celebration in the same terms as `earned`: buying moves `coins` and `celebratedCoins` together.
        let celebrated = min(max(Training.saturatingSum([a.celebratedCoins, a.coinsSpent]),
                                 Training.saturatingSum([b.celebratedCoins, b.coinsSpent])), earned)
        cosmetics = a.cosmetics.merging(b.cosmetics) { mine, theirs in theirs.at < mine.at ? theirs : mine }
        let spent = coinsSpent
        coins = earned > spent ? earned - spent : 0
        let (since, overflow) = earned.subtractingReportingOverflow(celebrated)
        celebratedCoins = coins - (overflow ? Int.max : max(0, since))
        equippedCosmetics = a.equippedCosmetics.merging(b.equippedCosmetics) { mine, _ in mine }
    }

    /// The shop's part of `checkedForAdoption`: no negative price, and a slot only wears what is owned (an empty slot
    /// stays empty). Ids this build does not know are kept: a newer build on another phone may still draw them.
    mutating func checkCosmetics() {
        for id in Array(cosmetics.keys) where (cosmetics[id]?.price ?? 0) < 0 { cosmetics[id]?.price = 0 }
        let owned = Set(cosmetics.keys)
        equippedCosmetics = equippedCosmetics.filter { $0.value == Cosmetics.emptySlot || owned.contains($0.value) }
    }
}
