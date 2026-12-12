package com.sonia.etftogo.ui.shop

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.unit.dp
import com.sonia.etftogo.core.design.SkinStyle.ButtonKind
import com.sonia.etftogo.core.game.CosmeticSlot
import com.sonia.etftogo.core.game.GameState
import com.sonia.etftogo.core.game.equipped
import com.sonia.etftogo.ui.design.AppSkin
import com.sonia.etftogo.ui.design.LocalSkin
import com.sonia.etftogo.ui.design.SeededRandom
import com.sonia.etftogo.ui.design.SkinPalette
import com.sonia.etftogo.ui.design.palette
import com.sonia.etftogo.ui.design.rememberClock
import com.sonia.etftogo.ui.design.sketchBoxPath
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

// 金幣商店's looks (core `Cosmetics`), drawn in code from each item's id (iPhone App/Shop/CosmeticRendering.swift): no
// picture files, and every look in the worn 外觀主題's own shapes and colours, so a look bought under one skin still fits
// after the skin changes. Looks only: nothing here is read by the battle rules. Geometry is in dp, as iPhone's points.

/** The card frames (`CosmeticSlot.CARD_FRAME`); [id] is the catalogue id. */
enum class CardFrameLook(val id: String) {
    DOTS("frame.dots"), DOUBLE_LINE("frame.double"), RIBBON("frame.ribbon"), CHECKER("frame.checker"), VINE("frame.vine"), AURORA("frame.aurora");

    companion object {
        fun of(id: String?): CardFrameLook? = entries.firstOrNull { it.id == id }
        /** The frame worn in [game]; null for the plain card (nothing worn, or an id this build cannot draw). */
        fun of(game: GameState?): CardFrameLook? = of(game?.equipped(CosmeticSlot.CARD_FRAME)?.id)
    }
}

/** The card backs (`CosmeticSlot.CARD_BACK`). */
enum class CardBackLook(val id: String) {
    PLAID("back.plaid"), STARRY("back.starry"), RINGS("back.rings"), SUNBURST("back.sunburst");

    companion object {
        fun of(id: String?): CardBackLook? = entries.firstOrNull { it.id == id }
        fun of(game: GameState?): CardBackLook? = of(game?.equipped(CosmeticSlot.CARD_BACK)?.id)
    }
}

/** The lobby decorations (`CosmeticSlot.LOBBY_DECOR`). */
enum class LobbyDecorLook(val id: String) {
    BUNTING("decor.bunting"), MEADOW("decor.meadow"), RAINBOW("decor.rainbow"), METEORS("decor.meteors");

    companion object {
        fun of(id: String?): LobbyDecorLook? = entries.firstOrNull { it.id == id }
        fun of(game: GameState?): LobbyDecorLook? = of(game?.equipped(CosmeticSlot.LOBBY_DECOR)?.id)
    }
}

/** Fixed colours for the looks about a colour of their own (a night sky, leaves, a rainbow); the rest use the skin's. */
object CosmeticPalette {
    val night = Color(0xFF1B2342)
    val leaf = Color(0xFF5DAA5A)
    val stem = Color(0xFF3F7F48)
    /** Closes on its first colour, so the turning gradient has no seam. */
    val aurora = listOf(0xFF5EE6C8, 0xFF6C8CFF, 0xFFC77DFF, 0xFFFF8FC8, 0xFF5EE6C8).map { Color(it) }
    val rainbow = listOf(0xFFFF7A7A, 0xFFFFB45C, 0xFFFFE27A, 0xFF8EDB8A, 0xFF7DB9FF).map { Color(it) }
}

/** The looks' motion as plain functions of time in seconds (iPhone `CosmeticMotion`); `still` rests each in one pose. */
object CosmeticMotion {
    const val auroraPeriod = 14.0
    fun auroraTurn(time: Double): Double {
        val t = time % auroraPeriod
        return (if (t < 0) t + auroraPeriod else t) / auroraPeriod * 360.0
    }

    /** The bunting's gentle sway, in degrees. */
    fun sway(time: Double, still: Boolean): Double = if (still) 0.0 else 1.6 * sin(time * 0.9)

    /** The meadow's breeze: how tall the grass stands (about 1). */
    fun breeze(time: Double, still: Boolean): Double = if (still) 1.0 else 1.0 + 0.03 * sin(time * 1.3)

    /** How strong the rainbow is: faint, breathing slowly. */
    fun rainbowGlow(time: Double, still: Boolean): Double = if (still) 0.3 else 0.27 + 0.05 * sin(time * 2.0 * PI / 8.0)

    /** Where each meteor starts, from the middle of the stage. */
    val meteorStarts = listOf(Offset(96f, -140f), Offset(28f, -150f), Offset(112f, -98f))
    val meteorTravel = Offset(-80f, 40f)
    val meteorAngle: Double = atan2(40.0, -80.0) * 180 / PI
    const val meteorPeriod = 6.0
    const val meteorFlight = 1.1

    data class Meteor(val x: Float, val y: Float, val opacity: Double)

    /** Meteor [index] at [time]: where (from the middle of the stage) and how bright. At rest two hang halfway across. */
    fun meteor(index: Int, time: Double, still: Boolean): Meteor {
        val start = meteorStarts.getOrNull(index) ?: return Meteor(0f, 0f, 0.0)
        val progress: Double
        if (still) {
            if (index >= 2) return Meteor(start.x, start.y, 0.0)
            progress = 0.5
        } else {
            val phase = (time + index * 2.15) % meteorPeriod
            val local = if (phase < 0) phase + meteorPeriod else phase
            if (local >= meteorFlight) return Meteor(start.x, start.y, 0.0)
            progress = local / meteorFlight
        }
        return Meteor(start.x + meteorTravel.x * progress.toFloat(), start.y + meteorTravel.y * progress.toFloat(), 0.85 * sin(progress * PI))
    }
}

/** Draws [block] in dp units: the rect is the drawing area in dp. */
private inline fun DrawScope.inDp(block: DrawScope.(Rect) -> Unit) {
    val d = density
    withTransform({ scale(d, d, Offset.Zero) }) { block(Rect(0f, 0f, size.width / d, size.height / d)) }
}

// MARK: - Card frame

/** How wide a bought frame's band is (iPhone `CardFrameMat.band`). */
const val cardFrameBand = 8f

/**
 * A bought card frame: a band around the card, outside the card's own rim (iPhone `CardFrameMat`). The rim keeps its
 * series colour, or a held fund's foil gold, so a frame never hides that a fund is held; no frame is gold. Null leaves
 * the card as it is. [seed] is the card's own sketch seed, so the hand-drawn band follows the card's wobble.
 */
@Composable
fun Modifier.cardFrame(look: CardFrameLook?, seed: ULong = 1uL, still: Boolean = false): Modifier {
    if (look == null) return this
    val skin = LocalSkin.current
    val time by rememberClock(look == CardFrameLook.AURORA && !still)
    return drawBehind { drawCardFrameBand(look, skin, seed, time.toDouble()) }.padding(cardFrameBand.dp)
}

/** The skin's card outline grown by the band, [inset] in from its outer edge. */
private fun frameOutline(skin: AppSkin, rect: Rect, inset: Float, seed: ULong): Path {
    val r = Rect(rect.left + inset, rect.top + inset, rect.right - inset, rect.bottom - inset)
    fun rounded(radius: Float) = Path().apply { val c = max(0f, radius - inset); addRoundRect(RoundRect(r, CornerRadius(c, c))) }
    return when (skin.style.button) {
        ButtonKind.HEX -> rounded(20 + cardFrameBand)
        ButtonKind.PIXEL_BLOCK -> Path().apply { addRect(r) }
        ButtonKind.PAPER_STITCH -> rounded(16 + cardFrameBand)
        ButtonKind.SKETCH_BOX -> sketchBoxPath(r.size, 1f, seed, 2f, overshoot = false).apply { translate(r.topLeft) }
    }
}

fun DrawScope.drawCardFrameBand(look: CardFrameLook, skin: AppSkin, seed: ULong, time: Double) = inDp { rect ->
    val p = skin.palette
    val band = cardFrameBand
    fun outline(inset: Float) = frameOutline(skin, rect, inset, seed)
    when (look) {
        CardFrameLook.DOTS -> {
            drawPath(outline(0f), p.card)
            drawPath(outline(band / 2), p.accent, style = Stroke(4.5f, cap = StrokeCap.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(0.1f, 9.5f))))
        }
        CardFrameLook.DOUBLE_LINE -> {
            drawPath(outline(0f), p.card)
            drawPath(outline(band - 2.5f), p.accent, style = Stroke(1.5f))
            drawPath(outline(3f), p.ink.copy(alpha = 0.35f), style = Stroke(1f))
        }
        CardFrameLook.RIBBON -> {
            drawPath(outline(0f), p.accent)
            clipPath(outline(0f)) { drawPath(stripes(rect, 8f, 3.5f), Color.White.copy(alpha = 0.3f)) }
        }
        CardFrameLook.CHECKER -> {
            drawPath(outline(0f), p.card)
            clipPath(outline(0f)) { drawPath(checker(rect, band / 2, band), p.ink.copy(alpha = 0.8f)) }
        }
        CardFrameLook.VINE -> {
            drawPath(outline(0f), p.card)
            drawPath(outline(band / 2), CosmeticPalette.stem, style = Stroke(1.4f, cap = StrokeCap.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 3f))))
            drawPath(vineLeaves(rect, band / 2, berries = false), CosmeticPalette.leaf)
            drawPath(vineLeaves(rect, band / 2, berries = true), p.accent)
        }
        CardFrameLook.AURORA -> {
            val c = rect.center
            clipPath(outline(0f)) {
                rotate(CosmeticMotion.auroraTurn(time).toFloat(), c) {
                    val reach = hypot(rect.width, rect.height)
                    drawRect(Brush.sweepGradient(CosmeticPalette.aurora, c), Offset(c.x - reach, c.y - reach), Size(reach * 2, reach * 2))
                }
            }
        }
    }
    drawPath(outline(0.75f), p.ink.copy(alpha = 0.55f), style = Stroke(1.5f))
}

// MARK: - Card back

/** A bought card back's pattern, filling the area (the card back clips it to the card; iPhone `CardBackArt`). */
fun DrawScope.drawCardBack(look: CardBackLook, p: SkinPalette) = inDp { rect ->
    when (look) {
        CardBackLook.PLAID -> {
            drawRect(p.card, rect.topLeft, rect.size)
            drawPath(plaidBands(rect, false, 44f, 16f, 0f), p.accent.copy(alpha = 0.22f))
            drawPath(plaidBands(rect, true, 44f, 16f, 0f), p.extra(0, p.sub).copy(alpha = 0.2f))
            drawPath(plaidBands(rect, false, 44f, 1.5f, 29f), p.ink.copy(alpha = 0.18f))
            drawPath(plaidBands(rect, true, 44f, 1.5f, 29f), p.ink.copy(alpha = 0.18f))
        }
        CardBackLook.STARRY -> {
            drawRect(CosmeticPalette.night, rect.topLeft, rect.size)
            drawPath(starField(rect, 7uL, 70, false, 0.6f, 1.6f), Color.White.copy(alpha = 0.75f))
            drawPath(starField(rect, 11uL, 12, true, 3f, 6.5f), p.accent)
        }
        CardBackLook.RINGS -> {
            drawRect(p.card, rect.topLeft, rect.size)
            drawPath(rings(rect, 18f, 0f), p.accent.copy(alpha = 0.32f), style = Stroke(5f))
            drawPath(rings(rect, 18f, 9f), p.ink.copy(alpha = 0.1f), style = Stroke(1.5f))
        }
        CardBackLook.SUNBURST -> {
            drawRect(p.card, rect.topLeft, rect.size)
            drawRect(p.extra(0, p.accent).copy(alpha = 0.18f), rect.topLeft, rect.size)
            drawPath(sunburst(rect, 24), p.accent.copy(alpha = 0.3f))
        }
    }
}

// MARK: - Lobby decoration

/** The lobby stage's drawing zone, in dp (iPhone `LobbyStage` 340 × height). */
const val decorWidth = 340f

/**
 * A bought lobby decoration, behind the pedestal and the mascot (the stage draws it first), kept faint and inside the
 * band between the lobby's side columns (iPhone `LobbyDecoration`). Drawn into a [decorWidth] × [height] dp area.
 */
fun DrawScope.drawLobbyDecoration(look: LobbyDecorLook, p: SkinPalette, height: Float, time: Double, still: Boolean) = inDp { _ ->
    val zone = Rect(0f, 0f, decorWidth, height)
    val c = zone.center
    when (look) {
        LobbyDecorLook.BUNTING -> {
            val frame = Rect(Offset(c.x - 117f, c.y - 20f - 128f), Size(234f, 40f))
            val colors = listOf(p.accent, p.extra(0, p.up), p.extra(1, p.sub))
            rotate(CosmeticMotion.sway(time, still).toFloat(), Offset(frame.center.x, frame.top)) {
                drawPath(buntingString(frame, 12f), p.sub.copy(alpha = 0.6f), style = Stroke(1.2f))
                for (k in 0 until 3) drawPath(buntingFlags(frame, 9, k, 3, 12f), colors[k].copy(alpha = 0.8f))
            }
        }
        LobbyDecorLook.MEADOW -> {
            val anchor = Offset(zone.width * 0.5f, zone.height * 0.8f)
            scale(1f, CosmeticMotion.breeze(time, still).toFloat(), anchor) {
                drawPath(meadowGrass(zone), CosmeticPalette.leaf.copy(alpha = 0.75f))
                drawPath(meadowFlowers(zone, MeadowPart.STEMS), CosmeticPalette.stem.copy(alpha = 0.85f), style = Stroke(1.5f))
                drawPath(meadowFlowers(zone, MeadowPart.PETALS), p.accent.copy(alpha = 0.85f))
                drawPath(meadowFlowers(zone, MeadowPart.CENTRES), Color.White.copy(alpha = 0.9f))
            }
        }
        LobbyDecorLook.RAINBOW -> {
            val alpha = CosmeticMotion.rainbowGlow(time, still).toFloat()
            val centre = Offset(c.x, c.y + 100f)
            CosmeticPalette.rainbow.forEachIndexed { index, color ->
                val radius = 128f - index * 9f
                drawArc(color, 180f, 180f, false, Offset(centre.x - radius, centre.y - radius), Size(radius * 2, radius * 2),
                    alpha = alpha, style = Stroke(9f, cap = StrokeCap.Butt))
            }
        }
        LobbyDecorLook.METEORS -> {
            for (index in CosmeticMotion.meteorStarts.indices) {
                val meteor = CosmeticMotion.meteor(index, time, still)
                if (meteor.opacity <= 0) continue
                val at = Offset(c.x + meteor.x, c.y + meteor.y)
                val a = meteor.opacity.toFloat()
                rotate(CosmeticMotion.meteorAngle.toFloat(), at) {
                    translate(at.x - 22f, at.y - 1.25f) {
                        drawRoundRect(Brush.horizontalGradient(listOf(Color.White.copy(alpha = 0f), Color.White.copy(alpha = 0.9f * a)), 0f, 44f),
                            Offset.Zero, Size(44f, 2.5f), CornerRadius(1.25f, 1.25f))
                        drawCircle(p.accent.copy(alpha = p.accent.alpha * a), 2f, Offset(42f, 1.25f))
                    }
                }
            }
        }
    }
}

// MARK: - Shapes (iPhone CosmeticRendering.swift's shapes, in dp)

/** An almond leaf at [point] pointing along [angle] (radians). */
internal fun leaf(point: Offset, angle: Double, length: Float = 9f, width: Float = 3.5f): Path {
    val cosA = cos(angle).toFloat(); val sinA = sin(angle).toFloat()
    fun t(x: Float, y: Float) = Offset(point.x + x * cosA - y * sinA, point.y + x * sinA + y * cosA)
    return Path().apply {
        val o = t(0f, 0f); moveTo(o.x, o.y)
        val c1 = t(length / 2, -width); val e = t(length, 0f); quadraticTo(c1.x, c1.y, e.x, e.y)
        val c2 = t(length / 2, width); quadraticTo(c2.x, c2.y, o.x, o.y)
        close()
    }
}

/** A four-pointed sparkle filling [rect]. */
internal fun sparkle(rect: Rect): Path = Path().apply {
    val c = rect.center; val r = min(rect.width, rect.height) / 2; val pinch = r * 0.22f
    for (i in 0 until 8) {
        val angle = i * PI / 4 - PI / 2
        val radius = if (i % 2 == 0) r else pinch
        val x = c.x + radius * cos(angle).toFloat(); val y = c.y + radius * sin(angle).toFloat()
        if (i == 0) moveTo(x, y) else lineTo(x, y)
    }
    close()
}

/** The point [t] (0…1) along a string hung across the top of [rect], sagging [sag] in the middle. */
internal fun sagPoint(rect: Rect, t: Float, sag: Float) = Offset(rect.left + rect.width * t, rect.top + 2f + 4f * t * (1f - t) * sag)

internal fun stripes(rect: Rect, spacing: Float, width: Float): Path = Path().apply {
    if (spacing <= 0) return@apply
    val rise = rect.height
    var x = rect.left - rise
    while (x < rect.right) {
        moveTo(x, rect.bottom); lineTo(x + rise, rect.top); lineTo(x + rise + width, rect.top); lineTo(x + width, rect.bottom); close()
        x += spacing
    }
}

internal fun checker(rect: Rect, cell: Float, border: Float): Path = Path().apply {
    if (cell <= 0 || rect.width <= 0 || rect.height <= 0) return@apply
    val columns = kotlin.math.ceil(rect.width / cell).toInt(); val rows = kotlin.math.ceil(rect.height / cell).toInt()
    val depth = kotlin.math.ceil(border / cell).toInt() + 1
    for (row in 0 until rows) {
        val edgeRow = row < depth || row >= rows - depth
        for (column in 0 until columns) {
            if ((row + column) % 2 != 0) continue
            if (!(edgeRow || column < depth || column >= columns - depth)) continue
            addRect(Rect(Offset(rect.left + column * cell, rect.top + row * cell), Size(cell, cell)))
        }
    }
}

internal fun vineLeaves(rect: Rect, inset: Float, berries: Boolean): Path = Path().apply {
    val r = Rect(rect.left + inset, rect.top + inset, rect.right - inset, rect.bottom - inset)
    if (r.width <= 0 || r.height <= 0) return@apply
    listOf(0.22f, 0.5f, 0.78f).forEachIndexed { i, f ->
        val tilt = if (i % 2 == 0) 0.45 else -0.45
        val across = r.width * f; val down = r.height * f
        val quarter = PI / 2
        listOf(
            Offset(r.left + across, r.top) to tilt,
            Offset(r.right, r.top + down) to quarter + tilt,
            Offset(r.right - across, r.bottom) to PI + tilt,
            Offset(r.left, r.bottom - down) to -quarter + tilt,
        ).forEach { (point, angle) ->
            if (berries) addOval(Rect(point.x - 1.8f, point.y - 1.8f, point.x + 1.8f, point.y + 1.8f)) else addPath(leaf(point, angle))
        }
    }
}

internal fun plaidBands(rect: Rect, vertical: Boolean, spacing: Float, width: Float, phase: Float): Path = Path().apply {
    if (spacing <= 0) return@apply
    val length = if (vertical) rect.width else rect.height
    var at = phase
    while (at < length) {
        addRect(if (vertical) Rect(Offset(rect.left + at, rect.top), Size(width, rect.height)) else Rect(Offset(rect.left, rect.top + at), Size(rect.width, width)))
        at += spacing
    }
}

internal fun starField(rect: Rect, seed: ULong, count: Int, sparkles: Boolean, small: Float, large: Float): Path = Path().apply {
    val random = SeededRandom(seed)
    repeat(max(0, count)) {
        // Each draw is 0…1; the order (x, y, radius) keeps the seeded sky the same.
        val u = (random.signed() + 1f) / 2f; val v = (random.signed() + 1f) / 2f; val w = (random.signed() + 1f) / 2f
        val x = rect.left + u * rect.width; val y = rect.top + v * rect.height
        val radius = small + w * (large - small)
        val box = Rect(x - radius, y - radius, x + radius, y + radius)
        if (sparkles) addPath(sparkle(box)) else addOval(box)
    }
}

internal fun rings(rect: Rect, spacing: Float, offset: Float): Path = Path().apply {
    if (spacing <= 0) return@apply
    val reach = hypot(rect.width, rect.height) / 2
    var radius = spacing + offset
    while (radius < reach) {
        addOval(Rect(rect.center.x - radius, rect.center.y - radius, rect.center.x + radius, rect.center.y + radius))
        radius += spacing
    }
}

internal fun sunburst(rect: Rect, count: Int): Path = Path().apply {
    if (count <= 0) return@apply
    val c = rect.center; val reach = max(rect.width, rect.height)
    val half = PI / count / 2
    for (i in 0 until count) {
        val angle = i.toDouble() / count * 2 * PI
        moveTo(c.x, c.y)
        lineTo(c.x + reach * cos(angle - half).toFloat(), c.y + reach * sin(angle - half).toFloat())
        lineTo(c.x + reach * cos(angle + half).toFloat(), c.y + reach * sin(angle + half).toFloat())
        close()
    }
}

internal fun buntingString(rect: Rect, sag: Float): Path = Path().apply {
    val top = rect.top + 2f
    moveTo(rect.left, top)
    quadraticTo(rect.center.x, top + sag * 2f, rect.right, top)
}

internal fun buntingFlags(rect: Rect, count: Int, first: Int, every: Int, sag: Float): Path = Path().apply {
    if (count <= 0 || every <= 0 || first < 0) return@apply
    val width = rect.width / count
    var i = first
    while (i < count) {
        val t = (i + 0.5f) / count
        val top = sagPoint(rect, t, sag)
        val drop = max(0f, min(rect.bottom - top.y, width * 0.95f))
        moveTo(top.x - width * 0.36f, top.y); lineTo(top.x + width * 0.36f, top.y); lineTo(top.x, top.y + drop); close()
        i += every
    }
}

internal fun meadowGrass(rect: Rect): Path = Path().apply {
    val base = rect.center.y + 90f
    listOf(64f to 14f, 76f to 20f, 88f to 12f, 102f to 22f, 112f to 15f).forEach { (bx, h) ->
        for (side in listOf(-1f, 1f)) {
            val x = rect.center.x + bx * side
            val tipX = x + 2f * side; val tipY = base - h - 8f
            val bend = base - h / 2f
            moveTo(x - 3f, base)
            quadraticTo(x - 1f, bend, tipX, tipY)
            quadraticTo(x + 2f, bend, x + 3f, base)
            close()
        }
    }
}

internal enum class MeadowPart { STEMS, PETALS, CENTRES }

internal fun meadowFlowers(rect: Rect, part: MeadowPart): Path = Path().apply {
    val base = rect.center.y + 92f
    listOf(96f to 30f, 114f to 22f).forEach { (fx, h) ->
        for (side in listOf(-1f, 1f)) {
            val x = rect.center.x + fx * side; val top = base - h
            when (part) {
                MeadowPart.STEMS -> { moveTo(x, base); quadraticTo(x + 4f * side, (base + top) / 2f, x, top) }
                MeadowPart.PETALS -> for (k in 0 until 5) {
                    val angle = k / 5.0 * 2 * PI - PI / 2
                    val px = x + 4f * cos(angle).toFloat(); val py = top + 4f * sin(angle).toFloat()
                    addOval(Rect(px - 3f, py - 3f, px + 3f, py + 3f))
                }
                MeadowPart.CENTRES -> addOval(Rect(x - 2f, top - 2f, x + 2f, top + 2f))
            }
        }
    }
}
