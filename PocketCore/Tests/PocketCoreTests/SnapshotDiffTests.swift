import XCTest
@testable import PocketCore

/// `SnapshotDiff`: two days of one ETF's holdings compared, for 主動式 ETF 追蹤.
final class SnapshotDiffTests: XCTestCase {
    private func snapshot(_ date: String, _ weights: [(String, Double)]) -> ComponentSnapshot {
        ComponentSnapshot(symbol: "00982A", date: date, components: weights.map { FundComponent(symbol: $0.0, name: "名稱" + $0.0, weight: $0.1) }, source: "test")
    }

    func testDiff() {
        let old = snapshot("2026-11-11", [("A", 10), ("B", 5), ("C", 3)])
        let new = snapshot("2026-11-13", [("A", 12), ("B", 5), ("D", 4)])
        let change = SnapshotDiff.compare(old: old, new: new)
        XCTAssertEqual(change.from, "2026-11-11")
        XCTAssertEqual(change.to, "2026-11-13")
        XCTAssertEqual(change.added, [FundComponent(symbol: "D", name: "名稱D", weight: 4)])
        XCTAssertEqual(change.removed, [FundComponent(symbol: "C", name: "名稱C", weight: 3)])
        XCTAssertEqual(change.changed.map { $0.component }, [FundComponent(symbol: "A", name: "名稱A", weight: 12)], "The later day's weight")
        XCTAssertEqual(change.changed.first?.delta ?? 0, 2, accuracy: 1e-9)
        XCTAssertFalse(change.isEmpty)
        XCTAssertFalse(change.changedCut, "The one weight that moved is listed")
        XCTAssertEqual(change.title, "11/13 與 11/11 相比")
    }

    func testTinyChangeIgnored() {
        let change = SnapshotDiff.compare(old: snapshot("2026-11-11", [("A", 10)]), new: snapshot("2026-11-13", [("A", 10.005)]))
        XCTAssertTrue(change.changed.isEmpty)
        XCTAssertTrue(change.isEmpty)
        // A hundredth of a point does count, up or down, however the doubles round.
        let up = SnapshotDiff.compare(old: snapshot("2026-11-11", [("A", 10)]), new: snapshot("2026-11-13", [("A", 10.01)]))
        XCTAssertEqual(up.changed.map { $0.component.symbol }, ["A"])
        let down = SnapshotDiff.compare(old: snapshot("2026-11-11", [("A", 10.01)]), new: snapshot("2026-11-13", [("A", 10)]))
        XCTAssertEqual(down.changed.map { $0.component.symbol }, ["A"])
        XCTAssertLessThan(down.changed.first?.delta ?? 0, 0)
    }

    func testTopTen() {
        // S01 moves by 0.1, S02 by −0.2, S03 by 0.3 … S15 by 1.5.
        let codes = (1...15).map { String(format: "S%02d", $0) }
        let old = snapshot("2026-11-11", codes.map { ($0, 5) })
        var moved: [(String, Double)] = []
        for (i, code) in codes.enumerated() {
            let step = Double(i + 1) * 0.1
            moved.append((code, i % 2 == 0 ? 5 + step : 5 - step))
        }
        let new = snapshot("2026-11-13", moved)
        let change = SnapshotDiff.compare(old: old, new: new)
        XCTAssertEqual(change.changed.count, 10)
        XCTAssertTrue(change.changedCut, "Fifteen moved and ten are listed: the heading says so")
        // Exactly ten moved: all of them are listed, so nothing was cut. Eleven: one was.
        func firstMoved(_ count: Int) -> SnapshotChange {
            SnapshotDiff.compare(old: snapshot("2026-11-11", codes.prefix(count).map { ($0, 5) }), new: snapshot("2026-11-13", Array(moved.prefix(count))))
        }
        XCTAssertEqual(firstMoved(10).changed.count, 10)
        XCTAssertFalse(firstMoved(10).changedCut)
        XCTAssertEqual(firstMoved(11).changed.count, 10)
        XCTAssertTrue(firstMoved(11).changedCut)
        XCTAssertEqual(change.changed.map { $0.component.symbol }, (6...15).reversed().map { String(format: "S%02d", $0) }, "Largest move first, up or down")
        XCTAssertEqual(change.changed[0].delta, 1.5, accuracy: 1e-9)
        XCTAssertEqual(change.changed[1].delta, -1.4, accuracy: 1e-9)
        XCTAssertTrue(change.added.isEmpty)
        XCTAssertTrue(change.removed.isEmpty)
    }

    func testAddedAndRemovedAreHeaviestFirst() {
        let old = snapshot("2026-11-11", [("A", 1), ("B", 7), ("C", 3)])
        let new = snapshot("2026-11-13", [("X", 2), ("Y", 9), ("Z", 2)])
        let change = SnapshotDiff.compare(old: old, new: new)
        XCTAssertEqual(change.added.map(\.symbol), ["Y", "X", "Z"], "Equal weights go by code")
        XCTAssertEqual(change.removed.map(\.symbol), ["B", "C", "A"])
        XCTAssertTrue(change.changed.isEmpty)
    }

    /// The screen compares the two newest days kept, whatever order they come in; one day alone has nothing to compare.
    func testLatestTakesTheTwoNewestDays() {
        XCTAssertNil(SnapshotDiff.latest([]))
        XCTAssertNil(SnapshotDiff.latest([snapshot("2026-11-13", [("A", 10)])]))
        // The same day twice is still one day.
        XCTAssertNil(SnapshotDiff.latest([snapshot("2026-11-13", [("A", 10)]), snapshot("2026-11-13", [("A", 11)])]))
        let history = [snapshot("2026-11-10", [("A", 1)]), snapshot("2026-11-13", [("A", 12), ("D", 4)]), snapshot("2026-11-11", [("A", 10), ("C", 3)])]
        let change = SnapshotDiff.latest(history)
        XCTAssertEqual(change?.from, "2026-11-11")
        XCTAssertEqual(change?.to, "2026-11-13")
        XCTAssertEqual(change?.added.map(\.symbol), ["D"])
        XCTAssertEqual(change?.removed.map(\.symbol), ["C"])
        XCTAssertEqual(change?.changed.first?.delta ?? 0, 2, accuracy: 1e-9)
    }

    /// B4. A fund company's day against a day from 富果 or an imported file is not compared: the two list holdings
    /// differently, and the difference would read as 新增 and 剔除.
    func testDifferentSourcesAreNotCompared() {
        XCTAssertEqual(SnapshotDiff.mixedSources, "兩次的資料來源不一樣，先不比。")
        var old = snapshot("2026-11-11", [("A", 10), ("B", 5), ("C", 3)])
        var new = snapshot("2026-11-13", [("A", 12), ("B", 5), ("D", 4)])
        old.source = "群益投信"
        new.source = "富果／投信揭露資料"
        let mixed = SnapshotDiff.compare(old: old, new: new)
        XCTAssertTrue(mixed.mixedSources)
        XCTAssertTrue(mixed.added.isEmpty && mixed.removed.isEmpty && mixed.changed.isEmpty, "No 新增, 剔除 or 權重變化 is made up")
        XCTAssertEqual(mixed.from, "2026-11-11")
        XCTAssertEqual(mixed.to, "2026-11-13")
        XCTAssertEqual(SnapshotDiff.latest([new, old])?.mixedSources, true, "The screen's own comparison says so too")
        // An imported day, or one saved before the source was kept, is another source as well.
        new.source = "使用者匯入；原來源：未提供"
        XCTAssertTrue(SnapshotDiff.compare(old: old, new: new).mixedSources)
        new.source = nil
        XCTAssertTrue(SnapshotDiff.compare(old: old, new: new).mixedSources)
        // The same source on both days is compared as before.
        new.source = "群益投信"
        let same = SnapshotDiff.compare(old: old, new: new)
        XCTAssertFalse(same.mixedSources)
        XCTAssertEqual(same.added.map(\.symbol), ["D"])
        XCTAssertEqual(same.removed.map(\.symbol), ["C"])
        old.source = nil; new.source = nil
        XCTAssertFalse(SnapshotDiff.compare(old: old, new: new).mixedSources, "Two days with no source recorded are from the same build")
    }

    func testTitleSaysBothDays() {
        XCTAssertEqual(SnapshotDiff.shortDay("2026-11-03"), "11/3")
        XCTAssertEqual(SnapshotDiff.shortDay("2026-01-13", year: true), "2026/1/13")
        XCTAssertEqual(SnapshotDiff.shortDay("somewhen"), "somewhen")
        let acrossYears = SnapshotDiff.compare(old: snapshot("2025-12-30", [("A", 10)]), new: snapshot("2026-01-02", [("A", 10)]))
        XCTAssertEqual(acrossYears.title, "2026/1/2 與 2025/12/30 相比")
    }
}
