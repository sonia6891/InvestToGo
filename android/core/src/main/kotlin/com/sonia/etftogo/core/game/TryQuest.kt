package com.sonia.etftogo.core.game

import java.time.Instant

/**
 * 本月任務每月輪替的「試試○○」（照 iPhone PocketCore/Game/TryQuest.swift，導覽改版草案 2026-12-13）：挑一個這個人還沒
 * 打開過的功能，用月份決定；點了就打開那個功能，打開就算完成，獎勵和其他任務一樣（`GameRules.xp[QUEST_DONE]` 和任務的
 * 訓練點數）。
 *
 * 只列人人都能用的功能：沒有怪獸會員、會員＋AI 的工具，所以會員開始或結束、前 7 天全開結束都不會讓題目變，也不會把人
 * 帶到上鎖畫面。原本三個任務已經會帶去的地方（配息、找 ETF、提醒中心、券商持有資料）不放。順序就是輪替的順序。
 */
enum class TryFeature(val rawValue: String, val title: String) {
    CALCULATOR("calculator", "定期定額試算"),
    BATTLE("battle", "對戰"),
    COMPARISON("comparison", "三檔比較"),
    DIVIDEND_CALENDAR("dividendCalendar", "配息行事曆"),
    COIN_SHOP("coinShop", "金幣商店"),
    COMBO("combo", "ETF 組合試算"),
    WATCHLIST("watchlist", "我的自選"),
    DEX_BOOK("dexBook", "圖鑑"),
    GOAL("goal", "領息目標試算"),
    EXPOSURE("exposure", "持股透視"),
    ACHIEVEMENTS("achievements", "成就"),
    COMPOUND("compound", "股息複利試算");

    /** 「試試對戰」、「試試 ETF 組合試算」：名稱以英文字母開頭時才多一個空格（iPhone `questTitle`）。 */
    val questTitle: String get() {
        val gap = if (title.firstOrNull()?.let { it.code < 128 } == true) " " else ""
        return "試試$gap$title"
    }

    companion object {
        fun of(raw: String): TryFeature? = entries.firstOrNull { it.rawValue == raw }
    }
}

/**
 * [feature] 在月份 [m] 以前用過沒有：`featuresTried` 記的第一次打開月份比 [m] 早（讀不懂的月份當作很久以前），或者對戰、
 * 金幣商店在更早的月份打過對戰或買過造型（也涵蓋開始記錄以前的使用）。
 */
fun GameState.triedBefore(feature: TryFeature, m: YearMonth): Boolean {
    featuresTried[feature.rawValue]?.let { key ->
        val first = YearMonth.fromKey(key) ?: return true
        if (first < m) return true
    }
    return when (feature) {
        TryFeature.BATTLE -> battleHistory.any { YearMonth.of(it.playedAt) < m }
        TryFeature.COIN_SHOP -> cosmetics.values.any { YearMonth.of(it.at) < m }
        else -> false
    }
}

/**
 * [now] 打開了 [feature]：保留第一次打開的月份；它是這個月的「試試」功能時完成「試試」任務，一個月一次，給 `QUEST_DONE`
 * 和任務的訓練點數，和 `complete` 給其他任務的一樣。其他情況回傳 `[]`。沒有變化時回傳的 GameState 和原本相等，呼叫端
 * 可以據此不寫檔。
 */
fun GameState.noteTried(feature: TryFeature, now: Instant): Pair<GameState, List<XPEvent>> {
    val m = YearMonth.of(now)
    val pick = Quests.tryFeature(m, this)
    var game = this
    if (featuresTried[feature.rawValue] == null) game = game.copy(featuresTried = featuresTried + (feature.rawValue to m.key))
    if (pick != feature) return game to emptyList()
    val month = game.questsDone[m.key] ?: emptySet()
    if (Quests.tryID in month) return game to emptyList()
    game = game.copy(questsDone = game.questsDone + (m.key to month + Quests.tryID)).award(XPEvent.QUEST_DONE, now)
        .earnTraining(Training.key(Training.Source.QUEST, m.key, Quests.tryID), Training.Source.QUEST.points).first
    return game to listOf(XPEvent.QUEST_DONE)
}
