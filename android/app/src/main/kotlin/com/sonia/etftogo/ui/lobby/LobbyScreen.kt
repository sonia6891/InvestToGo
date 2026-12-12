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
import com.sonia.etftogo.data.checkIn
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

/** The lobby's sheets of its own (iPhone `LobbyInfo` and the broker picker, 每日一題). */
private enum class LobbyModal { BROKER, QUIZ }

/**
 * The lobby (iPhone `LobbyView`, spec §3): the three plates (等級、金幣、連續定投), the 怪獸會員全開 [banner], 存股獸 on its
 * stage with the four round objects, 「＋ 記一筆本月定投」 and 打開我的券商, 怪獸月報 (member), 本月任務, 每日, the footer
 * and the four features at the bottom. Arriving replays what changed since it was last shown (LobbyReplay), then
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
    val unreadNotices = remember(portfolio, alerts, official, readNotices) {
        AppNotice.unreadCount(AppNotice.all(portfolio, alerts, official, data.now()), readNotices, data.settings.getString(AppSettings.Keys.startedDay))
    }
    val free = !sheetUp && modal == null && levelUp == null && !notesUp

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
        val order = Quests.forMonth(YearMonth.of(t), g.habit ?: Habit.DCA, g.isNewbie).map { it.id }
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

    Box(Modifier.fillMaxSize().background(p.page).testTag("lobby")) {
        Column(Modifier.fillMaxSize()) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(top = 4.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                TopBar(game, hero, display, flashing, onLevel = { navigator.showSheet(AppSheet.LEVEL_INFO) },
                    onCoins = { navigator.showSheet(AppSheet.COIN_INFO) }, onStreak = { navigator.openFromLobby(AppRoute.DcaHistory) },
                    float = float)
                banner()
                StageWithObjects(ambient, call.bubble(locked), unreadNotices) { route, feature ->
                    cancelReplay(); confirm(null)
                    if (feature != null) navigator.open(feature) else if (route != null) navigator.openFromLobby(route)
                }
                DcaCall(call, locked, onLog = { cancelReplay(); navigator.showSheet(AppSheet.QUICK_DCA) },
                    onBroker = { pick ->
                        confirm(null)
                        val chosen = BrokerApps.chosen(data.settings)
                        if (pick || chosen == null) modal = LobbyModal.BROKER else openBroker(context, chosen)
                    })
                if (reportNotice && reportMember) ReportNotice { reportNotice = false; navigator.openFromLobby(AppRoute.Report) }
                QuestCard(game, portfolio, month, display?.unticked ?: emptySet(), popping, locked,
                    onDca = { cancelReplay(); navigator.showSheet(AppSheet.QUICK_DCA) },
                    onPlace = { place ->
                        cancelReplay()
                        when (place) {
                            is QuestPlace.OfFeature -> navigator.open(place.feature)
                            is QuestPlace.Screen -> navigator.openIn(place.feature, place.route)
                        }
                    })
                DailyCard(game, now, locked, onCheckIn = { data.checkIn(); confirm(null) }, onQuiz = { modal = LobbyModal.QUIZ },
                    onBattle = { confirm(null); navigator.openFromLobby(LobbyShortcut.BATTLE.route) })
                Footer(skin.name, onSkins = { navigator.openFromLobby(AppRoute.Skins) },
                    onSettings = { confirm(null); navigator.openFromLobby(AppRoute.Settings) })
            }
            Dock { feature -> cancelReplay(); confirm(null); navigator.open(feature) }
        }
        // A tap anywhere ends the replay at its final state (iPhone: the simultaneous tap while playing).
        if (replay != null) Box(Modifier.fillMaxSize().clickable(indication = null, interactionSource = null) { cancelReplay(); celebrateIfDue() }
            .clearAndSetSemantics { })
    }

    when (modal) {
        LobbyModal.BROKER -> ModalBottomSheet(onDismissRequest = { modal = null }, containerColor = p.page,
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
            BrokerPickerSheet(onPick = { broker -> modal = null; broker?.let { openBroker(context, it) } }, onCancel = { modal = null })
        }
        LobbyModal.QUIZ -> ModalBottomSheet(onDismissRequest = { modal = null }, containerColor = p.page,
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
            DailyQuizSheet(onClose = { modal = null })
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
                   onLevel: () -> Unit, onCoins: () -> Unit, onStreak: () -> Unit, float: String?) {
    val skin = LocalSkin.current
    val p = skin.palette
    val level = GameRules.level(game.xp)
    val fraction = display?.fraction ?: LobbyReplayPlan.fraction(game.xp).toFloat()
    val coins = display?.coins ?: game.coins
    val flashScale by animateFloatAsState(if (flashing) 1.6f else 1f, label = "flash")
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.weight(1f, fill = false)) {
            LobbyPlate(strong = true, seed = 11uL, modifier = Modifier.clickable(role = Role.Button, onClick = onLevel)
                .semantics { contentDescription = "等級說明，等級 $level" }.testTag("lobby-level")) {
                Row(Modifier.padding(start = 2.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    LobbyMedal(44.dp) { MedalLevel(display?.level ?: level, 17f) }
                    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Text(LevelTitle.of(display?.level ?: level), style = skinText(SkinFont.Title(12f), p.ink), maxLines = 1)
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
    }
}

/** 存股獸's stage, with 圖鑑 and 成就 on the left and 通知, 會員 on the right (iPhone LobbyView's overlay). */
@Composable
private fun StageWithObjects(ambient: Boolean, line: String?, unreadNotices: Int, open: (AppRoute?, Feature?) -> Unit) {
    @Composable fun shortcut(item: LobbyShortcut) {
        val count = LobbyShortcut.badge(item, unreadNotices)
        RoundObject(item.title, item.art, LobbyShortcut.spoken(item, count), "lobby-side-${item.raw}", LobbyShortcut.badgeText(count)) { open(item.route, null) }
    }
    Box(Modifier.fillMaxWidth()) {
        SkinDecor(DecorPage.LOBBY, Modifier.fillMaxWidth().height(LobbyStageGeometry.height.dp), soft = true)
        LobbyStage(ambient, line, Modifier.fillMaxWidth(), decoration = com.sonia.etftogo.ui.shop.LobbyDecorLook.of(LocalAppStore.current.data.portfolio.collectAsStateWithLifecycle().value.game))
        Row(Modifier.fillMaxWidth().padding(top = LobbyShortcut.top.dp), verticalAlignment = Alignment.Top) {
            Column(verticalArrangement = Arrangement.spacedBy(LobbyShortcut.spacing.dp)) {
                LobbyShortcut.left.forEach { shortcut(it) }
                RoundObject(Feature.ACHIEVEMENTS.title, SkinArtName.ACHIEVEMENTS, "成就", "lobby-achievements") { open(null, Feature.ACHIEVEMENTS) }
            }
            Spacer(Modifier.weight(1f))
            Column(verticalArrangement = Arrangement.spacedBy(LobbyShortcut.spacing.dp)) {
                LobbyShortcut.right.forEach { shortcut(it) }
            }
        }
    }
}

/** A round object beside the stage (iPhone `roundObject`): a ring with the picture, its red dot, the title under it. */
@Composable
private fun RoundObject(title: String, art: SkinArtName, spoken: String, tag: String, badge: String? = null, onClick: () -> Unit) {
    val p = LocalSkin.current.palette
    Column(Modifier.width(LobbyShortcut.column.dp).height(LobbyShortcut.objectHeight.dp).clickable(role = Role.Button, onClick = onClick)
        .clearAndSetSemantics { contentDescription = spoken }.testTag(tag),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Box {
            LobbyFrame(LobbyShortcut.ring.dp, SkinSeed.of(title)) {
                SkinImage(art, Modifier.size(36.dp))
            }
            badge?.let { LobbyBadge(it, Modifier.align(Alignment.TopEnd).offset(4.dp, (-3).dp)) }
        }
        Text(title, style = skinText(SkinFont.Title(12f), p.ink), maxLines = 1)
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

/** 本月任務 (iPhone `questCard`): done / total, the bar, a chip per quest; a chip not done leads to where it is done. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun QuestCard(game: GameState, records: Portfolio, month: YearMonth, unticked: Set<String>, popping: String?, locked: Boolean,
                      onDca: () -> Unit, onPlace: (QuestPlace) -> Unit) {
    val skin = LocalSkin.current
    val p = skin.palette
    val quests = Quests.forMonth(month, game.habit ?: Habit.DCA, game.isNewbie)
    fun doneOf(q: Quest) = game.isDone(q, month, records)
    val done = quests.count { doneOf(it) && it.id !in unticked }
    val finalDone = quests.count(::doneOf)
    val reward = quests.size * (GameRules.xp[XPEvent.QUEST_DONE] ?: 0)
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
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            quests.forEach { quest ->
                val isDone = doneOf(quest)
                val shown = isDone && quest.id !in unticked
                val action: (() -> Unit)? = when {
                    isDone -> null
                    quest.trigger == QuestTrigger.DCA_LOGGED -> if (locked) null else onDca
                    else -> QuestPlace.of(quest.trigger)?.let { place -> { onPlace(place) } }
                }
                val base = Modifier.defaultMinSize(minHeight = 44.dp)
                val mod = if (action != null) base.clickable(role = Role.Button, onClick = action) else base
                Box(mod.clearAndSetSemantics {
                    contentDescription = quest.title; stateDescription = if (isDone) "已完成" else "未完成"
                }.testTag("lobby-quest-${quest.id}"), contentAlignment = Alignment.Center) {
                    QuestChipFace(QuestChip.title(quest), shown, Modifier.scale(if (popping == quest.id) 1.25f else 1f))
                }
            }
        }
    }
}

/** 「外觀主題・name」 and 設定 (iPhone `footer`). */
@Composable
private fun Footer(skinName: String, onSkins: () -> Unit, onSettings: () -> Unit) {
    val p = LocalSkin.current.palette
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text("🎨 外觀主題・$skinName", style = skinText(SkinFont.Body(12f), p.sub), maxLines = 1,
            modifier = Modifier.defaultMinSize(minHeight = 44.dp).clickable(role = Role.Button, onClick = onSkins).padding(vertical = 12.dp)
                .semantics { contentDescription = "外觀主題：$skinName" }.testTag("lobby-skin-label"))
        Spacer(Modifier.weight(1f))
        LobbyPlate(seed = 29uL, modifier = Modifier.defaultMinSize(minHeight = 44.dp).clickable(role = Role.Button, onClick = onSettings)
            .clearAndSetSemantics { contentDescription = "設定" }.testTag("lobby-settings")) {
            Text("⚙ 設定", style = skinText(SkinFont.Title(12f), p.ink), modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp))
        }
    }
}

/** The four features at the bottom (iPhone `dock`): 找 ETF, 配息, 怪獸, 工具. */
@Composable
private fun Dock(onOpen: (Feature) -> Unit) {
    val p = LocalSkin.current.palette
    Column(Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(p.page.copy(alpha = 0f), p.page), endY = 40f))
        .padding(horizontal = 8.dp).padding(top = 6.dp, bottom = 6.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SkinDivider(seed = 83uL, modifier = Modifier.padding(horizontal = 12.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
            listOf(Feature.FIND, Feature.DIVIDENDS, Feature.POCKET, Feature.TOOLS).forEach { feature ->
                Column(Modifier.weight(1f).widthIn(min = 80.dp).clickable(role = Role.Button) { onOpen(feature) }
                    .clearAndSetSemantics { contentDescription = feature.title }.testTag("lobby-${feature.rawValue}"),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    SkinImage(feature.art, Modifier.size(64.dp))
                    Text(feature.title, style = skinText(SkinFont.Title(14f), p.ink), maxLines = 1)
                }
            }
        }
    }
}

