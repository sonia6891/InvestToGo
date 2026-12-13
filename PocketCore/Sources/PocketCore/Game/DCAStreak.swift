import Foundation

/// 定期定額連勝與回補（企劃 2：連勝機制）。只做計算、不碰資料：輸入是「有買入紀錄的月份」與「已標記回補的月份」，
/// 月份一律台北時間曆月（`YearMonth`）。規則刻意簡單、可預期，全部寫在這裡，UI 與文件都照這份：
///
/// - 一個月有買入紀錄，或被標記回補，就算「有投入」（covered）。
/// - 目前連勝：連續有投入的月份，數到本月；本月還沒投入不算中斷，改數到上個月為止的那一段
///   （和 `GameState.streak` 的慣例一致）。上個月也沒投入，連勝就是 0，已經結束。
/// - 回補是使用者對自己紀錄的更正說明：「那個月其實有投入，只是忘了記。」它不給經驗、不改買入紀錄，
///   只影響連勝的顯示，而且連勝會如實標示含幾次回補，不假裝全是按月買的。
/// - 一個回補月份要成立，之後必須真的有一筆買入紀錄（`buyMonths` 裡有在它之後的月份）：
///   回補是把「之後那筆買入」認給漏掉的月份，沒有後來的買入就沒有東西可以認。
///   本月不能回補（還沒過完，不算漏）；未來的買入紀錄不算數（先不拿明天的紀錄補今天的連勝）。
/// - 回補候選（UI 提示卡出現的唯一時機）：目前連勝段起點的上一個月。那個月沒投入、它之前還有更早的
///   投入紀錄、它之後有真實買入——補上它，兩段連勝就接成一段。一次只提示一個月，補完再重算，
///   下一個缺口若符合條件會再提示。連勝已結束（0）時不提示：先重新開始買，提示自然會回來。
enum DCAStreak {
    struct Report: Equatable {
        /// 有沒有任何真實買入紀錄。false 時 UI 顯示空狀態，不顯示連勝與回補提示。
        var hasHistory: Bool
        /// 目前連勝月數，含回補。
        var currentStreak: Int
        /// 目前連勝段裡，有幾個月是靠回補補上的。
        var currentStreakBackfills: Int
        /// 最長連勝月數，含回補。
        var longestStreak: Int
        /// 本月有沒有買入紀錄。
        var investedThisMonth: Bool
        /// 有投入的月份（買入 ∪ 成立的回補），給 UI 畫月份格用。
        var coveredMonths: Set<YearMonth>
        /// 成立的回補月份（`coveredMonths` 的子集），給 UI 標示用。
        var backfilledMonths: Set<YearMonth>
        /// 現在可以回補的那一個月；不符合條件時為 nil，UI 不顯示提示卡。
        var backfillCandidate: YearMonth?
    }

    static func report(buyMonths: Set<YearMonth>, backfilledMonths: Set<YearMonth>, now: Date) -> Report {
        let this = YearMonth(now)
        // 未來的買入紀錄不算數：可能只是日期打錯，先不讓它拉高連勝。
        let bought = buyMonths.filter { $0 <= this }
        // 回補要成立：月份已完全過去，而且之後真的有一筆買入可以認給它。
        let backfilled = backfilledMonths.filter { month in month < this && bought.contains { $0 > month } }
        let covered = bought.union(backfilled)
        guard !bought.isEmpty else {
            return Report(hasHistory: false, currentStreak: 0, currentStreakBackfills: 0, longestStreak: 0,
                          investedThisMonth: false, coveredMonths: [], backfilledMonths: [], backfillCandidate: nil)
        }
        // 目前連勝段：本月有投入就從本月往回數；本月還沒投入，就從上個月往回數（本月不算中斷）。
        var current = 0
        var currentBackfills = 0
        var runStart: YearMonth?
        var cursor = covered.contains(this) ? this : this.previous()
        if covered.contains(cursor) {
            runStart = cursor
            while covered.contains(cursor) {
                current += 1
                if backfilled.contains(cursor) { currentBackfills += 1 }
                runStart = cursor
                cursor = cursor.previous()
            }
        }
        // 最長連勝：把有投入的月份從頭數一次。
        var longest = 0
        var run = 0
        var month = covered.min() ?? this
        while month <= this {
            if covered.contains(month) { run += 1; longest = max(longest, run) } else { run = 0 }
            month = month.next()
        }
        // 回補候選：目前連勝段起點的上一個月，而且它之前還有更早的投入（有東西可以接回去）、
        // 之後有真實買入（有東西可以認）。連勝段不存在（已結束）時沒有候選。
        var candidate: YearMonth?
        if let start = runStart {
            let gap = start.previous()
            if covered.contains(where: { $0 < gap }) && bought.contains(where: { $0 > gap }) { candidate = gap }
        }
        return Report(hasHistory: true,
                      currentStreak: current,
                      currentStreakBackfills: currentBackfills,
                      longestStreak: longest,
                      investedThisMonth: bought.contains(this),
                      coveredMonths: covered,
                      backfilledMonths: backfilled,
                      backfillCandidate: candidate)
    }
}
