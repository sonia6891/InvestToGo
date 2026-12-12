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
    val clock by rememberClock(running)

    fun leave() {
        if (left) return
        left = true; ended = true
        onStart()
    }
    fun skip() = when (ending) {
        SplashEnding.TAP_TO_START -> ended = true
        SplashEnding.CONTINUES -> leave()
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
private fun StartLabel(modifier: Modifier) {
    val skin = LocalSkin.current
    val motion = SkinMotion.of(skin)
    val breathing = ambientAllowed()
    val time by rememberClock(breathing)
    val style = skinText(SkinFont.Mono(13f), skin.palette.dim)
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = androidx.compose.foundation.layout.Arrangement.Center) {
        val inward = if (breathing) (4 * (1 - cos(2 * PI * motion.clock(time.toDouble()) / 1.6)) / 2).toFloat() else 0f
        Text("→ ", style = style, modifier = Modifier.offset(x = inward.dp))
        Text("輕點開始", style = style)
        Text(" ←", style = style, modifier = Modifier.offset(x = -inward.dp))
    }
}

