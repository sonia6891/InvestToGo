package com.sonia.etftogo.lock

import android.app.Activity
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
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
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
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
import kotlin.math.hypot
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
    val patternOn by lock.patternOn.collectAsStateWithLifecycle()
    /** 「改用密碼」 pressed while a 圖案密碼 is on. */
    var usePasscode by remember { mutableStateOf(false) }
    val blocked = resetting == null && backoff.isBlocked(now)
    // The 圖案密碼 is asked for first when it is on (快速登入).
    val drawing = patternOn && resetting == null && !usePasscode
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

    // A line through fewer than four dots is not a try: nothing is counted.
    fun drawn(dots: List<Int>) {
        if (dots.size < LockPattern.minimum) { message = "至少要連 ${LockPattern.minimum} 個點"; warning = true; return }
        when (lock.unlockPattern(dots)) {
            AppLock.Check.RIGHT -> { message = null; warning = false }
            AppLock.Check.WRONG -> { message = "圖案不對"; wrong() }
            AppLock.Check.BLOCKED -> wrong()
        }
    }

    fun forgot() {
        if (resetting != null) { resetting = null; code = ""; message = null; warning = false; return }
        scope.launch {
            when (val result = lock.verifyOwner()) {
                LockAuthResult.Success -> {
                    code = ""; resetting = PasscodeSetup.start(askingCurrent = false); warning = false
                    message = if (patternOn) "已確認是你。紀錄都會保留；圖案密碼會先關閉，之後可到「快速登入」重新設定。" else "已確認是你。紀錄都會保留。"
                }
                LockAuthResult.Cancelled -> Unit
                is LockAuthResult.Failed -> { message = result.message; warning = true }
            }
        }
    }

    val prompt = resetting?.let { if (it.step == PasscodeSetup.Step.CONFIRM) "再輸入一次新密碼" else "設定新的 App 密碼" } ?: "輸入密碼"
    val shown = if (!blocked) message else {
        val wait = AppLockRules.waitText(backoff.remaining(now))
        if (drawing) biometry?.let { "錯誤太多次，請在 $wait 後再試，或用${it.title}解鎖。" } ?: "錯誤太多次，請在 $wait 後再試。"
        else biometry?.let { "密碼錯誤太多次，請在 $wait 後再試，或用${it.title}解鎖。" } ?: "密碼錯誤太多次，請在 $wait 後再試。"
    }
    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 20.dp).testTag("lock-screen"),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Spacer(Modifier.weight(1f))
        SkinStage(80.dp) { MascotPicture(Modifier.padding(6.dp)) }
        Text("存股獸", style = skinText(SkinFont.Title(22f), p.ink), modifier = Modifier.padding(top = 10.dp).semantics { heading() })
        if (drawing) {
            PatternPanel("畫出圖案密碼", shown, warning || blocked, shakes, enabled = !blocked, biometry = biometry,
                onStart = { warning = false }, onFinish = ::drawn, onBiometry = ::useBiometry, modifier = Modifier.padding(top = 14.dp))
        } else {
            PasscodePanel(prompt, shown, warning || blocked, code.length, shakes, digitsEnabled = !blocked, biometry = biometry,
                onDigit = { d ->
                    if (code.length < Passcode.length && !blocked) {
                        code += d
                        if (code.length == Passcode.length) { val entered = code; code = ""; submit(entered) }
                    }
                },
                onDelete = { if (code.isNotEmpty()) code = code.dropLast(1) }, onBiometry = ::useBiometry,
                modifier = Modifier.padding(top = 14.dp))
        }
        if (patternOn && resetting == null) {
            Text(if (usePasscode) "改用圖案密碼" else "改用密碼", style = skinText(SkinFont.Body(15f), p.accent),
                modifier = Modifier.defaultMinSize(48.dp, 48.dp).clickable(role = Role.Button) {
                    usePasscode = !usePasscode; code = ""; message = null; warning = false
                }.padding(12.dp).testTag("lock-switch-method"))
        }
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

/** A prompt, a line for messages, the 3×3 dots to draw on and, under them, the biometric key when offered (iPhone `PatternPanel`). */
@Composable
fun PatternPanel(
    prompt: String,
    message: String?,
    warning: Boolean,
    shakes: Int,
    enabled: Boolean,
    biometry: LockBiometry?,
    onStart: () -> Unit,
    onFinish: (List<Int>) -> Unit,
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
        Text(message ?: " ", style = skinText(SkinFont.Body(14f), if (warning) FixedColors.red else p.sub), textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 38.dp).testTag("lock-message"))
        PatternPad(enabled, warning, onStart, onFinish, Modifier.offset(x = (10 * sin(shake.value * PI * 4)).toFloat().dp))
        if (biometry != null && biometry != LockBiometry.NONE) {
            LockKey(plain = true, enabled = true, label = "用${biometry.title}解鎖", tag = "lock-faceid", onClick = onBiometry) {
                Text(if (biometry == LockBiometry.FACE) "☺" else "◉", style = skinText(SkinFont.Title(28f), p.ink))
            }
        } else Spacer(Modifier.size(keySize))
    }
}

/**
 * Nine dots, numbered 0–8 row by row, to draw a line through with one finger (`LockPattern`, iPhone `PatternPad`). A dot
 * is taken when the finger comes near it, with a light tick. On lifting, the dots go to [onFinish]; the line stays a
 * moment (red when [wrong]), then clears.
 */
@Composable
fun PatternPad(enabled: Boolean, wrong: Boolean, onStart: () -> Unit, onFinish: (List<Int>) -> Unit, modifier: Modifier = Modifier) {
    val p = LocalSkin.current.palette
    val haptics = LocalHapticFeedback.current
    var dots by remember { mutableStateOf(listOf<Int>()) }
    var finger by remember { mutableStateOf<Offset?>(null) }
    var drawingNow by remember { mutableStateOf(false) }
    var finished by remember { mutableIntStateOf(0) }
    val start by rememberUpdatedState(onStart)
    val finish by rememberUpdatedState(onFinish)
    val ink = if (wrong && !drawingNow) FixedColors.red else p.accent
    val dotInk = p.ink
    LaunchedEffect(finished) {
        if (finished == 0) return@LaunchedEffect
        delay(700)
        if (!drawingNow) dots = emptyList()
    }
    Canvas(modifier.size(padSize).clipToBounds().alpha(if (enabled) 1f else 0.35f)
        .semantics { contentDescription = "圖案密碼，用一隻手指連起至少 ${LockPattern.minimum} 個點；也可以改用密碼" }
        .testTag("lock-pattern-pad")
        .pointerInput(enabled) {
            if (!enabled) return@pointerInput
            val cell = size.width / LockPattern.side.toFloat()
            fun centre(dot: Int) = Offset((dot % LockPattern.side + 0.5f) * cell, (dot / LockPattern.side + 0.5f) * cell)
            fun near(at: Offset) {
                for (dot in 0 until LockPattern.side * LockPattern.side) {
                    if (dot in dots) continue
                    val c = centre(dot)
                    if (hypot(at.x - c.x, at.y - c.y) < cell * 0.32f) {
                        dots = LockPattern.adding(dot, dots)
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        break
                    }
                }
            }
            awaitEachGesture {
                val down = awaitFirstDown()
                drawingNow = true; dots = emptyList(); start()
                finger = down.position; near(down.position)
                while (true) {
                    val event = awaitPointerEvent()
                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                    if (!change.pressed) break
                    change.consume()
                    finger = change.position; near(change.position)
                }
                finger = null; drawingNow = false
                val drawn = dots
                if (drawn.isNotEmpty()) { finish(drawn); finished += 1 }
            }
        }) {
        val cell = size.width / LockPattern.side
        fun centre(dot: Int) = Offset((dot % LockPattern.side + 0.5f) * cell, (dot / LockPattern.side + 0.5f) * cell)
        if (dots.isNotEmpty()) {
            val path = Path()
            dots.forEachIndexed { i, dot -> val c = centre(dot); if (i == 0) path.moveTo(c.x, c.y) else path.lineTo(c.x, c.y) }
            finger?.let { path.lineTo(it.x, it.y) }
            drawPath(path, ink.copy(alpha = 0.75f), style = Stroke(6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
        for (dot in 0 until LockPattern.side * LockPattern.side) {
            val c = centre(dot)
            val on = dot in dots
            if (on) drawCircle(ink, 23.dp.toPx(), c, style = Stroke(2.dp.toPx()))
            drawCircle(if (on) ink else dotInk, (if (on) 9.dp else 7.dp).toPx(), c)
        }
    }
}

private val padSize = 264.dp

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
    val on by lock.isOn.collectAsStateWithLifecycle()
    var flow by remember { mutableStateOf<LockFlow?>(null) }
    var note by remember { mutableStateOf<String?>(null) }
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
        Text("開啟後，每次打開 App，或離開超過 1 分鐘再回來，都要先解鎖（6 位數密碼，或在「快速登入」開啟的生物辨識、圖案密碼）；切到背景時，畫面會先遮住。",
            style = skinText(SkinFont.Body(13f), p.sub), modifier = Modifier.padding(top = 6.dp))
        if (on) {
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
 * 快速登入 (iPhone `QuickLoginCard`, owner 2026-12-17): ways to open the locked app quicker than the 6-digit passcode.
 * 用指紋解鎖 and 圖案密碼 (set with the current passcode, then drawn twice). Both need 「App 上鎖」: the passcode stays
 * the way in when biometrics fail or the pattern is forgotten.
 */
@Composable
fun QuickLoginCard(lock: AppLock) {
    val p = LocalSkin.current.palette
    val scope = rememberCoroutineScope()
    val on by lock.isOn.collectAsStateWithLifecycle()
    val biometricOn by lock.biometricOn.collectAsStateWithLifecycle()
    val patternOn by lock.patternOn.collectAsStateWithLifecycle()
    val sensor by lock.biometry.collectAsStateWithLifecycle()
    var setting by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf<String?>(null) }
    var working by remember { mutableStateOf(false) }
    val colors = SwitchDefaults.colors(checkedTrackColor = p.accent, checkedThumbColor = p.page)
    SkinCard(Modifier.testTag("quick-login-card")) {
        Text("快速登入", style = skinText(SkinFont.Title(16f), p.ink))
        val by = if (sensor != LockBiometry.NONE) "${sensor.title}或" else ""
        Text("開啟「App 上鎖」後，可以用${by}圖案密碼代替 6 位數密碼解鎖；解鎖畫面隨時可以改輸入密碼。",
            style = skinText(SkinFont.Body(13f), p.sub), modifier = Modifier.padding(top = 6.dp))
        if (!on) {
            Text("請先開啟「App 上鎖」並設定 6 位數密碼。", style = skinText(SkinFont.Title(14f), p.ink),
                modifier = Modifier.padding(top = 10.dp).testTag("quick-login-needs-lock"))
        } else {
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
            Row(Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("圖案密碼", style = skinText(SkinFont.Title(14f), p.ink))
                    Text("在 9 個點上畫一條線解鎖", style = skinText(SkinFont.Body(12f), p.sub))
                }
                Switch(patternOn, { value -> note = null; if (value) setting = true else lock.turnOffPattern() },
                    colors = colors, modifier = Modifier.testTag("lock-pattern-toggle"))
            }
            if (patternOn) {
                SkinDivider(Modifier.padding(vertical = 10.dp))
                Row(Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp).clickable(role = Role.Button) { note = null; setting = true }
                    .testTag("lock-pattern-change"), verticalAlignment = Alignment.CenterVertically) {
                    Text("變更圖案密碼", style = skinText(SkinFont.Title(14f), p.ink), modifier = Modifier.weight(1f))
                    Text("›", style = skinText(SkinFont.Title(16f), p.sub))
                }
            }
        }
        note?.let { Text(it, style = skinText(SkinFont.Body(12f), FixedColors.red), modifier = Modifier.padding(top = 8.dp)) }
        Text("圖案密碼和 6 位數密碼一樣，只把加鹽雜湊用 Android Keystore 加密後放在這支手機，不寫入備份或匯出。圖案和密碼的錯誤次數合併計算，錯太多次會暫停一段時間。",
            style = skinText(SkinFont.Body(12f), p.sub), modifier = Modifier.padding(top = 10.dp))
    }
    if (setting) PatternSetupDialog(lock, onNote = { note = it }, onClose = { setting = false })
}

/**
 * 圖案密碼 setup (iPhone `PatternSetupSheet`): the current 6-digit passcode (so a phone left unlocked cannot gain a new
 * way in), then the new pattern twice. Used both to turn it on and to change it.
 */
@Composable
private fun PatternSetupDialog(lock: AppLock, onNote: (String?) -> Unit, onClose: () -> Unit) {
    val p = LocalSkin.current.palette
    val haptics = LocalHapticFeedback.current
    val backoff by lock.backoff.collectAsStateWithLifecycle()
    var setup by remember { mutableStateOf(PasscodeSetup.start(askingCurrent = true)) }
    var code by remember { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }
    var warning by remember { mutableStateOf(false) }
    var shakes by remember { mutableIntStateOf(0) }
    var now by remember { mutableStateOf(Instant.now()) }
    val checkingCurrent = setup.step == PasscodeSetup.Step.CURRENT
    val blocked = checkingCurrent && backoff.isBlocked(now)
    LaunchedEffect(backoff) {
        now = Instant.now()
        while (backoff.isBlocked(now)) { delay(1000); now = Instant.now() }
    }
    fun wrong() { warning = true; haptics.performHapticFeedback(HapticFeedbackType.Reject); shakes += 1 }
    fun drawn(dots: List<Int>) {
        if (!LockPattern.isValid(dots)) { message = "至少要連 ${LockPattern.minimum} 個點"; warning = true; return }
        val (next, outcome) = setup.enter(LockPattern.code(dots))
        setup = next
        when (outcome) {
            PasscodeSetup.Outcome.Next -> { message = "記住這個圖案，再畫一次確認。"; warning = false }
            PasscodeSetup.Outcome.Mismatch -> { message = "兩次畫的圖案不一樣，請重新畫。"; wrong() }
            is PasscodeSetup.Outcome.Finished -> try { lock.setPattern(dots); onNote(null); onClose() } catch (_: Exception) {
                message = "無法把圖案密碼存進這支手機，請再試一次。"; warning = true
                setup = PasscodeSetup.start(askingCurrent = false)
            }
        }
    }
    val shown = if (blocked) "密碼錯誤太多次，請在 ${AppLockRules.waitText(backoff.remaining(now))} 後再試。" else message
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Column(Modifier.fillMaxSize().background(p.page).safeDrawingPadding().testTag("pattern-setup")) {
            Box(Modifier.fillMaxWidth().padding(horizontal = 12.dp).defaultMinSize(minHeight = 48.dp)) {
                Text("取消", style = skinText(SkinFont.Title(16f), p.accent), modifier = Modifier.align(Alignment.CenterStart)
                    .clickable(role = Role.Button, onClick = onClose).padding(12.dp).testTag("pattern-setup-cancel"))
                Text("圖案密碼", style = skinText(SkinFont.Title(17f), p.ink), modifier = Modifier.align(Alignment.Center))
            }
            Column(Modifier.fillMaxSize().padding(horizontal = 20.dp), verticalArrangement = Arrangement.Center) {
                if (checkingCurrent) {
                    PasscodePanel("輸入目前的 6 位數密碼", shown, warning || blocked, code.length, shakes, digitsEnabled = !blocked, biometry = null,
                        onDigit = { d ->
                            if (code.length < Passcode.length && !blocked) {
                                code += d
                                if (code.length == Passcode.length) {
                                    val entered = code; code = ""
                                    when (lock.check(entered)) {
                                        AppLock.Check.RIGHT -> { setup = setup.currentAccepted(); message = "至少連 ${LockPattern.minimum} 個點，每個點只能用一次。"; warning = false }
                                        AppLock.Check.WRONG -> { message = "密碼錯誤"; wrong() }
                                        AppLock.Check.BLOCKED -> wrong()
                                    }
                                }
                            }
                        },
                        onDelete = { if (code.isNotEmpty()) code = code.dropLast(1) }, onBiometry = {})
                } else {
                    PatternPanel(if (setup.step == PasscodeSetup.Step.CONFIRM) "再畫一次" else "畫出新的圖案密碼", message, warning, shakes,
                        enabled = true, biometry = null, onStart = { warning = false }, onFinish = ::drawn, onBiometry = {},
                        modifier = Modifier.align(Alignment.CenterHorizontally))
                }
            }
        }
    }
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
