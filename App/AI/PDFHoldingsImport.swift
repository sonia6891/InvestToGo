import Foundation

/// Reads holdings from the text of a 集保 (TDCC) statement PDF by rules, on this phone: each listed ETF code and the
/// balance (餘額) beside it. A statement shows shares, never what they cost, so every row comes back without a cost.
///
/// The layouts handled, as PDFKit's text gives them:
/// - a table: titles on one line (證券代號 證券名稱 上月餘額 本月增加 本月減少 本月餘額), a row per code; the balance is the
///   figure under the balance title, counting the figures from the right;
/// - labelled lines: 證券代號 0050 … 餘額 1,000;
/// - a ledger: rows dated 113/11/05 under a code, each with the balance after it; the last row's balance counts.
/// A code missing from the ETF list (a stock, say) closes the row before it, so its figures never land on an ETF.
/// Total lines (合計、總計、小計) belong to no code. Nothing is guessed: a row whose balance cannot be told apart is
/// dropped, and the screen offers the AI reading or typing it in.
enum TDCCStatement {
    /// Titles of the balance column (shares held after the period).
    static let balanceTitles: Set<String> = ["餘額", "本月餘額", "本日餘額", "庫存餘額", "集保餘額", "期末餘額", "結存", "結存股數", "股數",
                                             "庫存股數", "持有股數", "集保股數", "集保庫存", "現股庫存", "庫存數量", "持有數量", "集保庫存股數"]
    /// Titles of a balance counted in 張 (1,000 shares).
    static let lotTitles: Set<String> = ["張數", "庫存張數", "持有張數"]
    /// Titles of other figures on the same row: movements, the previous balance, prices and values.
    static let figureTitles: Set<String> = ["上月餘額", "前月餘額", "前日餘額", "上期餘額", "期初餘額", "本月增加", "本月減少", "本日增加", "本日減少",
                                            "增加", "減少", "存入", "領出", "轉入", "轉出", "數量", "異動股數", "異動數量", "參考市價", "參考價",
                                            "市價", "收盤價", "參考市值", "市值", "金額"]
    /// Titles of the code and the name columns.
    static let codeTitles: Set<String> = ["證券代號", "股票代號", "代號", "代碼", "證券代碼"]
    static let nameTitles: Set<String> = ["證券名稱", "股票名稱", "名稱", "有價證券名稱"]

    private enum Column: Equatable { case code, name, balance, lots, figure, text }

    static func parse(_ lines: [String], in listing: ScreenshotImport.Listing) -> [ScreenshotImport.Row] {
        var order: [String] = []
        var shares: [String: Double] = [:]
        var current: String?
        var header: [Column]?
        for line in lines {
            let words = tokens(line)
            guard !words.isEmpty else { continue }
            if words.contains(where: { $0.contains("合計") || $0.contains("總計") || $0.contains("小計") }) { current = nil; continue }
            if let columns = headerColumns(words) { header = columns; continue }
            let found = holding(in: words, listing)
            if let found {
                current = found.code
                if !order.contains(found.code) { order.append(found.code) }
            } else if unlisted(words) {
                current = nil
                continue
            }
            guard let code = current else { continue }
            // Figures after the code, or the whole line when it names no code (a ledger row or a labelled line). A
            // later balance of the same code replaces an earlier one: a ledger's last row is the balance now.
            let start: Int = found.map { (hit: Found) -> Int in hit.index + 1 } ?? 0
            let rest: [String] = Array(words[start...])
            let dated = rest.first.map(isDate) == true
            if let value = balance(in: rest, header: header, named: found != nil, dated: dated) {
                shares[code] = value
            }
        }
        return order.compactMap { code in
            guard let value = shares[code], value > 0 else { return nil }
            return ScreenshotImport.Row(symbol: code, shares: value)
        }
    }

    /// The balance a line gives: a balance title with its figure beside it; else, under a row of titles, the figure in
    /// the balance column; else the one figure written in 股 or 張; else the line's only figure. A line that names no
    /// code counts only when it is labelled, or dated (a ledger row) with at least two figures under the titles, so a
    /// page number or a stray figure never becomes a balance.
    private static func balance(in words: [String], header: [Column]?, named: Bool, dated: Bool) -> Double? {
        for j in words.indices.dropLast() {
            let title = words[j]
            guard balanceTitles.contains(title) || lotTitles.contains(title), let figure = amount(words[j + 1]) else { continue }
            return heldShares(figure, lots: lotTitles.contains(title))
        }
        guard named || dated else { return nil }
        let figures = words.compactMap(amount)
        guard !figures.isEmpty else { return nil }
        if let header {
            let numeric = header.filter { $0 == .balance || $0 == .lots || $0 == .figure }
            if let at = numeric.firstIndex(where: { $0 == .balance || $0 == .lots }) {
                let lots = numeric[at] == .lots
                // Figures line up with the titles; a row with a blank cell still has its balance last when the balance
                // is the last column.
                if figures.count == numeric.count {
                    return heldShares(figures[at], lots: lots)
                }
                if at == numeric.count - 1, named || figures.count >= 2, let last = figures.last {
                    return heldShares(last, lots: lots)
                }
                return nil
            }
        }
        guard named else { return nil }
        let marked = figures.filter { $0.unit }
        if marked.count == 1 { return heldShares(marked[0], lots: false) }
        if figures.count == 1 { return heldShares(figures[0], lots: false) }
        return nil
    }

    /// The shares a figure stands for: counted in 張 (1,000 shares) when its column or its own unit says so. Typed
    /// step by step: the ternary on literals inside the product was slow for the type checker at each call.
    private static func heldShares(_ figure: Figure, lots: Bool) -> Double? {
        let factor: Double = lots || figure.lots ? 1000 : 1
        let product: Double = figure.number * factor
        return whole(product)
    }

    /// A share count is a whole number; anything else (a price) is not a balance.
    private static func whole(_ value: Double) -> Double? {
        let integral: Bool = value.isFinite && value >= 0 && value == value.rounded() && value < 1e10
        return integral ? value : nil
    }

    /// A row of titles: two or more known titles and no figures. Words that are no known title are text columns.
    private static func headerColumns(_ words: [String]) -> [Column]? {
        var known = 0
        var columns: [Column] = []
        for word in words {
            if amount(word) != nil || DataChecks.code(word.uppercased()) { return nil }
            let column: Column
            if codeTitles.contains(word) { column = .code } else if nameTitles.contains(word) { column = .name }
            else if balanceTitles.contains(word) { column = .balance } else if lotTitles.contains(word) { column = .lots }
            else if figureTitles.contains(word) { column = .figure } else { column = .text }
            if column != .text { known += 1 }
            columns.append(column)
        }
        return known >= 2 && columns.contains(where: { $0 == .balance || $0 == .lots }) ? columns : nil
    }

    private struct Found { var index: Int; var code: String }

    /// The ETF a line names: a listed code, else a word that is exactly one listed name.
    private static func holding(in words: [String], _ listing: ScreenshotImport.Listing) -> Found? {
        for (i, word) in words.enumerated() {
            let upper = word.uppercased()
            if DataChecks.code(upper) && listing.knows(upper) { return Found(index: i, code: upper) }
        }
        for (i, word) in words.enumerated() where ideographs(word) >= 2 {
            let codes = listing.exact(word)
            if codes.count == 1 { return Found(index: i, code: codes[0]) }
        }
        return nil
    }

    /// A code missing from the ETF list beside a name: a holding this import does not take.
    private static func unlisted(_ words: [String]) -> Bool {
        words.indices.contains { (i: Int) -> Bool in
            guard DataChecks.code(words[i].uppercased()) else { return false }
            let beside: [Int] = [i - 1, i + 1]
            return beside.contains { (j: Int) -> Bool in words.indices.contains(j) && ideographs(words[j]) >= 2 }
        }
    }

    /// 113/11/05, 2024-11-05 or 11/05: a ledger row's date.
    static func isDate(_ word: String) -> Bool {
        word.range(of: #"^[0-9]{2,4}[/.\-][0-9]{1,2}([/.\-][0-9]{1,2})?$"#, options: .regularExpression) != nil
    }

    private struct Figure { var number: Double; var lots: Bool; var unit: Bool }

    /// A plain figure such as 1,000, 1000股 or 2張; dates, signed figures and percentages are not.
    private static func amount(_ word: String) -> Figure? {
        var text = word
        var lots = false
        var unit = false
        if text.hasSuffix("張") { lots = true; unit = true; text.removeLast() } else if text.hasSuffix("股") { unit = true; text.removeLast() }
        guard text.range(of: #"^([0-9]{1,3}(,[0-9]{3})+|[0-9]+)(\.[0-9]+)?$"#, options: .regularExpression) != nil,
              let number = Double(text.replacingOccurrences(of: ",", with: "")), number.isFinite else { return nil }
        return Figure(number: number, lots: lots, unit: unit)
    }

    private static func ideographs(_ text: String) -> Int { text.unicodeScalars.filter { $0.properties.isIdeographic }.count }

    /// Every title, longest first, as one regular-expression alternation. Built in typed steps: as one chain inside a
    /// `+` concatenation in the array literal below it is slow for the type checker.
    private static let titleAlternation: String = {
        let titles: Set<String> = balanceTitles.union(lotTitles).union(figureTitles)
        let longestFirst: [String] = titles.sorted { (a: String, b: String) -> Bool in a.count > b.count }
        return longestFirst.joined(separator: "|")
    }()

    private static let rewrites: [(String, String)] = [
        (#"[(（]([0-9]{4,6}[A-Z]?)[)）]"#, " $1 "),                                      // 元大台灣50(0050)
        (#"(?<![0-9,.])([0-9]{4,6}[A-Z]?)(?=\p{Han})(?![股張])(?!元(?!大))"#, "$1 "),     // 0050元大台灣50
        (#"(?<=\p{Han})(?=[0-9]{4,6}[A-Z]?(?![0-9,.]))"#, " "),                           // 元大台灣50 written before its code
        ("(" + titleAlternation + ")(?=[0-9])", "$1 "),                                     // 餘額1,000
    ]

    /// The words of a line: full-width digits, letters and punctuation made plain, colons made spaces, codes split
    /// from names and titles from their figures.
    static func tokens(_ line: String) -> [String] {
        var scalars = String.UnicodeScalarView()
        for scalar in line.unicodeScalars {
            switch scalar.value {
            case 0xFF1A, 0x3A, 0x3000: scalars.append(" ")
            case 0xFF01...0xFF5E: scalars.append(Unicode.Scalar(scalar.value - 0xFEE0)!)
            default: scalars.append(scalar)
            }
        }
        var text = String(scalars)
        for (pattern, template) in rewrites { text = text.replacingOccurrences(of: pattern, with: template, options: .regularExpression) }
        return text.split(whereSeparator: { $0.isWhitespace }).map(String.init)
    }
}

/// 集保 PDF 匯入's steps around the rules: the drafts the broker import checks, what is sent to the AI when the rules
/// find nothing, and what to fix before the preview.
enum PDFHoldings {
    /// What the rules read from the file (a statement is a few pages; more is not a statement).
    static let readLimit = 200_000
    /// What the AI reading is sent at most, in UTF-16 units: the Edge Function's LIMITS.pdfText, which keeps it all.
    /// A statement's few pages fit; a longer text is cut at a line (`aiText`) and the screen says so.
    static let textLimit = 10_000

    /// The rules' rows, from the plain page text or, when that finds nothing, the line-by-line text.
    static func found(_ texts: [String], in listing: ScreenshotImport.Listing) -> [ScreenshotImport.Row] {
        for text in texts {
            let rows = TDCCStatement.parse(text.components(separatedBy: .newlines), in: listing)
            if !rows.isEmpty { return rows }
        }
        return []
    }

    /// One draft per row: the code and the shares, the cost left for the person (a statement has none).
    static func drafts(_ rows: [ScreenshotImport.Row]) -> [ScreenshotImport.Draft] {
        rows.map { ScreenshotImport.Draft($0) }
    }

    /// The AI's lots as drafts, ETF codes only; `left` counts the lots dropped for a code missing from the list. A
    /// cost the text gave is a price per share.
    static func drafts(_ lots: [AIHoldingLots.Lot], knows: (String) -> Bool) -> (drafts: [ScreenshotImport.Draft], left: Int) {
        var drafts: [ScreenshotImport.Draft] = []
        var left = 0
        for lot in lots {
            let code = lot.code.trimmingCharacters(in: .whitespacesAndNewlines).uppercased()
            guard DataChecks.code(code), knows(code), lot.shares > 0 else { left += 1; continue }
            var draft = ScreenshotImport.Draft()
            draft.symbol = code
            // Written as the import reads them ("." for the point); the screen shows them the region's way (`regional()`).
            draft.shares = plain(lot.shares)
            if lot.unitCost > 0 {
                draft.cost = plain(lot.unitCost)
                draft.perShare = true
            }
            drafts.append(draft)
        }
        return (drafts, left)
    }

    /// What to fix before the preview, in a statement's words (the broker import's own messages speak of
    /// screenshots); nil when every draft is ready for `BrokerPreview.make`.
    static func problem(_ drafts: [ScreenshotImport.Draft]) -> String? {
        guard !drafts.isEmpty else { return "沒有可以匯入的持股。" }
        for (offset, draft) in drafts.enumerated() {
            let code = draft.symbol.trimmingCharacters(in: .whitespacesAndNewlines).uppercased()
            let place = "第 \(offset + 1) 筆"
            if code.isEmpty { return "\(place)還沒有代號，請填入或刪除這一筆。" }
            guard let count = draft.shareCount, count > 0 else { return "\(place) \(code) 還沒有股數，請對照對帳單填入。" }
            guard let cost = draft.costValue, cost >= 0 else {
                return "\(place) \(code) 還沒有成本。集保對帳單不會寫成本，請填入你買進的\(draft.perShare ? "每股價格" : "總成本")。"
            }
        }
        return nil
    }

    /// 「會送出的資料」 for the AI reading.
    static func lines(file: String, characters: Int, sent: Int? = nil) -> [String] {
        var lines = ["從「\(file)」讀出的文字，共 \(characters) 字（只有文字，不傳檔案本身）"]
        if let sent, sent < characters { lines.append("對帳單很長，只送前 \(sent) 字；後面的內容不會讀到") }
        lines.append("送出是為了找出 ETF 代號與股數，交給你逐筆確認")
        lines.append("不會送出：檔案、PDF 密碼、你的帳號名稱與 e-mail")
        return lines
    }

    /// The text the AI reading is sent: whole lines from the start while they fit `textLimit`, so no row of the
    /// statement is cut in half (a first line longer than that is cut to it); `clipped` when some stays on the phone.
    static func aiText(_ text: String) -> (text: String, clipped: Bool) {
        guard text.utf16.count > textLimit else { return (text, false) }
        var kept: [Substring] = []
        var total = 0
        for line in text.split(separator: "\n", omittingEmptySubsequences: false) {
            let extra: Int = line.utf16.count + (kept.isEmpty ? 0 : 1)
            if total + extra > textLimit { break }
            kept.append(line)
            total += extra
        }
        let sent: String = kept.isEmpty ? AIText.prefix(text, utf16: textLimit) : kept.joined(separator: "\n")
        return (sent, true)
    }

    static func plain(_ value: Double) -> String {
        // Not one ternary: String's many initializers on both sides of it are slow for the type checker.
        let integral: Bool = value == value.rounded() && abs(value) < 1e15
        if integral { return String(Int64(value)) }
        return String(value)
    }
}
