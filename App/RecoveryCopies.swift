import Foundation

/// 備份與雲端 › 復原副本: the words for one copy. The copies themselves (`RecoveryCopy`), listing them
/// (`PortfolioStore.recoveryCopies(limit:)`) and restoring one (`restoreRecovery`, an import that keeps a copy of
/// what is here first) live with the records in Models.swift.
enum RecoveryCopies {
    /// The list shows this many, the newest; older copies stay on the phone untouched.
    static let cap = 20

    /// 「持有 3 筆・配息 12 筆・交易 5 筆」.
    static func summary(_ counts: RecoveryCopy.Counts) -> String {
        "持有 \(counts.holdings) 筆・配息 \(counts.dividends) 筆・交易 \(counts.trades) 筆"
    }

    /// 「2026/12/06 21:30」 in the phone's time zone.
    static func dateText(_ date: Date, timeZone: TimeZone = .current) -> String {
        let format = DateFormatter()
        format.locale = Locale(identifier: "en_US_POSIX")
        format.calendar = Calendar(identifier: .gregorian)
        format.timeZone = timeZone
        format.dateFormat = "yyyy/MM/dd HH:mm"
        return format.string(from: date)
    }

    /// What 合併還原 asks before it runs: what the copy holds, and that it merges rather than replaces.
    static func confirmMessage(_ copy: RecoveryCopy) -> String {
        "\(copy.label)・\(dateText(copy.date))\n\(summary(copy.counts))\n合併會更新相同的紀錄、保留其他現有紀錄；還原前會先把目前的資料存成新的復原副本。"
    }
}
