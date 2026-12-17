package com.sonia.etftogo.ui.lobby

import android.net.Uri
import com.sonia.etftogo.core.design.SkinUnlock
import com.sonia.etftogo.core.design.Skins
import com.sonia.etftogo.core.game.Achievements
import com.sonia.etftogo.core.game.Battle
import com.sonia.etftogo.core.game.GameRules
import com.sonia.etftogo.core.game.GameState
import com.sonia.etftogo.core.game.GameStreak
import com.sonia.etftogo.core.game.Habit
import com.sonia.etftogo.core.game.LobbyReplay
import com.sonia.etftogo.core.game.LobbySnapshot
import com.sonia.etftogo.core.game.Quest
import com.sonia.etftogo.core.game.QuestTrigger
import com.sonia.etftogo.core.game.Quests
import com.sonia.etftogo.core.game.TryFeature
import com.sonia.etftogo.core.game.XPEvent
import com.sonia.etftogo.core.game.YearMonth
import com.sonia.etftogo.core.game.achievementsSinceCelebration
import com.sonia.etftogo.core.game.coinsSinceCelebration
import com.sonia.etftogo.core.game.dcaLogged
import com.sonia.etftogo.core.game.logBuy
import com.sonia.etftogo.core.game.standingMonths
import com.sonia.etftogo.core.game.streak
import com.sonia.etftogo.core.models.Portfolio
import com.sonia.etftogo.core.support.CoreJson
import com.sonia.etftogo.core.support.KeyValueStore
import com.sonia.etftogo.data.AppSettings
import com.sonia.etftogo.nav.AppRoute
import com.sonia.etftogo.nav.Feature
import java.text.NumberFormat
import java.time.Instant
import java.util.Locale

// The lobby's pure rules (iPhone App/Lobby/LobbyShortcuts.swift, LevelInfoSheet.swift, CoinInfoSheet.swift,
// LobbyReplayPlayer.swift, BrokerLink.swift, Game/LevelUpView.swift), tested in LobbyLogicTest.

/**
 * The screens the lobby opens on their own (iPhone `LobbyShortcut`): their names, what TalkBack hears and the red dot's
 * words. 使用者 2026-12-13 (the nav redesign): the round objects beside the mascot are gone; 圖鑑 and 會員 are in the bottom
 * bar ([DockItem]), 通知 is a small button in the top bar's corner, and 對戰 is in the bottom bar too, its page now topped by
 * the 每日 card (每日簽到 and 每日一題) that used to hold its button.
 */
enum class LobbyShortcut(val raw: String, val title: String, val label: String) {
    DEX("dex", "圖鑑", "我的圖鑑"),
    NOTICES("notices", "通知", "通知中心"),
    MEMBER("member", "訂閱", "訂閱方案・外觀主題"),
    BATTLE("battle", "對戰", "卡牌對戰");

    val route: AppRoute get() = when (this) {
        DEX -> AppRoute.DexBook
        NOTICES -> AppRoute.Notices
        MEMBER -> AppRoute.Member
        BATTLE -> AppRoute.BattleHome
    }

    companion object {
        /** What TalkBack hears: the label, and how many new things the red dot counts. */
        fun spoken(item: LobbyShortcut, count: Int): String = when {
            count <= 0 -> item.label
            item == NOTICES -> "${item.label}，$count 則未讀"
            item == BATTLE -> "${item.label}，$count 場新對戰"
            else -> "${item.label}，$count 個新項目"
        }

        /** What the red dot counts: unread notices on 通知 (the top bar's corner button); the others have none here. */
        fun badge(item: LobbyShortcut, unreadNotices: Int): Int = if (item == NOTICES) unreadNotices else 0

        /** The red dot's number: none at 0, 「9+」 above 9. */
        fun badgeText(count: Int): String? = if (count <= 0) null else if (count > 9) "9+" else "$count"
    }
}

/** 「＋ 記一筆本月定投」 and the line under it, from the game's own rules (iPhone `LobbyDCACall`). */
data class LobbyDCACall(val logged: Boolean, val reward: Int, val next: Int, val streak: Int, val asks: Boolean) {
    val title: String get() = if (logged) "本月已定投 ✓" else "＋ 記一筆本月定投"
    val note: String get() = when {
        logged -> "連續 ${maxOf(streak, 1)} 個月・加碼也能再記一筆"
        reward > 0 -> "完成後 +$reward XP・連續第 $next 個月"
        else -> "完成後連續第 $next 個月"
    }
    fun noteShown(locked: Boolean): String = if (locked) reading else note
    /** 存股獸's bubble: only while this month is not on record and it matters (a 定投 quest or a running streak). */
    fun bubble(locked: Boolean): String? = if (logged || locked || !asks) null else reminder

    companion object {
        const val reminder = "這個月還沒定投喔！"
        const val reading = "讀取紀錄中…"

        fun of(game: GameState, records: Portfolio, now: Instant): LobbyDCACall {
            val month = YearMonth.of(now)
            // On a copy: exactly what 「記好了」 would add today; nothing is saved.
            val after = game.logBuy(now, now).first
            val standing = game.standingMonths(records, now)
            val streak = GameStreak.streak(standing, now)
            val quest = Quests.forMonth(month, game.habit ?: Habit.DCA, game.isNewbie).any { it.trigger == QuestTrigger.DCA_LOGGED }
            return LobbyDCACall(records.dcaLogged(month), maxOf(0, after.xp - game.xp), GameStreak.streak(standing + month, now), streak, quest || streak > 0)
        }
    }
}

/** A quest's short name on its chip (iPhone `QuestChip`). */
object QuestChip {
    fun title(quest: Quest): String = when (quest.trigger) {
        QuestTrigger.DCA_LOGGED -> "定投"
        QuestTrigger.DIVIDENDS_VIEWED -> "看配息"
        QuestTrigger.NEW_ETF_RESEARCHED -> "研究新 ETF"
        QuestTrigger.REMINDER_SET -> "除息提醒"
        QuestTrigger.RECONCILED -> "對帳"
        QuestTrigger.FIRST_PLAN_SET -> "第一筆定投"
        QuestTrigger.FIRST_DEX_CARD -> "第 1 張卡"
        // 「試試對戰」：功能自己的名稱，晶片才看得出會去哪裡（在任務卡自己的一列）。
        QuestTrigger.FEATURE_TRIED -> quest.title
    }
}

/** Where a 本月任務 not done yet is done (iPhone `QuestPlace`); 定投 opens 記一筆 instead (null). */
sealed interface QuestPlace {
    data class OfFeature(val feature: Feature) : QuestPlace
    data class Screen(val feature: Feature, val route: AppRoute) : QuestPlace
    /** 大廳自己打開的畫面，退一步就是大廳（圖鑑、對戰：[LobbyShortcut]）。 */
    data class LobbyScreen(val route: AppRoute) : QuestPlace

    companion object {
        fun of(trigger: QuestTrigger): QuestPlace? = when (trigger) {
            QuestTrigger.DCA_LOGGED -> null
            QuestTrigger.DIVIDENDS_VIEWED -> OfFeature(Feature.DIVIDENDS)
            QuestTrigger.NEW_ETF_RESEARCHED, QuestTrigger.FIRST_DEX_CARD -> OfFeature(Feature.FIND)
            QuestTrigger.REMINDER_SET, QuestTrigger.FIRST_PLAN_SET -> Screen(Feature.TOOLS, AppRoute.Reminders)
            QuestTrigger.RECONCILED -> Screen(Feature.TOOLS, AppRoute.Broker)
            // 「試試○○」打開它自己的功能（[of] TryFeature）。
            QuestTrigger.FEATURE_TRIED -> null
        }

        /**
         * 「試試」任務要打開 [feature] 的地方（iPhone TryQuestPlaces.swift）：在工具或配息裡面，和手動走進去的一樣；圖鑑和對戰
         * 則像大廳自己的按鈕那樣，單獨站在大廳上面。
         */
        fun of(feature: TryFeature): QuestPlace = when (feature) {
            TryFeature.CALCULATOR -> Screen(Feature.TOOLS, AppRoute.Calculator)
            TryFeature.BATTLE -> LobbyScreen(AppRoute.BattleHome)
            TryFeature.COMPARISON -> Screen(Feature.TOOLS, AppRoute.Comparison)
            TryFeature.DIVIDEND_CALENDAR -> Screen(Feature.DIVIDENDS, AppRoute.DividendCalendar)
            TryFeature.COIN_SHOP -> Screen(Feature.TOOLS, AppRoute.CoinShop)
            TryFeature.COMBO -> Screen(Feature.TOOLS, AppRoute.Combo)
            TryFeature.WATCHLIST -> Screen(Feature.TOOLS, AppRoute.Watchlist)
            TryFeature.DEX_BOOK -> LobbyScreen(AppRoute.DexBook)
            TryFeature.GOAL -> Screen(Feature.TOOLS, AppRoute.Goal)
            TryFeature.EXPOSURE -> Screen(Feature.TOOLS, AppRoute.Exposure)
            TryFeature.ACHIEVEMENTS -> OfFeature(Feature.ACHIEVEMENTS)
            TryFeature.COMPOUND -> Screen(Feature.TOOLS, AppRoute.Plan)
        }
    }
}

/** The level's title (iPhone `LevelTitle`). */
object LevelTitle {
    val steps = listOf(1 to "存股新手", 5 to "存股學員", 10 to "存股好手", 20 to "存股達人", 30 to "存股大師")
    fun of(level: Int): String = steps.lastOrNull { level >= it.first }?.second ?: steps[0].second
}

/** The level plate's explanation (iPhone `LevelInfo`). */
object LevelInfo {
    data class Way(val title: String, val points: Int)
    val ways: List<Way> get() = listOf(
        Way("記下本月的定期定額", GameRules.xp[XPEvent.MONTHLY_DCA] ?: 0),
        Way("完成一個本月任務", GameRules.xp[XPEvent.QUEST_DONE] ?: 0),
        Way("收進一張新的圖鑑卡（每月前 ${GameRules.dexXPPerMonth} 張）", GameRules.xp[XPEvent.FIRST_DEX_CARD] ?: 0),
        Way("記一筆配息（每月前 ${GameRules.dividendXPPerMonth} 筆）", GameRules.xp[XPEvent.DIVIDEND_LOGGED] ?: 0),
        Way("完成一次對帳", GameRules.xp[XPEvent.RECONCILED] ?: 0),
    )
    const val footer = "每 1 點經驗也是 1 枚金幣。經驗只會增加，不會因為報酬漲跌而改變。"

    data class Progress(val level: Int, val title: String, val into: Int, val needed: Int) {
        val left: Int get() = maxOf(0, needed - into)
        val fraction: Double get() = if (needed <= 0) 0.0 else (into.toDouble() / needed).coerceIn(0.0, 1.0)
    }
    fun progress(xp: Int): Progress {
        val level = GameRules.level(xp)
        val step = GameRules.progress(xp)
        return Progress(level, LevelTitle.of(level), step.into, step.needed)
    }
    fun nextTitle(after: Int): Pair<Int, String>? = LevelTitle.steps.firstOrNull { it.first > after }
    /** 「再 N XP 升到等級 L+1。等級 M 會成為「…」。」 */
    fun nextLine(p: Progress): String = buildString {
        append("再 ${p.left} XP 升到等級 ${p.level + 1}。")
        nextTitle(p.level)?.let { append("等級 ${it.first} 會成為「${it.second}」。") }
    }
}

/** The coin plate's explanation (iPhone `CoinInfo`). */
object CoinInfo {
    data class Way(val title: String, val note: String)
    val ways = listOf(
        Way("得到經驗時", "每 1 點經驗也給 1 枚金幣：記下定投、完成本月任務、收進新圖鑑卡、記一筆配息、對帳"),
        Way("對戰贏了", "每場 +${Battle.winCoins} 枚，每天前 ${Battle.paidWinsPerDay} 場勝利有金幣；輸了不扣"),
    )
    const val spending = "金幣可以在金幣商店換卡框、卡背和大廳裝飾。造型只改變外觀，不會讓卡片變強，也不能換成錢或訓練點。"
}

/** 「1,234」 as Taiwan writes it. */
fun grouped(value: Int): String = NumberFormat.getIntegerInstance(Locale.TAIWAN).format(value)

/** The LEVEL×UP moment (iPhone `LevelUpMoment`). */
data class LevelUpMoment(
    val from: Int, val level: Int, val reason: String, val rewards: List<String>,
    val skinLine: String? = null, val unlockedSkin: String? = null,
) {
    /** A member already wears every skin: the skin line is left off. */
    fun shown(member: Boolean): List<String> = if (member && skinLine != null && rewards.lastOrNull() == skinLine) rewards.dropLast(1) else rewards
}

/** What LEVEL×UP says (iPhone `LevelUp`). */
object LevelUp {
    fun reason(game: GameState, now: Instant, records: Portfolio? = null): String = when (game.lastAward) {
        XPEvent.MONTHLY_DCA -> "連續定投 ${maxOf(records?.let { game.streak(now, it) } ?: game.streak(now), 1)} 個月"
        XPEvent.QUEST_DONE -> "完成本月任務"
        XPEvent.FIRST_DEX_CARD -> "收進新的圖鑑卡"
        XPEvent.DIVIDEND_LOGGED -> "記一筆配息"
        XPEvent.RECONCILED -> "完成一次對帳"
        null -> "累積 ${game.xp} 經驗"
    }

    fun rewards(game: GameState, level: Int, member: Boolean = false): List<String> {
        val list = mutableListOf("金幣 +${grouped(game.coinsSinceCelebration)}")
        for (id in game.achievementsSinceCelebration) Achievements.all.firstOrNull { it.id == id }?.let { list += "新成就「${it.title}」" }
        if (!member) skinLine(level)?.let { list += it }
        return list
    }

    private val levelSkins: List<Pair<Int, String>> get() = Skins.all.mapNotNull { s -> (s.unlock as? SkinUnlock.Level)?.let { it.level to s.name } }

    fun skinLine(level: Int): String? {
        levelSkins.firstOrNull { it.first == level }?.let { return "解鎖「${it.second}」外觀主題" }
        val next = levelSkins.filter { it.first > level }.minByOrNull { it.first } ?: return null
        return "LV.${next.first} 解鎖「${next.second}」外觀主題，還差 ${next.first - level} 級"
    }

    fun skinUnlocked(level: Int): String? = Skins.all.firstOrNull { (it.unlock as? SkinUnlock.Level)?.level == level }?.id

    fun from(celebrated: Int, level: Int): Int = minOf(maxOf(celebrated, 1), maxOf(level - 1, 1))

    fun moment(game: GameState, level: Int, now: Instant, member: Boolean = false, records: Portfolio? = null): LevelUpMoment =
        LevelUpMoment(from(game.celebratedLevel, level), level, reason(game, now, records), rewards(game, level, member),
            if (member) null else skinLine(level), if (member) null else skinUnlocked(level))
}

/** When the replay's steps fall, in seconds (iPhone `LobbyReplayPlan`). */
data class LobbyReplayPlan(
    val lead: Double, val ticks: List<Tick>, val tickGap: Double, val coinsAt: Double?, val barAt: Double?,
    val fillsToLevelUp: Boolean, val total: Double, val trainingAt: Double? = null,
) {
    data class Tick(val quest: String, val at: Double)

    companion object {
        const val ticksAtMost = 0.6
        const val tickGapAtMost = 0.22
        const val flight = 0.5
        const val coinSettle = 0.12
        const val bar = 0.45
        const val flash = 0.3
        const val float = 0.75

        fun of(replay: LobbyReplay, lead: Double = 0.0): LobbyReplayPlan {
            var t = lead
            val n = replay.newQuests.size
            val gap = if (n > 0) minOf(tickGapAtMost, ticksAtMost / n) else 0.0
            val ticks = replay.newQuests.mapIndexed { i, q -> Tick(q, t + i * gap) }
            t += n * gap
            var coinsAt: Double? = null
            if (replay.coinsTo > replay.coinsFrom) { coinsAt = t; t += flight + coinSettle }
            val grows = replay.xpTo > replay.xpFrom || replay.crossesLevel
            var barAt: Double? = null
            var trainingAt: Double? = null
            if (replay.trainingGained > 0 && !grows) { trainingAt = t; t += float }
            if (grows) {
                barAt = t
                if (replay.trainingGained > 0) trainingAt = t
                t += if (replay.crossesLevel) bar + flash else maxOf(bar, float)
            }
            return LobbyReplayPlan(lead, ticks, gap, coinsAt, barAt, replay.crossesLevel, t, trainingAt)
        }

        /** The experience bar's fill for [xp] (iPhone `LobbyReplayPlayer.fraction`). */
        fun fraction(xp: Int): Double = GameRules.progress(xp).let { it.into.toDouble() / maxOf(it.needed, 1) }
    }
}

/** What the lobby last showed, for its replay (iPhone `LobbyShownStore`, `lobby.shownSnapshot`). */
class LobbyShownStore(private val settings: KeyValueStore) {
    fun load(): LobbySnapshot? = settings.getString(AppSettings.Keys.lobbyShown)?.let {
        runCatching { CoreJson.json.decodeFromString(LobbySnapshot.serializer(), it) }.getOrNull()
    }
    fun save(snapshot: LobbySnapshot) = settings.putString(AppSettings.Keys.lobbyShown, CoreJson.json.encodeToString(LobbySnapshot.serializer(), snapshot))
}

/**
 * A broker's own trading app (iPhone `BrokerApp`). THE RULE (iPhone BrokerLink.swift): 「打開我的券商」 only opens the
 * person's own broker app; it never places an order, passes nothing to the broker, takes nothing from any broker,
 * never ranks or highlights one (fixed Hanyu Pinyin order) and never sits next to 「推薦」 wording.
 */
data class BrokerApp(val key: String, val name: String, val app: String, val pinyin: String) {
    /**
     * Google Play, searched for the app's own name: Android has no verified package names for these apps yet, and a
     * guessed one that opens the wrong app is worse than one extra tap. Only the app's public name travels.
     */
    val url: String get() = "https://play.google.com/store/search?q=${Uri.encode(app)}&c=apps"
}

/** The brokers 「打開我的券商」 can open, and the one this phone remembers (iPhone `BrokerApps`). */
object BrokerApps {
    private val entries = listOf(
        BrokerApp("pocket", "口袋證券", "口袋台股", "koudai"),
        BrokerApp("yuanta", "元大證券", "投資先生", "yuanda"),
        BrokerApp("fubon", "富邦證券", "富邦 AI PRO", "fubang"),
        BrokerApp("cathay", "國泰證券", "國泰證券", "guotai"),
        BrokerApp("sinopac", "永豐金證券", "大戶投", "yongfengjin"),
        BrokerApp("kgi", "凱基證券", "凱基隨身e策略", "kaiji"),
        BrokerApp("capital", "群益證券", "群益贏家Pro", "qunyi"),
        BrokerApp("taishin-haofutou", "台新證券（原元富）", "好富投", "taixinyuanyuanfu"),
        BrokerApp("taishin-woojii", "台新證券", "台新Woojii", "taixin"),
        BrokerApp("esun", "玉山證券", "玉山證券", "yushan"),
        BrokerApp("ctbc", "中國信託證券", "中信亮點", "zhongguoxintuo"),
        BrokerApp("mega", "兆豐證券", "兆豐行動VIP", "zhaofeng"),
        BrokerApp("president", "統一證券", "統一e指發", "tongyi"),
        BrokerApp("first", "第一金證券", "移動贏家", "diyijin"),
        BrokerApp("huanan", "華南永昌證券", "華南永昌綜合證券", "huanan"),
    )
    /** Hanyu Pinyin order of the broker's name: none first on purpose, none highlighted. */
    val all: List<BrokerApp> = entries.sortedBy { it.pinyin }
    fun broker(key: String?): BrokerApp? = all.firstOrNull { it.key == key }
    fun chosen(settings: KeyValueStore): BrokerApp? = broker(settings.getString(AppSettings.Keys.brokerApp))
    /** A row was tapped: a broker is remembered; null (其他) changes nothing. */
    fun picked(broker: BrokerApp?, settings: KeyValueStore) { broker?.let { settings.putString(AppSettings.Keys.brokerApp, it.key) } }

    const val buttonTitle = "打開我的券商"
    const val pickerTitle = "你用哪一家券商？"
    const val pickerNote = "選了以後，按「打開我的券商」就會到 Google Play 找到它，裝好的話可以直接打開。存股獸只幫你打開券商的 App，不會幫你下單，也不會把任何資料交給券商。"
    const val otherTitle = "其他（不記住）"
    const val changeTitle = "換一家券商"
    /** 設定's row and its footer (iPhone `BrokerApps.settingsTitle`, `settingsNote`). */
    const val settingsTitle = "我的券商 App"
    const val settingsNote = "大廳的「打開我的券商」只會打開你自己的券商 App，下單在券商的 App 裡完成，回來再記一筆。"
    /** Every word the feature shows, for the test (no 「推薦」). */
    val shownWords: List<String> get() = listOf(buttonTitle, pickerTitle, pickerNote, otherTitle, changeTitle, settingsTitle, settingsNote) + all.flatMap { listOf(it.name, it.app) }
}

/** 定投紀錄's year cards: from the first year with a covered month (or this one) down to this year (iPhone `DCAHistoryView.years`). */
fun dcaYears(months: Set<YearMonth>, now: Instant): List<Int> {
    val thisYear = YearMonth.of(now).year
    val first = minOf(months.minOfOrNull { it.year } ?: thisYear, thisYear)
    return (first..thisYear).reversed().toList()
}
