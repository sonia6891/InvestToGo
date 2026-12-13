package com.sonia.etftogo.ui.dex

import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sonia.etftogo.core.design.SkinFeedback
import com.sonia.etftogo.data.DexRevealItem
import com.sonia.etftogo.ui.design.LocalSkin
import com.sonia.etftogo.ui.design.SkinButton
import com.sonia.etftogo.ui.design.SkinTag
import com.sonia.etftogo.ui.design.palette
import com.sonia.etftogo.ui.shell.LocalAppStore
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * The card reveal over the page (iPhone `DexRevealView`, testTag `dex-reveal`): the first 詳情 visit of a fund, or a card
 * just lit or turned foil. The card's back, a flip to its face at its stage, the reward (`dex-reveal-reward`), then one
 * button, 「收進圖鑑」 (`dex-reveal-accept`), that sends the card down into the book and calls [onDone] (使用者
 * 2026-12-09: 收下 and 看圖鑑 did the same thing, so iPhone keeps one; [onOpenCard] is kept for callers and not shown).
 * A tap anywhere while it plays jumps to the end; system back does what 「收進圖鑑」 does. Reduced motion: the face at
 * once, fading in; UI tests (`--ui-testing`): the end state.
 */
@Composable
fun DexRevealDialog(item: DexRevealItem, onDone: () -> Unit, onOpenCard: () -> Unit) {
    val store = LocalAppStore.current
    val skin = LocalSkin.current
    val p = skin.palette
    val view = LocalView.current
    val density = LocalDensity.current
    val reduce = rememberReduceMotion()
    val testing = store.args.testing
    val portfolio by store.data.portfolio.collectAsStateWithLifecycle()
    val catalog by store.market.catalog.collectAsStateWithLifecycle()
    val ranking = remember(catalog) { store.dexFacts() to store.market.dexFunds }
    val fund = remember(item.symbol, catalog) { store.market.dexFund(item.symbol) }
    val start = remember { DexRevealText.start(reduce, testing) }
    var phase by remember { mutableStateOf(start) }
    var showFace by remember { mutableStateOf(start >= DexRevealPhase.FACE) }
    var skipped by remember { mutableStateOf(false) }
    var stored by remember { mutableStateOf(false) }
    val angle = remember { Animatable(0f) }
    // Reduced motion: the face fades straight in.
    val faceAlpha = remember { Animatable(if (start == DexRevealPhase.FACE) 0f else 1f) }
    val scope = rememberCoroutineScope()

    fun land() {
        view.performHapticFeedback(when (skin.feedback.haptic) {
            SkinFeedback.HapticKind.HEAVY -> HapticFeedbackConstants.LONG_PRESS
            SkinFeedback.HapticKind.TRIPLE -> HapticFeedbackConstants.CONFIRM
            SkinFeedback.HapticKind.TAP -> HapticFeedbackConstants.VIRTUAL_KEY
            SkinFeedback.HapticKind.FAINT -> HapticFeedbackConstants.CLOCK_TICK
        })
    }

    fun skip() {
        if (phase == DexRevealPhase.BUTTONS) return
        skipped = true
        showFace = true
        phase = DexRevealPhase.BUTTONS
        scope.launch { angle.snapTo(0f) }
        scope.launch { faceAlpha.snapTo(1f) }
    }

    fun putAway() {
        if (stored) return
        if (reduce || testing) { onDone(); return }
        stored = true
        scope.launch { delay(360); onDone() }
    }

    LaunchedEffect(Unit) {
        if (testing) return@LaunchedEffect
        if (reduce) {
            if (skipped) return@LaunchedEffect
            land()
            faceAlpha.animateTo(1f, tween(250))
            delay(250); if (skipped) return@LaunchedEffect
            phase = DexRevealPhase.REWARD
            delay(300); if (skipped) return@LaunchedEffect
            phase = DexRevealPhase.BUTTONS
            return@LaunchedEffect
        }
        delay(700); if (skipped) return@LaunchedEffect
        // Turn the back edge-on, swap to the face, then turn the face the rest of the way.
        angle.animateTo(90f, tween(220, easing = FastOutLinearInEasing))
        if (skipped) return@LaunchedEffect
        showFace = true
        angle.snapTo(-90f)
        delay(40); if (skipped) return@LaunchedEffect
        phase = DexRevealPhase.FACE
        land()
        launch { angle.animateTo(0f, spring(dampingRatio = Spring.DampingRatioLowBouncy, stiffness = Spring.StiffnessMediumLow)) }
        delay(450); if (skipped) return@LaunchedEffect
        phase = DexRevealPhase.REWARD
        delay(450); if (skipped) return@LaunchedEffect
        phase = DexRevealPhase.BUTTONS
    }

    val putScale by animateFloatAsState(if (stored) 0.12f else 1f, tween(350, easing = FastOutLinearInEasing), label = "put-scale")
    val putOffset by animateFloatAsState(if (stored) 260f else 0f, tween(350, easing = FastOutLinearInEasing), label = "put-offset")
    val rewardAlpha by animateFloatAsState(if (phase >= DexRevealPhase.REWARD) 1f else 0f, tween(if (testing) 0 else 250), label = "reward")
    val rewardOffset by animateFloatAsState(if (phase >= DexRevealPhase.REWARD || reduce) 0f else 8f, tween(if (testing) 0 else 250), label = "reward-y")
    val buttonAlpha by animateFloatAsState(if (phase >= DexRevealPhase.BUTTONS) 1f else 0f, tween(if (testing) 0 else 250), label = "buttons")

    Dialog(onDismissRequest = onDone, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Column(
            Modifier.fillMaxSize().background(p.page)
                .clickable(remember { MutableInteractionSource() }, indication = null) { skip() }
                .testTag("dex-reveal").padding(top = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            BoxWithConstraints(
                Modifier.weight(1f).fillMaxWidth().graphicsLayer {
                    rotationY = angle.value
                    cameraDistance = 12f * density.density
                    scaleX = putScale; scaleY = putScale
                    transformOrigin = TransformOrigin(0.5f, 1f)
                    translationY = putOffset * density.density
                    alpha = if (stored) putScale else 1f
                },
                contentAlignment = Alignment.Center,
            ) {
                if (showFace) {
                    // The whole card at once: full size, or with a smaller character on a short screen; it scrolls only
                    // when even that does not fit.
                    val art = if (maxHeight >= 640.dp) 200.dp else 140.dp
                    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).graphicsLayer { alpha = faceAlpha.value }
                        .padding(horizontal = 20.dp, vertical = 8.dp)) {
                        DexCard(fund, ranking.first, ranking.second, art = art,
                            held = portfolio.holdings.any { it.symbol == fund.id }, stage = item.stage,
                            cosmeticFrame = com.sonia.etftogo.ui.shop.CardFrameLook.of(portfolio.game))
                    }
                } else {
                    DexCardBack(look = com.sonia.etftogo.ui.shop.CardBackLook.of(portfolio.game))
                }
            }
            Box(Modifier.padding(vertical = 8.dp).graphicsLayer {
                alpha = rewardAlpha; translationY = rewardOffset * density.density; scaleX = 1.5f; scaleY = 1.5f
            }.semantics { contentDescription = DexRevealText.spoken(fund, item) }.testTag("dex-reveal-reward")) {
                SkinTag(DexRevealText.rewardText(item))
            }
            Box(Modifier.padding(top = 8.dp, bottom = 12.dp).graphicsLayer { alpha = buttonAlpha }) {
                SkinButton(DexRevealText.accept, { putAway() }, Modifier.testTag("dex-reveal-accept"),
                    enabled = phase == DexRevealPhase.BUTTONS && !stored)
            }
        }
    }
}
