package com.sonia.etftogo.ui.lobby

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import com.sonia.etftogo.ui.game.AchievementSeen
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.sonia.etftogo.ui.records.AppNotice
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.sonia.etftogo.core.design.SkinArtName
import com.sonia.etftogo.core.design.SkinStyle
import com.sonia.etftogo.core.game.GameRules
import com.sonia.etftogo.core.game.GameState
import com.sonia.etftogo.core.game.Habit
import com.sonia.etftogo.core.game.LobbyReplay
import com.sonia.etftogo.core.game.LobbySnapshot
import com.sonia.etftogo.core.game.Quest
import com.sonia.etftogo.core.game.QuestTrigger
import com.sonia.etftogo.core.game.Quests
import com.sonia.etftogo.core.game.XPEvent
import com.sonia.etftogo.core.game.YearMonth
import com.sonia.etftogo.core.game.isDone
import com.sonia.etftogo.core.game.levelUpDue
import com.sonia.etftogo.core.game.refreshAchievements
import com.sonia.etftogo.core.models.MemberFeature
import com.sonia.etftogo.core.models.Portfolio
import com.sonia.etftogo.core.analytics.PocketReport
import com.sonia.etftogo.data.AppSettings
import com.sonia.etftogo.data.acceptLevelUp
import com.sonia.etftogo.nav.AppRoute
import com.sonia.etftogo.nav.AppSheet
import com.sonia.etftogo.nav.Feature
import com.sonia.etftogo.nav.LocalNavigator
import com.sonia.etftogo.ui.LobbyHero
import com.sonia.etftogo.ui.design.DecorPage
import com.sonia.etftogo.ui.design.LocalSkin
import com.sonia.etftogo.ui.design.LocalUiTesting
import com.sonia.etftogo.ui.design.SkinBar
import com.sonia.etftogo.ui.design.SkinButton
import com.sonia.etftogo.ui.design.SkinCard
import com.sonia.etftogo.ui.design.SkinDecor
import com.sonia.etftogo.ui.design.SkinDivider
import com.sonia.etftogo.ui.design.SkinFont
import com.sonia.etftogo.ui.design.SkinImage
import com.sonia.etftogo.ui.member.HolidayIntroNotice
import com.sonia.etftogo.ui.member.rememberHolidayNotice
import com.sonia.etftogo.ui.design.SkinSeed
import com.sonia.etftogo.ui.design.ambientAllowed
import com.sonia.etftogo.ui.design.palette
import com.sonia.etftogo.ui.design.rememberReduceMotion
import com.sonia.etftogo.ui.design.skinText
import com.sonia.etftogo.ui.member.memberHas
import com.sonia.etftogo.ui.shell.LocalAppStore
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** What the top row shows while the replay runs (iPhone `LobbyDisplay`). */
data class LobbyDisplay(val level: Int, val fraction: Float, val coins: Int, val unticked: Set<String>)

/** The lobby's sheets of its own (iPhone `LobbyInfo` and the broker picker). 每日一題 moved to 對戰's page with the 每日 card. */
private enum class LobbyModal { BROKER }

/**
 * The lobby (iPhone `LobbyView`, spec §3): the three plates (等級、金幣、連續定投), the 怪獸會員全開 [banner], 存股獸 on its
 * stage, 「＋ 記一筆本月定投」 and 打開我的券商, 「我的常用」, 怪獸月報 (member), 本月任務 (with the month's 試試○○ on a row
 * of its own) and the bottom bar. The 每日 card left for 對戰's page (使用者 2026-12-13, the nav redesign). Arriving replays what changed since it was last shown (LobbyReplay), then
 * LEVEL×UP if a level is due. [sheetUp]: one of the shell's sheets (記一筆, 等級, 金幣) is over it.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LobbyScreen(sheetUp: Boolean, banner: @Composable () -> Unit, notesUp: Boolean = false) {
    val store = LocalAppStore.current
    val data = store.data
    val navigator = LocalNavigator.current
    val skin = LocalSkin.current
    val p = skin.palette
    val testing = LocalUiTesting.current
    val reduce = rememberReduceMotion()
    val confirm = rememberConfirm()
    val context = LocalContext.current
    val portfolio by data.portfolio.collectAsStateWithLifecycle()
    val locked = data.readFailure
    val game = portfolio.game ?: GameState()
    val now = data.now()
    val month = YearMonth.of(now)
    val hero = LobbyHero.of(game, now, portfolio)
    val call = LobbyDCACall.of(game, portfolio, now)
    val ambient = ambientAllowed(onScreen = !sheetUp)
    val shownStore = remember { LobbyShownStore(data.settings) }
    val scope = rememberCoroutineScope()

    var modal by remember { mutableStateOf<LobbyModal?>(null) }
    var display by remember { mutableStateOf<LobbyDisplay?>(null) }
    var flashing by remember { mutableStateOf(false) }
    var popping by remember { mutableStateOf<String?>(null) }
    var float by remember { mutableStateOf<String?>(null) }
    var replay by remember { mutableStateOf<Job?>(null) }
    var levelUp by remember { mutableStateOf<LevelUpMoment?>(null) }
    var reportNotice by remember { mutableStateOf(false) }
    val reportMember = memberHas(MemberFeature.REPORT)
    val access by store.membership.access.collectAsStateWithLifecycle()
    // Notices not opened yet, as 通知中心 counts them (iPhone LobbyView `unreadNotices`); the read list is read again
    // each time the lobby is back in front (from 通知中心 itself, for one).
    val alerts by data.alerts.collectAsStateWithLifecycle()
    val official by store.market.official.collectAsStateWithLifecycle()
    var readNotices by remember { mutableStateOf(data.settings.getString(AppSettings.Keys.readNotices)) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { readNotices = data.settings.getString(AppSettings.Keys.readNotices) }
    // 年底限定｜新訂戶首月半價 (iPhone `HolidayIntroNotice`): the ✕ hides the card for the campaign, never the 通知中心 line.
    var holidayDismissed by remember { mutableStateOf(data.settings.getString(HolidayIntroNotice.dismissedKey)) }
    val holiday = rememberHolidayNotice(holidayDismissed)
    val holidayLine = rememberHolidayNotice(dismissed = "")
    val unreadNotices = remember(portfolio, alerts, official, readNotices, holidayLine) {
        AppNotice.unreadCount(AppNotice.all(portfolio, alerts, official, data.now(), holiday = holidayLine), readNotices,
            data.settings.getString(AppSettings.Keys.startedDay))
    }
    val free = !sheetUp && modal == null && levelUp == null && !notesUp
    // 「我的常用」 (使用者 2026-12-13): ids joined by commas; nothing stored until the person first changes it.
    var favoritesStored by remember { mutableStateOf(data.settings.getString(AppSettings.Keys.lobbyFavorites)) }
    val showsAI = access.aiOnSale || access.hasAI
    val favorites = DockItem.favorites(favoritesStored, showsAI)
    fun saveFavorites(list: List<DockItem>) {
        val text = DockItem.encode(list)
        data.settings.putString(AppSettings.Keys.lobbyFavorites, text); favoritesStored = text
    }
    // The red dots (iPhone `DockItem.badges`): on 成就 the achievements reached since the wall was last seen (read again
    // when the lobby is back in front); on 對戰 the battles not looked at yet and today's check-in while it waits.
    var achievementsSeenAt by remember { mutableStateOf(AchievementSeen.seenAt(data.settings)) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { achievementsSeenAt = AchievementSeen.seenAt(data.settings) }
    val badges = DockItem.badges(AchievementSeen.unseen(game, achievementsSeenAt), game, now, recordsReady = !locked)
    val drag = remember { DockDrag() }
    var menu by remember { mutableStateOf<Pair<DockItem, DragFrom>?>(null) }
    var origin by remember { mutableStateOf(Offset.Zero) }

    fun celebrateIfDue() {
        if (levelUp != null || !free) return
        val due = (data.portfolio.value.game ?: GameState()).levelUpDue ?: return
        scope.launch {
            delay(150)
            var waits = 0
            val hadReward = data.pendingReward.value > 0
            while (data.pendingReward.value > 0 && waits < 20) { delay(150); waits++ }
            if (hadReward) delay(2_000)
            if (levelUp != null) return@launch
            val t = data.now()
            data.updateGame { it.refreshAchievements(data.portfolio.value, t).first }
            val g = data.portfolio.value.game ?: GameState()
            levelUp = LevelUp.moment(g, g.levelUpDue ?: due, t, access.wearsMemberSkins, data.portfolio.value)
        }
    }

    fun cancelReplay() { replay?.cancel(); replay = null; display = null; flashing = false; popping = null; float = null }

    fun arrive(lead: Double) {
        if (!free || replay != null || locked) return
        val records = data.portfolio.value
        val g = records.game ?: GameState()
        val t = data.now()
        val order = Quests.lobby(YearMonth.of(t), g).map { it.id }
        val snapshot = LobbySnapshot.of(g, records, t)
        val r = LobbyReplay.arrival(shownStore.load(), snapshot, order, g.levelUpDue, g.celebratedLevel)
        shownStore.save(snapshot)
        if (r == null || reduce || testing) {
            scope.launch { delay(350); celebrateIfDue() }
            return
        }
        replay = scope.launch {
            playReplay(r, LobbyReplayPlan.of(r, lead),
                show = { display = it }, flash = { flashing = it }, pop = { popping = it }, floatText = { float = it })
            display = null; flashing = false; popping = null; float = null
            replay = null
            celebrateIfDue()
        }
    }

    // Arriving, coming back to the front, and whenever the game changes under the lobby (a sheet's save).
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle) { lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) { arrive(0.5) } }
    LaunchedEffect(free, LobbySnapshot.of(game, portfolio, now)) { if (free) { delay(150); arrive(0.15) } }
    LaunchedEffect(reportMember) {
        if (!testing && PocketReport.noticeDue(data.now(), data.settings.getString(AppSettings.Keys.reportSeenMonth) ?: "", reportMember, data.portfolio.value)) {
            data.settings.putString(AppSettings.Keys.reportSeenMonth, PocketReport.noticeMonth(data.now()).key)
            reportNotice = true
        }
    }

    fun go(item: DockItem) {
        cancelReplay(); confirm(null)
        when (val target = item.target) {
            is DockItem.Target.OfFeature -> navigator.open(target.feature)
            is DockItem.Target.Lobby -> navigator.openFromLobby(target.route)
            is DockItem.Target.Inside -> navigator.openIn(target.feature, target.route)
        }
    }

    /** The carried item is let go: over 「我的常用」 it lands before the slot under the finger (at the end elsewhere on the card). */
    fun drop() {
        val item = drag.item
        if (item != null && drag.overCard) {
            val before = drag.before()
            if (before != item) {
                val next = DockItem.inserting(item, before, favorites)
                if (next != favorites) { saveFavorites(next); confirm(null) }
            }
        }
        drag.clear()
    }

    Box(Modifier.fillMaxSize().background(p.page).onGloballyPositioned { origin = it.boundsInRoot().topLeft }.testTag("lobby")) {
        Column(Modifier.fillMaxSize()) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(top = 4.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                TopBar(game, hero, display, flashing, onLevel = { navigator.showSheet(AppSheet.LEVEL_INFO) },
                    onCoins = { navigator.showSheet(AppSheet.COIN_INFO) }, onStreak = { navigator.openFromLobby(AppRoute.DcaHistory) },
                    float = float, unreadNotices = unreadNotices,
                    onNotices = { confirm(null); navigator.openFromLobby(AppRoute.Notices) },
                    onSettings = { confirm(null); navigator.openFromLobby(AppRoute.Settings) })
                banner()
                // Both sides of the mascot stay clear (使用者 2026-12-13): 通知 and 設定 are small in the top bar, the rest in
                // the bottom bar and 「我的常用」.
                Stage(ambient, call.bubble(locked))
                DcaCall(call, locked, onLog = { cancelReplay(); navigator.showSheet(AppSheet.QUICK_DCA) },
                    onBroker = { pick ->
                        confirm(null)
                        val chosen = BrokerApps.chosen(data.settings)
                        if (pick || chosen == null) modal = LobbyModal.BROKER else openBroker(context, chosen)
                    })
                FavoritesCard(favorites, badges, floating = ambient, still = reduce || testing, drag = drag,
                    menu = menu?.takeIf { it.second == DragFrom.FAVORITES }?.first, onMenu = { menu = it?.let { i -> i to DragFrom.FAVORITES } },
                    open = ::go, update = ::saveFavorites, onDragEnd = ::drop)
                if (reportNotice && reportMember) ReportNotice { reportNotice = false; navigator.openFromLobby(AppRoute.Report) }
                // Under the stage and the buttons, over the quests, so the mascot never moves for it (iPhone).
                holiday?.let { h ->
                    HolidayCard(h, onOpen = { cancelReplay(); confirm(null); navigator.openFromLobby(AppRoute.Member) }, onClose = {
                        data.settings.putString(HolidayIntroNotice.dismissedKey, HolidayIntroNotice.campaign)
                        holidayDismissed = HolidayIntroNotice.campaign
                    })
                }
                QuestCard(game, portfolio, month, display?.unticked ?: emptySet(), popping, locked,
                    onDca = { cancelReplay(); navigator.showSheet(AppSheet.QUICK_DCA) },
                    onPlace = { place ->
                        cancelReplay()
                        when (place) {
                            is QuestPlace.OfFeature -> navigator.open(place.feature)
                            is QuestPlace.Screen -> navigator.openIn(place.feature, place.route)
                            is QuestPlace.LobbyScreen -> navigator.openFromLobby(place.route)
                        }
                    })
                // 每日簽到和每日一題移到對戰頁最上面（使用者 2026-12-13 導覽改版）；紅點在底部列的「對戰」（DockItem.badges）。
            }
            Dock {
                LobbyDockBar(DockItem.bar(showsAI), badges, favorites, drag,
                    menu = menu?.takeIf { it.second == DragFrom.BAR }?.first, onMenu = { menu = it?.let { i -> i to DragFrom.BAR } },
                    open = ::go, addFavorite = { item -> saveFavorites(DockItem.inserting(item, null, favorites)); confirm(null) }, onDragEnd = ::drop)
            }
        }
        DockGhost(drag, origin)
        // A tap anywhere ends the replay at its final state (iPhone: the simultaneous tap while playing).
        if (replay != null) Box(Modifier.fillMaxSize().clickable(indication = null, interactionSource = null) { cancelReplay(); celebrateIfDue() }
            .clearAndSetSemantics { })
    }

    when (modal) {
        LobbyModal.BROKER -> ModalBottomSheet(onDismissRequest = { modal = null }, containerColor = p.page,
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
            BrokerPickerSheet(onPick = { broker -> modal = null; broker?.let { openBroker(context, it) } }, onCancel = { modal = null })
        }
        null -> Unit
    }

    levelUp?.let { moment ->
        fun accept() { data.acceptLevelUp(moment.level); levelUp = null }
        Dialog(onDismissRequest = {}, properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnBackPress = false, decorFitsSystemWindows = false)) {
            LevelUpScreen(moment, access.wearsMemberSkins, onAccept = ::accept, onWear = { id ->
                accept()
                data.selectSkin(id)
                navigator.openStack(listOf(AppRoute.Feature(Feature.TOOLS), AppRoute.Member, AppRoute.Skins))
            })
        }
    }
}

/**
 * The replay's steps on [plan]'s clock (iPhone `LobbyReplayPlayer.play`): quest ticks, the coins counting up in at most
 * six steps, 「+N 訓練點」, the bar filling (to full, a flash, then the new level when it crosses one).
 */
internal suspend fun playReplay(
    r: LobbyReplay, plan: LobbyReplayPlan,
    show: (LobbyDisplay) -> Unit, flash: (Boolean) -> Unit, pop: (String?) -> Unit, floatText: (String?) -> Unit,
) {
    var d = LobbyDisplay(r.levelFrom, LobbyReplayPlan.fraction(r.xpFrom).toFloat(), r.coinsFrom, r.newQuests.toSet())
    show(d)
    var clock = 0.0
    suspend fun until(at: Double) { if (at > clock) { delay(((at - clock) * 1000).toLong()); clock = at } }
    for (tick in plan.ticks) {
        until(tick.at)
        d = d.copy(unticked = d.unticked - tick.quest); show(d); pop(tick.quest)
    }
    if (plan.ticks.isNotEmpty()) { until(clock + plan.tickGap); pop(null) }
    plan.coinsAt?.let { at ->
        until(at + LobbyReplayPlan.flight)
        val steps = minOf(6, r.coinsTo - r.coinsFrom)
        for (i in 1..steps) {
            d = d.copy(coins = r.coinsFrom + (r.coinsTo - r.coinsFrom) * i / steps); show(d)
            delay((LobbyReplayPlan.coinSettle * 1000 / steps).toLong())
        }
        clock += LobbyReplayPlan.coinSettle
    }
    plan.trainingAt?.let { at -> if (plan.barAt == null) { until(at); floatText("+${r.trainingGained} 訓練點") } }
    plan.barAt?.let { at ->
        until(at)
        if (r.trainingGained > 0) floatText("+${r.trainingGained} 訓練點")
        val target = if (r.crossesLevel) 1f else LobbyReplayPlan.fraction(r.xpTo).toFloat()
        // Linear, in frames of about 1/60 s (no frame clock needed, so the steps also run in unit tests).
        val start = d.fraction
        val frames = (LobbyReplayPlan.bar * 60).toInt()
        for (i in 1..frames) {
            d = d.copy(fraction = start + (target - start) * i / frames); show(d)
            delay((LobbyReplayPlan.bar * 1000 / frames).toLong())
        }
        clock += LobbyReplayPlan.bar
        if (r.crossesLevel) {
            flash(true); until(clock + LobbyReplayPlan.flash); flash(false)
            d = d.copy(level = r.levelTo, fraction = LobbyReplayPlan.fraction(r.xpTo).toFloat()); show(d)
        } else until(at + maxOf(LobbyReplayPlan.bar, LobbyReplayPlan.float))
    }
    until(plan.total)
}

@Composable
private fun TopBar(game: GameState, hero: LobbyHero, display: LobbyDisplay?, flashing: Boolean,
                   onLevel: () -> Unit, onCoins: () -> Unit, onStreak: () -> Unit, float: String?,
                   unreadNotices: Int, onNotices: () -> Unit, onSettings: () -> Unit) {
    val skin = LocalSkin.current
    val p = skin.palette
    val level = GameRules.level(game.xp)
    val fraction = display?.fraction ?: LobbyReplayPlan.fraction(game.xp).toFloat()
    val coins = display?.coins ?: game.coins
    val flashScale by animateFloatAsState(if (flashing) 1.6f else 1f, label = "flash")
    // 4 between the plates (was 6): on a 411-wide phone 「存股新手」 was cut to 「存股」 (emulator, 2026-12-17).
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(Modifier.weight(1f, fill = false)) {
            LobbyPlate(strong = true, seed = 11uL, modifier = Modifier.clickable(role = Role.Button, onClick = onLevel)
                .semantics { contentDescription = "等級說明，等級 $level" }.testTag("lobby-level")) {
                Row(Modifier.padding(start = 2.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    LobbyMedal(44.dp) { MedalLevel(display?.level ?: level, 17f) }
                    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        // As on iPhone: a little smaller when tight (minimumScaleFactor 0.8), then 「…」 rather than cut.
                        val titleStyle = skinText(SkinFont.Title(12f), p.ink)
                        androidx.compose.foundation.text.BasicText(LevelTitle.of(display?.level ?: level), style = titleStyle, maxLines = 1,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                            autoSize = androidx.compose.foundation.text.TextAutoSize.StepBased(minFontSize = titleStyle.fontSize * 0.8f, maxFontSize = titleStyle.fontSize))
                        Box(Modifier.widthIn(min = 40.dp, max = 84.dp).fillMaxWidth().height(6.dp).scale(1f, flashScale).clip(RoundedCornerShape(50))
                            .background(p.sub.copy(alpha = 0.4f)).semantics { contentDescription = "經驗"; stateDescription = "${game.xp} 經驗" }.testTag("lobby-xp")) {
                            Box(Modifier.fillMaxWidth(fraction.coerceIn(0f, 1f)).height(6.dp).background(p.accent))
                            if (flashing) Box(Modifier.fillMaxSize().background(Color.White.copy(alpha = 0.9f)))
                        }
                    }
                }
            }
            float?.let {
                Text(it, style = skinText(SkinFont.Title(12f), p.accent), modifier = Modifier.align(Alignment.BottomCenter).offset(y = 22.dp))
            }
        }
        Spacer(Modifier.weight(0.01f))
        LobbyPlate(modifier = Modifier.defaultMinSize(minHeight = 44.dp).clickable(role = Role.Button, onClick = onCoins)
            .semantics { contentDescription = "金幣 ${game.coins}" }.testTag("lobby-coins")) {
            Row(Modifier.padding(start = 6.dp, end = 8.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                LobbyCoin(Modifier.padding(1.dp).size(18.dp))
                Text(grouped(coins), style = skinText(SkinFont.Mono(12f), p.ink), maxLines = 1)
            }
        }
        LobbyPlate(modifier = Modifier.defaultMinSize(minHeight = 44.dp).clickable(role = Role.Button, onClick = onStreak)
            .semantics { contentDescription = hero.label }.testTag("lobby-streak")) {
            Row(Modifier.padding(start = 6.dp, end = 8.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("🔥", style = skinText(SkinFont.Body(12f), p.up))
                Text(hero.plate, style = skinText(SkinFont.Mono(12f), p.ink), maxLines = 1)
            }
        }
        // Small, in the top right corner (使用者 2026-12-13): 通知 with its count, and 設定.
        val notices = LobbyShortcut.NOTICES
        CornerButton(bell = true, LobbyShortcut.badge(notices, unreadNotices), LobbyShortcut.spoken(notices, unreadNotices), "lobby-notices", onNotices)
        CornerButton(bell = false, 0, "設定", "lobby-settings", onSettings)
    }
}

/** A small round button in the top bar's right corner, with a red dot when something waits (iPhone `cornerButton`). */
@Composable
private fun CornerButton(bell: Boolean, badge: Int, label: String, tag: String, onClick: () -> Unit) {
    val p = LocalSkin.current.palette
    Box(Modifier.defaultMinSize(minWidth = 36.dp, minHeight = 44.dp).clickable(role = Role.Button, onClick = onClick)
        .clearAndSetSemantics { contentDescription = label }.testTag(tag), contentAlignment = Alignment.Center) {
        Box {
            LobbyPlate(seed = SkinSeed.of(tag)) {
                Box(Modifier.size(30.dp), contentAlignment = Alignment.Center) { CornerGlyph(bell, p.ink, Modifier.size(16.dp)) }
            }
            LobbyShortcut.badgeText(badge)?.let { LobbyBadge(it, Modifier.align(Alignment.TopEnd).offset(5.dp, (-5).dp)) }
        }
    }
}

/** 存股獸's stage over the skin's decoration, both sides clear (iPhone LobbyView's stage since 2026-12-13). */
@Composable
private fun Stage(ambient: Boolean, line: String?) {
    Box(Modifier.fillMaxWidth()) {
        SkinDecor(DecorPage.LOBBY, Modifier.fillMaxWidth().height(LobbyStageGeometry.height.dp), soft = true)
        LobbyStage(ambient, line, Modifier.fillMaxWidth(), decoration = com.sonia.etftogo.ui.shop.LobbyDecorLook.of(LocalAppStore.current.data.portfolio.collectAsStateWithLifecycle().value.game))
    }
}

/** 「＋ 記一筆本月定投」, the line under it and 打開我的券商 (iPhone `dcaCall`, `OpenBrokerButton`). */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DcaCall(call: LobbyDCACall, locked: Boolean, onLog: () -> Unit, onBroker: (pick: Boolean) -> Unit) {
    val p = LocalSkin.current.palette
    val store = LocalAppStore.current
    Column(Modifier.fillMaxWidth().padding(top = 2.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        LobbyCallButton(call.title, primary = !call.logged, enabled = !locked,
            modifier = Modifier.alpha(if (locked) 0.4f else 1f)
                .semantics { contentDescription = if (call.logged) "本月已定投，再記一筆" else "記一筆本月定投" }
                .testTag(if (call.logged) "lobby-quick-dca-again" else "lobby-quick-dca"), onClick = onLog)
        Text(call.noteShown(locked), style = skinText(SkinFont.Body(12f), p.sub), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        val chosen = BrokerApps.chosen(store.data.settings)
        val hint = chosen?.let { "打開${it.name}的 App，下單後回來記一筆" } ?: "先選你用的券商"
        Box(Modifier.padding(top = 2.dp).semantics {
            contentDescription = "${BrokerApps.buttonTitle}，$hint"
            customActions = listOf(CustomAccessibilityAction(BrokerApps.changeTitle) { onBroker(true); true })
        }.combinedClickable(onClick = { onBroker(false) }, onLongClick = { onBroker(true) }).testTag("lobby-open-broker")) {
            SkinButton("↗ ${BrokerApps.buttonTitle}", onClick = { onBroker(false) }, primary = false, horizontal = 18.dp)
        }
    }
}

/** 「上個月的怪獸月報出爐了」 (iPhone `reportNoticeCard`), for members, once a month. */
@Composable
private fun ReportNotice(onOpen: () -> Unit) {
    val p = LocalSkin.current.palette
    SkinCard(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onOpen)
        .clearAndSetSemantics { contentDescription = "上個月的怪獸月報出爐了，打開看看" }.testTag("lobby-report-notice")) {
        Row(Modifier.defaultMinSize(minHeight = 28.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            SkinImage(SkinArtName.CROWN, Modifier.size(22.dp))
            Text("上個月的怪獸月報出爐了", style = skinText(SkinFont.Title(14f), p.ink), modifier = Modifier.weight(1f))
            Text("看看 ›", style = skinText(SkinFont.Mono(12f), p.sub))
        }
    }
}

/**
 * 年底限定｜新訂戶首月半價 (iPhone `holidayCard`): the crown, the title and Play's prices; a tap opens 會員, the small ✕
 * hides it for the campaign.
 */
@Composable
private fun HolidayCard(notice: HolidayIntroNotice, onOpen: () -> Unit, onClose: () -> Unit) {
    val p = LocalSkin.current.palette
    SkinCard(Modifier.fillMaxWidth().testTag("lobby-xmas-card")) {
        Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(Modifier.weight(1f).defaultMinSize(minHeight = 32.dp).clickable(role = Role.Button, onClick = onOpen)
                .clearAndSetSemantics { contentDescription = "${notice.title}，${notice.line}，打開怪獸會員" }.testTag("lobby-xmas"),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SkinImage(SkinArtName.CROWN, Modifier.size(22.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(notice.title, style = skinText(SkinFont.Title(14f), p.ink))
                    Text(notice.line, style = skinText(SkinFont.Body(12f), p.sub))
                }
                Text("›", style = skinText(SkinFont.Title(18f), p.sub))
            }
            Box(Modifier.size(32.dp).clickable(role = Role.Button, onClick = onClose)
                .clearAndSetSemantics { contentDescription = "關閉這則優惠" }.testTag("lobby-xmas-close"), contentAlignment = Alignment.Center) {
                Text("✕", style = skinText(SkinFont.Title(11f), p.sub))
            }
        }
    }
}

/** 本月任務 (iPhone `questCard`): done / total, the bar, a chip per quest; a chip not done leads to where it is done. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun QuestCard(game: GameState, records: Portfolio, month: YearMonth, unticked: Set<String>, popping: String?, locked: Boolean,
                      onDca: () -> Unit, onPlace: (QuestPlace) -> Unit) {
    val skin = LocalSkin.current
    val p = skin.palette
    val quests = Quests.forMonth(month, game.habit ?: Habit.DCA, game.isNewbie)
    // 這個月的「試試○○」（導覽改版 2026-12-13）：在三格下面自己一列，旁邊寫自己的獎勵，所以「本月任務 x / 3」、進度條和
    // 小工具仍只算原本三個。
    val extra = Quests.tryQuest(month, game)
    fun doneOf(q: Quest) = game.isDone(q, month, records)
    val done = quests.count { doneOf(it) && it.id !in unticked }
    val finalDone = quests.count(::doneOf)
    val questXP = GameRules.xp[XPEvent.QUEST_DONE] ?: 0
    val reward = quests.size * questXP
    SkinCard(Modifier.fillMaxWidth().testTag("lobby-quests")) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(Modifier.clearAndSetSemantics { contentDescription = "本月任務 $finalDone/${quests.size}" }, horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text("本月任務", style = skinText(SkinFont.Title(14f), p.ink))
                Text("$done / ${quests.size}", style = skinText(SkinFont.Mono(13f), if (skin.lightText) p.accent else p.ink),
                    modifier = Modifier.scale(if (popping != null) 1.12f else 1f))
            }
            Spacer(Modifier.weight(1f))
            Text("+$reward XP", style = skinText(SkinFont.Mono(11f), p.sub))
        }
        Spacer(Modifier.height(8.dp))
        SkinBar(if (quests.isEmpty()) 0f else done.toFloat() / quests.size, Modifier.fillMaxWidth().semantics { contentDescription = "本月任務進度" },
            height = if (skin.style.button == SkinStyle.ButtonKind.PIXEL_BLOCK) 12.dp else 6.dp)
        Spacer(Modifier.height(8.dp))
        val chip: @Composable (Quest, Modifier) -> Unit = { quest, modifier ->
            val isDone = doneOf(quest)
            val shown = isDone && quest.id !in unticked
            val feature = quest.feature
            val action: (() -> Unit)? = when {
                isDone -> null
                quest.trigger == QuestTrigger.DCA_LOGGED -> if (locked) null else onDca
                // 「試試○○」打開它的功能；打開就完成任務（TriedFeatureNote）。
                feature != null -> { { onPlace(QuestPlace.of(feature)) } }
                else -> QuestPlace.of(quest.trigger)?.let { place -> { onPlace(place) } }
            }
            val base = modifier.defaultMinSize(minHeight = 44.dp)
            val mod = if (action != null) base.clickable(role = Role.Button, onClickLabel = questHint(quest), onClick = action) else base
            Box(mod.clearAndSetSemantics {
                contentDescription = quest.title; stateDescription = if (isDone) "已完成" else "未完成"
            }.testTag("lobby-quest-${quest.id}"), contentAlignment = Alignment.Center) {
                QuestChipFace(QuestChip.title(quest), shown, Modifier.scale(if (popping == quest.id) 1.25f else 1f))
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            quests.forEach { quest -> chip(quest, Modifier) }
        }
        // 「試試○○」：它的晶片，和這一列最後面它的獎勵。
        extra?.let { quest ->
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                chip(quest, Modifier.weight(1f, fill = false))
                Spacer(Modifier.weight(1f))
                Text("+$questXP XP", style = skinText(SkinFont.Mono(11f), p.sub), modifier = Modifier.clearAndSetSemantics {})
            }
        }
    }
}

/** What TalkBack says a quest's chip does (iPhone `questHint`). */
private fun questHint(quest: Quest): String = when {
    quest.trigger == QuestTrigger.DCA_LOGGED -> "記一筆本月定投"
    quest.feature != null -> "打開${quest.feature?.title}"
    else -> "前往完成"
}

/** The bar pinned to the bottom (iPhone `dock`), under a thin line in the skin's divider, on a page-coloured backing. */
@Composable
private fun Dock(content: @Composable () -> Unit) {
    val p = LocalSkin.current.palette
    Column(Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(p.page.copy(alpha = 0f), p.page), endY = 40f))
        .padding(top = 6.dp, bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SkinDivider(seed = 83uL, modifier = Modifier.padding(horizontal = 20.dp))
        content()
    }
}
