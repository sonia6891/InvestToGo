package com.sonia.etftogo.ui.pocket

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import com.sonia.etftogo.core.design.SkinStyle.ButtonKind
import com.sonia.etftogo.core.support.decimal
import com.sonia.etftogo.core.support.money
import com.sonia.etftogo.core.support.priceText
import com.sonia.etftogo.core.support.shown
import com.sonia.etftogo.data.market.TrendLineMath
import com.sonia.etftogo.data.market.ValuePoint
import com.sonia.etftogo.ui.design.AppSkin
import com.sonia.etftogo.ui.design.FixedColors
import com.sonia.etftogo.ui.design.LocalSkin
import com.sonia.etftogo.ui.design.SkinFont
import com.sonia.etftogo.ui.design.palette
import com.sonia.etftogo.ui.design.skinText
import kotlin.math.roundToInt

/** A slice's colour: the chart series in turn (iPhone `Palette.series`). */
internal fun seriesColor(index: Int): Color = FixedColors.series[index % FixedColors.series.size]

/** 資產配置's type colours (iPhone `Palette.theme`). */
internal fun themeColor(label: String): Color = when (label) {
    "市值型" -> FixedColors.blue
    "高股息" -> FixedColors.purple
    "產業主題" -> FixedColors.teal
    else -> FixedColors.orange
}

/**
 * One colour per holding in 怪獸's allocation bar (iPhone `Skin.allocationColors`): the accent, ink, two flat accents,
 * then the secondary and hint colours. Never up or down, which mean gains and losses.
 */
internal val AppSkin.allocationColors: List<Color>
    get() = palette.let { p -> listOf(p.accent, p.ink) + p.extra.take(2) + listOf(p.sub, p.dim) }

/** The allocation bar (iPhone `AllocationBar`): a segment per holding as wide as its share, 3dp apart; not read aloud. */
@Composable
internal fun AllocationBar(parts: List<Pair<Double, Color>>, modifier: Modifier = Modifier) {
    val pixel = LocalSkin.current.style.button == ButtonKind.PIXEL_BLOCK
    Canvas(modifier.fillMaxWidth().height(10.dp).clip(RoundedCornerShape(if (pixel) 0.dp else 5.dp)).clearAndSetSemantics {}) {
        val gap = 3.dp.toPx()
        val sum = parts.sumOf { it.first }
        val room = maxOf(size.width - gap * maxOf(parts.size - 1, 0), 0f)
        var x = 0f
        for ((share, color) in parts) {
            val w = if (sum > 0) (room * share / sum).toFloat() else 0f
            drawRect(color, Offset(x, 0f), Size(w, size.height))
            x += w + gap
        }
    }
}

/** A donut with a centre title and value, and a legend with each share and amount (iPhone `DonutChart`). */
@Composable
internal fun DonutChart(slices: List<Slice>, center: Pair<String, String>?, hidden: Boolean, color: (Slice) -> Color = { seriesColor(it.index) }) {
    val p = LocalSkin.current.palette
    val total = maxOf(slices.sumOf { it.amount }, 0.000001)
    Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(118.dp), contentAlignment = Alignment.Center) {
            Canvas(Modifier.size(118.dp).clearAndSetSemantics {}) {
                val thickness = size.minDimension / 2 * 0.32f
                val inset = thickness / 2
                var start = -90f
                for (slice in slices) {
                    val sweep = (slice.amount / total * 360).toFloat()
                    val gapAngle = if (slices.size > 1) 1.5f else 0f
                    drawArc(color(slice), start + gapAngle / 2, maxOf(sweep - gapAngle, 0.5f), useCenter = false,
                        topLeft = Offset(inset, inset), size = Size(size.width - thickness, size.height - thickness), style = Stroke(thickness))
                    start += sweep
                }
            }
            if (center != null) {
                Column(Modifier.width(74.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Text(center.first, style = skinText(SkinFont.Body(11f), p.sub))
                    Text(center.second, style = skinText(SkinFont.Mono(14f), p.ink), maxLines = 1, textAlign = TextAlign.Center)
                }
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            slices.forEach { slice ->
                val share = "${decimal(slice.amount / total * 100)}%"
                Row(Modifier.semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Box(Modifier.size(9.dp).background(color(slice), CircleShape))
                    Text(slice.label, style = skinText(SkinFont.Body(14f), p.ink), maxLines = 1, modifier = Modifier.weight(1f))
                    Text(share, style = skinText(SkinFont.Mono(11f), p.sub))
                    Text(shown(money(slice.amount), hidden), style = skinText(SkinFont.Mono(13f), p.ink))
                }
            }
        }
    }
}

/** A label, a bar as long as its share and the percentage (iPhone `BarList`). */
@Composable
internal fun BarList(slices: List<Slice>, color: (Slice) -> Color = { seriesColor(it.index) }) {
    val p = LocalSkin.current.palette
    val total = maxOf(slices.sumOf { it.amount }, 0.000001)
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        slices.forEach { slice ->
            val share = slice.amount / total
            Row(Modifier.semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(slice.label, style = skinText(SkinFont.Title(12f), p.ink), maxLines = 1, modifier = Modifier.width(76.dp))
                Layout(content = {
                    Box(Modifier.background(FixedColors.blue.copy(alpha = 0.1f), CircleShape))
                    Box(Modifier.background(color(slice), CircleShape))
                }, modifier = Modifier.weight(1f).height(7.dp)) { m, c ->
                    val w = c.maxWidth
                    val h = c.maxHeight
                    val back = m[0].measure(Constraints.fixed(w, h))
                    val front = m[1].measure(Constraints.fixed((w * share).roundToInt().coerceIn(0, w), h))
                    layout(w, h) { back.place(0, 0); front.place(0, 0) }
                }
                Text("${decimal(share * 100)}%", style = skinText(SkinFont.Title(12f), p.ink), textAlign = TextAlign.End, modifier = Modifier.width(52.dp))
            }
        }
    }
}

/**
 * A value line with a soft fill, the low and high marked on the left and the first and last day under it (iPhone
 * `ValueChart(showAxes: true)`).
 */
@Composable
internal fun ValueChart(points: List<ValuePoint>, tint: Color, modifier: Modifier = Modifier) {
    val p = LocalSkin.current.palette
    val measurer = rememberTextMeasurer()
    val axis = skinText(SkinFont.Mono(10f), p.sub)
    val summary = points.firstOrNull()?.let { first -> points.last().let { "從 ${money(first.value)} 到 ${money(it.value)}" } } ?: ""
    Canvas(modifier.fillMaxWidth().height(160.dp).semantics { contentDescription = "資產歷史走勢，$summary" }) {
        if (points.size < 2) return@Canvas
        val (low, high) = TrendLineMath.bounds(points.map { it.value })
        val labelHigh = measurer.measure(compact(high), axis)
        val labelLow = measurer.measure(compact(low), axis)
        val left = maxOf(labelHigh.size.width, labelLow.size.width) + 6.dp.toPx()
        val bottom = labelLow.size.height + 4.dp.toPx()
        val w = size.width - left
        val h = size.height - bottom
        val first = points.first().date.toEpochDay().toFloat()
        val span = maxOf(points.last().date.toEpochDay() - first, 1f)
        fun x(pt: ValuePoint) = left + (pt.date.toEpochDay() - first) / span * w
        fun y(v: Double) = (h - (v - low) / (high - low) * h).toFloat()
        val line = Path().apply { points.forEachIndexed { i, pt -> if (i == 0) moveTo(x(pt), y(pt.value)) else lineTo(x(pt), y(pt.value)) } }
        val area = Path().apply { addPath(line); lineTo(x(points.last()), h); lineTo(x(points.first()), h); close() }
        drawPath(area, Brush.verticalGradient(listOf(tint.copy(alpha = 0.26f), tint.copy(alpha = 0.02f)), 0f, h))
        drawPath(line, tint, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round))
        drawText(labelHigh, topLeft = Offset(0f, 0f))
        drawText(labelLow, topLeft = Offset(0f, h - labelLow.size.height))
        val start = measurer.measure(points.first().date.toString().replace("-", "/"), axis)
        val end = measurer.measure(points.last().date.toString().replace("-", "/"), axis)
        drawText(start, topLeft = Offset(left, size.height - start.size.height))
        drawText(end, topLeft = Offset(size.width - end.size.width, size.height - end.size.height))
        gridLine(left, 0f, size.width, p.line)
        gridLine(left, h, size.width, p.line)
    }
}

private fun DrawScope.gridLine(from: Float, y: Float, to: Float, color: Color) = drawLine(color, Offset(from, y), Offset(to, y), 1f)

/** An axis figure: 萬 above ten thousand, else the value. */
private fun compact(value: Double): String = if (Math.abs(value) >= 10_000) "${decimal(Math.round(value / 1000) / 10.0)}萬" else priceText(value)
