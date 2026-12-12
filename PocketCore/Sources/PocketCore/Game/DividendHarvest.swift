import Foundation

/// 一筆已入帳的配息：股息收成模型的輸入單位。App 層只餵 `status == .paid` 的配息紀錄（預估與已公告
/// 未入帳的不算收成，和怪獸成長的養分規則一致），核心層不碰資料來源，所以同一份邏輯能在 Linux 上
/// 以單元測試驗證（企劃 2：領息具現化）。
struct DividendReceipt: Equatable {
    /// ETF 代號。
    var symbol: String
    /// 入帳日。
    var date: Date
    /// 入帳金額（台幣，扣繳後）。
    var amount: Double

    init(symbol: String, date: Date, amount: Double) {
        self.symbol = symbol
        self.date = date
        // 髒資料（負數、NaN、無限大）一律當 0：收成寧可少算，也不要因為一筆壞資料就多算。
        self.amount = amount.isFinite && amount > 0 ? amount : 0
    }
}

/// 股息收成：把歷來入帳的配息畫成看得見的累積。只用已記錄的數字算，不預測未來配息、不接報價；
/// 沒有入帳紀錄就回報空狀態，UI 不顯示假的 0 元進度。
enum DividendHarvest {
    /// 收成里程碑的固定級距：累積每滿 NT$1,000 一階。這是進度條的刻度，不是使用者的目標，
    /// 所以不用問、不用設定；重點是永遠有下一階看得到，領多少都算數。
    static let milestoneStep = 1_000.0

    /// 一檔 ETF 在累積收成裡占的金額。
    struct Contribution: Equatable {
        var symbol: String
        var amount: Double
        /// 在累積收成裡的比例（0…1）；沒有收成時為 0。
        var fraction: Double
    }

    struct Report: Equatable {
        /// 有沒有任何已入帳配息。false 時 UI 顯示空狀態。
        var hasHarvest: Bool
        /// 歷來累積入帳股息（台幣）。
        var totalReceived: Double
        /// 今年（台北時間）入帳的股息（台幣）。
        var thisYearReceived: Double
        /// 已站上的里程碑金額：累積總額向下取到的級距倍數。
        var milestoneReached: Double
        /// 下一個里程碑金額。
        var nextMilestone: Double
        /// 往下一個里程碑的完成比例（0…1）；剛站上里程碑時為 0。
        var milestoneFraction: Double
        /// 離下一個里程碑還差的金額。
        var milestoneShortfall: Double
        /// 每檔的收成，金額大到小；同額按代號排序，結果固定。
        var contributions: [Contribution]
    }

    static func report(receipts: [DividendReceipt], now: Date, calendar: Calendar = GameRules.taipei) -> Report {
        let valid = receipts.filter { $0.amount > 0 && !$0.symbol.isEmpty }
        let total = valid.reduce(0) { $0 + $1.amount }
        let year = calendar.component(.year, from: now)
        let thisYear = valid.filter { calendar.component(.year, from: $0.date) == year }.reduce(0) { $0 + $1.amount }
        let reached = (total / milestoneStep).rounded(.down) * milestoneStep
        let next = reached + milestoneStep
        var bySymbol: [String: Double] = [:]
        for receipt in valid { bySymbol[receipt.symbol, default: 0] += receipt.amount }
        let contributions = bySymbol
            .map { Contribution(symbol: $0.key, amount: $0.value, fraction: total > 0 ? $0.value / total : 0) }
            .sorted { $0.amount != $1.amount ? $0.amount > $1.amount : $0.symbol < $1.symbol }
        return Report(hasHarvest: total > 0,
                      totalReceived: total,
                      thisYearReceived: thisYear,
                      milestoneReached: reached,
                      nextMilestone: next,
                      milestoneFraction: total > 0 ? (total - reached) / milestoneStep : 0,
                      milestoneShortfall: next - total,
                      contributions: contributions)
    }
}
