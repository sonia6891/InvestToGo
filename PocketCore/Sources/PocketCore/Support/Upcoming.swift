import Foundation

/// Things written for a later version that do nothing yet: 券商連結設定 in 備份與設定, 外部整合 on 資料狀態, and the
/// achievements no feature counts toward. App Review rejects "coming soon" and non-functional content (guideline
/// 2.1), so none of them is on screen while this is false. The code stays: each one comes back by being finished, not
/// by flipping this for a release.
enum Upcoming {
    static let visible = false
    /// 會員＋AI came back that way: its tools are in the app (App/AI), so the plan is sold and no longer 「即將推出」,
    /// whatever `visible` says. Only this plan: the broker-link placeholders stay behind `visible`.
    static let aiPlan = true
}
