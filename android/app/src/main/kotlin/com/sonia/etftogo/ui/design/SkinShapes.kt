package com.sonia.etftogo.ui.design

import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.sonia.etftogo.core.design.SkinStyle
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin

// The outlines the skin components are drawn with (iPhone App/Design/SkinShapes.swift): black-gold's hexagon, pixel's
// stepped frame, the sketch skin's wobbly box, circle and line. Stitch uses rounded rectangles with a dashed seam.

/** A deterministic random sequence (SplitMix64, as iPhone `SeededRandom`), so a hand-drawn outline is the same every draw. */
class SeededRandom(seed: ULong) {
    private var state: ULong = seed + 0x9E3779B97F4A7C15uL
    fun next(): ULong {
        state += 0x9E3779B97F4A7C15uL
        var z = state
        z = (z xor (z shr 30)) * 0xBF58476D1CE4E5B9uL
        z = (z xor (z shr 27)) * 0x94D049BB133111EBuL
        return z xor (z shr 31)
    }
    /** A value in -1…1. */
    fun signed(): Float = ((next() shr 11).toDouble() / (1uL shl 53).toDouble() * 2 - 1).toFloat()
}

/** A stable seed from text (iPhone `SkinSeed.of`, FNV-1a over UTF-8), so the same label is drawn the same way. */
object SkinSeed {
    fun of(text: String): ULong {
        var hash = 0xcbf29ce484222325uL
        for (byte in text.encodeToByteArray()) hash = (hash xor byte.toUByte().toULong()) * 0x100000001b3uL
        return hash
    }
}

private fun pathShape(build: Path.(Size, Density) -> Unit) = object : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline =
        Outline.Generic(Path().apply { build(size, density) })
}

/** The elongated hexagon: flat top and bottom, pointed ends cut in by [cut] × the height (0.28 buttons, 0.5 tags). */
fun hexagonShape(cut: Float = 0.28f): Shape = pathShape { s, _ ->
    val c = min(s.height * cut, s.width / 2)
    moveTo(c, 0f); lineTo(s.width - c, 0f); lineTo(s.width, s.height / 2); lineTo(s.width - c, s.height)
    lineTo(c, s.height); lineTo(0f, s.height / 2); close()
}

/** The regular hexagon of black-gold's lobby button (pointy left and right). */
val RegularHexagonShape: Shape = pathShape { s, _ ->
    val q = s.width * 0.25f
    moveTo(q, s.height * 0.02f); lineTo(s.width - q, s.height * 0.02f); lineTo(s.width, s.height / 2)
    lineTo(s.width - q, s.height * 0.98f); lineTo(q, s.height * 0.98f); lineTo(0f, s.height / 2); close()
}

/** A square with stair-stepped corners, the pixel skin's stage frame. */
fun steppedFrameShape(stepDp: Float = 12f): Shape = pathShape { r, d ->
    val s = min(stepDp * d.density, min(r.width / 3, r.height / 3))
    val (x1, y1) = r.width to r.height
    moveTo(s, 0f); lineTo(x1 - s, 0f); lineTo(x1 - s, s); lineTo(x1, s); lineTo(x1, y1 - s); lineTo(x1 - s, y1 - s)
    lineTo(x1 - s, y1); lineTo(s, y1); lineTo(s, y1 - s); lineTo(0f, y1 - s); lineTo(0f, s); lineTo(s, s); close()
}

/** A hand-drawn box: jittered corners and bowed sides from a fixed seed; [overshoot] adds the pen's run for strokes. */
fun sketchBoxPath(size: Size, density: Float, seed: ULong, wobbleDp: Float = 2.2f, overshoot: Boolean = true): Path {
    val wobble = wobbleDp * density
    val inset = wobble / 2
    val l = inset; val t = inset; val r = size.width - inset; val b = size.height - inset
    val p = Path()
    if (r <= l || b <= t) return p
    val rng = SeededRandom(seed)
    val w = min(wobble, (b - t) / 6)
    fun jitter(o: Offset) = Offset(o.x + rng.signed() * w, o.y + rng.signed() * w)
    val corners = listOf(Offset(l, t), Offset(r, t), Offset(r, b), Offset(l, b)).map(::jitter)
    p.moveTo(corners[0].x, corners[0].y)
    for (i in 0 until 4) {
        val a = corners[i]; val c = corners[(i + 1) % 4]
        val mid = jitter(Offset((a.x + c.x) / 2, (a.y + c.y) / 2))
        p.quadraticTo(mid.x, mid.y, c.x, c.y)
    }
    if (!overshoot) { p.close(); return p }
    val start = corners[0]; val next = corners[1]
    val length = maxOf(1f, hypot(next.x - start.x, next.y - start.y))
    val run = min(10 * density, length * 0.12f)
    p.lineTo(start.x + (next.x - start.x) / length * run, start.y + (next.y - start.y) / length * run + rng.signed() * w)
    return p
}

/** The sketch box as a fill/clip shape (closed, no overshoot). */
fun sketchBoxShape(seed: ULong = 1uL, wobbleDp: Float = 2.2f): Shape = pathShape { s, d ->
    addPath(sketchBoxPath(s, d.density, seed, wobbleDp, overshoot = false))
}

/** A hand-drawn circle: an uneven loop that overshoots its start, from a fixed seed. */
fun sketchCirclePath(size: Size, seed: ULong): Path {
    val p = Path()
    if (size.width <= 0 || size.height <= 0) return p
    val rng = SeededRandom(seed)
    val start = rng.signed() * PI.toFloat(); val phase1 = rng.signed() * PI.toFloat(); val phase2 = rng.signed() * PI.toFloat()
    val sweep = 2 * PI.toFloat() + 0.45f
    val steps = 56
    for (i in 0..steps) {
        val f = i.toFloat() / steps
        val t = start + sweep * f
        val k = 1 + 0.035f * sin(2 * t + phase1) + 0.02f * sin(3 * t + phase2) - 0.06f * f
        val x = size.width / 2 + cos(t) * size.width / 2 * k
        val y = size.height / 2 + sin(t) * size.height / 2 * k
        if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
    }
    return p
}

fun sketchCircleShape(seed: ULong = 1uL): Shape = pathShape { s, _ -> addPath(sketchCirclePath(s, seed)); close() }

/** A hand-drawn horizontal stroke across the middle (dividers, underlines). */
fun sketchLinePath(size: Size, density: Float, seed: ULong, wobbleDp: Float = 1.5f): Path {
    val p = Path()
    if (size.width <= 0) return p
    val rng = SeededRandom(seed)
    val w = min(wobbleDp * density, maxOf(size.height / 2, 0.5f))
    val mid = size.height / 2
    val startY = mid + rng.signed() * w
    val endY = mid + rng.signed() * w
    val bow1 = rng.signed() * w * 1.5f
    val bow2 = rng.signed() * w * 1.5f
    p.moveTo(0f, startY)
    p.cubicTo(size.width / 3, mid + bow1, size.width * 2 / 3, mid + bow2, size.width, endY)
    return p
}

/** The check mark of the solid check circles, in a 24×24 design box scaled to [size]. */
fun tickPath(size: Size): Path = Path().apply {
    fun x(v: Float) = v / 24 * size.width
    fun y(v: Float) = v / 24 * size.height
    moveTo(x(5f), y(12.5f)); lineTo(x(10f), y(17f)); lineTo(x(19f), y(7f))
}

/** The outline of this skin's cards and slots (iPhone `skin.cardShape`): rounded, square or the wobbly box. */
fun AppSkin.cardShape(cornerRadiusDp: Float = 12f, seed: ULong = 1uL): Shape = when (style.button) {
    SkinStyle.ButtonKind.HEX, SkinStyle.ButtonKind.PAPER_STITCH -> RoundedCornerShape(cornerRadiusDp.dp)
    SkinStyle.ButtonKind.PIXEL_BLOCK -> RectangleShape
    SkinStyle.ButtonKind.SKETCH_BOX -> sketchBoxShape(seed, 1.6f)
}

/** Circle, re-exported so screens import shapes from one place. */
val SkinCircle: Shape = CircleShape
