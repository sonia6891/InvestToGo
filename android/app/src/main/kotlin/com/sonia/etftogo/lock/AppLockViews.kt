package com.sonia.etftogo.lock

import android.app.Activity
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sonia.etftogo.core.design.SkinStyle.ButtonKind
import com.sonia.etftogo.ui.design.FixedColors
import com.sonia.etftogo.ui.design.LocalSkin
import com.sonia.etftogo.ui.design.PaperShadow
import com.sonia.etftogo.ui.design.RegularHexagonShape
import com.sonia.etftogo.ui.design.SkinButton
import com.sonia.etftogo.ui.design.SkinCard
import com.sonia.etftogo.ui.design.SkinDivider
import com.sonia.etftogo.ui.design.SkinFont
import com.sonia.etftogo.ui.design.SkinStage
import com.sonia.etftogo.ui.design.palette
import com.sonia.etftogo.ui.design.rememberReduceMotion
import com.sonia.etftogo.ui.design.sharedImage
import com.sonia.etftogo.ui.design.sketchCircleShape
import com.sonia.etftogo.ui.design.skinShape
import com.sonia.etftogo.ui.design.skinText
import com.sonia.etftogo.ui.design.stitchSeam
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Instant
import kotlin.math.PI
import kotlin.math.sin

// App 上鎖's screens (iPhone App/Lock/AppLockViews.swift, LockWindow.swift): the lock screen and the cover, the passcode
// pad they share with the settings sheet, and the 「App 上鎖」 card in 設定 › 隱私與安全. Drawn in the worn 外觀主題.

/** The mascot picture, still (iPhone `Image("Mascot")`). */
@Composable
internal fun MascotPicture(modifier: Modifier = Modifier) {
    val id = sharedImage("Mascot") ?: return
    Image(painterResource(id), null, modifier.clearAndSetSemantics {}, contentScale = ContentScale.Fit)
}

/**
 * What lies above the whole app (iPhone `LockWindow` + `LockOverlay`): the lock screen, or the cover while the app is
 * away from the front. A dialog window of its own, so it covers every sheet and dialog as the iPhone's window above
 * the app does. With the lock on, Android 13+ also leaves the app out of the recents thumbnail (the iPhone's cover in
 * the app switcher); screenshots are not blocked, as on iPhone.
 */
@Composable
fun LockOverlay(lock: AppLock) {
    val locked by lock.locked.collectAsStateWithLifecycle()
    val covered by lock.covered.collectAsStateWithLifecycle()
    val on by lock.isOn.collectAsStateWithLifecycle()
    val activity = LocalContext.current as? Activity
    LaunchedEffect(on) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) activity?.setRecentsScreenshotEnabled(!on)
    }
    if (!locked && !covered) return
    val skin = LocalSkin.current
    Dialog(onDismissRequest = {}, properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnBackPress = false,
        dismissOnClickOutside = false, decorFitsSystemWindows = false)) {
        // Back leaves the app, as the home gesture would; the lock stays.
        BackHandler { activity?.moveTaskToBack(true) }
        Box(Modifier.fillMaxSize().background(skin.palette.page)) {
            if (locked) AppLockScreen(lock) else LockCover()
        }
    }
}

/** The privacy cover (iPhone `LockCover`): the worn 外觀主題's stage and the mascot on its page colour, nothing else. */
@Composable
fun LockCover() {
    Box(Modifier.fillMaxSize().testTag("lock-cover").clearAndSetSemantics {}, contentAlignment = Alignment.Center) {
        SkinStage(140.dp) { MascotPicture(Modifier.padding(10.dp)) }
    }
}

/**
 * The app name, six passcode dots and a number pad, with biometrics when on (it opens by itself once each time the app
 * locks). 忘記密碼 asks the phone for its owner, then sets a new passcode; the records stay (iPhone `AppLockScreen`).
 */
@Composable
fun AppLockScreen(lock: AppLock) {
    val p = LocalSkin.current.palette
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val backoff by lock.backoff.collectAsStateWithLifecycle()
    val biometricOn by lock.biometricOn.collectAsStateWithLifecycle()
    val sensor by lock.biometry.collectAsStateWithLifecycle()
    val active by lock.active.collectAsStateWithLifecycle()
    val lockCount by lock.lockCount.collectAsStateWithLifecycle()
    var code by remember { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }
    var warning by remember { mutableStateOf(false) }
    var shakes by remember { mutableIntStateOf(0) }
    var resetting by remember { mutableStateOf<PasscodeSetup?>(null) }
    var now by remember { mutableStateOf(Instant.now()) }
    var promptedFor by remember { mutableIntStateOf(0) }
    val blocked = resetting == null && backoff.isBlocked(now)
    val biometry = if (biometricOn && resetting == null && sensor != LockBiometry.NONE) sensor else null

    LaunchedEffect(backoff) {
        now = Instant.now()
        while (backoff.isBlocked(now)) { delay(1000); now = Instant.now() }
    }

    fun wrong() { warning = true; haptics.performHapticFeedback(HapticFeedbackType.Reject); shakes += 1 }

    fun useBiometry() {
        scope.launch { (lock.unlockWithBiometrics() as? LockAuthResult.Failed)?.let { message = it.message; warning = true } }
    }

    // Biometrics open by themselves once each time the app locks, when the app is in front.
    LaunchedEffect(active, lockCount, biometry) {
        if (active && biometry != null && promptedFor != lockCount) { promptedFor = lockCount; useBiometry() }
    }

    fun submit(entered: String) {
        val setup = resetting
        if (setup != null) {
            val (next, outcome) = setup.enter(entered)
            resetting = next
            when (outcome) {
                PasscodeSetup.Outcome.Next -> { message = "紀錄都會保留。"; warning = false }
                PasscodeSetup.Outcome.Mismatch -> { message = "兩次輸入的密碼不一樣，請重新設定。"; wrong() }
                is PasscodeSetup.Outcome.Finished -> try { lock.reset(outcome.passcode) } catch (_: Exception) {
                    message = "無法把新密碼存進這支手機，請再試一次。"; warning = true
                    resetting = PasscodeSetup.start(askingCurrent = false)
                }
            }
            return
        }
        when (lock.unlock(entered)) {
            AppLock.Check.RIGHT -> { message = null; warning = false }
            AppLock.Check.WRONG -> { message = "密碼錯誤"; wrong() }
            AppLock.Check.BLOCKED -> wrong()
        }
    }

    fun forgot() {
        if (resetting != null) { resetting = null; code = ""; message = null; warning = false; return }
        scope.launch {
            when (val result = lock.verifyOwner()) {
                LockAuthResult.Success -> { code = ""; resetting = PasscodeSetup.start(askingCurrent = false); message = "已確認是你。紀錄都會保留。"; warning = false }
                LockAuthResult.Cancelled -> Unit
                is LockAuthResult.Failed -> { message = result.message; warning = true }
            }
        }
    }

    val prompt = resetting?.let { if (it.step == PasscodeSetup.Step.CONFIRM) "再輸入一次新密碼" else "設定新的 App 密碼" } ?: "輸入密碼"
    val shown = if (!blocked) message else {
        val wait = AppLockRules.waitText(backoff.remaining(now))
        biometry?.let { "密碼錯誤太多次，請在 $wait 後再試，或用${it.title}解鎖。" } ?: "密碼錯誤太多次，請在 $wait 後再試。"
    }
    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 20.dp).testTag("lock-screen"),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Spacer(Modifier.weight(1f))
        SkinStage(80.dp) { MascotPicture(Modifier.padding(6.dp)) }
        Text("存股獸", style = skinText(SkinFont.Title(22f), p.ink), modifier = Modifier.padding(top = 10.dp).semantics { heading() })
        PasscodePanel(prompt, shown, warning || blocked, code.length, shakes, digitsEnabled = !blocked, biometry = biometry,
            onDigit = { d ->
                if (code.length < Passcode.length && !blocked) {
                    code += d
                    if (code.length == Passcode.length) { val entered = code; code = ""; submit(entered) }
                }
            },
            onDelete = { if (code.isNotEmpty()) code = code.dropLast(1) }, onBiometry = ::useBiometry,
            modifier = Modifier.padding(top = 14.dp))
        Text(if (resetting == null) "忘記密碼" else "取消重設", style = skinText(SkinFont.Body(15f), p.sub),
            modifier = Modifier.padding(top = 6.dp).defaultMinSize(48.dp, 48.dp).clickable(role = Role.Button, onClick = ::forgot)
                .padding(12.dp).testTag("lock-forgot"))
        Spacer(Modifier.weight(1f))
    }
}

/**
 * A prompt, six dots that shake on a wrong code, a line for messages and the number pad: 1–9, then biometrics (when
 * offered), 0 and delete (iPhone `PasscodePanel`).
 */
@Composable
fun PasscodePanel(
    prompt: String,
    message: String?,
    warning: Boolean,
    filled: Int,
    shakes: Int,
    digitsEnabled: Boolean,
    biometry: LockBiometry?,
    onDigit: (Int) -> Unit,
    onDelete: () -> Unit,
    onBiometry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = LocalSkin.current.palette
    val reduce = rememberReduceMotion()
    val shake = remember { Animatable(0f) }
    LaunchedEffect(shakes) {
        if (shakes == 0 || reduce) return@LaunchedEffect
        shake.snapTo(0f)
        shake.animateTo(1f, tween(400))
        shake.snapTo(0f)
    }
    Column(modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(prompt, style = skinText(SkinFont.Title(18f), p.ink), textAlign = TextAlign.Center, modifier = Modifier.testTag("lock-prompt"))
        PasscodeDots(filled, Modifier.offset(x = (10 * sin(shake.value * PI * 4)).toFloat().dp).padding(vertical = 4.dp))
        Text(message ?: " ", style = skinText(SkinFont.Body(14f), if (warning) FixedColors.red else p.sub), textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 38.dp).testTag("lock-message"))
        listOf(listOf(1, 2, 3), listOf(4, 5, 6), listOf(7, 8, 9)).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(22.dp)) { row.forEach { DigitKey(it, digitsEnabled, onDigit) } }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(22.dp)) {
            if (biometry != null && biometry != LockBiometry.NONE) {
                LockKey(plain = true, enabled = true, label = "用${biometry.title}解鎖", tag = "lock-faceid", onClick = onBiometry) {
                    Text(if (biometry == LockBiometry.FACE) "☺" else "◉", style = skinText(SkinFont.Title(28f), p.ink))
                }
            } else Spacer(Modifier.size(keySize))
            DigitKey(0, digitsEnabled, onDigit)
            LockKey(plain = true, enabled = digitsEnabled, label = "刪除", tag = "lock-delete", onClick = onDelete) {
                Text("⌫", style = skinText(SkinFont.Title(24f), p.ink))
            }
        }
    }
}

private val keySize = 66.dp

@Composable
private fun DigitKey(value: Int, enabled: Boolean, onDigit: (Int) -> Unit) {
    LockKey(plain = false, enabled = enabled, label = "$value", tag = "lock-key-$value", seed = (value + 11).toULong(), onClick = { onDigit(value) }) {
        Text("$value", style = skinText(SkinFont.Title(28f), LocalSkin.current.palette.ink))
    }
}

/**
 * A key of the pad in the 外觀主題's button family (iPhone `LockKey`): a hexagon (black-gold), a block with a hard shadow
 * (pixel), sewn paper (stitch), a hand-drawn ring (sketch). [plain]: the biometric and delete keys, the symbol alone.
 */
@Composable
private fun LockKey(plain: Boolean, enabled: Boolean, label: String, tag: String, seed: ULong = 1uL, onClick: () -> Unit, content: @Composable () -> Unit) {
    val skin = LocalSkin.current
    val p = skin.palette
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val fill = if (pressed) p.line else p.card
    val chrome = if (plain) Modifier else when (skin.style.button) {
        ButtonKind.HEX -> Modifier.skinShape(RegularHexagonShape, fill = fill, stroke = p.ink.copy(alpha = 0.45f), strokeWidth = 1.5.dp)
        ButtonKind.PIXEL_BLOCK -> Modifier.skinShape(RectangleShape, fill = fill, stroke = p.extra(1, p.accent), strokeWidth = 2.dp,
            shadow = p.extra(2, p.line), shadowOffset = androidx.compose.ui.geometry.Offset(if (pressed) 1f else 3f, if (pressed) 1f else 3f))
        ButtonKind.PAPER_STITCH -> Modifier.skinShape(CircleShape, fill = fill, shadow = PaperShadow, shadowOffset = androidx.compose.ui.geometry.Offset(2f, 3f))
            .stitchSeam(p.dim, 0.dp, 5.dp, 1.5.dp, circle = true)
        ButtonKind.SKETCH_BOX -> Modifier.skinShape(sketchCircleShape(seed), fill = if (pressed) p.line else null, stroke = p.ink, strokeWidth = 2.dp)
    }
    Box(Modifier.size(keySize).scale(if (pressed) 0.94f else 1f).alpha(if (!enabled) 0.35f else if (pressed && plain) 0.5f else 1f)
        .then(chrome).clickable(source, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
        .semantics { contentDescription = label }.testTag(tag), contentAlignment = Alignment.Center) { content() }
}

/** Six dots, filled as digits are entered: squares for pixel, hand-drawn rings for sketch, circles otherwise. */
@Composable
fun PasscodeDots(filled: Int, modifier: Modifier = Modifier) {
    val skin = LocalSkin.current
    val ink = skin.palette.ink
    Row(modifier.clearAndSetSemantics { contentDescription = "密碼"; stateDescription = "已輸入 $filled 位，共 ${Passcode.length} 位" }
        .testTag("lock-dots"), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        for (i in 0 until Passcode.length) {
            val on = i < filled
            when (skin.style.button) {
                ButtonKind.PIXEL_BLOCK -> Box(Modifier.size(14.dp).skinShape(RectangleShape, fill = if (on) ink else null, stroke = ink, strokeWidth = 2.dp))
                ButtonKind.SKETCH_BOX -> Box(Modifier.size(15.dp).skinShape(sketchCircleShape((i + 1).toULong()), stroke = ink, strokeWidth = 1.8.dp), contentAlignment = Alignment.Center) {
                    if (on) Box(Modifier.size(12.dp).background(ink, CircleShape))
                }
                else -> Box(Modifier.size(14.dp).skinShape(CircleShape, fill = if (on) ink else null, stroke = ink, strokeWidth = 1.5.dp))
            }
        }
    }
}

// MARK: - Settings

enum class LockFlow { TURN_ON, TURN_OFF, CHANGE }

/**
 * 設定 › 隱私與安全 › 「App 上鎖」 (iPhone `AppLockSettingsCard`): the switch (a new passcode twice to turn it on;
 * biometrics or the passcode to turn it off), 用指紋解鎖 once a passcode is set, and 變更密碼.
 */
@Composable
fun AppLockSettingsCard(lock: AppLock) {
    val p = LocalSkin.current.palette
    val scope = rememberCoroutineScope()
    val on by lock.isOn.collectAsStateWithLifecycle()
    val biometricOn by lock.biometricOn.collectAsStateWithLifecycle()
    val sensor by lock.biometry.collectAsStateWithLifecycle()
    var flow by remember { mutableStateOf<LockFlow?>(null) }
    var note by remember { mutableStateOf<String?>(null) }
    var working by remember { mutableStateOf(false) }
    val colors = SwitchDefaults.colors(checkedTrackColor = p.accent, checkedThumbColor = p.page)
    SkinCard(Modifier.testTag("lock-card")) {
        Row(Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("App 上鎖", style = skinText(SkinFont.Title(16f), p.ink), modifier = Modifier.weight(1f))
            Switch(on, { value ->
                note = null
                if (!value) flow = LockFlow.TURN_OFF
                // 忘記密碼 relies on the phone's own screen lock: without one, a forgotten app passcode could never be reset.
                else if (!lock.authenticator.ownerCheckAvailable) note = "請先在手機設定開啟螢幕鎖定：忘記 App 密碼時，要用它確認是你。"
                else flow = LockFlow.TURN_ON
            }, colors = colors, modifier = Modifier.testTag("lock-toggle"))
        }
        Text("開啟後，每次打開 App，或離開超過 1 分鐘再回來，都要先輸入 6 位數密碼解鎖；切到背景時，畫面會先遮住。",
            style = skinText(SkinFont.Body(13f), p.sub), modifier = Modifier.padding(top = 6.dp))
        if (on) {
            if (sensor != LockBiometry.NONE) {
                SkinDivider(Modifier.padding(vertical = 10.dp))
                Row(Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("用${sensor.title}解鎖", style = skinText(SkinFont.Title(14f), p.ink), modifier = Modifier.weight(1f))
                    Switch(biometricOn, { value ->
                        note = null; working = true
                        scope.launch { note = lock.setBiometric(value); working = false }
                    }, enabled = !working, colors = colors, modifier = Modifier.testTag("lock-faceid-toggle"))
                }
            }
            SkinDivider(Modifier.padding(vertical = 10.dp))
            Row(Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp).clickable(role = Role.Button) { note = null; flow = LockFlow.CHANGE }
                .testTag("lock-change"), verticalAlignment = Alignment.CenterVertically) {
                Text("變更密碼", style = skinText(SkinFont.Title(14f), p.ink), modifier = Modifier.weight(1f))
                Text("›", style = skinText(SkinFont.Title(16f), p.sub))
            }
        }
        note?.let { Text(it, style = skinText(SkinFont.Body(12f), FixedColors.red), modifier = Modifier.padding(top = 8.dp).testTag("lock-note")) }
        Text("密碼本身不會被儲存：只把加鹽雜湊用 Android Keystore 加密後放在這支手機，不寫入備份或匯出，匯入備份也不會改變上鎖。忘記密碼時，先用手機本身的螢幕鎖定或生物辨識確認是你，就能設定新密碼，紀錄都會保留。",
            style = skinText(SkinFont.Body(12f), p.sub), modifier = Modifier.padding(top = 10.dp))
    }
    flow?.let { shown -> LockFlowDialog(lock, shown, onNote = { note = it }, onClose = { flow = null }) }
}

/**
 * The settings sheet (iPhone `LockFlowSheet`): a new passcode twice (開啟), the current one (關閉, or biometrics), or the
 * current one and then a new one twice (變更密碼). Right after a passcode is set, biometrics are offered when the phone has them.
 */
@Composable
private fun LockFlowDialog(lock: AppLock, flow: LockFlow, onNote: (String?) -> Unit, onClose: () -> Unit) {
    val skin = LocalSkin.current
    val p = skin.palette
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val backoff by lock.backoff.collectAsStateWithLifecycle()
    val biometricOn by lock.biometricOn.collectAsStateWithLifecycle()
    val sensor by lock.biometry.collectAsStateWithLifecycle()
    var setup by remember { mutableStateOf(PasscodeSetup.start(askingCurrent = flow != LockFlow.TURN_ON)) }
    var code by remember { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }
    var warning by remember { mutableStateOf(false) }
    var shakes by remember { mutableIntStateOf(0) }
    var offering by remember { mutableStateOf(false) }
    var now by remember { mutableStateOf(Instant.now()) }
    val checkingCurrent = setup.step == PasscodeSetup.Step.CURRENT
    val blocked = checkingCurrent && backoff.isBlocked(now)
    // Turning the lock off takes biometrics as well as the passcode.
    val biometry = if (flow == LockFlow.TURN_OFF && checkingCurrent && biometricOn && sensor != LockBiometry.NONE) sensor else null

    LaunchedEffect(backoff) {
        now = Instant.now()
        while (backoff.isBlocked(now)) { delay(1000); now = Instant.now() }
    }

    fun wrong() { warning = true; haptics.performHapticFeedback(HapticFeedbackType.Reject); shakes += 1 }

    fun useBiometry() {
        scope.launch {
            when (val result = lock.biometricCheck("關閉存股獸的 App 上鎖")) {
                LockAuthResult.Success -> { lock.turnOff(); onNote(null); onClose() }
                LockAuthResult.Cancelled -> Unit
                is LockAuthResult.Failed -> { message = result.message; warning = true }
            }
        }
    }
    var prompted by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { if (biometry != null && !prompted) { prompted = true; useBiometry() } }

    fun submit(entered: String) {
        if (checkingCurrent) {
            when (lock.check(entered)) {
                AppLock.Check.RIGHT -> if (flow == LockFlow.TURN_OFF) { lock.turnOff(); onNote(null); onClose() }
                    else { setup = setup.currentAccepted(); message = null; warning = false }
                AppLock.Check.WRONG -> { message = "密碼錯誤"; wrong() }
                AppLock.Check.BLOCKED -> wrong()
            }
            return
        }
        val (next, outcome) = setup.enter(entered)
        setup = next
        when (outcome) {
            PasscodeSetup.Outcome.Next -> { message = null; warning = false }
            PasscodeSetup.Outcome.Mismatch -> { message = "兩次輸入的密碼不一樣，請重新輸入。"; wrong() }
            is PasscodeSetup.Outcome.Finished -> try {
                if (flow == LockFlow.TURN_ON) lock.turnOn(outcome.passcode) else lock.change(outcome.passcode)
                if (flow == LockFlow.TURN_ON && sensor != LockBiometry.NONE) offering = true else { onNote(null); onClose() }
            } catch (_: Exception) {
                message = "無法把密碼存進這支手機，請再試一次。"; warning = true
                setup = PasscodeSetup.start(askingCurrent = false)
            }
        }
    }

    val title = when (flow) { LockFlow.TURN_ON -> "開啟 App 上鎖"; LockFlow.TURN_OFF -> "關閉 App 上鎖"; LockFlow.CHANGE -> "變更密碼" }
    val prompt = when (setup.step) {
        PasscodeSetup.Step.CURRENT -> "輸入目前的密碼"
        PasscodeSetup.Step.NEW -> if (flow == LockFlow.TURN_ON) "設定 6 位數的 App 密碼" else "輸入新密碼"
        PasscodeSetup.Step.CONFIRM -> if (flow == LockFlow.TURN_ON) "再輸入一次" else "再輸入一次新密碼"
    }
    val shown = if (blocked) "密碼錯誤太多次，請在 ${AppLockRules.waitText(backoff.remaining(now))} 後再試。" else message
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Column(Modifier.fillMaxSize().background(p.page).safeDrawingPadding().testTag("lock-flow")) {
            Box(Modifier.fillMaxWidth().padding(horizontal = 12.dp).defaultMinSize(minHeight = 48.dp)) {
                Text("取消", style = skinText(SkinFont.Title(16f), p.accent), modifier = Modifier.align(Alignment.CenterStart)
                    .clickable(role = Role.Button, onClick = onClose).padding(12.dp).testTag("lock-flow-cancel"))
                Text(title, style = skinText(SkinFont.Title(17f), p.ink), modifier = Modifier.align(Alignment.Center))
            }
            if (offering) {
                val name = sensor.title
                Column(Modifier.fillMaxSize().padding(horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically)) {
                    Text(if (sensor == LockBiometry.FACE) "☺" else "◉", style = skinText(SkinFont.Title(56f), p.accent), modifier = Modifier.clearAndSetSemantics {})
                    Text("要用${name}解鎖嗎？", style = skinText(SkinFont.Title(20f), p.ink))
                    Text("打開 App 時就能用${name}解鎖，也隨時可以改輸入密碼。", style = skinText(SkinFont.Body(15f), p.sub), textAlign = TextAlign.Center)
                    SkinButton("使用$name", onClick = { scope.launch { onNote(lock.setBiometric(true)); onClose() } },
                        modifier = Modifier.padding(top = 8.dp).testTag("lock-offer-use"))
                    SkinButton("暫時不要", onClick = onClose, primary = false, modifier = Modifier.testTag("lock-offer-skip"))
                }
            } else {
                Column(Modifier.fillMaxSize().padding(horizontal = 20.dp), verticalArrangement = Arrangement.Center) {
                    PasscodePanel(prompt, shown, warning || blocked, code.length, shakes, digitsEnabled = !blocked, biometry = biometry,
                        onDigit = { d ->
                            if (code.length < Passcode.length && !blocked) {
                                code += d
                                if (code.length == Passcode.length) { val entered = code; code = ""; submit(entered) }
                            }
                        },
                        onDelete = { if (code.isNotEmpty()) code = code.dropLast(1) }, onBiometry = ::useBiometry)
                }
            }
        }
    }
}
