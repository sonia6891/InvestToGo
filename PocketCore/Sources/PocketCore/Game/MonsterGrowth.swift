import Foundation

/// 一支 ETF 的持股摘要：怪獸成長模型的唯一輸入。App 層負責從持股與配息紀錄彙總，核心層不碰資料來源，
/// 所以同一份邏輯能在 Linux 上以單元測試驗證（企劃 1：怪獸與真實持股連動）。
struct MonsterHoldingSummary: Equatable {
    /// 持有股數（同一代號多筆持股合計，含零股）。
    var shares: Double
    /// 目前市值（台幣）。沒有報價時 App 層以成本代替，所以這裡只要求是個非負的有限數。
    var marketValue: Double
    /// 歷來實際入帳的配息合計（台幣）：只算已入帳，預估與已公告未入帳的不算養分。
    var totalDividendsReceived: Double

    init(shares: Double = 0, marketValue: Double = 0, totalDividendsReceived: Double = 0) {
        // 髒資料（負數、NaN、無限大）一律當 0：成長階段寧可保守，也不要因為一筆壞資料跳級。
        self.shares = Self.clean(shares)
        self.marketValue = Self.clean(marketValue)
        self.totalDividendsReceived = Self.clean(totalDividendsReceived)
    }

    private static func clean(_ value: Double) -> Double { value.isFinite && value > 0 ? value : 0 }
}

/// 怪獸的成長階段，只由「你真的存了多少」決定：股數、市值與累積領息都是使用者自己累積出來的，
/// 不是運氣。rawValue 即階段序，UI 以它決定體型大小與光環強度。
enum MonsterStage: Int, CaseIterable, Comparable {
    case unheld = 0
    case seedling = 1
    case growing = 2
    case mature = 3
    case ultimate = 4

    static func < (lhs: MonsterStage, rhs: MonsterStage) -> Bool { lhs.rawValue < rhs.rawValue }

    /// 畫面上給使用者看的階段名。
    var label: String {
        switch self {
        case .unheld: return "未持有"
        case .seedling: return "幼苗"
        case .growing: return "成長"
        case .mature: return "成熟"
        case .ultimate: return "完全體"
        }
    }

    /// 下一階段；完全體沒有下一階。
    var next: MonsterStage? { MonsterStage(rawValue: rawValue + 1) }
}

enum MonsterGrowth {
    // MARK: 門檻（設計理由）
    //
    // 每個門檻都用「或」連接兩條路：市值路線獎勵投入的金額，領息路線獎勵時間與耐心。存股的本質是
    // 長期累積，只看市值，領息型 ETF 的長期持有者會因為股價不漲而永遠升不了級，所以領息必須是
    // 一條獨立的路。股數路線只出現在幼苗→成長：台股一張＝1,000 股是使用者最有感的第一個里程碑；
    // 之後改看市值與領息，避免高價股與低價股因為股價不同而門檻不公平。
    /// 成長：持有滿一張（1,000 股）。
    static let growingShares = 1_000.0
    /// 成長：市值 5 萬。湊不到一張高價 ETF 時，金額達標也算跨過新手門檻。
    static let growingValue = 50_000.0
    /// 成熟：市值 20 萬。
    static let matureValue = 200_000.0
    /// 成熟：累積領息 1 萬，大約是「被動收入第一次有感」的數字。
    static let matureDividends = 10_000.0
    /// 完全體：市值 50 萬。
    static let ultimateValue = 500_000.0
    /// 完全體：累積領息 3 萬。
    static let ultimateDividends = 30_000.0

    /// 往下一階段的進度：目前階段、下一階段、完成比例（0…1，以最接近達標的那條路計），
    /// 以及每條路各還差多少，供 UI 顯示「再存約 X 元進化」。
    struct Progress: Equatable {
        var stage: MonsterStage
        /// nil 表示已是完全體。
        var next: MonsterStage?
        /// 往下一階段的完成比例；完全體為 1。
        var fraction: Double
        /// 市值路線還差的金額；該階段沒有市值路線、或已達標時為 0。
        var valueShortfall: Double
        /// 股數路線還差的股數；只有未持有→幼苗與幼苗→成長有股數路線，其餘為 0。
        var sharesShortfall: Double
        /// 領息路線還差的金額；成長以前的階段沒有領息路線，為 0。
        var dividendsShortfall: Double
    }

    /// 這支怪獸現在的階段。前提是真的持有（shares > 0）：賣光了就回到未持有——累積領息是過去的
    /// 成就，不該讓一支已經不在口袋裡的怪獸停在完全體；但只要還持有，哪怕只剩零股，領息照常計入，
    /// 所以沒有報價（市值 0）時，光靠領息也能升到成熟、完全體。
    static func stage(for summary: MonsterHoldingSummary) -> MonsterStage {
        guard summary.shares > 0 else { return .unheld }
        if summary.marketValue >= ultimateValue || summary.totalDividendsReceived >= ultimateDividends { return .ultimate }
        if summary.marketValue >= matureValue || summary.totalDividendsReceived >= matureDividends { return .mature }
        if summary.shares >= growingShares || summary.marketValue >= growingValue { return .growing }
        return .seedling
    }

    static func progress(for summary: MonsterHoldingSummary) -> Progress {
        let stage = stage(for: summary)
        guard let next = stage.next else {
            return Progress(stage: stage, next: nil, fraction: 1, valueShortfall: 0, sharesShortfall: 0, dividendsShortfall: 0)
        }
        switch next {
        case .seedling:
            // 未持有→幼苗沒有中間進度：買進第一股就喚醒，sharesShortfall 的 1 代表「第一股」。
            return Progress(stage: stage, next: next, fraction: 0, valueShortfall: 0, sharesShortfall: 1, dividendsShortfall: 0)
        case .growing:
            return Progress(stage: stage, next: next,
                            fraction: min(1, max(summary.shares / growingShares, summary.marketValue / growingValue)),
                            valueShortfall: max(0, growingValue - summary.marketValue),
                            sharesShortfall: max(0, growingShares - summary.shares),
                            dividendsShortfall: 0)
        case .mature:
            return Progress(stage: stage, next: next,
                            fraction: min(1, max(summary.marketValue / matureValue, summary.totalDividendsReceived / matureDividends)),
                            valueShortfall: max(0, matureValue - summary.marketValue),
                            sharesShortfall: 0,
                            dividendsShortfall: max(0, matureDividends - summary.totalDividendsReceived))
        case .ultimate:
            return Progress(stage: stage, next: next,
                            fraction: min(1, max(summary.marketValue / ultimateValue, summary.totalDividendsReceived / ultimateDividends)),
                            valueShortfall: max(0, ultimateValue - summary.marketValue),
                            sharesShortfall: 0,
                            dividendsShortfall: max(0, ultimateDividends - summary.totalDividendsReceived))
        case .unheld:
            // next 只會是目前階段的下一階，unheld 沒有前一階，不可能成為 next。
            return Progress(stage: stage, next: next, fraction: 0, valueShortfall: 0, sharesShortfall: 0, dividendsShortfall: 0)
        }
    }
}
