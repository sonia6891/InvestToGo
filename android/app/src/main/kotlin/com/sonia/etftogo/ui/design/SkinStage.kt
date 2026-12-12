package com.sonia.etftogo.ui.design

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.sonia.etftogo.core.design.SkinStyle.ButtonKind
import com.sonia.etftogo.core.design.SkinStyle.CheckKind
import com.sonia.etftogo.core.design.SkinStyle.DecorKind
import com.sonia.etftogo.core.design.SkinStyle.StageKind

// The stage, background decoration, check and bar of the skin kit (iPhone App/Design/SkinComponents.swift `SkinStage`,
// `SkinDecor`, `SkinCheck`, `SkinBar`).

/**
 * The round stage a hero picture stands on (iPhone `SkinStage`): a gold ring around ink (black-gold), a stepped frame
 * (pixel), a paper disc with a seam (stitch, 收成), nothing (sketch). Decorative.
 */
@Composable
fun SkinStage(size: Dp, modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    val skin = LocalSkin.current
    val p = skin.palette
    val sizePx = size
    Box(modifier.size(size), contentAlignment = Alignment.Center) {
        when (skin.style.stage) {
            StageKind.DISC_RING -> {
                Box(Modifier.fillMaxSize().background(p.accent, CircleShape))
                Box(Modifier.fillMaxSize().padding(sizePx * 0.07f).background(p.ink, CircleShape))
            }
            StageKind.PIXEL_FRAME -> {
                Box(Modifier.fillMaxSize().background(p.extra(1, p.accent), steppedFrameShape(12f)))
                Box(Modifier.fillMaxSize().padding(18.dp).background(p.card, steppedFrameShape(12f)))
            }
            StageKind.PAPER_DISC -> Box(Modifier.fillMaxSize()
                .skinShape(CircleShape, fill = p.card, shadow = PaperShadow, shadowOffset = Offset(3f, 4f))
                .stitchSeam(p.accent, 0.dp, 11.dp, 2.5.dp, circle = true))
            StageKind.NONE -> Unit
        }
        content()
    }
}

/** Which screen a decoration is drawn for: the lobby gets the full set, the splash most of it, other pages a hint. */
enum class DecorPage { LOBBY, SPLASH, OTHER }

/**
 * The flat background decoration of a skin (iPhone `SkinDecor`): shapes laid out on a 390-wide design around the zone's
 * centre, scaled uniformly. Behind content, never tappable. [soft]: the lobby's black-gold shards step back.
 */
@Composable
fun SkinDecor(page: DecorPage, modifier: Modifier = Modifier, soft: Boolean = false) {
    val skin = LocalSkin.current
    val p = skin.palette
    val decor = skin.style.decor
    val fade = if (soft && decor == DecorKind.RAYS) 0.22f else 1f
    Canvas(modifier.graphicsLayer { alpha = fade; compositingStrategy = CompositingStrategy.Offscreen }) {
        val f = DecorFrame(size.width / 390f, size.height / 2, size.height / (size.width / 390f))
        when (decor) {
            DecorKind.RAYS -> rays(f, page, p)
            DecorKind.PIXEL_STARS -> pixelStars(f, page, p)
            DecorKind.SEAMS -> seams(f, page, p)
            DecorKind.DOODLES -> doodles(f, page, soft, p)
            DecorKind.STALKS -> stalks(f, page, p)
        }
    }
}

private class DecorFrame(val scale: Float, val center: Float, val height: Float) {
    val half: Float get() = height / 2
    fun pt(x: Float, y: Float) = Offset(x * scale, center + y * scale)
    fun rect(x: Float, y: Float, w: Float, h: Float) = Rect(pt(x, y), Size(w * scale, h * scale))
    fun polygon(vararg points: Pair<Float, Float>) = Path().apply {
        points.forEachIndexed { i, (x, y) -> val o = pt(x, y); if (i == 0) moveTo(o.x, o.y) else lineTo(o.x, o.y) }
        close()
    }
}

private fun DrawScope.rays(f: DecorFrame, page: DecorPage, p: SkinPalette) {
    val ink = p.ink; val gold = p.accent; val top = -f.half
    if (page == DecorPage.OTHER) {
        drawPath(f.polygon(330f to top, 362f to top, 346f to top + 90), gold)
        drawPath(f.polygon(390f to top + 20, 390f to top + 44, 356f to top + 96), ink)
        return
    }
    drawPath(f.polygon(176f to top, 214f to top, 195f to -40f), ink)
    drawPath(f.polygon(352f to top, 376f to top, 262f to -30f), gold)
    drawPath(f.polygon(0f to 60f, 110f to 20f, 0f to 110f), gold)
    drawPath(f.polygon(0f to -22f, 120f to -10f, 0f to -12f), p.extra(0, p.accent))
    drawPath(f.polygon(390f to 40f, 270f to 50f, 390f to 52f), p.extra(1, p.accent))
    crescent(f.rect(-70f, -110f, 130f, 130f), f.rect(-48f, -126f, 124f, 124f), ink)
    crescent(f.rect(330f, -20f, 130f, 130f), f.rect(308f, -36f, 124f, 124f), ink)
}

private fun DrawScope.crescent(outer: Rect, cut: Rect, color: Color) {
    drawOval(color, outer.topLeft, outer.size)
    drawOval(Color.Black, cut.topLeft, cut.size, blendMode = BlendMode.DstOut)
}

private fun DrawScope.pixelStars(f: DecorFrame, page: DecorPage, p: SkinPalette) {
    val white = p.ink; val yellow = p.extra(0, p.accent); val pink = p.accent; val cyan = p.extra(1, p.accent)
    val stars = listOf(
        listOf(30f, -120f, 6f) to white, listOf(346f, -130f, 8f) to yellow, listOf(360f, -60f, 4f) to white, listOf(24f, 30f, 4f) to pink,
        listOf(352f, 60f, 6f) to white, listOf(50f, -60f, 4f) to cyan, listOf(300f, -150f, 4f) to white,
    )
    for ((xyw, c) in stars) { val r = f.rect(xyw[0], xyw[1], xyw[2], xyw[2]); drawRect(c, r.topLeft, r.size) }
    if (page != DecorPage.LOBBY) return
    val base = f.half
    val hills = Path()
    var x = 0f; var y = base - 40
    f.pt(x, y).let { hills.moveTo(it.x, it.y) }
    val steps = listOf(40f to 0f, 0f to -20f, 40f to 0f, 0f to -20f, 50f to 0f, 0f to 20f, 40f to 0f, 0f to -40f, 60f to 0f, 0f to 40f,
        40f to 0f, 0f to -20f, 60f to 0f, 0f to 20f, 60f to 0f)
    for ((dx, dy) in steps) { x += dx; y += dy; f.pt(x, y).let { hills.lineTo(it.x, it.y) } }
    f.pt(390f, base).let { hills.lineTo(it.x, it.y) }; f.pt(0f, base).let { hills.lineTo(it.x, it.y) }; hills.close()
    drawPath(hills, p.extra(2, p.line).copy(alpha = 0.5f))
}

private fun DrawScope.seams(f: DecorFrame, page: DecorPage, p: SkinPalette) {
    val r = f.rect(12f, -f.half + 12, 366f, f.height - 24)
    drawRoundRect(p.sub.copy(alpha = 0.55f), r.topLeft, r.size, CornerRadius(22 * f.scale),
        style = Stroke(2 * f.scale, pathEffect = PathEffect.dashPathEffect(floatArrayOf(8 * f.scale, 7 * f.scale))))
    if (page == DecorPage.OTHER) return
    val colors = listOf(p.accent, p.extra(0, p.ink), p.extra(1, p.accent), p.down)
    val inset = minOf(f.half - 36, 120f)
    listOf(40f to -inset, 350f to -inset, 350f to inset, 40f to inset).forEachIndexed { i, (x, y) ->
        val c = colors[i % colors.size]
        drawLine(c, f.pt(x - 7, y - 7), f.pt(x + 7, y + 7), 3 * f.scale, StrokeCap.Round)
        drawLine(c, f.pt(x + 7, y - 7), f.pt(x - 7, y + 7), 3 * f.scale, StrokeCap.Round)
    }
}

private fun DrawScope.stalks(f: DecorFrame, page: DecorPage, p: SkinPalette) {
    val green = p.extra(0, p.down).copy(alpha = 0.55f); val gold = p.accent.copy(alpha = 0.9f)
    val base = f.half
    val left = if (page == DecorPage.OTHER) listOf(Triple(18f, 120f, 10f)) else listOf(Triple(10f, 150f, 12f), Triple(24f, 115f, 8f), Triple(38f, 85f, 4f))
    val right = if (page == DecorPage.OTHER) listOf(Triple(372f, 120f, -10f)) else listOf(Triple(380f, 150f, -12f), Triple(366f, 115f, -8f), Triple(352f, 85f, -4f))
    for ((x, h, lean) in left + right) {
        val tx = x + lean; val ty = base - h
        val stem = Path().apply {
            f.pt(x, base).let { moveTo(it.x, it.y) }
            val c = f.pt(x - lean * 0.2f, base - h * 0.55f); val t = f.pt(tx, ty)
            quadraticTo(c.x, c.y, t.x, t.y)
        }
        drawPath(stem, Brush.linearGradient(listOf(green.copy(alpha = 0f), green), f.pt(x, base), f.pt(x, base - 20)),
            style = Stroke(2 * f.scale, cap = StrokeCap.Round))
        val droop = if (lean > 0) 1f else -1f
        val ear = Path().apply {
            f.pt(tx, ty).let { moveTo(it.x, it.y) }
            val c = f.pt(tx + droop * 14, ty - 8); val e = f.pt(tx + droop * 16, ty + 22)
            quadraticTo(c.x, c.y, e.x, e.y)
        }
        drawPath(ear, gold, style = Stroke(3 * f.scale, cap = StrokeCap.Round))
        for (k in 1..3) {
            val t = k / 4f
            val gx = tx + droop * 16 * t + droop * 3; val gy = ty + 22 * t * t + 2
            val r = f.rect(gx - 2.5f, gy - 4, 5f, 8f)
            drawOval(gold, r.topLeft, r.size)
        }
    }
}

private fun DrawScope.doodles(f: DecorFrame, page: DecorPage, soft: Boolean, p: SkinPalette) {
    if (page != DecorPage.LOBBY || soft) return
    val style = Stroke(2 * f.scale, cap = StrokeCap.Round, join = StrokeJoin.Round)
    val star = Path(); var x = 330f; var y = -90f
    f.pt(x, y).let { star.moveTo(it.x, it.y) }
    for ((dx, dy) in listOf(8f to -14f, 4f to 16f, 14f to -6f, -10f to 12f, 12f to 8f, -16f to 0f)) { x += dx; y += dy; f.pt(x, y).let { star.lineTo(it.x, it.y) } }
    drawPath(star, p.ink, style = style)
    val wave = Path().apply {
        f.pt(20f, -100f).let { moveTo(it.x, it.y) }
        val c1 = f.pt(30f, -112f); val e1 = f.pt(42f, -100f); quadraticTo(c1.x, c1.y, e1.x, e1.y)
        val c2 = f.pt(54f, -88f); val e2 = f.pt(64f, -100f); quadraticTo(c2.x, c2.y, e2.x, e2.y)
    }
    drawPath(wave, p.ink, style = style)
    val circle = f.rect(340f, 60f, 21f, 21f)
    drawPath(sketchCirclePath(circle.size, 31uL).apply { translate(circle.topLeft) }, p.ink, style = style)
    val tick = Path().apply { f.pt(30f, 80f).let { moveTo(it.x, it.y) }; f.pt(36f, 86f).let { lineTo(it.x, it.y) }; f.pt(46f, 74f).let { lineTo(it.x, it.y) } }
    drawPath(tick, p.ink, style = style)
}

/**
 * A done / not-done check (iPhone `SkinCheck`): a filled disc with a tick, a pixel square, a stitched disc or a hand-drawn
 * circle. Decorative; the row it sits in says what it means.
 */
@Composable
fun SkinCheck(done: Boolean, size: Dp, modifier: Modifier = Modifier) {
    val skin = LocalSkin.current
    val p = skin.palette
    val tickColor = skin.onFill(skin.colors.accent)
    val shape = when (skin.style.check) {
        CheckKind.SQUARE -> androidx.compose.ui.graphics.RectangleShape
        CheckKind.SKETCH_CIRCLE -> sketchCircleShape(7uL)
        else -> CircleShape
    }
    Box(modifier.size(size).clip(shape).let {
        when {
            done -> it.background(p.accent)
            skin.style.check == CheckKind.STITCH_DISC -> it.background(p.card).stitchSeam(p.dim, 0.dp, 2.dp, 1.2.dp, circle = true)
            else -> it.skinShape(shape, fill = null, stroke = p.dim, strokeWidth = 1.5.dp)
        }
    }) {
        if (done) Canvas(Modifier.fillMaxSize()) {
            drawPath(tickPath(this.size), tickColor, style = Stroke(this.size.width * 0.1f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}

/** A thin progress bar in the skin's colours (iPhone `SkinBar`): the track in line, the fill in the accent. */
@Composable
fun SkinBar(value: Float, modifier: Modifier = Modifier, height: Dp = 6.dp) {
    val skin = LocalSkin.current
    val p = skin.palette
    val square = skin.style.button == ButtonKind.PIXEL_BLOCK
    val shape = if (square) androidx.compose.ui.graphics.RectangleShape else RoundedCornerShape(50)
    Box(modifier.fillMaxWidth().height(height).clip(shape).background(p.line)) {
        Box(Modifier.fillMaxWidth(value.coerceIn(0f, 1f)).height(height).clip(shape).background(p.accent))
    }
}
