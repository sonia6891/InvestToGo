package com.sonia.etftogo.core.game

import com.sonia.etftogo.core.models.Fund
import com.sonia.etftogo.core.support.DataChecks
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.ceil

/** The battle screens' shared words (iPhone `BattleText`), so the screens and the tests say the same thing. */
object BattleText {
    const val offline = "連不上網路，請稍後再試。"
    const val expired = "登入已過期，請重新登入。"
    const val signedOut = "對戰要先登入帳號，才能和朋友互相挑戰。"
    const val notOpen = "對戰服務還沒開放，敬請期待！"
    const val unreadable = "對戰伺服器的回應讀不懂，請更新 App 後再試。"
    const val unknown = "出了點問題，請稍後再試。"
    const val nicknameRequired = "先取一個暱稱才能對戰。"
    const val codeNotFound = "找不到這個挑戰碼，可能打錯或已經失效。"
    const val ownChallenge = "這是你自己發出的挑戰，傳給朋友吧！"
    const val codeUsed = "這個挑戰已經有人應戰了。"
    const val deckShape = "牌組要剛好 5 張不同的卡，排好 1 到 5 的順序。"
    const val battleNotFound = "找不到這場對戰。"
    const val privacy = "對手只看得到你的暱稱和出戰的卡，看不到持股、金額和電子郵件。"
    const val wheel = "剋到對方傷害 ×1.5，被剋 ×0.75，對角不加不減。這只是遊戲規則，跟市場上誰好誰壞沒有關係。"

    // 面對面對戰 (design 2026-12-08 §5.8). The three that name iPhone places (控制中心, 『設定 › 存股獸』) say where the
    // same thing is on an Android phone.
    const val f2fBluetoothOff = "藍牙沒開。從快速設定打開藍牙，再試一次。"
    const val f2fUnauthorized = "存股獸沒有藍牙權限。到『設定 › 應用程式 › 存股獸 › 權限』允許「附近的裝置」，就能面對面對戰。"
    const val f2fUnsupported = "這支手機不能用藍牙對戰。"
    const val f2fNoRooms = "附近還沒有房間。請朋友按『開房間』，兩支手機靠近一點。"
    const val f2fBusy = "這個房間已經有人了。"
    const val f2fVersion = "版本不同，請兩支手機都更新到最新版。"
    const val f2fDisconnected = "連線中斷了，這場不算。"
    const val f2fDeckMismatch = "對方的牌組對不上，這場不算。"
    const val f2fResultMismatch = "雙方算出的結果不同，請兩支手機都更新到最新版。"
    const val f2fOpponentLeft = "對方離開了。"
    const val f2fBroken = "連線出了問題，這場不算。"
    const val f2fCannotHost = "這支手機只能加入房間，請朋友開房間"
    const val f2fAgain = "再打一場"
    const val f2fPracticeAgain = "再練一場"
    const val f2fLeave = "離開"
    const val f2fPracticeNote = "練習賽不會得到獎勵"
    const val f2fTitle = "面對面對戰"
    const val f2fHost = "開房間"
    const val f2fJoin = "加入"
    const val f2fPractice = "跟小存練習"
    const val f2fFriendTitle = "和旁邊的朋友對戰"
    const val f2fFriendSubtitle = "一人開房間、一人加入，用藍牙連線，不用登入、不用連網"
    const val f2fPracticeTitle = "練習"
    const val f2fPracticeSubtitle = "跟小存打一場，不用藍牙；練習賽不會得到獎勵"
    const val f2fRoomNumber = "房號"
    const val f2fWaitingFriend = "等朋友加入…"
    const val f2fPracticeJoining = "小存加入中…"
    const val f2fRoomsTitle = "附近的房間"
    const val f2fRoomsSubtitle = "訊號強的排前面，點一個就開始連線"
    const val f2fConnecting = "連線中…"
    const val f2fStart = "開打"
    const val f2fWaitStart = "等對方按「開打」…"
    const val f2fReady = "準備好了"
    const val f2fYouReady = "你準備好了"
    const val f2fOpponentPicking = "對方挑牌中…"
    const val f2fOpponentReady = "對方準備好了"
    const val f2fSettings = "打開設定"
    /** Before Android asks for 附近的裝置: the iPhone's NSBluetoothAlwaysUsageDescription (design §6), word for word. */
    const val f2fPermissionWhy = "面對面對戰時，用藍牙找到旁邊朋友的手機，直接交換暱稱和出戰的卡；不會用來定位。"

    fun serverDown(status: Int): String = "對戰伺服器暫時無法使用（$status），請稍後再試。"
    fun collectMore(count: Int): String = "收集 5 張圖鑑卡才能組牌組（目前 $count 張）"
    fun daysLeft(days: Int): String = "還有 $days 天"
    fun f2fRoom(code: String): String = "房號 $code"
    fun f2fJoined(name: String): String = "『$name』加入了"
    fun f2fConfirm(name: String): String = "要和『$name』對戰嗎？"
    fun f2fNickname(name: String): String = "暱稱：$name"
    fun f2fOpponent(name: String): String = "對手：$name"

    /** 怎麼玩 (iPhone `BattleHowToSheet.steps`): the numbers are `Battle`'s own. */
    val howToSteps: List<String> = listOf(
        "打開任一檔 ETF 的介紹頁，就收集到牠的卡，不用買",
        "集滿 ${Battle.deckSize} 張卡，就能組牌組、發挑戰碼給朋友",
        "排好出場順序：第 1 張打第 1 回合，以此類推",
        "先贏 ${Battle.winsNeeded} 回合的一方獲勝",
        "速度快的先打，雙方輪流攻擊，每張最多打 5 下",
        "打倒對方，或打完時體力剩得比較多，就贏這回合",
        "系列會相剋：剋到對方傷害 ×1.5，被剋 ×0.75",
        "用訓練點幫卡升級，Lv5 招式變強，Lv10 再選一項",
        "贏一場 +${Battle.winCoins} 金幣（每天前 ${Battle.paidWinsPerDay} 勝），每天前 ${Battle.trainedBattlesPerDay} 場 +1 訓練點",
    )

    /** 相剋輪, clockwise from the top; each beats the next (iPhone `TypeWheelView.order`). */
    val wheelOrder: List<DexSeries> = listOf(DexSeries.MARKET_CAP, DexSeries.THEME, DexSeries.HIGH_DIVIDEND, DexSeries.BOND)

    /** 「相剋輪：市值型剋主題，…」 for TalkBack. */
    val wheelSpoken: String get() = "相剋輪：" + wheelOrder.joinToString("，") { "${it.rawValue}剋${it.counters.rawValue}" }
}

/** Building a deck and the battle screens' small helpers (iPhone `BattleDeck`, `BattleShare`, `AppURL.battle`). */
object BattleDeck {
    const val lastKey = "battle.lastDeck"

    /** The collected cards that can fight: in the catalogue, with a valid code, each once, in code order. */
    fun candidates(collected: Map<String, Instant>, funds: List<Fund>): List<Fund> {
        val seen = HashSet<String>()
        return funds.filter { collected[it.id] != null && DataChecks.code(it.id) && seen.add(it.id) }.sortedBy { it.id }
    }

    /** The card brought from its 圖鑑卡 alone in slot 1, otherwise the last deck's cards that can still fight. */
    fun prefill(preselect: String?, last: List<String>, available: List<String>): List<String> {
        val usable = available.toSet()
        if (preselect != null) return if (preselect in usable) listOf(preselect) else emptyList()
        val codes = ArrayList<String>()
        for (code in last) if (code in usable && code !in codes && codes.size < Battle.deckSize) codes += code
        return codes
    }

    /** The five cards in slot order with each card's own training, or null unless they make a valid deck. */
    fun deck(codes: List<String>, game: GameState, series: (String) -> DexSeries): List<DeckCard>? {
        if (codes.size != Battle.deckSize) return null
        val deck = codes.mapIndexed { i, code -> game.deckCard(code, i + 1, series(code)) }
        return if (Battle.isValid(deck)) deck else null
    }

    /** Tap a card in or out of the slots (at most five). */
    fun toggle(slots: List<String>, code: String): List<String> = when {
        code in slots -> slots - code
        slots.size < Battle.deckSize -> slots + code
        else -> slots
    }

    /** Swap a card with its neighbour ([step] -1 up, +1 down). */
    fun move(slots: List<String>, code: String, step: Int): List<String> {
        val index = slots.indexOf(code)
        if (index < 0 || index + step !in slots.indices) return slots
        return slots.toMutableList().also { val t = it[index]; it[index] = it[index + step]; it[index + step] = t }
    }

    /** Only the ASCII digits typed, at most six. */
    fun codeDigits(text: String): String = text.filter { it in '0'..'9' }.take(6)

    fun isCode(text: String): Boolean = text.length == 6 && text.all { it in '0'..'9' }

    /** Whole days left until [date], rounded up, never below 0. */
    fun daysLeft(date: Instant, now: Instant): Int {
        val seconds = (date.toEpochMilli() - now.toEpochMilli()) / 1000.0
        if (seconds <= 0) return 0
        return ceil(seconds / 86_400).toInt()
    }

    private val dateFormat = DateTimeFormatter.ofPattern("yyyy/MM/dd HH:mm").withZone(ZoneId.of("Asia/Taipei"))

    /** A battle's date in Taipei time: 「2026/12/06 12:00」. */
    fun dateText(date: Instant): String = dateFormat.format(date)

    /** The score from this player's side: 「3:1」. */
    fun score(record: BattleRecord): String {
        val mine = if (record.mySide == BattleSide.A) record.winsA else record.winsB
        val theirs = if (record.mySide == BattleSide.A) record.winsB else record.winsA
        return "$mine:$theirs"
    }

    /** 「贏 3:1」 or 「輸 1:3」. */
    fun outcome(record: BattleRecord): String = (if (record.won) "贏 " else "輸 ") + score(record)

    /** `etftogo://battle?code=123456` (contract §D.5). */
    fun link(code: String): String = "etftogo://battle?code=" + java.net.URLEncoder.encode(code, "UTF-8")

    /** What 「傳給朋友」 sends. */
    fun shareText(code: String): String =
        "我在存股獸向你發出卡牌挑戰！挑戰碼 $code，7 天內有效。打開存股獸 › 對戰 › 輸入挑戰碼就能應戰：${link(code)}"

    /**
     * The challenge code of a battle link (iPhone `AppURL.battleCode`): scheme `etftogo` and host `battle` in any case,
     * and a `code` of exactly six ASCII digits. Null for anything else.
     */
    fun codeFromLink(url: String?): String? {
        if (url == null) return null
        val match = Regex("^([A-Za-z][A-Za-z0-9+.-]*)://([^/?#]*)[^?#]*(\\?[^#]*)?").find(url) ?: return null
        if (match.groupValues[1].lowercase() != "etftogo" || match.groupValues[2].lowercase() != "battle") return null
        val query = match.groupValues[3].removePrefix("?")
        val value = query.split('&').firstOrNull { it.substringBefore('=') == "code" }?.substringAfter('=', "") ?: return null
        val code = runCatching { java.net.URLDecoder.decode(value, "UTF-8") }.getOrNull() ?: return null
        return if (isCode(code)) code else null
    }
}
