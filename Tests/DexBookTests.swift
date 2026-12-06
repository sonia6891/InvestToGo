import XCTest
import SwiftUI
import UIKit
@testable import ETFToGo

/// The 收藏冊 (DEX-SEARCH, DEX-SERIES-GOAL): its shelves hold what the series achievements count, numbered once in
/// code order; a delisted card stays; the search finds a card by code, name or, once collected, its character.
final class DexBookTests: XCTestCase {
    private let now = GameRules.taipei.date(from: DateComponents(year: 2026, month: 11, day: 12, hour: 12))!

    private func fund(_ id: String, _ name: String, _ strategy: Strategy = .saving) -> Fund {
        Fund(id: id, name: name, strategy: strategy)
    }

    /// A catalogue that dropped 0050 and lists the new 009999.
    private var listing: [Fund] {
        [fund("006208", "富邦台50"), fund("009999", "新上市台灣50"), fund("0056", "元大高股息", .income)]
    }

    /// 0050 (delisted), 009999 (new) and a code no catalogue knows.
    private var collected: [String: Date] { ["0050": now, "009999": now, "ZZZ1": now] }

    func testShelvesHoldTheSeriesMembersNumberedInCodeOrder() throws {
        XCTAssertEqual(DexSeries.bundledSeries["0050"], .marketCap, "The bundled catalogue places the delisted 0050")
        var asked: [String] = []
        let shelves = DexBook.shelves(funds: listing, collected: collected) { code in
            asked.append(code)
            return Fund(id: code, name: "記得的名字", strategy: .unclassified)
        }
        XCTAssertEqual(shelves.map(\.series), DexSeries.allCases)
        let cap = try XCTUnwrap(shelves.first { $0.series == .marketCap })
        XCTAssertEqual(cap.slots.map(\.fund.id), ["0050", "006208", "009999"])
        XCTAssertEqual(cap.slots.map(\.number), [1, 2, 3])
        XCTAssertEqual(cap.slots.map(\.delisted), [true, false, false])
        XCTAssertEqual(cap.slots.map(\.collected), [true, false, true])
        XCTAssertEqual(cap.slots[0].fund.name, "記得的名字", "A delisted card keeps the name the store remembers")
        XCTAssertEqual(cap.slots[1].fund.name, "富邦台50")
        XCTAssertEqual(asked, ["0050"], "Only a card the catalogue dropped is asked of the store")
        XCTAssertEqual(cap.got, 2)
        XCTAssertEqual(cap.total, 3)
        XCTAssertFalse(cap.complete)
        let income = try XCTUnwrap(shelves.first { $0.series == .highDividend })
        XCTAssertEqual(income.slots.map(\.fund.id), ["0056"])

        // The same numbers as the series achievement's (`seriesProgress`).
        var game = GameState()
        game.collected = collected
        for shelf in shelves {
            let book = game.seriesProgress(shelf.series, funds: listing)
            XCTAssertEqual(shelf.got, book.got, shelf.series.rawValue)
            XCTAssertEqual(shelf.total, book.total, shelf.series.rawValue)
        }

        let count = DexBook.count(funds: listing, collected: collected)
        XCTAssertEqual(count.got, 2)
        XCTAssertEqual(count.total, 4, "ZZZ1 sits on no shelf")
        XCTAssertEqual(count.got, shelves.reduce(0) { $0 + $1.got })
        XCTAssertEqual(count.total, shelves.reduce(0) { $0 + $1.total })
    }

    /// 「已收齊」 follows the shelf itself, and an empty shelf is never complete.
    func testShelfIsCompleteOnlyWhenEveryCardIsIn() throws {
        let shelves = DexBook.shelves(funds: listing, collected: ["006208": now, "009999": now]) { code in
            Fund(id: code, name: code, strategy: .unclassified)
        }
        XCTAssertTrue(try XCTUnwrap(shelves.first { $0.series == .marketCap }).complete)
        XCTAssertFalse(try XCTUnwrap(shelves.first { $0.series == .highDividend }).complete)
        let bond = try XCTUnwrap(shelves.first { $0.series == .bond })
        XCTAssertEqual(bond.total, 0)
        XCTAssertFalse(bond.complete, "Nothing to collect is not 收齊")
    }

    func testSearchFindsCodeNameAndCollectedCharacter() {
        let leveraged = DexBookSlot(fund: fund("00631L", "元大台灣50正2", .risk), number: 1, collected: false, delisted: false)
        XCTAssertTrue(DexBook.matches(leveraged, query: ""))
        XCTAssertTrue(DexBook.matches(leveraged, query: "   "))
        XCTAssertTrue(DexBook.matches(leveraged, query: "  00631 "), "Surrounding spaces are ignored")
        XCTAssertTrue(DexBook.matches(leveraged, query: "00631l"), "Case is ignored")
        XCTAssertTrue(DexBook.matches(leveraged, query: "正2"))
        XCTAssertFalse(DexBook.matches(leveraged, query: "0056"))

        if let character = DexCharacters.name("0050") {
            let unseen = DexBookSlot(fund: fund("0050", "元大台灣50"), number: 1, collected: false, delisted: false)
            let seen = DexBookSlot(fund: fund("0050", "元大台灣50"), number: 1, collected: true, delisted: false)
            XCTAssertFalse(DexBook.matches(unseen, query: character), "A card not collected keeps its character a surprise")
            XCTAssertTrue(DexBook.matches(seen, query: character))
        }
    }

    /// A search keeps each card's number: No.003 stays No.003 when it is the only match.
    func testNumbersSurviveASearch() throws {
        let shelves = DexBook.shelves(funds: listing, collected: collected) { code in
            Fund(id: code, name: code, strategy: .unclassified)
        }
        let cap = try XCTUnwrap(shelves.first { $0.series == .marketCap })
        XCTAssertEqual(cap.slots.filter { DexBook.matches($0, query: "009999") }.map(\.number), [3])
        XCTAssertEqual(cap.slots.filter(\.collected).map(\.number), [1, 3])
    }

    /// A collected card with a character, a delisted one newer than the bundle (no character: the series object), and
    /// one not collected, in every skin's slot frame.
    @MainActor func testFacesRenderInEverySkin() {
        let slots = [
            DexBookSlot(fund: fund("0050", "元大台灣50"), number: 1, collected: true, delisted: false),
            DexBookSlot(fund: fund("99999X", "測試基金"), number: 2, collected: true, delisted: true),
            DexBookSlot(fund: fund("006208", "富邦台50"), number: 3, collected: false, delisted: false),
        ]
        for skin in Skins.all {
            for slot in slots {
                let view = DexBookFace(slot: slot, series: .marketCap)
                    .frame(width: 120)
                    .environment(\.skin, skin)
                let renderer = ImageRenderer(content: view)
                renderer.scale = 1
                XCTAssertNotNil(renderer.uiImage, "\(skin.id) \(slot.fund.id) did not render")
            }
        }
    }
}
