package com.sonia.etftogo.ui.market

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.sonia.etftogo.core.design.SkinStyle.ChartKind
import com.sonia.etftogo.core.models.Quote
import com.sonia.etftogo.core.support.priceText
import com.sonia.etftogo.data.market.ChangeText
import com.sonia.etftogo.data.market.OfflineText
import com.sonia.etftogo.data.market.TrendLineMath
import com.sonia.etftogo.data.market.ValuePoint
import com.sonia.etftogo.data.market.changeAmount
import com.sonia.etftogo.ui.design.LocalSkin
import com.sonia.etftogo.ui.design.SkinButton
import com.sonia.etftogo.ui.design.SkinCard
import com.sonia.etftogo.ui.design.SkinFont
import com.sonia.etftogo.ui.design.SkinPalette
import com.sonia.etftogo.ui.design.palette
import com.sonia.etftogo.ui.design.skinText

fun SkinPalette.tone(t: ChangeText.Tone): Color = when (t) {
    ChangeText.Tone.UP -> up
    ChangeText.Tone.DOWN -> down
    ChangeText.Tone.FLAT -> sub
}

/** A quote's move (iPhone `SkinChange(quote:)`): "▲ 0.75%", with [withAmount] "▲ 1.25 (+0.75%)"; 試撮中 for a trial match. */
@Composable
fun SkinChange(quote: Quote?, modifier: Modifier = Modifier, size: Float = 11f, withAmount: Boolean = false) {
    val usable = quote?.takeIf { it.trial != true }
    SkinChangeText(usable?.changePercent, if (withAmount) usable?.changeAmount else null, if (quote?.trial == true) "試撮中" else "—", modifier, size)
}

/** A percentage move (iPhone `SkinChange(percent:)`). */
@Composable
fun SkinChange(percent: Double?, modifier: Modifier = Modifier, size: Float = 11f) = SkinChangeText(percent, null, "—", modifier, size)

@Composable
private fun SkinChangeText(percent: Double?, amount: Double?, placeholder: String, modifier: Modifier, size: Float) {
    val p = LocalSkin.current.palette
    if (percent != null && percent.isFinite()) {
        val text = ChangeText.text(percent, amount)
        Text(text, style = skinText(SkinFont.Mono(size), p.tone(ChangeText.tone(percent))), maxLines = 1,
            modifier = modifier.clearAndSetSemantics { contentDescription = ChangeText.spoken(percent, amount) })
    } else {
        Text(placeholder, style = skinText(SkinFont.Mono(size), p.sub), modifier = modifier)
    }
}

/**
 * The price line in the skin's chart style (iPhone `SkinTrendLine`): smooth gold (black-gold), stepped (pixel, thinned
 * to 32 points), plain (stitch), pencil (sketch). No axes; the caller labels the range and the data date.
 */
@Composable
fun SkinTrendLine(points: List<ValuePoint>, modifier: Modifier = Modifier, height: Dp = 150.dp) {
    val skin = LocalSkin.current
    val p = skin.palette
    val style = skin.style.chart
    val shown = if (style == ChartKind.STEPPED) TrendLineMath.thinned(points, 32) else points
    val (base, top) = TrendLineMath.bounds(shown.map { it.value })
    val color = if (style == ChartKind.PENCIL) p.ink else p.accent
    val fill = when (style) { ChartKind.SMOOTH -> 0.16f; ChartKind.STEPPED -> null; ChartKind.PLAIN -> 0.18f; ChartKind.PENCIL -> 0.1f }
    val summary = run {
        val first = points.firstOrNull(); val last = points.lastOrNull()
        if (first == null || last == null || first.value <= 0) "" else
            "從 ${priceText(first.value)} 到 ${priceText(last.value)}，${ChangeText.spoken((last.value / first.value - 1) * 100, null)}"
    }
    Canvas(modifier.fillMaxWidth().height(height).semantics { contentDescription = "價格走勢"; stateDescription = summary }) {
        if (shown.size < 2) return@Canvas
        val span = (top - base).takeIf { it > 0 } ?: 1.0
        val xs = shown.indices.map { it * size.width / (shown.size - 1) }
        val ys = shown.map { (size.height - (it.value - base) / span * size.height).toFloat() }
        val line = Path().apply {
            moveTo(xs[0], ys[0])
            for (i in 1 until shown.size) when (style) {
                ChartKind.STEPPED -> { lineTo(xs[i], ys[i - 1]); lineTo(xs[i], ys[i]) }
                ChartKind.SMOOTH -> {
                    val mx = (xs[i - 1] + xs[i]) / 2
                    cubicTo(mx, ys[i - 1], mx, ys[i], xs[i], ys[i])
                }
                else -> lineTo(xs[i], ys[i])
            }
        }
        if (fill != null) {
            val area = Path().apply { addPath(line); lineTo(xs.last(), size.height); lineTo(xs[0], size.height); close() }
            drawPath(area, color.copy(alpha = fill))
        }
        val (width, cap, join) = when (style) {
            ChartKind.SMOOTH -> Triple(3.dp, StrokeCap.Round, StrokeJoin.Round)
            ChartKind.STEPPED -> Triple(4.dp, StrokeCap.Square, StrokeJoin.Miter)
            ChartKind.PLAIN -> Triple(2.5.dp, StrokeCap.Round, StrokeJoin.Round)
            ChartKind.PENCIL -> Triple(2.dp, StrokeCap.Round, StrokeJoin.Round)
        }
        drawPath(line, color, style = Stroke(width.toPx(), cap = cap, join = join))
    }
}

/** The thin strip at the top while offline (iPhone `OfflineBar`): 「離線中 · 顯示 11/12 09:00 的資料」. */
@Composable
fun OfflineBar(at: java.time.Instant?, modifier: Modifier = Modifier, timed: Boolean = true) {
    val p = LocalSkin.current.palette
    Text(
        OfflineText.bar(at, timed), style = skinText(SkinFont.Mono(11f), p.sub), textAlign = TextAlign.Center, maxLines = 2,
        modifier = modifier.fillMaxWidth().background(p.card).drawBehind {
            drawLine(p.line, Offset(0f, size.height - 0.5f), Offset(size.width, size.height - 0.5f), 1.dp.toPx())
        }.padding(horizontal = 16.dp, vertical = 5.dp).testTag("offline-bar"),
    )
}

/** A read that failed (iPhone `LoadFailed`): the message, when the last good data came, and 「再試一次」. */
@Composable
fun LoadFailed(message: String, retry: () -> Unit, lastUpdated: String?, modifier: Modifier = Modifier) {
    val p = LocalSkin.current.palette
    SkinCard(modifier.testTag("load-failed")) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(message, style = skinText(SkinFont.Body(14f), p.ink))
            if (lastUpdated != null) Text("上次成功取得：$lastUpdated", style = skinText(SkinFont.Mono(11f), p.sub), modifier = Modifier.testTag("load-failed-last"))
            SkinButton("再試一次", onClick = retry)
        }
    }
}
