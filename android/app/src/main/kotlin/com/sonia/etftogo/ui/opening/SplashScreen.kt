package com.sonia.etftogo.ui.opening

import android.view.HapticFeedbackConstants
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sonia.etftogo.account.AccountStore
import com.sonia.etftogo.ui.account.SignInPanel
import com.sonia.etftogo.ui.shell.LocalAppStore
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.runtime.DisposableEffect
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.sonia.etftogo.ui.design.DecorPage
import com.sonia.etftogo.ui.design.LocalSkin
import com.sonia.etftogo.ui.design.SkinDecor
import com.sonia.etftogo.ui.design.SkinFont
import com.sonia.etftogo.ui.design.SkinMotion
import com.sonia.etftogo.ui.design.SkinStage
import com.sonia.etftogo.ui.design.SkinTag
import com.sonia.etftogo.ui.design.ambientAllowed
import com.sonia.etftogo.ui.design.palette
import com.sonia.etftogo.ui.design.rememberClock
import com.sonia.etftogo.ui.design.rememberReduceMotion
import com.sonia.etftogo.ui.design.skinText
import com.sonia.etftogo.ui.mascot.MascotMotion
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot

/** What follows the opening: the first launch's 「→ 輕點開始 ←」, or later launches going on by themselves. */
enum class SplashEnding { TAP_TO_START, CONTINUES }

/**
 * 開機 and the opening (iPhone `SplashView`): the stage ring springs open, 存股獸 drops in and lands, the skin's rays
 * sweep out, then 「存股獸」, the skin's tag and 「存 ETF，也存下好習慣。」. 略過 (`opening-skip`) or a tap anywhere skips:
 * to the final frame on the first launch, on to the lobby on later ones. The first launch's final frame shows
 * 「→ 輕點開始 ←」 (`splash`); a tap anywhere starts.
 * Since 2026-12-13 the animated opening is the owner's film ([OpeningFilm]), the whole film every time it plays, with
 * 「存股獸」 and the line laid on its last seconds. Signed out, the film's end (or 略過) stays on its last frame with the
 * sign-in buttons ([SignInPanel]); signing in goes on. The drawn opening stays for Reduce
 * Motion (減少動態效果), the still final frame (UI tests, a launch from a notification) and a film that cannot play.
 */
@Composable
fun SplashScreen(play: OpeningPlay, ending: SplashEnding, holds: Boolean, onStart: () -> Unit) {
    val skin = LocalSkin.current
    val p = skin.palette
    val motion = SkinMotion.of(skin)
    val reduce = rememberReduceMotion()
    val view = LocalView.current
    val animated = play == OpeningPlay.ANIMATED
    var ended by remember { mutableStateOf(!animated) }
    var left by remember { mutableStateOf(false) }
    val shown = remember { Animatable(if (animated) 0f else 1f) }
    val running = animated && !ended && !reduce
    val film = rememberOpeningFilm(if (animated) OpeningFilm.Cut.FULL else null)
    /** The film plays (and, once over, its last frame stays) instead of the drawn opening. */
    val usesFilm = animated && !reduce && !film.failed
    val store = LocalAppStore.current
    val phase by store.account.phase.collectAsStateWithLifecycle()
    /** Signed out: the film never goes on by itself; its end (or 略過) shows the sign-in over the last frame. */
    val signingIn = usesFilm && phase == AccountStore.Phase.SIGNED_OUT
    val clock by rememberClock(running && !usesFilm)

    fun leave() {
        if (left) return
        left = true; ended = true
        onStart()
    }
    fun skip() {
        when (ending) {
            SplashEnding.TAP_TO_START -> { if (usesFilm) film.skipToEnd(); ended = true }
            SplashEnding.CONTINUES -> if (signingIn) { if (!ended) { film.skipToEnd(); ended = true } } else leave()
        }
    }

    // Signed in over the film's last frame: on to the first sync and the onboarding (or the lobby).
    var lastPhase by remember { mutableStateOf(phase) }
    LaunchedEffect(phase) {
        val was = lastPhase
        lastPhase = phase
        if (was != AccountStore.Phase.SIGNED_OUT || phase == AccountStore.Phase.SIGNED_OUT || !usesFilm || !ended || left) return@LaunchedEffect
        when (ending) {
            SplashEnding.TAP_TO_START -> onStart()
            SplashEnding.CONTINUES -> leave()
        }
    }

    // The film is over: on the first launch its last frame stays with 輕點開始; a later launch goes on to the lobby.
    LaunchedEffect(film.finished) {
        if (!film.finished || left) return@LaunchedEffect
        when (ending) {
            SplashEnding.TAP_TO_START -> ended = true
            SplashEnding.CONTINUES -> if (signingIn || holds) ended = true else leave()
        }
    }
    // The film could not play: the first launch shows the drawn final frame; a later launch goes on to the lobby.
    LaunchedEffect(film.failed) {
        if (!film.failed || !animated || left) return@LaunchedEffect
        when (ending) {
            SplashEnding.TAP_TO_START -> ended = true
            SplashEnding.CONTINUES -> leave()
        }
    }
    // Sent to the background part-way through the film (iPhone `scenePhase` → `finishNow`): it ends there.
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP && animated && !left && !ended && !reduce && !film.failed) skip()
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }

    // A notification tapped while the opening runs (iPhone `onChange(of: launch.fromNotification)` → `finishNow`).
    val fromNotification by OpeningLaunch.fromNotification.collectAsState()
    LaunchedEffect(fromNotification) { if (fromNotification && animated && !left) skip() }

    LaunchedEffect(Unit) {
        if (!animated) return@LaunchedEffect
        if (reduce) {
            if (ending == SplashEnding.TAP_TO_START) ended = true
            launch { shown.animateTo(1f, tween((Opening.reducedFade * 1000).toInt())) }
            if (ending == SplashEnding.CONTINUES) {
                delay((Opening.reducedLength * 1000).toLong())
                if (holds) ended = true else leave()
            }
            return@LaunchedEffect
        }
        shown.snapTo(1f)
        // The film says itself when it is over (above).
        if (!film.failed) { film.play(); return@LaunchedEffect }
        val landing = Opening.landing(motion)
        delay((landing * 1000).toLong())
        if (!ended) view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
        delay(((Opening.length - landing) * 1000).toLong())
        if (left) return@LaunchedEffect
        when (ending) {
            SplashEnding.TAP_TO_START -> ended = true
            SplashEnding.CONTINUES -> if (holds) ended = true else leave()
        }
    }

    if (usesFilm) {
        val signIn = ended && signingIn
        FilmScreen(film, startShown = !signIn && ending == SplashEnding.TAP_TO_START && ended,
            skipShown = !signIn && animated && (ending == SplashEnding.CONTINUES || !ended),
            signIn = if (signIn) ({ SignInPanel(store, onFilm = true, modifier = Modifier.padding(horizontal = 8.dp)) }) else null,
            // Over the sign-in buttons a stray tap does nothing: signing in is the way on.
            onTap = { if (!signIn) { if (ending == SplashEnding.TAP_TO_START && ended) onStart() else skip() } },
            onStart = onStart, onSkip = { skip() })
        return
    }
    val pose = if (!animated || ended || reduce) OpeningPose.final else OpeningPose.at(motion.clock(clock.toDouble()), motion)
    Box(
        Modifier.fillMaxSize().background(p.page)
            .clickable(remember { MutableInteractionSource() }, indication = null) {
                if (ending == SplashEnding.TAP_TO_START && ended) onStart() else skip()
            }
            .graphicsLayer { alpha = shown.value },
    ) {
        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 20.dp).padding(bottom = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally) {
            Spacer(Modifier.weight(1f).defaultMinSize(minHeight = 16.dp))
            OpeningStage(pose, ended)
            Spacer(Modifier.height(22.dp + 12.dp))
            Text("存股獸", style = skinText(SkinFont.Title(34f), p.ink), modifier = Modifier.semantics { heading() }
                .graphicsLayer { translationY = (24 * (1 - pose.titleRise)).toFloat() * density; alpha = pose.titleOpacity.toFloat() })
            Spacer(Modifier.height(12.dp))
            SkinTag(skin.name, Modifier.graphicsLayer { scaleX = pose.tagScale.toFloat(); scaleY = pose.tagScale.toFloat(); alpha = pose.tagOpacity.toFloat() })
            Spacer(Modifier.height(16.dp))
            Text("存 ETF，也存下好習慣。", style = skinText(SkinFont.Body(15f), p.sub), modifier = Modifier.graphicsLayer { alpha = pose.lineOpacity.toFloat() })
            Spacer(Modifier.weight(1f).defaultMinSize(minHeight = 16.dp))
            Box(Modifier.width(200.dp).height(48.dp), contentAlignment = Alignment.Center) {
                androidx.compose.animation.AnimatedVisibility(ending == SplashEnding.TAP_TO_START && ended, enter = fadeIn(tween(400))) {
                    StartLabel(Modifier.testTag("splash").semantics { contentDescription = "輕點開始"; role = Role.Button }
                        .clickable { onStart() }.defaultMinSize(200.dp, 48.dp))
                }
            }
        }
        if (animated && (ending == SplashEnding.CONTINUES || !ended)) {
            Box(Modifier.align(Alignment.TopEnd).safeDrawingPadding().padding(end = 8.dp)
                .defaultMinSize(48.dp, 48.dp).testTag("opening-skip").semantics { contentDescription = "略過"; role = Role.Button }
                .clickable { skip() }, contentAlignment = Alignment.Center) {
                Text("略過", style = skinText(SkinFont.Title(15f), p.sub), modifier = Modifier.padding(horizontal = 12.dp))
            }
        }
    }
}

/**
 * The film filling the screen, 「存股獸」 and the line at the top over its last seconds (white with a shadow, over the dark
 * of the film), and on the first launch 「→ 輕點開始 ←」 at the bottom once it is over. A tap anywhere skips or starts.
 */
@Composable
private fun FilmScreen(film: OpeningFilm, startShown: Boolean, skipShown: Boolean, signIn: (@Composable () -> Unit)?, onTap: () -> Unit, onStart: () -> Unit, onSkip: () -> Unit) {
    val titled by animateFloatAsState(if (film.titled) 1f else 0f, tween(600), label = "film-title")
    Box(Modifier.fillMaxSize().background(Color.Black)
        .clickable(remember { MutableInteractionSource() }, indication = null) { onTap() }) {
        OpeningFilmLayer(film, Modifier.fillMaxSize())
        // A shade under the sign-in buttons so they read over the podium.
        androidx.compose.animation.AnimatedVisibility(signIn != null, Modifier.align(Alignment.BottomCenter), enter = fadeIn(tween(400))) {
            Box(Modifier.fillMaxWidth().height(380.dp).background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.8f)))))
        }
        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 20.dp).padding(bottom = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally) {
            Column(Modifier.padding(top = 20.dp).graphicsLayer { alpha = titled; translationY = 12 * (1 - titled) * density },
                horizontalAlignment = Alignment.CenterHorizontally) {
                val shadow = Shadow(Color.Black.copy(alpha = 0.7f), Offset(0f, 4f), 12f)
                Text("存股獸", style = skinText(SkinFont.Title(34f), Color.White).copy(shadow = shadow),
                    modifier = Modifier.semantics { heading() })
                Spacer(Modifier.height(6.dp))
                Text("存 ETF，也存下好習慣。", style = skinText(SkinFont.Body(15f), Color.White.copy(alpha = 0.85f)).copy(shadow = shadow))
            }
            Spacer(Modifier.weight(1f).defaultMinSize(minHeight = 16.dp))
            if (signIn != null) signIn()
            else Box(Modifier.width(200.dp).height(48.dp), contentAlignment = Alignment.Center) {
                androidx.compose.animation.AnimatedVisibility(startShown, enter = fadeIn(tween(400))) {
                    StartLabel(Modifier.testTag("splash").semantics { contentDescription = "輕點開始"; role = Role.Button }
                        .clickable { onStart() }.defaultMinSize(200.dp, 48.dp), tint = Color.White.copy(alpha = 0.85f))
                }
            }
        }
        if (skipShown) {
            Box(Modifier.align(Alignment.TopEnd).safeDrawingPadding().padding(end = 8.dp)
                .defaultMinSize(48.dp, 48.dp).testTag("opening-skip").semantics { contentDescription = "略過"; role = Role.Button }
                .clickable { onSkip() }, contentAlignment = Alignment.Center) {
                Text("略過", style = skinText(SkinFont.Title(15f), Color.White.copy(alpha = 0.8f)), modifier = Modifier.padding(horizontal = 12.dp))
            }
        }
    }
}

/** The rays, the stage ring and 存股獸, each moving on its own (220 dp). Decorative. */
@Composable
private fun OpeningStage(pose: OpeningPose, ended: Boolean) {
    Box(Modifier.size(220.dp).clearAndSetSemantics { }, contentAlignment = Alignment.Center) {
        SkinDecor(DecorPage.SPLASH, Modifier.requiredSize(390.dp, 320.dp)
            .graphicsLayer {
                scaleX = pose.raysScale.toFloat(); scaleY = pose.raysScale.toFloat()
                rotationZ = pose.raysTurn.toFloat(); alpha = pose.raysOpacity.toFloat()
            }
            .drawWithContent {
                val sweep = pose.raysSweep
                if (sweep >= 1) { drawContent(); return@drawWithContent }
                if (sweep <= 0) return@drawWithContent
                val c = Offset(size.width / 2, size.height / 2)
                val r = hypot(size.width, size.height)
                val path = Path().apply {
                    moveTo(c.x, c.y)
                    arcTo(androidx.compose.ui.geometry.Rect(c, r), -90f, (360 * sweep).toFloat(), false)
                    close()
                }
                clipPath(path, ClipOp.Intersect) { this@drawWithContent.drawContent() }
            })
        SkinStage(220.dp, Modifier.graphicsLayer {
            scaleX = pose.ringScale.toFloat(); scaleY = pose.ringScale.toFloat(); alpha = pose.ringOpacity.toFloat()
        }) { }
        MascotMotion(Modifier.size(220.dp).padding(14.dp).graphicsLayer {
            transformOrigin = TransformOrigin(0.5f, 1f)
            scaleX = (1 + pose.dollarSquash).toFloat(); scaleY = (1 - pose.dollarSquash).toFloat()
            translationY = (-Opening.dropHeight * pose.dollarDrop).toFloat() * density
            alpha = pose.dollarOpacity.toFloat()
        }, active = ended)
    }
}

/** 「→ 輕點開始 ←」, its arrows breathing toward the centre while ambient motion is allowed. */
@Composable
private fun StartLabel(modifier: Modifier, tint: Color? = null) {
    val skin = LocalSkin.current
    val motion = SkinMotion.of(skin)
    val breathing = ambientAllowed()
    val time by rememberClock(breathing)
    val style = skinText(SkinFont.Mono(13f), tint ?: skin.palette.dim)
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = androidx.compose.foundation.layout.Arrangement.Center) {
        val inward = if (breathing) (4 * (1 - cos(2 * PI * motion.clock(time.toDouble()) / 1.6)) / 2).toFloat() else 0f
        Text("→ ", style = style, modifier = Modifier.offset(x = inward.dp))
        Text("輕點開始", style = style)
        Text(" ←", style = style, modifier = Modifier.offset(x = -inward.dp))
    }
}

