import UIKit
import XCTest
@testable import ETFToGo

/// The dex card's words and the price-move text, without the simulator UI.
final class DexCardTests: XCTestCase {
    private let now = GameRules.taipei.date(from: DateComponents(year: 2026, month: 11, day: 12, hour: 12))!

    func testSkillLineIsPlainFactsWithoutAdvice() {
        let fee = AnnualFeeCatalog.bundled?.records["0050"]
        let funds = [
            Fund(id: "0050", name: "元大台灣50", strategy: .saving),
            Fund(id: "0056", name: "元大高股息", strategy: .income),
            Fund(id: "00679B", name: "元大美債20年", strategy: .unclassified, fundType: "國外成分證券指數股票型基金(債券)"),
            Fund(id: "00631L", name: "元大台灣50正2", strategy: .risk),
            Fund(id: "00400A", name: "主動國泰動能高息", strategy: .income),
            Fund(id: "00881", name: "國泰台灣5G+", strategy: .unclassified),
        ]
        for fund in funds {
            for withFee in [true, false] {
                let line = DexText.skill(fund, fee: withFee ? fee : nil)
                for word in ["推薦", "建議", "最好", "必買", "適合", "值得", "首選"] {
                    XCTAssertFalse(line.contains(word), "\(fund.id): 「\(line)」 has \(word)")
                }
                XCTAssertTrue(line.hasSuffix("。"))
                XCTAssertFalse(line.contains("\n"), "One line")
            }
        }
        XCTAssertEqual(DexText.skill(funds[0], fee: nil), "依市值挑選大型公司，一次買進一籃股票；年度費用尚未公布。")
        XCTAssertTrue(DexText.skill(funds[2], fee: nil).hasPrefix("以債券為主"))
        XCTAssertTrue(DexText.skill(funds[3], fee: nil).hasPrefix("每天追蹤指數漲跌的倍數"))
        XCTAssertTrue(DexText.skill(funds[4], fee: nil).hasPrefix("由經理人主動挑選持股；挑選配息較高的股票"))
        if let fee {
            XCTAssertTrue(DexText.skill(funds[0], fee: fee).hasSuffix("；\(String(fee.year)) 年總費用率 \(decimal(fee.total))%。"))
        }
    }

    func testBarsNameFeeAndHistoryAsFactsAndShowDashWhenMissing() {
        let fund = Fund(id: "0050", name: "元大台灣50", strategy: .saving, listingDate: "2003-06-30")
        var facts = DexFacts()
        facts.feeRate = ["0050": 0.22, "0056": 0.6]
        facts.listed = ["0050": DataChecks.date("2003-06-30")!, "0056": DataChecks.date("2007-12-26")!]
        let other = Fund(id: "0056", name: "元大高股息", strategy: .income)
        let stats = Dex.stats(for: fund, among: [fund, other], facts: facts)
        let bars = DexText.bars(stats, fund: fund, facts: facts, now: now)
        XCTAssertEqual(bars.map(\.id), ["fee", "size", "yield", "volatility", "history"])
        XCTAssertEqual(bars.map(\.title), ["低費用", "規模", "殖利率", "波動", "上市時間"])
        XCTAssertEqual(bars[0], DexBar(id: "fee", title: "低費用", blocks: 10, value: "0.22%"), "The lower fee has more blocks")
        XCTAssertEqual(bars[4], DexBar(id: "history", title: "上市時間", blocks: 10, value: "23 年"), "The older fund has more blocks")
        for missing in bars[1...3] { XCTAssertEqual(missing.blocks, 0); XCTAssertEqual(missing.value, "—") }
        let young = DexText.bars(Dex.stats(for: other, among: [fund, other], facts: facts), fund: other, facts: facts, now: now)
        XCTAssertEqual(young[0].blocks, 5); XCTAssertEqual(young[4].blocks, 5)
    }

    func testSizeReadsInYiAndZhao() {
        XCTAssertEqual(DexText.size(26332), "2.63 兆")
        XCTAssertEqual(DexText.size(7703), "7,703 億")
        XCTAssertEqual(DexText.size(44.4), "44 億")
        XCTAssertEqual(DexText.size(0.53), "0.5 億")
    }

    /// The snapshot fills 規模, 殖利率 and 波動; a fund listed under a year says so instead of "—".
    func testSnapshotBarsAndAYoungFund() {
        let old = Fund(id: "0050", name: "元大台灣50", strategy: .saving)
        let young = Fund(id: "00999A", name: "主動測試", strategy: .unclassified)
        var facts = DexFacts()
        facts.listed = ["0050": DataChecks.date("2003-06-30")!, "00999A": DataChecks.date("2026-06-01")!]
        facts.aum = ["0050": 26332, "00999A": 12]
        facts.yield = ["0050": 1.61]
        facts.volatility = ["0050": 18.2]
        let bars = DexText.bars(Dex.stats(for: old, among: [old, young], facts: facts), fund: old, facts: facts, now: now)
        XCTAssertEqual(bars[1].value, "2.63 兆")
        XCTAssertEqual(bars[2].value, "1.61%")
        XCTAssertEqual(bars[3].value, "18.2%")
        let fresh = DexText.bars(Dex.stats(for: young, among: [old, young], facts: facts), fund: young, facts: facts, now: now)
        XCTAssertEqual(fresh[1].value, "12 億")
        XCTAssertEqual(fresh[2].value, "未滿 1 年")
        XCTAssertEqual(fresh[3].value, "未滿 1 年")
    }

    func testFootnoteNamesTheDataDay() throws {
        let snapshot = try XCTUnwrap(DexSnapshot.bundled)
        XCTAssertTrue(DexCardView.footnote(snapshot).contains("截至 \(snapshot.asOf)"))
        XCTAssertFalse(DexCardView.footnote(nil).contains("截至"))
        // The note ends by saying it is 「不是評分或推薦」; apart from that disclaimer it never recommends.
        let note = DexCardView.footnote(snapshot)
        XCTAssertTrue(note.contains("不是評分或推薦"))
        let rest = note.replacingOccurrences(of: "不是評分或推薦", with: "")
        for word in ["推薦", "建議", "適合"] { XCTAssertFalse(rest.contains(word), word) }
    }

    /// Every bundled ETF has its own character: a name no other fund has, and its art in the asset catalogue.
    func testEveryBundledFundHasItsOwnCharacter() throws {
        let codes = Set(try XCTUnwrap(CatalogSnapshot.bundled()).funds.map(\.id))
        XCTAssertFalse(codes.isEmpty)
        let names = codes.compactMap { DexCharacters.name($0) }
        XCTAssertEqual(names.count, codes.count, "Missing: \(codes.filter { DexCharacters.name($0) == nil }.sorted())")
        XCTAssertEqual(Set(names).count, names.count, "No two funds share a character")
        for code in codes { XCTAssertNotNil(UIImage(named: "Characters/\(code)"), code) }
        XCTAssertNil(DexCharacters.asset("99999X"), "A fund newer than the bundle has none and shows its series object")
    }

    func testRiskStarsFollowTheAssetType() {
        XCTAssertEqual(DexText.riskStars(Fund(id: "00631L", name: "元大台灣50正2", strategy: .risk)), 5)
        XCTAssertEqual(DexText.riskStars(Fund(id: "00679B", name: "元大美債20年", strategy: .unclassified)), 3)
        XCTAssertEqual(DexText.riskStars(Fund(id: "0050", name: "元大台灣50", strategy: .saving, fundType: "國內成分證券指數股票型基金")), 4)
    }

    func testChangeTextAlwaysHasAnArrowAndAPercentage() {
        XCTAssertEqual(SkinChange.text(percent: 0.751, amount: nil), "▲ 0.75%")
        XCTAssertEqual(SkinChange.text(percent: -0.27, amount: nil), "▼ 0.27%")
        XCTAssertEqual(SkinChange.text(percent: 0.004, amount: nil), "－ 0.00%", "Rounds to unchanged: no direction")
        XCTAssertEqual(SkinChange.text(percent: 0, amount: nil), "－ 0.00%")
        XCTAssertEqual(SkinChange.text(percent: 0.75, amount: 1.25), "▲ 1.25 (+0.75%)")
        XCTAssertEqual(SkinChange.text(percent: -1.5, amount: -0.9), "▼ 0.90 (-1.50%)")
        XCTAssertEqual(SkinChange.text(percent: -0.001, amount: nil), "－ 0.00%", "-0.00 is folded into 0")
        XCTAssertEqual(SkinChange.text(percent: -0.001, amount: -0.01), "－ 0.01 (0.00%)", "Flat has no sign")
        XCTAssertEqual(SkinChange.spoken(percent: 0.751, amount: nil), "上漲 0.75%")
        XCTAssertEqual(SkinChange.spoken(percent: -1.5, amount: -0.9), "下跌 0.90 元，1.50%")
        XCTAssertEqual(SkinChange.spoken(percent: -0.001, amount: nil), "持平 0.00%")
    }

    func testSteppedLineKeepsFirstAndLastDay() {
        let points = (0..<250).map { ValuePoint(date: Date(timeIntervalSince1970: Double($0) * 86400), value: Double($0)) }
        let thinned = SkinTrendLine.thinned(points, to: 32)
        XCTAssertEqual(thinned.count, 32)
        XCTAssertEqual(thinned.first?.value, 0)
        XCTAssertEqual(thinned.last?.value, 249)
        XCTAssertEqual(SkinTrendLine.thinned(Array(points.prefix(10)), to: 32).count, 10, "Short series are left alone")
    }

    func testEachSeriesHasItsOwnColour() {
        let hues = DexSeries.allCases.map(\.hue)
        XCTAssertEqual(Set(hues).count, hues.count)
    }

    func testFoilLightCrossesThenRests() {
        XCTAssertEqual(DexFoilSheen.phase(0), 0)
        XCTAssertEqual(DexFoilSheen.phase(0.9), 0.5, accuracy: 0.0001)
        XCTAssertEqual(DexFoilSheen.phase(2.5), 1, "it rests past the right edge")
        XCTAssertEqual(DexFoilSheen.phase(4.9), DexFoilSheen.phase(0.9), accuracy: 0.0001, "every four seconds")
        for step in 0..<200 {
            let t = Double(step) * 0.04
            XCTAssertGreaterThanOrEqual(DexFoilSheen.phase(t), 0)
            XCTAssertLessThanOrEqual(DexFoilSheen.phase(t), 1)
        }
    }

    /// 「拿去對戰」 and 「訓練」 sit under a collected card only (contract 2026-12-06 §C.5).
    func testBattleButtonsShowForCollectedCardsOnly() {
        let collected: [String: Date] = ["0050": now]
        XCTAssertTrue(DexBattleButtons.shows(collected: collected, code: "0050"))
        XCTAssertFalse(DexBattleButtons.shows(collected: collected, code: "0056"))
        XCTAssertFalse(DexBattleButtons.shows(collected: [:], code: "0050"))
    }
}
