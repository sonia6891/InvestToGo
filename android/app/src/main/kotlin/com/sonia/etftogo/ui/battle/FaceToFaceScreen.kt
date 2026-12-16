package com.sonia.etftogo.ui.battle

import com.sonia.etftogo.lock.launchExpecting
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sonia.etftogo.battle.BattleService
import com.sonia.etftogo.battle.nearby.BluetoothNearbyLink
import com.sonia.etftogo.battle.nearby.FaceToFaceSession
import com.sonia.etftogo.battle.nearby.NearbyRadio
import com.sonia.etftogo.battle.nearby.NearbyRoom
import com.sonia.etftogo.core.game.Battle
import com.sonia.etftogo.core.game.BattleDeck
import com.sonia.etftogo.core.game.BattleText
import com.sonia.etftogo.core.game.GameState
import com.sonia.etftogo.core.game.markBattleSeen
import com.sonia.etftogo.nav.AppRoute
import com.sonia.etftogo.nav.LocalNavigator
import com.sonia.etftogo.ui.design.LocalSkin
import com.sonia.etftogo.ui.design.palette
import com.sonia.etftogo.ui.design.SkinButton
import com.sonia.etftogo.ui.design.SkinCard
import com.sonia.etftogo.ui.design.SkinFont
import com.sonia.etftogo.ui.design.SkinPage
import com.sonia.etftogo.ui.design.SkinPageTitle
import com.sonia.etftogo.ui.design.SkinSection
import com.sonia.etftogo.ui.design.skinText
import com.sonia.etftogo.ui.dividends.SectionHeading
import com.sonia.etftogo.ui.shell.LocalAppStore
import kotlinx.coroutines.launch
import java.util.UUID

/** What one tap on 開房間, 加入 or 跟小存練習 opened: its room lives until 離開. */
private data class FaceToFaceRun(val mode: FaceToFaceSession.Mode, val nickname: String, val id: String = UUID.randomUUID().toString())

/**
 * 面對面對戰 (design 2026-12-08 §5.1, §5.7, §5.9, iPhone FaceToFaceHomeView): 開房間, 加入 and 跟小存練習, then the room
 * a [FaceToFaceSession] drives until 離開. No sign-in and no network: the nickname is the cloud one when there is one,
 * otherwise the one kept on this phone, asked for the first time (`NicknameSheet(local = true)`). Fewer than five
 * cards stops all three before any room opens.
 *
 * Android only: 開房間 and 加入 ask for 附近的裝置 (Android 12+) or location (加入 on Android 9–11) the first time,
 * after a word on why (design §6); 跟小存練習 uses no Bluetooth and asks for nothing.
 */
@Composable
fun FaceToFaceScreen() {
    val store = LocalAppStore.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val service = remember(store) { BattleService.of(store) }
    val portfolio by store.data.portfolio.collectAsStateWithLifecycle()
    val cloudNickname by service.nickname.collectAsStateWithLifecycle()
    val game = portfolio.game ?: GameState()
    val nickname = cloudNickname ?: game.faceToFaceNickname
    val count = remember(game.collected) { BattleDeck.candidates(game.collected, store.market.dexFunds).size }
    var run by remember { mutableStateOf<FaceToFaceRun?>(null) }
    var naming by remember { mutableStateOf(false) }
    var pending by remember { mutableStateOf<FaceToFaceSession.Mode?>(null) }
    var checking by remember { mutableStateOf(false) }
    var canHost by remember { mutableStateOf(true) }
    var asking by remember { mutableStateOf<FaceToFaceSession.Mode?>(null) }
    val simulatedLink = store.args.testing && store.args.has("--demo-nearby")

    LaunchedEffect(Unit) {
        // A Bluetooth name a killed host left as its room number comes back first.
        BluetoothNearbyLink.restoreLeftoverName(context)
        // The cloud nickname, once a launch, when signed in (§5.7: it is the one used when there is one).
        if (service.signedIn && !service.nicknameLoaded.value) runCatching { service.loadNickname() }
    }

    fun start(mode: FaceToFaceSession.Mode) {
        val name = service.nickname.value ?: store.data.portfolio.value.game?.faceToFaceNickname
        if (name != null) run = FaceToFaceRun(mode, name) else { pending = mode; naming = true }
    }

    val permissionsLock = com.sonia.etftogo.ui.shell.LocalAppStore.current.lock
    val permissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        // Refused or not, the room opens: the link then says 「沒有藍牙權限」 with 打開設定, as iPhone does.
        asking?.let { start(it) }
        asking = null
    }
    var explaining by remember { mutableStateOf<FaceToFaceSession.Mode?>(null) }

    fun open(mode: FaceToFaceSession.Mode) {
        if (run != null || checking || count < Battle.deckSize) return
        checking = true
        scope.launch {
            // A nickname kept on this phone is enough to play offline; only with none is the cloud asked first.
            if (service.nickname.value == null && store.data.portfolio.value.game?.faceToFaceNickname == null && service.signedIn &&
                !service.nicknameLoaded.value) runCatching { service.loadNickname() }
            checking = false
            val bluetooth = mode != FaceToFaceSession.Mode.PRACTICE && !simulatedLink
            if (bluetooth && !BluetoothNearbyLink.granted(context, mode == FaceToFaceSession.Mode.HOST)) explaining = mode else start(mode)
        }
    }

    val current = run
    if (current != null) {
        FaceToFaceRoom(current) { hostable ->
            if (!hostable) canHost = false
            run = null
        }
    } else {
        val p = LocalSkin.current.palette
        val enough = count >= Battle.deckSize
        val live = enough && !checking
        SkinPage(testTag = "face-to-face") {
            SkinPageTitle(BattleText.f2fTitle)
            SkinSection(BattleText.f2fFriendTitle, subtitle = BattleText.f2fFriendSubtitle) {
                Column(Modifier.padding(vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    SkinButton(BattleText.f2fHost, onClick = { open(FaceToFaceSession.Mode.HOST) }, stretch = true, enabled = live && canHost,
                        modifier = Modifier.testTag("f2f-host"))
                    if (!canHost) Text(BattleText.f2fCannotHost, style = skinText(SkinFont.Body(13f), p.sub), modifier = Modifier.testTag("f2f-cannot-host"))
                    SkinButton(BattleText.f2fJoin, onClick = { open(FaceToFaceSession.Mode.GUEST) }, primary = false, stretch = true, enabled = live,
                        modifier = Modifier.testTag("f2f-join"))
                }
            }
            SkinSection(BattleText.f2fPracticeTitle, subtitle = BattleText.f2fPracticeSubtitle) {
                SkinButton(BattleText.f2fPractice, onClick = { open(FaceToFaceSession.Mode.PRACTICE) }, primary = false, stretch = true, enabled = live,
                    modifier = Modifier.padding(vertical = 6.dp).testTag("f2f-practice"))
            }
            if (!enough) CollectCard(count)
            if (nickname != null) Text(BattleText.f2fNickname(nickname), style = skinText(SkinFont.Body(13f), p.sub), modifier = Modifier.testTag("f2f-nickname"))
            BattleDisclaimer()
        }
    }

    explaining?.let { mode ->
        AlertDialog(
            onDismissRequest = { explaining = null },
            title = { Text("使用藍牙") },
            text = { Text(BattleText.f2fPermissionWhy) },
            confirmButton = {
                TextButton(onClick = {
                    explaining = null
                    asking = mode
                    permissions.launchExpecting(permissionsLock, BluetoothNearbyLink.allPermissions().toTypedArray())
                }, modifier = Modifier.testTag("f2f-permission-go")) { Text("繼續") }
            },
            dismissButton = { TextButton(onClick = { explaining = null }) { Text("取消") } },
        )
    }
    if (naming) NicknameSheet(game.faceToFaceNickname ?: "", local = true, onDismiss = {
        naming = false
        val mode = pending
        pending = null
        val name = service.nickname.value ?: store.data.portfolio.value.game?.faceToFaceNickname
        if (mode != null && name != null) run = FaceToFaceRun(mode, name)
    })
}

@Composable
private fun CollectCard(count: Int) {
    val nav = LocalNavigator.current
    val p = LocalSkin.current.palette
    SkinCard {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(BattleText.collectMore(count), style = skinText(SkinFont.Body(14f), p.ink), modifier = Modifier.testTag("f2f-collect"))
            SkinButton("去圖鑑看看", onClick = { nav.push(AppRoute.DexBook) }, primary = false, horizontal = 18.dp)
        }
    }
}

/**
 * One room, from 開房間, 加入 or 跟小存練習 to 離開: whatever [FaceToFaceSession.screen] says, in the skin. Leaving the
 * page (離開, or back) closes the link and lets the screen turn off again; the app going to the background drops a
 * connection, as on iPhone.
 */
@Composable
private fun FaceToFaceRoom(run: FaceToFaceRun, onLeave: (Boolean) -> Unit) {
    val store = LocalAppStore.current
    val context = LocalContext.current
    val view = LocalView.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val service = remember(store) { BattleService.of(store) }
    val simulated = store.args.testing
    val session = remember(run.id) {
        FaceToFaceSession(
            mode = run.mode,
            link = FaceToFaceSession.link(run.mode, simulated, store.args.has("--demo-nearby"), { BluetoothNearbyLink(context) }),
            nickname = run.nickname,
            keep = { record ->
                service.keep(record)
                // Seen here, so the lobby shows no red dot for it (§5.6).
                store.data.updateGame { it.markBattleSeen(record.id) }
            },
            cloudNickname = { service.nickname.value },
            saveNickname = { name -> store.data.updateGame { it.copy(faceToFaceNickname = name) } },
            awake = { on -> view.keepScreenOn = on },
            nonce = FaceToFaceSession.nonceSource(run.mode, simulated),
            roomCode = FaceToFaceSession.roomCodeSource(simulated),
        )
    }
    DisposableEffect(session) {
        session.begin()
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_STOP) session.enteredBackground() }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            session.leave()
        }
    }
    val screen by session.screen.collectAsStateWithLifecycle()
    val rooms by session.rooms.collectAsStateWithLifecycle()
    val opponent by session.opponent.collectAsStateWithLifecycle()
    val opponentReady by session.opponentReady.collectAsStateWithLifecycle()
    val mismatch by session.resultMismatch.collectAsStateWithLifecycle()
    val radio by session.radio.collectAsStateWithLifecycle()
    var roomCode by remember { mutableStateOf<String?>(null) }
    var started by remember { mutableStateOf(false) }
    var joining by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(screen) {
        (screen as? FaceToFaceSession.Screen.Hosting)?.let { roomCode = it.code }
        if (screen != FaceToFaceSession.Screen.Confirming) started = false
        if (screen != FaceToFaceSession.Screen.Browsing) joining = null
    }
    fun leave() {
        session.leave()
        onLeave(session.canHost.value)
    }
    val p = LocalSkin.current.palette

    when (val shown = screen) {
        FaceToFaceSession.Screen.Idle -> SkinPage(testTag = "face-to-face-room") {
            SkinPageTitle(BattleText.f2fTitle)
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = p.accent, modifier = Modifier.size(28.dp)) }
            LeaveButton(::leave)
        }
        is FaceToFaceSession.Screen.Hosting -> SkinPage(testTag = "face-to-face-room") {
            SkinPageTitle(BattleText.f2fTitle)
            if (session.mode == FaceToFaceSession.Mode.PRACTICE) {
                SkinCard(Modifier.testTag("f2f-practice-joining").semantics(mergeDescendants = true) {}) {
                    Text(BattleText.f2fPracticeJoining, style = skinText(SkinFont.Title(17f), p.ink), textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
                }
                LeaveButton(::leave)
            } else {
                SkinCard {
                    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(BattleText.f2fRoomNumber, style = skinText(SkinFont.Title(14f), p.sub))
                        Text(shown.code, style = skinText(SkinFont.Big(46f), p.ink), modifier = Modifier.testTag("f2f-room-code"))
                        Text(BattleText.f2fWaitingFriend, style = skinText(SkinFont.Body(15f), p.ink))
                        Text(BattleText.f2fNickname(run.nickname), style = skinText(SkinFont.Body(13f), p.sub))
                    }
                }
                LeaveButton(::leave)
                BattleDisclaimer()
            }
        }
        FaceToFaceSession.Screen.Browsing -> SkinPage(testTag = "face-to-face-room") {
            SkinPageTitle(BattleText.f2fTitle)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionHeading(BattleText.f2fRoomsTitle, subtitle = BattleText.f2fRoomsSubtitle)
                if (rooms.isEmpty()) SkinCard(Modifier.testTag("f2f-no-rooms").semantics(mergeDescendants = true) {}) {
                    Text(BattleText.f2fNoRooms, style = skinText(SkinFont.Body(14f), p.ink))
                } else rooms.forEach { room -> RoomRow(room, joining) { joining = room.code; session.join(room) } }
            }
            LeaveButton(::leave)
            BattleDisclaimer()
        }
        FaceToFaceSession.Screen.Confirming -> SkinPage(testTag = "face-to-face-room") {
            SkinPageTitle(BattleText.f2fTitle)
            val name = opponent ?: FaceToFaceSession.opponentName("")
            val code = roomCode
            if (session.mode == FaceToFaceSession.Mode.HOST && code != null) Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(BattleText.f2fRoomNumber, style = skinText(SkinFont.Body(13f), p.sub))
                Text(code, style = skinText(SkinFont.Mono(15f), p.sub), modifier = Modifier.testTag("f2f-room-code"))
            }
            SkinCard(Modifier.testTag("f2f-confirm").semantics(mergeDescendants = true) {}) {
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (session.mode != FaceToFaceSession.Mode.GUEST) Text(BattleText.f2fJoined(name), style = skinText(SkinFont.Title(16f), p.sub))
                    Text(BattleText.f2fConfirm(name), style = skinText(SkinFont.Title(20f), p.ink), textAlign = TextAlign.Center)
                    if (started) Text(BattleText.f2fWaitStart, style = skinText(SkinFont.Body(13f), p.sub))
                }
            }
            SkinButton(BattleText.f2fStart, onClick = { started = true; session.start() }, stretch = true, enabled = !started, modifier = Modifier.testTag("f2f-start"))
            LeaveButton(::leave)
            BattleDisclaimer()
        }
        FaceToFaceSession.Screen.Picking -> FaceToFacePicker(session, opponentReady, opponent, ::leave)
        FaceToFaceSession.Screen.Waiting -> SkinPage(testTag = "face-to-face-room") {
            SkinPageTitle(BattleText.f2fTitle)
            StatusCard(opponentReady, opponent)
            SkinCard { Text(BattleText.f2fYouReady, style = skinText(SkinFont.Title(17f), p.ink), textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth()) }
            LeaveButton(::leave)
            BattleDisclaimer()
        }
        is FaceToFaceSession.Screen.Replay -> SkinPage(testTag = "face-to-face-room") {
            SkinPageTitle("對戰回放")
            // The two phones' results differing is said above the replay (§5.8).
            if (mismatch) BattleErrorCard(BattleText.f2fResultMismatch)
            val ending = if (session.mode == FaceToFaceSession.Mode.PRACTICE) ReplayEnding.Practice({ session.again() }, ::leave)
                else ReplayEnding.FaceToFace({ session.again() }, ::leave)
            androidx.compose.runtime.key(shown.record.id) { BattleReplayBody(shown.record, ending) }
            BattleDisclaimer()
        }
        is FaceToFaceSession.Screen.Failed -> SkinPage(testTag = "face-to-face-room") {
            SkinPageTitle(BattleText.f2fTitle)
            SkinCard(Modifier.testTag("f2f-error").semantics(mergeDescendants = true) {}) {
                Text(shown.text, style = skinText(SkinFont.Body(15f), p.ink))
            }
            if (shown.text == BattleText.f2fUnauthorized || radio == NearbyRadio.UNAUTHORIZED) {
                SkinButton(BattleText.f2fSettings, onClick = {
                    val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    runCatching { context.startActivity(intent) }
                }, stretch = true, modifier = Modifier.testTag("f2f-settings"))
            }
            LeaveButton(::leave)
        }
    }
}

@Composable
private fun LeaveButton(leave: () -> Unit) {
    SkinButton(BattleText.f2fLeave, onClick = leave, primary = false, stretch = true, modifier = Modifier.testTag("f2f-leave"))
}

@Composable
private fun RoomRow(room: NearbyRoom, joining: String?, join: () -> Unit) {
    val p = LocalSkin.current.palette
    SkinCard(Modifier.clickable(enabled = joining == null, role = Role.Button, onClick = join).testTag("f2f-room-${room.code}")) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(BattleText.f2fRoom(room.code), style = skinText(SkinFont.Title(18f), p.ink), modifier = Modifier.weight(1f))
            if (joining == room.code) Text(BattleText.f2fConnecting, style = skinText(SkinFont.Body(13f), p.sub))
            else Text("›", style = skinText(SkinFont.Title(18f), p.sub), modifier = Modifier.clearAndSetSemantics {})
        }
    }
}

/** 「對方挑牌中…」 or 「對方準備好了」, and who the opponent is. */
@Composable
private fun StatusCard(ready: Boolean, opponent: String?) {
    val p = LocalSkin.current.palette
    SkinCard(Modifier.testTag("f2f-status").semantics(mergeDescendants = true) {}) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(if (ready) BattleText.f2fOpponentReady else BattleText.f2fOpponentPicking, style = skinText(SkinFont.Title(16f), if (ready) p.accent else p.ink),
                modifier = Modifier.weight(1f))
            Spacer(Modifier.widthIn(min = 8.dp))
            if (opponent != null) Text(BattleText.f2fOpponent(opponent), style = skinText(SkinFont.Body(13f), p.sub), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** 挑牌組 inside the room: the last deck laid out again (also after 再打一場), the opponent's state above, and 準備好了 sends the sealed envelope. */
@Composable
private fun FaceToFacePicker(session: FaceToFaceSession, opponentReady: Boolean, opponent: String?, leave: () -> Unit) {
    val store = LocalAppStore.current
    val context = LocalContext.current
    val portfolio by store.data.portfolio.collectAsStateWithLifecycle()
    val game = portfolio.game ?: GameState()
    val candidates = remember(game.collected) { BattleDeck.candidates(game.collected, store.market.dexFunds) }
    var slots by remember {
        BattleLastDeck.resetForUITests(context, store.args.has("--reset"))
        mutableStateOf(BattleDeck.prefill(null, BattleLastDeck.last(context), candidates.map { it.id }))
    }
    var failure by remember { mutableStateOf<String?>(null) }
    val p = LocalSkin.current.palette
    SkinPage(testTag = "face-to-face-room") {
        SkinPageTitle(BattleText.f2fTitle)
        StatusCard(opponentReady, opponent)
        if (candidates.size < Battle.deckSize) SkinCard { Text(BattleText.collectMore(candidates.size), style = skinText(SkinFont.Body(14f), p.ink)) }
        DeckSlotsEditor(slots, { slots = it; failure = null }, candidates, game) { store.battleSeries(it) }
        failure?.let { BattleErrorCard(it) }
        SkinButton(BattleText.f2fReady, onClick = {
            val deck = BattleDeck.deck(slots, game) { store.battleSeries(it) }
            if (deck == null) failure = BattleText.deckShape
            else {
                BattleLastDeck.save(context, slots)
                session.ready(deck)
            }
        }, stretch = true, enabled = slots.size == Battle.deckSize, modifier = Modifier.testTag("f2f-ready"))
        LeaveButton(leave)
        BattleDisclaimer()
    }
}
