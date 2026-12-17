package com.sonia.etftogo.core.models

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** The 怪獸會員 features: each member screen is wrapped in a lock with its feature, which supplies the card's title and pitch. */
@Serializable
enum class MemberFeature(val title: String, val pitch: String) {
    @SerialName("overlap") OVERLAP("重疊成分", "持有的 ETF 重複買了哪些股票"),
    @SerialName("activeTracking") ACTIVE_TRACKING("主動式追蹤", "主動式 ETF 的持股增減與權重變化"),
    @SerialName("scenarios") SCENARIOS("多情境試算", "保守、基準、樂觀與壓力測試四種情境"),
    @SerialName("goalPlanner") GOAL_PLANNER("存錢目標反推", "從目標金額算出每月要投多少"),
    @SerialName("report") REPORT("怪獸月報／年報", "整理每月、每年的領息與習慣"),
    @SerialName("backtest") BACKTEST("回測", "幾年前開始每月投，現在是多少"),
    @SerialName("priceAlerts") PRICE_ALERTS("到價提醒", "價格到了就通知你"),
    @SerialName("valueAnalysis") VALUE_ANALYSIS("ETF 價值分析", "成分股加權的本益比、淨值比與殖利率"),
    @SerialName("reverseLookup") REVERSE_LOOKUP("成分股反查", "一檔股票被哪些 ETF 持有"),
    @SerialName("industry") INDUSTRY("產業分布", "ETF 的成分股分在哪些產業"),
    ;

    /** The Swift case name, as kept in backups and in the 7 days' record (`MemberOpenRecord.used`). */
    val rawValue: String get() = serializer().descriptor.getElementName(ordinal)
}
