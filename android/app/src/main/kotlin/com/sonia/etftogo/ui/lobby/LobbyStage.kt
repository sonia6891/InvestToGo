package com.sonia.etftogo.ui.lobby

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import com.sonia.etftogo.ui.design.sharedImage
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import com.sonia.etftogo.ui.shop.drawLobbyDecoration
import com.sonia.etftogo.ui.design.LocalSkin
import com.sonia.etftogo.ui.design.LocalUiTesting
import com.sonia.etftogo.ui.design.SkinMotion
import com.sonia.etftogo.ui.design.palette
import com.sonia.etftogo.ui.design.rememberClock
import com.sonia.etftogo.ui.design.rememberReduceMotion
import com.sonia.etftogo.ui.mascot.Mascot3D
import com.sonia.etftogo.ui.mascot.LocalLiveMascotInTests
import com.sonia.etftogo.ui.mascot.MascotLive
import com.sonia.etftogo.ui.mascot.MascotClipGeometry
import com.sonia.etftogo.ui.mascot.MascotClipStore
import com.sonia.etftogo.ui.mascot.MascotMotion
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** The stage's numbers (iPhone `LobbyStage`), in dp. */
object LobbyStageGeometry {
    const val height = 310f
    const val mascot = 228f
    const val pedestalWidth = 270f
    const val pedestalTop = 52f
    const val pedestalDepth = 22f
    const val pedestalLift = 8f
    const val feetMiddle = 0.576f
    const val feetRise = 0.018f
    val topMiddle: Float get() = pedestalLift + pedestalDepth + pedestalTop / 2
    val footing: Float get() = topMiddle - mascot * feetRise
    val mascotShift: Float get() = -mascot * (feetMiddle - 0.5f)
    val footing3D: Float get() = topMiddle - MascotClipGeometry.soleLift
    val shift3D: Float get() = -MascotClipGeometry.width * (MascotClipGeometry.feetMiddle - 0.5f)
    /** x, y from the centre and size of the four sparkles. */
    val sparkles = listOf(Triple(-118f, -70f, 12f), Triple(124f, -96f, 16f), Triple(104f, 46f, 10f), Triple(-100f, 64f, 11f))
    const val raysTurn = 48.0

    fun raysAngle(time: Double): Double = time % raysTurn / raysTurn * 360
    fun twinkle(index: Int, time: Double): Double = 0.725 + 0.275 * sin(2 * PI * (time / (1.9 + 0.35 * index) + 0.27 * index))
    /** The stage shrinks only on a screen too narrow for the pedestal (both sides of the mascot are clear since 2026-12-13). */
    fun fit(width: Float): Float = min(1f, max(0.7f, width / (pedestalWidth + 20)))

    /**
     * The black-gold skin's podium (使用者 2026-12-13: the opening film's two-tier gold podium, Dock/podium), [pedestalWidth]
     * wide. The middle of its top face is [podiumTopMiddle] of the picture's height above its foot.
     */
    const val podiumAspect = 166f / 810f
    const val podiumTopMiddle = 206f / 292f
    val podiumHeight: Float get() = pedestalWidth * podiumAspect
    /** The picture's foot above the bottom of the zone, so the middle of its top face is where the drum's is. */
    val podiumLift: Float get() = topMiddle - podiumHeight * podiumTopMiddle
}

/**
 * 存股獸 on its pedestal (iPhone `LobbyStage`): a glow, slowly turning rays, the drum pedestal, the mascot's shadow, four
 * sparkles and the mascot (the pre-rendered clips, or the flat picture without them). [line] shows in a bubble over its
 * head; TalkBack hears it as the stage's one element.
 */
@Composable
fun LobbyStage(ambient: Boolean, line: String?, modifier: Modifier = Modifier, decoration: com.sonia.etftogo.ui.shop.LobbyDecorLook? = null) {
    val skin = LocalSkin.current
    val p = skin.palette
    val motion = SkinMotion.of(skin)
    val still = LocalUiTesting.current || rememberReduceMotion()
    val clock by rememberClock(ambient && !still)
    val context = LocalContext.current
    val clips = MascotClipStore.of(context).available
    val g = LobbyStageGeometry
    BoxWithConstraints(modifier.fillMaxWidth().height(g.height.dp).clearAndSetSemantics { if (line != null) contentDescription = "存股獸：$line" }) {
        val fit = g.fit(maxWidth.value)
        Box(Modifier.fillMaxWidth().height(g.height.dp).graphicsLayer {
            scaleX = fit; scaleY = fit; transformOrigin = TransformOrigin(0.5f, 1f)
        }, contentAlignment = Alignment.BottomCenter) {
            Canvas(Modifier.requiredSize(340.dp, g.height.dp)) {
                val time = if (still) 0.0 else motion.clock(clock.toDouble())
                val c = Offset(size.width / 2, size.height / 2)
                drawCircle(Brush.radialGradient(listOf(p.accent.copy(alpha = 0.38f), p.accent.copy(alpha = 0f)), c, size.height / 2), size.height / 2, c)
                rotate(g.raysAngle(time).toFloat(), c) { drawRays(c, p.accent.copy(alpha = 0.1f)) }
                for ((i, s) in g.sparkles.withIndex()) {
                    val glow = if (still) 1.0 else g.twinkle(i, time)
                    val r = (s.third / 2 * glow).toFloat().dp.toPx()
                    val at = c + Offset(s.first.dp.toPx(), s.second.dp.toPx())
                    drawPath(sparkle(at, r), p.accent.copy(alpha = glow.toFloat()))
                    drawPath(sparkle(at, r), Color.White.copy(alpha = 0.55f * glow.toFloat()))
                }
            }
            // 金幣商店's decoration: behind everything that stands on the stage, on the stage's own clock (iPhone `LobbyDecoration`).
            if (decoration != null) Canvas(Modifier.requiredSize(340.dp, g.height.dp)) {
                val time = if (still) 0.0 else motion.clock(clock.toDouble())
                drawLobbyDecoration(decoration, p, g.height, time, still)
            }
            val podium = if (skin.dockArt()) sharedImage("Dock/podium") else null
            if (podium != null) {
                // A soft shadow on the floor, then the film's podium.
                Canvas(Modifier.padding(bottom = max(0f, g.podiumLift - 22f).dp).size((g.pedestalWidth * 1.12f).dp, 40.dp)) {
                    val c = Offset(size.width / 2, size.height / 2)
                    drawOval(Brush.radialGradient(listOf(Color.Black.copy(alpha = 0.55f), Color.Black.copy(alpha = 0f)), c, size.width / 2),
                        Offset.Zero, size)
                }
                Image(painterResource(podium), null, Modifier.padding(bottom = g.podiumLift.dp).size(g.pedestalWidth.dp, g.podiumHeight.dp),
                    contentScale = ContentScale.FillBounds)
            } else {
                Pedestal(p.accent, Modifier.padding(bottom = g.pedestalLift.dp).size(g.pedestalWidth.dp, (g.pedestalTop + g.pedestalDepth).dp))
            }
            Canvas(Modifier.offset(y = (-(g.topMiddle - 9f)).dp).size(118.dp, 18.dp)) {
                drawOval(Brush.radialGradient(listOf(Color.Black.copy(alpha = 0.42f), Color.Black.copy(alpha = 0f)), Offset(size.width / 2, size.height / 2), size.width / 2))
            }
            if (clips) {
                // The real-time 3D mascot (使用者 2026-12-13), over the pre-rendered frames until it is drawn.
                MascotLive(Modifier.offset(x = g.shift3D.dp).padding(bottom = g.footing3D.dp)
                    .size(MascotClipGeometry.width.dp, MascotClipGeometry.height.dp), active = ambient || LocalLiveMascotInTests.current) {
                    Mascot3D(Modifier.fillMaxSize(), active = ambient)
                }
            } else {
                MascotMotion(Modifier.offset(x = g.mascotShift.dp).padding(bottom = g.footing.dp).size(g.mascot.dp), active = ambient)
            }
            Box(Modifier.fillMaxWidth().height(g.height.dp).padding(top = 2.dp), contentAlignment = Alignment.TopCenter) {
                AnimatedVisibility(line != null, enter = scaleIn(initialScale = 0.6f, transformOrigin = TransformOrigin(0.5f, 1f)) + fadeIn(),
                    exit = scaleOut(targetScale = 0.6f, transformOrigin = TransformOrigin(0.5f, 1f)) + fadeOut()) {
                    LobbyBubble(line ?: "")
                }
            }
        }
    }
}

private fun DrawScope.drawRays(c: Offset, color: Color) {
    val reach = max(size.width, size.height)
    val path = Path()
    for (i in 0 until 12) {
        val angle = i / 12.0 * 2 * PI
        val half = 0.07
        path.moveTo(c.x, c.y)
        path.lineTo(c.x + reach * cos(angle - half).toFloat(), c.y + reach * sin(angle - half).toFloat())
        path.lineTo(c.x + reach * cos(angle + half).toFloat(), c.y + reach * sin(angle + half).toFloat())
        path.close()
    }
    // Fading towards the edges.
    drawPath(path, Brush.radialGradient(listOf(color, color.copy(alpha = 0f)), c, size.height / 2))
}

private fun sparkle(c: Offset, r: Float): Path = Path().apply {
    val pinch = r * 0.22f
    for (i in 0 until 8) {
        val angle = i * PI / 4 - PI / 2
        val radius = if (i % 2 == 0) r else pinch
        val x = c.x + radius * cos(angle).toFloat(); val y = c.y + radius * sin(angle).toFloat()
        if (i == 0) moveTo(x, y) else lineTo(x, y)
    }
    close()
}

/** The drum the mascot stands on (iPhone `LobbyPedestal`), in the accent, shaded. */
@Composable
private fun Pedestal(accent: Color, modifier: Modifier) {
    Canvas(modifier.clearAndSetSemantics { }) {
        val w = size.width
        val top = LobbyStageGeometry.pedestalTop.dp.toPx()
        val depth = size.height - top
        // The floor shadow.
        drawOval(Brush.radialGradient(listOf(Color.Black.copy(alpha = 0.55f), Color.Black.copy(alpha = 0f)),
            Offset(w / 2, depth + top * 0.42f + top * 0.35f), w * 0.54f), Offset(-w * 0.04f, depth + top * 0.42f), Size(w * 1.08f, top * 0.7f))
        // The side: a band from the top face's middle down by depth, with the lower half ellipse.
        val side = Path().apply {
            addRect(androidx.compose.ui.geometry.Rect(0f, top / 2, w, top / 2 + depth))
            addOval(androidx.compose.ui.geometry.Rect(0f, depth, w, depth + top))
        }
        drawPath(side, accent)
        drawPath(side, Brush.horizontalGradient(0f to Color.Black.copy(alpha = 0.78f), 0.22f to Color.Black.copy(alpha = 0.42f),
            0.42f to Color.Black.copy(alpha = 0.18f), 0.62f to Color.Black.copy(alpha = 0.32f), 1f to Color.Black.copy(alpha = 0.8f)))
        drawPath(side, Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0f), Color.Black.copy(alpha = 0.25f))))
        // The top face, its groove and rim.
        val face = Size(w, top)
        drawOval(accent, Offset.Zero, face)
        drawOval(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.42f), Color.Black.copy(alpha = 0.12f)), 0f, top), Offset.Zero, face)
        drawOval(Brush.radialGradient(listOf(Color.White.copy(alpha = 0.28f), Color.White.copy(alpha = 0f)), Offset(w * 0.45f, top * 0.55f), w * 0.42f), Offset.Zero, face)
        val gx = 20.dp.toPx(); val gy = 7.dp.toPx()
        drawOval(Color.Black.copy(alpha = 0.28f), Offset(gx, gy), Size(w - 2 * gx, top - 2 * gy), style = Stroke(1.5.dp.toPx()))
        drawOval(Color.White.copy(alpha = 0.16f), Offset(gx, gy + 1.5.dp.toPx()), Size(w - 2 * gx, top - 2 * gy), style = Stroke(1.dp.toPx()))
        val rim = 2.5.dp.toPx()
        drawOval(Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.18f), Color.White.copy(alpha = 0.85f)), 0f, top),
            Offset(rim / 2, rim / 2), Size(w - rim, top - rim), style = Stroke(rim))
    }
}
