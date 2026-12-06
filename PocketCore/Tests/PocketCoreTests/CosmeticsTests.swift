import XCTest
@testable import PocketCore

/// 金幣商店 (使用者 2026-12-06): the catalogue, buying, wearing, and what spending leaves alone.
final class CosmeticsTests: XCTestCase {
    private let day = Date(timeIntervalSince1970: 1_796_000_000)

    /// Progress with `coins` coins, all of them listed by the last LEVEL×UP already.
    private func saver(_ coins: Int) -> GameState {
        var g = GameState()
        g.xp = coins; g.coins = coins; g.celebratedCoins = coins
        return g
    }

    private func prefix(_ slot: CosmeticSlot) -> String {
        switch slot {
        case .cardFrame: return "frame."
        case .cardBack: return "back."
        case .lobbyDecor: return "decor."
        }
    }

    // MARK: Catalogue

    func testCatalogueHasSixFramesFourBacksAndFourDecorations() {
        XCTAssertEqual(Cosmetics.items(in: .cardFrame).count, 6)
        XCTAssertEqual(Cosmetics.items(in: .cardBack).count, 4)
        XCTAssertEqual(Cosmetics.items(in: .lobbyDecor).count, 4)
        XCTAssertEqual(Cosmetics.all.count, 14)
        XCTAssertEqual(Set(Cosmetics.all.map(\.id)).count, Cosmetics.all.count, "ids are unique")
        XCTAssertEqual(Cosmetics.all.map(\.price).min(), 300)
        XCTAssertEqual(Cosmetics.all.map(\.price).max(), 1500)
        for item in Cosmetics.all {
            XCTAssertTrue((300...1500).contains(item.price), item.id)
            XCTAssertTrue(item.id.hasPrefix(prefix(item.slot)), item.id)
            XCTAssertEqual(Cosmetics.item(item.id), item)
            XCTAssertFalse(item.name.isEmpty, item.id)
            XCTAssertFalse(item.summary.isEmpty, item.id)
            XCTAssertFalse(item.summary.contains("\n"), "one line: \(item.id)")
            // Looks only: no word of strength, and nothing that ranks one look (or a fund) above another.
            for word in ["推薦", "建議", "最好", "必買", "變強", "攻擊", "防禦", "速度", "訓練點"] {
                XCTAssertFalse(item.name.contains(word) || item.summary.contains(word), "\(item.id): \(word)")
            }
        }
        for slot in CosmeticSlot.allCases {
            let prices = Cosmetics.items(in: slot).map(\.price)
            XCTAssertEqual(prices, prices.sorted(), "cheapest first")
            XCTAssertTrue(Cosmetics.items(in: slot).allSatisfy { $0.slot == slot })
        }
        XCTAssertNil(Cosmetics.item("frame.gold"), "an id this build does not sell")
    }

    /// The ids and slot keys travel in saves and syncs: renaming one would lose what was bought.
    func testIdsAndSlotKeysNeverChange() {
        XCTAssertEqual(Cosmetics.all.map(\.id), [
            "frame.dots", "frame.double", "frame.ribbon", "frame.checker", "frame.vine", "frame.aurora",
            "back.plaid", "back.starry", "back.rings", "back.sunburst",
            "decor.bunting", "decor.meadow", "decor.rainbow", "decor.meteors",
        ])
        XCTAssertEqual(CosmeticSlot.allCases.map(\.rawValue), ["cardFrame", "cardBack", "lobbyDecor"])
        XCTAssertEqual(CosmeticSlot.allCases.map(\.title), ["卡框", "卡背", "大廳裝飾"])
        XCTAssertEqual(Cosmetics.emptySlot, "")
    }

    // MARK: Buying

    func testBuyingTakesThePriceAndKeepsTheLook() {
        var g = saver(1000)
        XCTAssertNil(g.buyCosmetic("frame.dots", now: day))
        XCTAssertEqual(g.coins, 700)
        XCTAssertTrue(g.owns("frame.dots"))
        XCTAssertEqual(g.cosmetics["frame.dots"], CosmeticPurchase(price: 300, at: day))
        XCTAssertEqual(g.coinsSpent, 300)
        XCTAssertEqual(g.coinsEarned, 1000, "spending moves coins, it never changes what was earned")
        XCTAssertNil(g.equipped(.cardFrame), "bought, not yet worn")
        XCTAssertEqual(g.xp, 1000, "experience is untouched")
        XCTAssertEqual(g.trainingBalance, 0, "coins never turn into training points")
    }

    func testNotEnoughCoinsAlreadyOwnedAndUnknownLeaveEverythingAsItWas() {
        var g = saver(299)
        XCTAssertEqual(g.buyCosmetic("frame.dots", now: day), .notEnoughCoins(need: 300, have: 299))
        XCTAssertEqual(g.coins, 299)
        XCTAssertTrue(g.cosmetics.isEmpty)
        XCTAssertEqual(CosmeticError.notEnoughCoins(need: 300, have: 299).message, "金幣不夠：要 300 枚，現在有 299 枚。")
        g.coins = 300
        XCTAssertNil(g.buyCosmetic("frame.dots", now: day))
        XCTAssertEqual(g.coins, 0, "exactly enough")
        g.coins = 5000
        XCTAssertEqual(g.buyCosmetic("frame.dots", now: day), .owned)
        XCTAssertEqual(g.coins, 5000, "never charged twice")
        XCTAssertEqual(g.buyCosmetic("frame.gold", now: day), .unknown)
        XCTAssertEqual(g.coins, 5000)
        XCTAssertEqual(g.coinsSpent, 300)
        var broke = GameState(); broke.coins = -5
        XCTAssertEqual(broke.buyCosmetic("frame.dots", now: day), .notEnoughCoins(need: 300, have: 0), "a negative balance reads as none")
        for error in [CosmeticError.unknown, .owned, .notOwned, .notEnoughCoins(need: 1, have: 0)] {
            XCTAssertFalse(error.message.isEmpty)
        }
    }

    // MARK: Wearing

    func testEquipAndUnequip() {
        var g = saver(3000)
        XCTAssertEqual(g.equipCosmetic("frame.dots"), .notOwned)
        XCTAssertEqual(g.equipCosmetic("frame.gold"), .unknown)
        XCTAssertNil(g.equipped(.cardFrame))
        g.buyCosmetic("frame.dots", now: day)
        g.buyCosmetic("frame.vine", now: day)
        g.buyCosmetic("back.rings", now: day)
        XCTAssertNil(g.equipCosmetic("frame.dots"))
        XCTAssertEqual(g.equipped(.cardFrame)?.id, "frame.dots")
        XCTAssertNil(g.equipCosmetic("frame.vine"))
        XCTAssertEqual(g.equipped(.cardFrame)?.id, "frame.vine", "one frame at a time")
        XCTAssertNil(g.equipCosmetic("back.rings"))
        XCTAssertEqual(g.equipped(.cardBack)?.id, "back.rings", "each slot on its own")
        XCTAssertEqual(g.equipped(.cardFrame)?.id, "frame.vine")
        XCTAssertNil(g.equipped(.lobbyDecor))
        let coins = g.coins
        g.unequipCosmetic(.cardFrame)
        XCTAssertNil(g.equipped(.cardFrame))
        XCTAssertEqual(g.equippedCosmetics["cardFrame"], Cosmetics.emptySlot, "emptied on purpose")
        XCTAssertTrue(g.owns("frame.vine"), "still owned")
        XCTAssertNil(g.equipCosmetic("frame.vine"), "worn again for free")
        XCTAssertEqual(g.coins, coins)
        g.equippedCosmetics["cardBack"] = "frame.vine"
        XCTAssertNil(g.equipped(.cardBack), "a look only counts in its own slot")
    }

    // MARK: LEVEL×UP

    func testSpendingNeverChangesTheCoinsLevelUpLists() {
        var g = GameState()
        g.xp = 1000; g.coins = 1000; g.celebratedCoins = 600
        XCTAssertEqual(g.coinsSinceCelebration, 400)
        XCTAssertNil(g.buyCosmetic("frame.vine", now: day))
        XCTAssertEqual(g.coins, 100)
        XCTAssertEqual(g.coinsSinceCelebration, 400, "LEVEL×UP lists the coins earned, not the balance after shopping")
        g.celebrate(GameRules.level(xp: g.xp))
        XCTAssertEqual(g.coinsSinceCelebration, 0)
        g.coins += 250
        XCTAssertNil(g.buyCosmetic("frame.dots", now: day))
        XCTAssertEqual(g.coins, 50)
        XCTAssertEqual(g.coinsSinceCelebration, 250)
        // A damaged save's extreme figure does not trap.
        var odd = GameState(); odd.coins = 500; odd.celebratedCoins = Int.min + 10
        XCTAssertNil(odd.buyCosmetic("frame.dots", now: day))
        XCTAssertEqual(odd.celebratedCoins, Int.min)
    }

    // MARK: Files

    func testAdoptionKeepsOnlyOwnedLooksWorn() {
        var g = saver(1000)
        g.cosmetics["frame.dots"] = CosmeticPurchase(price: -40, at: day)
        g.cosmetics["frame.future"] = CosmeticPurchase(price: 700, at: day)
        g.equippedCosmetics = ["cardFrame": "frame.dots", "cardBack": "back.rings", "lobbyDecor": Cosmetics.emptySlot]
        let checked = g.checkedForAdoption()
        XCTAssertEqual(checked.cosmetics["frame.dots"]?.price, 0, "no negative price")
        XCTAssertNotNil(checked.cosmetics["frame.future"], "a look a newer build sells is kept")
        XCTAssertEqual(checked.equippedCosmetics, ["cardFrame": "frame.dots", "lobbyDecor": ""], "only owned looks stay worn")
        XCTAssertNil(checked.equipped(.cardBack))
    }

    func testAPurchaseFromADamagedFileReadsAsFree() throws {
        let json = #"{"coins":10,"cosmetics":{"frame.dots":{"price":-3},"back.plaid":{"at":"x"}},"equippedCosmetics":{"cardFrame":"frame.dots"}}"#
        let g = try JSONDecoder().decode(GameState.self, from: Data(json.utf8))
        XCTAssertEqual(g.cosmetics["frame.dots"], CosmeticPurchase(price: 0, at: Date(timeIntervalSinceReferenceDate: 0)))
        XCTAssertEqual(g.cosmetics["back.plaid"]?.price, 0)
        XCTAssertEqual(g.equipped(.cardFrame)?.id, "frame.dots")
        XCTAssertEqual(g.coins, 10)
    }
}
