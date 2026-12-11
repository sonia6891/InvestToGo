import XCTest
import SwiftUI
import UIKit
@testable import ETFToGo

/// 金幣商店 on the app side: every catalogue look has a drawing that renders in every skin, the shop's own decisions,
/// and the lobby's memory of its coins after a purchase.
final class CoinShopTests: XCTestCase {
    private let day = Date(timeIntervalSince1970: 1_796_000_000)

    func testEveryCatalogueLookHasADrawing() {
        XCTAssertEqual(Set(CardFrameLook.allCases.map(\.rawValue)), Set(Cosmetics.items(in: .cardFrame).map(\.id)))
        XCTAssertEqual(Set(CardBackLook.allCases.map(\.rawValue)), Set(Cosmetics.items(in: .cardBack).map(\.id)))
        XCTAssertEqual(Set(LobbyDecorLook.allCases.map(\.rawValue)), Set(Cosmetics.items(in: .lobbyDecor).map(\.id)))
    }

    func testLooksFollowWhatIsWorn() {
        var game = GameState(); game.xp = 5000; game.coins = 5000
        XCTAssertNil(CardFrameLook(game))
        XCTAssertNil(CardBackLook(game))
        XCTAssertNil(LobbyDecorLook(game))
        for id in ["frame.checker", "back.starry", "decor.meteors"] {
            XCTAssertNil(game.buyCosmetic(id, now: day))
            XCTAssertNil(game.equipCosmetic(id))
        }
        XCTAssertEqual(CardFrameLook(game), .checker)
        XCTAssertEqual(CardBackLook(game), .starry)
        XCTAssertEqual(LobbyDecorLook(game), .meteors)
        game.unequipCosmetic(.cardFrame)
        XCTAssertNil(CardFrameLook(game), "back to the plain card")
        XCTAssertEqual(CardBackLook(game), .starry)
    }

    func testRowsOfferWhatCanBeDone() throws {
        var game = GameState(); game.xp = 1000; game.coins = 1000
        let dots = try XCTUnwrap(Cosmetics.item("frame.dots"))
        let aurora = try XCTUnwrap(Cosmetics.item("frame.aurora"))
        XCTAssertEqual(CoinShop.offer(dots, in: game), .buy)
        XCTAssertEqual(CoinShop.offer(aurora, in: game), .short(500))
        game.buyCosmetic("frame.dots", now: day)
        XCTAssertEqual(CoinShop.offer(dots, in: game), .owned)
        game.equipCosmetic("frame.dots")
        XCTAssertEqual(CoinShop.offer(dots, in: game), .wearing)
        XCTAssertEqual(CoinShop.offer(aurora, in: game), .short(800))
    }

    func testTheFrameIsTriedOnTheCardCollectedLast() {
        var game = GameState()
        XCTAssertNil(CoinShop.previewCard(game), "no card yet: the blank card")
        game.collected = ["0050": day, "00878": day.addingTimeInterval(60), "0056": day.addingTimeInterval(60)]
        XCTAssertEqual(CoinShop.previewCard(game), "0056", "the latest; a tie goes to the lower code")
    }

    func testAPurchaseLowersWhatTheLobbyLastShowed() throws {
        let name = "coin-shop-\(UUID().uuidString)"
        let defaults = try XCTUnwrap(UserDefaults(suiteName: name))
        addTeardownBlock { UserDefaults.standard.removePersistentDomain(forName: name) }
        let shown = LobbyShownStore(defaults: defaults)
        CoinShop.spendShown(300, shown: shown)
        XCTAssertNil(shown.load(), "nothing shown yet: nothing to lower")
        shown.save(LobbySnapshot(xp: 900, coins: 1000, month: "2026-12", quests: ["firstPlanSet"], training: 4))
        CoinShop.spendShown(300, shown: shown)
        XCTAssertEqual(shown.load(), LobbySnapshot(xp: 900, coins: 700, month: "2026-12", quests: ["firstPlanSet"], training: 4),
                       "only the coins go down")
        CoinShop.spendShown(5000, shown: shown)
        XCTAssertEqual(shown.load()?.coins, 0, "never below 0")
        CoinShop.spendShown(-20, shown: shown)
        XCTAssertEqual(shown.load()?.coins, 0)
    }

    func testTheWordsSayLooksOnly() throws {
        let back = try XCTUnwrap(Cosmetics.item("back.sunburst"))
        XCTAssertTrue(CoinShop.question(back).contains("1100"))
        XCTAssertTrue(CoinShop.question(back).contains("放射卡背"))
        XCTAssertEqual(CoinShop.buyTitle(back), "用 1100 枚金幣買下")
        XCTAssertTrue(CoinShop.note.contains("不會讓卡片變強"))
        XCTAssertTrue(CoinShop.note.contains("不能換成錢或訓練點"))
        XCTAssertEqual(CoinShop.caption(nil), "目前：預設樣式")
        XCTAssertEqual(CoinShop.caption(back), "試穿：放射卡背")
        XCTAssertTrue(CoinInfo.spending.contains("金幣商店"))
        XCTAssertTrue(CoinInfo.spending.contains("不能換成錢或訓練點"))
        XCTAssertFalse(CoinInfo.spending.contains("還不能"), "the shop is open: the sheet no longer says coins buy nothing")
        for text in [CoinShop.note, CoinInfo.spending, CoinShop.question(back)] {
            for word in ["推薦", "建議", "必買", "最好"] { XCTAssertFalse(text.contains(word), "\(text): \(word)") }
        }
    }

    @MainActor func testTheCoinSheetOpensTallForTheShop() {
        XCTAssertEqual(LobbyView.detents(.coins), [.large])
        XCTAssertEqual(LobbyView.detents(.level), [.medium, .large])
    }

    @MainActor func testDecorationsStayFaintInsideTheStageAndRest() {
        for index in CosmeticMotion.meteorStarts.indices {
            for step in 0..<240 {
                let meteor = CosmeticMotion.meteor(index, time: Double(step) * 0.05, still: false)
                XCTAssertLessThanOrEqual(abs(meteor.x), 120, "inside the band the side columns leave free")
                XCTAssertLessThan(abs(meteor.y), LobbyStage.height / 2)
                XCTAssertGreaterThanOrEqual(meteor.opacity, 0)
                XCTAssertLessThanOrEqual(meteor.opacity, 1)
            }
        }
        // At rest: one pose, whatever the time.
        XCTAssertEqual(CosmeticMotion.meteor(0, time: 3, still: true).x, CosmeticMotion.meteor(0, time: 99, still: true).x)
        XCTAssertGreaterThan(CosmeticMotion.meteor(0, time: 3, still: true).opacity, 0)
        XCTAssertEqual(CosmeticMotion.meteor(2, time: 3, still: true).opacity, 0)
        XCTAssertEqual(CosmeticMotion.meteor(7, time: 3, still: false).opacity, 0, "no such meteor")
        XCTAssertEqual(CosmeticMotion.sway(12, still: true), 0)
        XCTAssertEqual(CosmeticMotion.breeze(12, still: true), 1)
        XCTAssertLessThanOrEqual(abs(CosmeticMotion.sway(12, still: false)), 2, "a gentle sway")
        XCTAssertLessThanOrEqual(CosmeticMotion.rainbowGlow(5, still: false), 0.35, "faint")
        XCTAssertEqual(CosmeticMotion.auroraTurn(0), 0)
        XCTAssertEqual(CosmeticMotion.auroraTurn(CosmeticMotion.auroraPeriod / 2), 180, accuracy: 0.0001)
        XCTAssertEqual(CosmeticMotion.auroraTurn(CosmeticMotion.auroraPeriod + 1), CosmeticMotion.auroraTurn(1), accuracy: 0.0001)

        let zone = CGRect(x: 0, y: 0, width: 340, height: LobbyStage.height)
        XCTAssertFalse(BuntingFlags(count: 9, first: 0, every: 3, sag: 12).path(in: CGRect(x: 0, y: 0, width: 234, height: 40)).isEmpty)
        XCTAssertFalse(MeadowGrass().path(in: zone).isEmpty)
        for part in [MeadowPart.stems, .petals, .centres] { XCTAssertFalse(MeadowFlowers(part: part).path(in: zone).isEmpty) }
        XCTAssertLessThanOrEqual(MeadowGrass().path(in: zone).boundingRect.maxX, zone.midX + 120)
        XCTAssertGreaterThanOrEqual(MeadowFlowers(part: .petals).path(in: zone).boundingRect.minX, zone.midX - 125)
        XCTAssertFalse(CheckerPattern(cell: 4, border: 8).path(in: CGRect(x: 0, y: 0, width: 200, height: 300)).isEmpty)
        XCTAssertFalse(VineLeaves(inset: 4, berries: false).path(in: CGRect(x: 0, y: 0, width: 200, height: 300)).isEmpty)
        XCTAssertFalse(StarField(seed: 7, count: 10, sparkles: true, small: 2, large: 4).path(in: zone).isEmpty)
    }

    /// Every look draws in every skin: the frame on a card (a held one too, so the foil rim and the frame meet), the
    /// back, and the decoration on the lobby stage.
    @MainActor func testEveryLookRendersInEverySkin() {
        let fund = Fund(id: "0050", name: "元大台灣50", strategy: .saving)
        for skin in Skins.all {
            for frame in CardFrameLook.allCases {
                let card = DexCard(fund: fund, facts: DexFacts(), among: [fund], art: 120, held: frame == .aurora,
                                   stage: frame == .aurora ? .foil : .lit, cosmeticFrame: frame)
                    .frame(width: 320)
                    .environment(\.skin, skin)
                XCTAssertNotNil(render(card), "\(skin.id) \(frame.rawValue)")
            }
            let plainBack = render(DexCardBack().environment(\.skin, skin))?.pngData()
            XCTAssertNotNil(plainBack, "\(skin.id) the skin's own back")
            for back in CardBackLook.allCases {
                let image = render(DexCardBack(look: back).environment(\.skin, skin))?.pngData()
                XCTAssertNotNil(image, "\(skin.id) \(back.rawValue)")
                XCTAssertNotEqual(image, plainBack, "\(skin.id) \(back.rawValue) changes the back")
            }
            for decoration in LobbyDecorLook.allCases {
                let stage = LobbyStage(ambient: false, decoration: decoration).frame(width: 390).environment(\.skin, skin)
                XCTAssertNotNil(render(stage), "\(skin.id) \(decoration.rawValue)")
            }
            XCTAssertNotNil(render(CardPlaceholder().cardFrame(.vine, seed: CardPlaceholder.seed).environment(\.skin, skin)))
        }
    }

    @MainActor private func render<V: View>(_ view: V) -> UIImage? {
        let renderer = ImageRenderer(content: view)
        renderer.scale = 1
        return renderer.uiImage
    }
}
