import Foundation

/// The exchanges' free open data behind 價值 and 產業分布: the daily 個股本益比、殖利率及股價淨值比 tables (證交所
/// BWIBBU_ALL, 櫃買中心 上櫃個股本益比分析) and the listed-company lists with each company's industry (證交所
/// t187ap03_L, 櫃買中心 mopsfin_t187ap03_O, the lists WebPreview/build_stocks.py reads too). Requests carry nothing
/// about the person.
enum ValuationCore {
    static let twseURL = URL(string: "https://openapi.twse.com.tw/v1/exchangeReport/BWIBBU_ALL")!
    static let tpexURL = URL(string: "https://www.tpex.org.tw/openapi/v1/tpex_mainboard_peratio_analysis")!
    static let twseCompaniesURL = URL(string: "https://openapi.twse.com.tw/v1/opendata/t187ap03_L")!
    static let tpexCompaniesURL = URL(string: "https://www.tpex.org.tw/openapi/v1/mopsfin_t187ap03_O")!

    /// One exchange's table: stock code → figures, and the trading day it is for (nil when the rows do not say).
    struct Table: Equatable {
        var date: String?
        var stocks: [String: StockValuation]
    }

    /// 證交所: Code, PEratio, DividendYield, PBratio and Date (ROC, "1151204"). A blank or "-" cell is nil.
    static func decodeTWSE(_ bytes: Data) throws -> Table {
        try table(bytes, what: "上市本益比資料", code: ["Code"], pe: ["PEratio"], yield: ["DividendYield"], pb: ["PBratio"])
    }

    /// 櫃買中心: SecuritiesCompanyCode, PriceEarningRatio, YieldRatio, PriceBookRatio and Date. The other spellings are
    /// accepted too, so a renamed column does not lose the whole table.
    static func decodeTPEx(_ bytes: Data) throws -> Table {
        try table(bytes, what: "上櫃本益比資料", code: ["SecuritiesCompanyCode", "Code"],
                  pe: ["PriceEarningRatio", "PEratio"], yield: ["YieldRatio", "DividendYield"], pb: ["PriceBookRatio", "PBratio"])
    }

    /// Stock code → industry code ("24") from 證交所's list (公司代號, 產業別) or 櫃買中心's (SecuritiesCompanyCode,
    /// SecuritiesIndustryCode).
    static func decodeCompanies(_ bytes: Data, market: String) throws -> [String: String] {
        let keys = market == "TPEx" ? ("SecuritiesCompanyCode", "SecuritiesIndustryCode") : ("公司代號", "產業別")
        guard let rows = DataChecks.jsonRows(bytes) else {
            throw AppDataError(market == "TPEx" ? "上櫃公司名單格式不符。" : "上市公司名單格式不符。")
        }
        var out: [String: String] = [:]
        for row in rows {
            guard let raw = text(row, [keys.0]), let code = ValueMetrics.key(raw), let industry = text(row, [keys.1]) else { continue }
            out[code] = industry
        }
        if !rows.isEmpty && out.isEmpty {
            throw AppDataError(market == "TPEx" ? "上櫃公司名單欄位不符。" : "上市公司名單欄位不符。")
        }
        return out
    }

    /// The industry codes both exchanges use, as their lists name them.
    static let industries: [String: String] = [
        "01": "水泥工業", "02": "食品工業", "03": "塑膠工業", "04": "紡織纖維", "05": "電機機械", "06": "電器電纜",
        "08": "玻璃陶瓷", "09": "造紙工業", "10": "鋼鐵工業", "11": "橡膠工業", "12": "汽車工業", "14": "建材營造",
        "15": "航運業", "16": "觀光餐旅", "17": "金融保險", "18": "貿易百貨", "19": "綜合", "20": "其他業",
        "21": "化學工業", "22": "生技醫療業", "23": "油電燃氣業", "24": "半導體業", "25": "電腦及週邊設備業",
        "26": "光電業", "27": "通信網路業", "28": "電子零組件業", "29": "電子通路業", "30": "資訊服務業",
        "31": "其他電子業", "32": "文化創意業", "33": "農業科技業", "34": "電子商務", "35": "綠能環保",
        "36": "數位雲端", "37": "運動休閒", "38": "居家生活", "80": "管理股票", "91": "存託憑證",
    ]

    /// The industry's name; a code missing from the table is 其他業 like the exchanges' own catch-all.
    static func industryName(_ code: String) -> String { industries[code] ?? "其他業" }

    // MARK: Parsing

    private static func table(_ bytes: Data, what: String, code: [String], pe: [String], yield: [String], pb: [String]) throws -> Table {
        guard let rows = DataChecks.jsonRows(bytes) else { throw AppDataError("\(what)格式不符。") }
        var stocks: [String: StockValuation] = [:]
        var date: String?
        for row in rows {
            guard let raw = text(row, code), let symbol = ValueMetrics.key(raw) else { continue }
            stocks[symbol] = StockValuation(pe: number(row, pe), pb: number(row, pb), yield: number(row, yield))
            if date == nil, let day = text(row, ["Date"]) { date = DataChecks.rocDay(day) }
        }
        if !rows.isEmpty && stocks.isEmpty { throw AppDataError("\(what)欄位不符。") }
        return Table(date: date, stocks: stocks)
    }

    /// The first of `keys` with a non-empty value; numbers come back as their text.
    private static func text(_ row: [String: Any], _ keys: [String]) -> String? {
        for key in keys {
            guard let raw = row[key], !(raw is NSNull) else { continue }
            let value = ((raw as? String) ?? "\(raw)").trimmingCharacters(in: .whitespacesAndNewlines)
            if !value.isEmpty { return value }
        }
        return nil
    }

    private static func number(_ row: [String: Any], _ keys: [String]) -> Double? {
        guard let value = text(row, keys), let number = Double(value.replacingOccurrences(of: ",", with: "")),
              number.isFinite, number >= 0 else { return nil }
        return number
    }
}
