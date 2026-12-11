import XCTest
@testable import PocketCore

final class IndustryExposureTests: XCTestCase {
    private func json(_ text: String) -> Data { Data(text.utf8) }

    func testBreakdownGroupsByIndustryAndKeepsUnknownApart() {
        let rows = [
            ExposureRow(symbol: "2330", name: "台積電", value: 600, funds: ["0050"]),
            ExposureRow(symbol: "2454", name: "聯發科", value: 200, funds: ["0050"]),
            ExposureRow(symbol: "2881 TT", name: "富邦金", value: 150, funds: ["0056"]),
            ExposureRow(symbol: "AAPL US", name: "Apple", value: 50, funds: ["00646"]),
            ExposureRow(symbol: "9999", name: "零", value: 0, funds: ["0050"]),
        ]
        let industry = ["2330": "24", "2454": "24", "2881": "17"]
        let shares = IndustryExposure.breakdown(rows) { code in industry[code].map(ValuationCore.industryName) }
        XCTAssertEqual(shares.map(\.name), ["半導體業", "金融保險", IndustryExposure.unknown])
        XCTAssertEqual(shares[0].value, 800, accuracy: 1e-9)
        XCTAssertEqual(shares[0].stocks, 2)
        XCTAssertEqual(shares[2].value, 50, accuracy: 1e-9)
    }

    func testStockLookupInvertsTheSavedHoldings() {
        let components = [
            "0050": ComponentSnapshot(symbol: "0050", date: "2026-12-04", components: [
                FundComponent(symbol: "2330", name: "台積電", weight: 58), FundComponent(symbol: "2317", name: "鴻海", weight: 5)]),
            "0056": ComponentSnapshot(symbol: "0056", date: "2026-12-03", components: [
                FundComponent(symbol: "2317 TT", name: "鴻海", weight: 2), FundComponent(symbol: "2317", name: nil, weight: 1)]),
            "00878": ComponentSnapshot(symbol: "00878", date: "2026-12-04", components: [
                FundComponent(symbol: "2330", name: nil, weight: 1)]),
        ]
        let byCode = StockLookup.search("2317", in: components)
        XCTAssertEqual(byCode.first?.symbol, "2317")
        XCTAssertEqual(byCode.first?.name, "鴻海")
        XCTAssertEqual(byCode.first?.holders.map(\.fund), ["0050", "0056"])
        XCTAssertEqual(byCode.first?.holders.last?.weight ?? 0, 3, accuracy: 1e-9, "Two lines of one fund are summed")
        XCTAssertEqual(byCode.first?.holders.last?.date, "2026-12-03")
        let byName = StockLookup.search("台積", in: components)
        XCTAssertEqual(byName.map(\.symbol), ["2330"])
        XCTAssertEqual(byName.first?.holders.map(\.fund), ["0050"], "A line without a name is found by code only")
        XCTAssertEqual(StockLookup.search("2330", in: components).first?.holders.map(\.fund), ["0050", "00878"])
        XCTAssertTrue(StockLookup.search("  ", in: components).isEmpty)
        XCTAssertTrue(StockLookup.search("2", in: components).isEmpty, "One character is too short for a code prefix")
    }

    func testDecodesTheExchangeValuationTables() throws {
        let twse = try ValuationCore.decodeTWSE(json("""
        [{"Date":"1151204","Code":"2330","Name":"台積電","PEratio":"24.50","DividendYield":"1.35","PBratio":"6.80"},
         {"Date":"1151204","Code":"2409","Name":"友達","PEratio":"","DividendYield":"0.00","PBratio":"0.75"},
         {"Date":"1151204","Code":"","Name":"空白","PEratio":"1","DividendYield":"1","PBratio":"1"}]
        """))
        XCTAssertEqual(twse.date, "2026-12-04")
        XCTAssertEqual(twse.stocks["2330"], StockValuation(pe: 24.5, pb: 6.8, yield: 1.35))
        XCTAssertEqual(twse.stocks["2409"], StockValuation(pe: nil, pb: 0.75, yield: 0))
        XCTAssertEqual(twse.stocks.count, 2)
        let tpex = try ValuationCore.decodeTPEx(json("""
        [{"Date":"1151204","SecuritiesCompanyCode":"6488","CompanyName":"環球晶","PriceEarningRatio":"18.2","YieldRatio":"3.1","PriceBookRatio":"2.4"}]
        """))
        XCTAssertEqual(tpex.stocks["6488"], StockValuation(pe: 18.2, pb: 2.4, yield: 3.1))
        XCTAssertThrowsError(try ValuationCore.decodeTWSE(json("{\"stat\":\"error\"}")))
        XCTAssertThrowsError(try ValuationCore.decodeTPEx(json("[{\"x\":\"1\"}]")), "Rows without the columns are not an empty table")
        XCTAssertEqual(try ValuationCore.decodeTWSE(json("[]")).stocks.count, 0)
    }

    func testDecodesTheCompanyLists() throws {
        let twse = try ValuationCore.decodeCompanies(json("""
        [{"公司代號":"2330","公司簡稱":"台積電","產業別":"24"},{"公司代號":"1101","公司簡稱":"台泥","產業別":"01"}]
        """), market: "TWSE")
        XCTAssertEqual(twse, ["2330": "24", "1101": "01"])
        let tpex = try ValuationCore.decodeCompanies(json("""
        [{"SecuritiesCompanyCode":"6488","CompanyAbbreviation":"環球晶","SecuritiesIndustryCode":"24"}]
        """), market: "TPEx")
        XCTAssertEqual(tpex, ["6488": "24"])
        XCTAssertThrowsError(try ValuationCore.decodeCompanies(json("[{\"x\":\"1\"}]"), market: "TWSE"))
        XCTAssertEqual(ValuationCore.industryName("24"), "半導體業")
        XCTAssertEqual(ValuationCore.industryName("77"), "其他業")
    }
}
