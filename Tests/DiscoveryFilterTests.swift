import XCTest
@testable import ETFToGo

/// 找 ETF's filters (VALUE-ANALYSIS's 殖利率 and 費用率 bands), the fund picker's order (DISCOVERY-POLISH) and the
/// words behind a fund's series (OLD-CLASSIFICATION).
final class DiscoveryFilterTests: XCTestCase {
    func testBandsSplitAtTheirEdges() {
        let yields = FundFilter.yieldOptions, fees = FundFilter.feeOptions
        XCTAssertEqual(FundFilter.yieldBand(1.99), yields[0])
        XCTAssertEqual(FundFilter.yieldBand(2), yields[1])
        XCTAssertEqual(FundFilter.yieldBand(5.5), yields[2])
        XCTAssertEqual(FundFilter.yieldBand(6), yields[3])
        XCTAssertNil(FundFilter.yieldBand(nil))
        XCTAssertNil(FundFilter.yieldBand(.nan))
        XCTAssertNil(FundFilter.yieldBand(-1))
        XCTAssertEqual(FundFilter.feeBand(0.29), fees[0])
        XCTAssertEqual(FundFilter.feeBand(0.3), fees[1])
        XCTAssertEqual(FundFilter.feeBand(0.99), fees[2])
        XCTAssertEqual(FundFilter.feeBand(1.2), fees[3])
        XCTAssertNil(FundFilter.band(1, edges: [2], names: ["only one"]), "Bands need one more name than edges")
    }

    /// A chosen band keeps the funds inside it and drops the ones without the figure.
    func testYieldAndFeeBandsNarrowTheList() {
        let fund = Fund(id: "0056", name: "元大高股息", strategy: .income)
        var filter = FundFilter()
        XCTAssertTrue(filter.matches(fund, frequency: nil, yield: nil, fee: nil))
        filter.yieldBands = [FundFilter.yieldOptions[2]]
        XCTAssertTrue(filter.matches(fund, frequency: nil, yield: 5, fee: nil))
        XCTAssertFalse(filter.matches(fund, frequency: nil, yield: 7, fee: nil))
        XCTAssertFalse(filter.matches(fund, frequency: nil, yield: nil, fee: nil), "No figure, no place in a band")
        filter.feeBands = [FundFilter.feeOptions[1], FundFilter.feeOptions[3]]
        XCTAssertTrue(filter.matches(fund, frequency: nil, yield: 5, fee: 1.5))
        XCTAssertFalse(filter.matches(fund, frequency: nil, yield: 5, fee: 0.1))
        XCTAssertEqual(filter.chips, [FundFilter.yieldOptions[2], FundFilter.feeOptions[1], FundFilter.feeOptions[3]])
        filter.remove(FundFilter.yieldOptions[2])
        XCTAssertTrue(filter.yieldBands.isEmpty)
        XCTAssertFalse(filter.isEmpty)
    }

    /// Every group of 完整分類 turns its first option on and clears it again; only the two bands are 口袋會員's.
    func testEveryGroupTogglesAndClears() {
        for group in FilterGroup.allCases {
            var filter = FundFilter()
            let option = group.options[0]
            group.toggle(&filter, option)
            XCTAssertTrue(group.isOn(filter, option), group.title)
            XCTAssertFalse(group.isEmpty(filter), group.title)
            group.toggle(&filter, nil)
            XCTAssertTrue(filter.isEmpty, "\(group.title) clears")
        }
        XCTAssertEqual(FilterGroup.allCases.filter { $0.memberOnly }, [.yield, .fee])
        XCTAssertNotNil(FilterGroup.fee.note)
        XCTAssertNil(FilterGroup.market.note)
    }

    /// Codes that start with the query, then codes that contain it, then names; each fund once, chosen ones left out.
    func testFundPickerOrder() {
        let funds = [Fund(id: "0050", name: "元大台灣50", strategy: .saving),
                     Fund(id: "00850", name: "元大臺灣ESG永續", strategy: .unclassified),
                     Fund(id: "006208", name: "富邦台50", strategy: .saving),
                     Fund(id: "00981A", name: "主動統一台股增長", strategy: .unclassified),
                     Fund(id: "0050", name: "元大台灣50", strategy: .saving)]
        XCTAssertEqual(FundPickerSheet.matches("", in: funds).map(\.id), ["0050", "00850", "006208", "00981A"])
        XCTAssertEqual(FundPickerSheet.matches("50", in: funds).map(\.id), ["0050", "00850", "006208"])
        XCTAssertEqual(FundPickerSheet.matches("富邦台", in: funds).map(\.id), ["006208"])
        XCTAssertEqual(FundPickerSheet.matches("981a", in: funds).map(\.id), ["00981A"])
        XCTAssertEqual(FundPickerSheet.matches(" ", in: funds, excluded: ["0050", "00850"]).map(\.id), ["006208", "00981A"])
    }

    /// Each series has its rule, a fund's reason names its series, and none of the old labels are left in the copy.
    func testSeriesBasisWords() {
        XCTAssertEqual(Set(SeriesBasis.rules.map { $0.series }), Set(DexSeries.allCases))
        let funds = [Fund(id: "0050", name: "元大台灣50", strategy: .saving), Fund(id: "0056", name: "元大高股息", strategy: .income),
                     Fund(id: "00679B", name: "元大美債20年", strategy: .unclassified),
                     Fund(id: "00881", name: "國泰台灣5G+", strategy: .unclassified)]
        for fund in funds {
            let reason = SeriesBasis.reason(fund)
            XCTAssertTrue(reason.contains("「\(DexSeries.of(fund).rawValue)」"), reason)
            XCTAssertFalse(reason.hasSuffix("："), "\(fund.id) has its rule")
        }
        for rule in SeriesBasis.rules {
            for word in ["存錢筒", "印鈔機", "老虎機"] { XCTAssertFalse(rule.text.contains(word)) }
        }
    }
}
