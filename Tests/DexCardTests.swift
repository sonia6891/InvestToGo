import SwiftUI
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

    func testFoilGlintGoesRoundThenRests() {
        XCTAssertEqual(DexFoilGlint<Rectangle>.phase(0), 0)
        XCTAssertEqual(DexFoilGlint<Rectangle>.phase(0.9), 0.5, accuracy: 0.0001)
        XCTAssertEqual(DexFoilGlint<Rectangle>.phase(2.5), 1, "it rests after a full lap")
        XCTAssertEqual(DexFoilGlint<Rectangle>.phase(4.9), DexFoilGlint<Rectangle>.phase(0.9), accuracy: 0.0001, "every four seconds")
        for step in 0..<200 {
            let t = Double(step) * 0.04
            XCTAssertGreaterThanOrEqual(DexFoilGlint<Rectangle>.phase(t), 0)
            XCTAssertLessThanOrEqual(DexFoilGlint<Rectangle>.phase(t), 1)
        }
    }

    /// 「拿去對戰」 and 「訓練」 sit under a collected card only (contract 2026-12-06 §C.5).
    func testBattleButtonsShowForCollectedCardsOnly() {
        let collected: [String: Date] = ["0050": now]
        XCTAssertTrue(DexBattleButtons.shows(collected: collected, code: "0050"))
        XCTAssertFalse(DexBattleButtons.shows(collected: collected, code: "0056"))
        XCTAssertFalse(DexBattleButtons.shows(collected: [:], code: "0050"))
    }

    // MARK: The redesigned screen (使用者 2026-12-07, design/redesign/3-dex-card.png)

    private let adviceWords = ["推薦", "建議", "最好", "必買", "適合", "值得", "首選"]

    /// ‹ and › stop where the deck stops (it does not wrap): no ‹ on the first card, no › on the last.
    func testArrowsHideWhereTheDeckStops() {
        let alone = DexPager.arrows(index: 0, count: 1)
        XCTAssertFalse(alone.previous); XCTAssertFalse(alone.next)
        let first = DexPager.arrows(index: 0, count: 3)
        XCTAssertFalse(first.previous); XCTAssertTrue(first.next)
        let middle = DexPager.arrows(index: 1, count: 3)
        XCTAssertTrue(middle.previous); XCTAssertTrue(middle.next)
        let last = DexPager.arrows(index: 2, count: 3)
        XCTAssertTrue(last.previous); XCTAssertFalse(last.next)
        XCTAssertEqual(DexPager.pageText(index: 0, count: 359), "第 1 張，共 359 張")
    }

    /// The header's bar is the series' collected share, never past full and empty when there is nothing to collect.
    func testHeaderBarIsTheCollectedShare() {
        XCTAssertEqual(DexPager.collected(got: 3, total: 50), 0.06, accuracy: 0.0001)
        XCTAssertEqual(DexPager.collected(got: 50, total: 50), 1)
        XCTAssertEqual(DexPager.collected(got: 0, total: 0), 0)
        XCTAssertEqual(DexPager.collected(got: 7, total: 5), 1, "Never overfills the bar")
    }

    /// The three tabs share the track equally with their names centred (使用者 2026-12-07); at the largest text size a
    /// name wraps in its tab instead of being cut, and every tab is still at least 44pt tall, in every skin.
    @MainActor func testTabsFitAtEveryTextSize() {
        for skin in Skins.all {
            for size in [DynamicTypeSize.xSmall, .large, .xxxLarge, .accessibility3, .accessibility5] {
                let picker = DexPanelPicker(selection: .constant(.story)).environment(\.dynamicTypeSize, size)
                let renderer = ImageRenderer(content: picker.frame(width: 288).environment(\.skin, skin))
                renderer.scale = 1
                let height = renderer.uiImage?.size.height ?? 0
                XCTAssertGreaterThanOrEqual(height, 44, "\(skin.id) tabs at \(size) are \(height)pt tall")
            }
        }
    }

    func testThreeTabsInTheApprovedOrder() {
        XCTAssertEqual(DexCardPanel.allCases, [.story, .skill, .battle])
        XCTAssertEqual(DexCardPanel.allCases.map(\.title), ["特質", "特技", "對戰數值"])
        for word in adviceWords { XCTAssertFalse(DexCardPanel.noStory.contains(word), word) }
    }

    /// 特技 spells the card's line out as facts: how it is run, what and where it holds, the fee in parts, holders (with
    /// their day), listing day, fund house and rough risk. Nothing says who should buy it.
    func testSkillFactsArePlainFacts() {
        let fee = AnnualFeeCatalog.bundled?.records["0050"]
        let funds = [
            Fund(id: "0050", name: "元大台灣50", strategy: .saving, fundType: "國內成分證券指數股票型基金", listingDate: "2003-06-30"),
            Fund(id: "00631L", name: "元大台灣50正2", strategy: .risk),
            Fund(id: "00679B", name: "元大美債20年", strategy: .unclassified, fundType: "國外成分證券指數股票型基金(債券)"),
            Fund(id: "00400A", name: "主動國泰動能高息", strategy: .income),
        ]
        for fund in funds {
            for withFee in [true, false] {
                let rows = DexText.skillFacts(fund, fee: withFee ? fee : nil, holders: 1200, asOf: "2026-12-03")
                XCTAssertEqual(Set(rows.map(\.id)).count, rows.count, "\(fund.id): one row per fact")
                XCTAssertEqual(Array(rows.map(\.id).prefix(3)), ["style", "asset", "region"])
                XCTAssertEqual(rows.last?.id, "risk")
                for row in rows {
                    XCTAssertFalse(row.value.isEmpty, "\(fund.id) \(row.id)")
                    for word in adviceWords { XCTAssertFalse(row.value.contains(word), "\(fund.id) \(row.id): 「\(row.value)」 has \(word)") }
                }
            }
        }
        let plain = DexText.skillFacts(funds[0], fee: nil, holders: nil, asOf: nil)
        XCTAssertEqual(plain.first { $0.id == "style" }?.title, "操作方式")
        XCTAssertEqual(plain.first { $0.id == "style" }?.value, "被動式：照指數的規則配置持股")
        XCTAssertEqual(plain.first { $0.id == "fee" }?.value, "年度費用尚未公布")
        XCTAssertEqual(plain.first { $0.id == "listed" }?.value, "2003/06/30")
        XCTAssertEqual(plain.first { $0.id == "issuer" }?.value, "元大投信")
        XCTAssertNil(plain.first { $0.id == "holders" }, "No holders known: no row")
        XCTAssertNil(plain.first { $0.id == "structure" }, "An ordinary fund has no 結構 row")
        let count = 4_121_503.formatted(.number.grouping(.automatic))
        XCTAssertEqual(DexText.skillFacts(funds[0], fee: nil, holders: 4_121_503, asOf: "2026-12-03").first { $0.id == "holders" }?.value,
                       "\(count) 人（截至 2026-12-03）", "A weekly count says which day it is from")
        XCTAssertEqual(DexText.skillFacts(funds[0], fee: nil, holders: 4_121_503, asOf: nil).first { $0.id == "holders" }?.value,
                       "\(count) 人")
        XCTAssertEqual(DexText.skillFacts(funds[1], fee: nil, holders: nil, asOf: nil).first { $0.id == "structure" }?.value, "槓桿型")
        XCTAssertEqual(DexText.skillFacts(funds[3], fee: nil, holders: nil, asOf: nil).first { $0.id == "style" }?.value, "主動式：由經理人挑選持股")
        XCTAssertNil(DexText.skillFacts(funds[1], fee: nil, holders: nil, asOf: nil).first { $0.id == "listed" }, "No listing day: no row")
        if let fee {
            let value = DexText.skillFacts(funds[0], fee: fee, holders: nil, asOf: nil).first { $0.id == "fee" }?.value ?? ""
            XCTAssertTrue(value.hasPrefix("\(String(fee.year)) 年總費用率 \(decimal(fee.total))%"), value)
            XCTAssertTrue(value.contains("經理費") && value.contains("保管費"), value)
        }
    }

    /// A bond, futures or leveraged fund holds no plain stocks, so 操作方式 never says it buys 持股 (its 特技 line on the
    /// same screen says 以債券為主 or 不是一籃股票).
    func testHowItIsRunNamesWhatTheFundHolds() {
        let stock = Fund(id: "0050", name: "元大台灣50", strategy: .saving, fundType: "國內成分證券指數股票型基金")
        let bond = Fund(id: "00679B", name: "元大美債20年", strategy: .unclassified, fundType: "國外成分證券指數股票型基金(債券)")
        let gold = Fund(id: "00635U", name: "元大S&P黃金", strategy: .unclassified, fundType: "期貨信託基金")
        let leveraged = Fund(id: "00631L", name: "元大台灣50正2", strategy: .risk)
        XCTAssertEqual(DexText.holdingNoun(stock), "持股")
        XCTAssertEqual(DexText.holdingNoun(bond), "債券")
        XCTAssertEqual(DexText.holdingNoun(gold), "期貨部位")
        XCTAssertEqual(DexText.holdingNoun(leveraged), "投資部位")
        for fund in [bond, gold, leveraged] {
            let style = DexText.skillFacts(fund, fee: nil, holders: nil, asOf: nil).first { $0.id == "style" }?.value ?? ""
            XCTAssertFalse(style.contains("持股"), "\(fund.id): 「\(style)」")
        }
        XCTAssertEqual(DexText.skillFacts(bond, fee: nil, holders: nil, asOf: nil).first { $0.id == "style" }?.value,
                       "被動式：照指數的規則配置債券")
    }

    /// The fee's parts in brackets add up to the total: what is not 經理費 or 保管費 is its own part, not left unsaid.
    func testFeePartsAddUpToTheTotal() {
        func expense(management: Double, custody: Double, total: Double) -> AnnualExpense {
            AnnualExpense(symbol: "0050", fundID: "12345678", fundName: "元大台灣卓越50基金", year: 2025, commission: 0.01, tax: 0.02,
                          subscriptionOffset: 0, management: management, custody: custody, guarantee: 0, other: 0.05, total: total)
        }
        XCTAssertEqual(DexText.feeParts(expense(management: 0.11, custody: 0.03, total: 0.22)),
                       "2025 年總費用率 0.22%（經理費 0.11%、保管費 0.03%、交易成本與其他 0.08%）")
        XCTAssertEqual(DexText.feeParts(expense(management: 0.3, custody: 0.04, total: 0.57)),
                       "2025 年總費用率 0.57%（經理費 0.3%、保管費 0.04%、交易成本與其他 0.23%）")
        // Nothing beyond the two (or less, after rounding): no third part of 0%.
        XCTAssertEqual(DexText.feeParts(expense(management: 0.3, custody: 0.04, total: 0.34)),
                       "2025 年總費用率 0.34%（經理費 0.3%、保管費 0.04%）")
        XCTAssertEqual(DexText.feeParts(expense(management: 0.3, custody: 0.04, total: 0.33)),
                       "2025 年總費用率 0.33%（經理費 0.3%、保管費 0.04%）")
        // Every bundled fund: a third part only when there is a rest, and never a negative one.
        let records = AnnualFeeCatalog.bundled?.records ?? [:]
        XCTAssertFalse(records.isEmpty)
        for fee in records.values {
            let rest = fee.total - fee.management - fee.custody
            let text = DexText.feeParts(fee)
            XCTAssertEqual(text.contains("交易成本與其他"), rest >= 0.005, "\(fee.symbol): \(text)")
            XCTAssertFalse(text.contains("-"), "\(fee.symbol): \(text)")
        }
    }

    func testFootnoteNamesTheHoldersSource() throws {
        let snapshot = try XCTUnwrap(DexSnapshot.bundled)
        XCTAssertTrue(DexCardView.footnote(snapshot).contains("受益人數"), "The 受益人數 row's source and day are in the note")
    }

    /// 對戰數值 is the card as the battle rules take it into a deck: its training, not the fund's data. A card not
    /// collected shows level 1; a code the catalogue does not list has none.
    func testBattleInfoIsTheDeckCard() throws {
        var game = GameState()
        let fresh = try XCTUnwrap(DexBattleInfo.make(code: "0050", game: game, listed: true, series: .marketCap))
        XCTAssertFalse(fresh.collected)
        XCTAssertEqual(fresh.card.level, 1)
        XCTAssertEqual(BattleStat.allCases.map { fresh.card.alloc.value($0) }, [10, 10, 30, 10])
        XCTAssertEqual(fresh.moves, [BattleMoves.primary(for: "0050")])
        XCTAssertFalse(fresh.enhanced)
        XCTAssertNil(DexBattleInfo.make(code: "0050", game: game, listed: false, series: .marketCap), "Not in the catalogue: none")
        XCTAssertNil(DexBattleInfo.make(code: "AB-1", game: game, listed: true, series: .theme), "Not a fund code: none")

        game.collected["0050"] = now
        game.cardTraining["0050"] = CardTraining(level: 5, alloc: StatAllocation(atk: 3, hp: 1))
        let trained = try XCTUnwrap(DexBattleInfo.make(code: "0050", game: game, listed: true, series: .marketCap))
        XCTAssertTrue(trained.collected)
        XCTAssertEqual(trained.card, game.deckCard(code: "0050", order: 1, series: .marketCap))
        XCTAssertEqual(trained.card.alloc.value(.atk), 16)
        XCTAssertEqual(trained.card.alloc.value(.hp), 36)
        XCTAssertTrue(trained.enhanced, "Level 5 moves are the enhanced ones")
        for word in adviceWords {
            XCTAssertFalse(DexBattleInfo.notCollected.contains(word))
            XCTAssertFalse(DexBattleInfo.unavailable.contains(word))
        }
    }

    func testTypeLineFollowsTheWheel() {
        XCTAssertEqual(DexBattleInfo.typeLine(.marketCap), "市值型剋主題、被債券剋。剋到對方傷害 ×1.5，被剋 ×0.75。")
        for series in DexSeries.allCases {
            XCTAssertEqual(DexBattleInfo.beatenBy(series).counters, series, series.rawValue)
            XCTAssertNotEqual(DexBattleInfo.beatenBy(series), series)
        }
    }

    func testStatBarsAreAShareOfTheMost() {
        XCTAssertEqual(DexBattleInfo.fraction(.atk, value: 10), 10.0 / 28, accuracy: 0.0001)
        XCTAssertEqual(DexBattleInfo.fraction(.hp, value: 84), 1, accuracy: 0.0001, "Every point of a level-10 card in 體")
        XCTAssertEqual(DexBattleInfo.fraction(.spd, value: 999), 1, "A damaged number never overfills the bar")
        XCTAssertEqual(DexBattleInfo.fraction(.def, value: -3), 0)
    }

    /// The new pieces under the card, in every skin's shapes.
    @MainActor func testPanelsRenderInEverySkin() {
        let directory = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
        try? FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
        addTeardownBlock { try? FileManager.default.removeItem(at: directory) }
        let store = PortfolioStore(url: directory.appendingPathComponent("p.json"))
        let fund = Fund(id: "0050", name: "元大台灣50", strategy: .saving, listingDate: "2003-06-30")
        let info = DexBattleInfo.make(code: "0050", game: GameState(), listed: true, series: .marketCap)
        for skin in Skins.all {
            let views: [(String, AnyView)] = [
                ("tabs", AnyView(DexPanelPicker(selection: .constant(.skill)))),
                ("skill", AnyView(DexSkillPanel(fund: fund, holders: 4_121_503))),
                ("battle", AnyView(DexBattlePanel(code: "0050", series: .marketCap, info: info))),
                ("no battle", AnyView(DexBattlePanel(code: "0050", series: .marketCap, info: nil))),
                ("arrow", AnyView(DexArrowFace(symbol: "chevron.left", seed: 1))),
            ]
            for (name, view) in views {
                let renderer = ImageRenderer(content: view.frame(width: 360).environmentObject(store).environment(\.skin, skin))
                renderer.scale = 1
                XCTAssertNotNil(renderer.uiImage, "\(skin.id) \(name) did not render")
            }
        }
    }
}
