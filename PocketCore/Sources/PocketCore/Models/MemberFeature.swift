import Foundation

/// The 怪獸會員 features: each member screen is wrapped in `MemberLock` with its feature, which supplies the lock card's
/// title and pitch. `valueAnalysis`, `reverseLookup` and `industry` are for the research screens being added (spec
/// 11-11 P4, P5); 會員's tool list shows a feature only once it has a screen to open (`MemberTools`), so a case here
/// promises nothing by itself.
enum MemberFeature: String, CaseIterable, Codable {
    case overlap, activeTracking, scenarios, goalPlanner, report, backtest, priceAlerts
    case valueAnalysis, reverseLookup, industry

    var title: String {
        switch self {
        case .overlap: return "重疊成分"
        case .activeTracking: return "主動式追蹤"
        case .scenarios: return "多情境試算"
        case .goalPlanner: return "存錢目標反推"
        case .report: return "怪獸月報／年報"
        case .backtest: return "回測"
        case .priceAlerts: return "到價提醒"
        case .valueAnalysis: return "ETF 價值分析"
        case .reverseLookup: return "成分股反查"
        case .industry: return "產業分布"
        }
    }

    var pitch: String {
        switch self {
        case .overlap: return "持有的 ETF 重複買了哪些股票"
        case .activeTracking: return "主動式 ETF 的持股增減與權重變化"
        case .scenarios: return "保守、基準、樂觀與壓力測試四種情境"
        case .goalPlanner: return "從目標金額算出每月要投多少"
        case .report: return "整理每月、每年的領息與習慣"
        case .backtest: return "幾年前開始每月投，現在是多少"
        case .priceAlerts: return "價格到了就通知你"
        case .valueAnalysis: return "成分股加權的本益比、淨值比與殖利率"
        case .reverseLookup: return "一檔股票被哪些 ETF 持有"
        case .industry: return "ETF 的成分股分在哪些產業"
        }
    }
}
