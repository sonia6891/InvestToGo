package com.sonia.etftogo.ui.tools

import android.widget.Toast
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.sonia.etftogo.core.design.SkinStyle.ButtonKind
import com.sonia.etftogo.core.support.regionDecimalSeparator
import com.sonia.etftogo.core.support.typedInt
import com.sonia.etftogo.core.support.typedNumber
import com.sonia.etftogo.ui.design.LocalSkin
import com.sonia.etftogo.ui.design.SkinFont
import com.sonia.etftogo.ui.design.Spacing
import com.sonia.etftogo.ui.design.hexagonShape
import com.sonia.etftogo.ui.design.palette
import com.sonia.etftogo.ui.design.sketchBoxShape
import com.sonia.etftogo.ui.design.sketchStroke
import com.sonia.etftogo.ui.design.skinShape
import com.sonia.etftogo.ui.design.skinText
import com.sonia.etftogo.ui.design.stitchSeam

// Form pieces the tool screens share (iPhone App/Design/SkinControls.swift `SkinField`, `SkinToggleStyle`), kept in
// ui/tools so the design kit is left alone while other screens are ported beside these.

/**
 * A text box in the skin's frame (iPhone `SkinField`): the placeholder in the dim colour, the unit after it. The
 * testTag is [identifier], else the placeholder, as the iPhone's accessibility identifier is.
 */
@Composable
fun ToolField(
    placeholder: String,
    text: String,
    onChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    unit: String? = null,
    keyboard: KeyboardType = KeyboardType.Text,
    identifier: String? = null,
    characters: Boolean = false,
) {
    val skin = LocalSkin.current
    val p = skin.palette
    val pixel = skin.style.button == ButtonKind.PIXEL_BLOCK
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val chrome = when (skin.style.button) {
        ButtonKind.HEX -> Modifier.skinShape(hexagonShape(0.3f), fill = p.page, stroke = if (focused) p.accent else p.ink).padding(horizontal = 22.dp)
        ButtonKind.PIXEL_BLOCK -> Modifier.skinShape(RectangleShape, fill = p.extra(2, p.card), stroke = if (focused) p.accent else p.extra(1, p.accent))
            .padding(horizontal = 12.dp)
        ButtonKind.PAPER_STITCH -> Modifier.skinShape(RoundedCornerShape(10.dp), fill = p.page)
            .stitchSeam(if (focused) p.accent else p.extra(0, p.ink), 10.dp, 4.dp, 1.5.dp).padding(horizontal = 16.dp)
        ButtonKind.SKETCH_BOX -> Modifier.skinShape(sketchBoxShape(33uL, 1.8f), fill = p.page)
            .sketchStroke(p.ink, 33uL, if (focused) 2.6.dp else 2.dp, 1.8f).padding(horizontal = 14.dp)
    }
    val style = skinText(SkinFont.Body(if (pixel) 14f else 15f), p.ink)
    Row(modifier.then(chrome).defaultMinSize(minHeight = 44.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (pixel) Text(">", style = skinText(SkinFont.Body(14f), p.dim), modifier = Modifier.clearAndSetSemantics {})
        Box(Modifier.weight(1f, fill = false).defaultMinSize(minWidth = 48.dp), contentAlignment = Alignment.CenterStart) {
            if (text.isEmpty()) Text(placeholder, style = skinText(SkinFont.Body(if (pixel) 14f else 15f), p.dim), maxLines = 1,
                modifier = Modifier.clearAndSetSemantics {})
            BasicTextField(
                value = text, onValueChange = onChange, singleLine = true, textStyle = style, cursorBrush = SolidColor(p.accent),
                interactionSource = source,
                keyboardOptions = KeyboardOptions(keyboardType = keyboard, autoCorrectEnabled = false,
                    capitalization = if (characters) KeyboardCapitalization.Characters else KeyboardCapitalization.None),
                modifier = Modifier.fillMaxWidth().semantics { contentDescription = placeholder }.testTag(identifier ?: placeholder),
            )
        }
        if (!unit.isNullOrEmpty()) Text(unit, style = skinText(SkinFont.Body(12f), p.sub))
    }
}

/** A switch row (iPhone `Toggle(...).toggleStyle(.skin)`): the title, the switch in the skin's accent. */
@Composable
fun ToolToggle(title: String, on: Boolean, onChange: (Boolean) -> Unit, modifier: Modifier = Modifier, tag: String? = null) {
    val p = LocalSkin.current.palette
    Row(modifier.fillMaxWidth().defaultMinSize(minHeight = 44.dp).clickable { onChange(!on) }, verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = skinText(SkinFont.Body(15f), p.ink), modifier = Modifier.weight(1f))
        Switch(on, onChange, modifier = Modifier.testTag(tag ?: title).semantics { contentDescription = title },
            colors = SwitchDefaults.colors(checkedTrackColor = p.accent, checkedThumbColor = p.page))
    }
}

/** A collapsible title row (iPhone 「進階：配息假設」 with its chevron). */
@Composable
fun ToolDisclosure(title: String, open: Boolean, onToggle: () -> Unit, modifier: Modifier = Modifier) {
    val p = LocalSkin.current.palette
    Row(modifier.fillMaxWidth().defaultMinSize(minHeight = Spacing.touch).clickable(onClick = onToggle)
        .semantics { contentDescription = "$title，${if (open) "展開" else "收合"}" },
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title, style = skinText(SkinFont.Title(14f), p.ink))
        Text(if (open) "︿" else "﹀", style = skinText(SkinFont.Title(12f), p.sub))
    }
}

/**
 * A plain line chart without axes (the iPhone's Swift Charts area + line in the result cards): [series] are drawn on one
 * scale, the first filled under it in the accent colour, the rest dashed in [dashedColor].
 */
@Composable
fun ToolLineChart(series: List<List<Double>>, modifier: Modifier = Modifier, height: Dp = 100.dp, description: String,
                  dashedColor: Color? = null) {
    val p = LocalSkin.current.palette
    val accent = p.accent
    val dashed = dashedColor ?: p.sub
    Canvas(modifier.fillMaxWidth().height(height).semantics { contentDescription = description }) {
        val all = series.flatten().filter { it.isFinite() }
        if (all.isEmpty()) return@Canvas
        val low = minOf(0.0, all.min())
        val high = maxOf(all.max(), low + 1)
        fun y(v: Double) = (size.height - ((v - low) / (high - low) * size.height)).toFloat()
        series.forEachIndexed { index, values ->
            if (values.size < 2) return@forEachIndexed
            val step = size.width / (values.size - 1)
            val line = Path()
            values.forEachIndexed { i, v -> if (i == 0) line.moveTo(0f, y(v)) else line.lineTo(i * step, y(v)) }
            if (index == 0) {
                val area = Path().apply { addPath(line); lineTo(size.width, size.height); lineTo(0f, size.height); close() }
                drawPath(area, accent.copy(alpha = 0.18f))
                drawPath(line, accent, style = Stroke(2.dp.toPx()))
            } else {
                drawPath(line, dashed, style = Stroke(1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx()), 0f)))
            }
        }
    }
}

/** A short notice at the foot of the screen (iPhone `store.message`, shown as a banner there). */
@Composable
fun rememberToolMessage(): (String) -> Unit {
    val context = LocalContext.current
    return remember(context) { { text: String -> Toast.makeText(context, text, Toast.LENGTH_SHORT).show() } }
}

/** Numbers as typed, read with the phone region's decimal separator, grouping allowed (iPhone `typedNumber`, `typedWhole`). */
object ToolNumbers {
    fun parse(text: String, decimalSeparator: Char = regionDecimalSeparator()): Double? = typedNumber(text, decimalSeparator)
    fun whole(text: String, decimalSeparator: Char = regionDecimalSeparator()): Int? = typedInt(text, decimalSeparator)
    /** A saved amount as whole digits; out of range shows as 0 (iPhone `GoalView.whole`). */
    fun wholeText(value: Double): String = if (value.isFinite() && kotlin.math.abs(value) < 1e15) value.toLong().toString() else "0"
}

/** Width for a field in a [com.sonia.etftogo.ui.design.SkinFormRow] (iPhone `.frame(maxWidth: 180)`). */
val FieldWidth: Modifier = Modifier.width(180.dp)
