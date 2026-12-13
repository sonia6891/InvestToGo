package com.sonia.etftogo.ui.design

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.sonia.etftogo.core.design.SkinArtName
import com.sonia.etftogo.core.design.SkinStyle.ButtonKind
import com.sonia.etftogo.core.design.SkinStyle.StageKind
import kotlin.math.roundToInt

// More of the skin kit (iPhone App/Design/SkinComponents.swift SkinSearchField/SkinStage, SkinControls.swift
// SkinSegmented/SkinBar/SkinFormRow/SkinSection, ToolsView.swift ToolPageHeader/ToolValueRow, LoadingFloat.swift),
// added with the 找 ETF / ETF 詳情 / 圖鑑 port.

/**
 * A search box in the skin's shape (iPhone `SkinSearchField`): a magnifier (">" on pixel) and the field. [testTag] goes
 * on the text field itself, as the iPhone identifier does.
 */
@Composable
fun SkinSearchField(text: String, onChange: (String) -> Unit, prompt: String, modifier: Modifier = Modifier, testTag: String? = null) {
    val skin = LocalSkin.current
    val p = skin.palette
    val pixel = skin.style.button == ButtonKind.PIXEL_BLOCK
    val seed = 21uL
    val chrome = when (skin.style.button) {
        ButtonKind.HEX -> Modifier.skinShape(hexagonShape(), fill = p.page, stroke = p.ink).padding(horizontal = 26.dp, vertical = 2.dp)
        ButtonKind.PIXEL_BLOCK -> Modifier.skinShape(RectangleShape, fill = p.extra(2, p.card), stroke = p.extra(1, p.accent), strokeWidth = 3.dp)
            .padding(horizontal = 16.dp, vertical = 2.dp)
        ButtonKind.PAPER_STITCH -> Modifier.skinShape(RoundedCornerShape(10.dp), fill = p.card, shadow = PaperShadow, shadowOffset = Offset(2f, 3f))
            .stitchSeam(p.extra(0, p.ink), 10.dp, 6.dp, 2.dp).padding(horizontal = 18.dp, vertical = 4.dp)
        ButtonKind.SKETCH_BOX -> Modifier.skinShape(sketchBoxShape(seed, 2f), fill = p.card).sketchStroke(p.ink, seed, 2.dp, 2f)
            .padding(horizontal = 18.dp, vertical = 2.dp)
    }
    val style = skinText(SkinFont.Body(if (pixel) 14f else 13f), p.ink)
    Row(modifier.fillMaxWidth().then(chrome).defaultMinSize(minHeight = Spacing.touch), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(if (pixel) ">" else "⌕", style = skinText(SkinFont.Body(if (pixel) 14f else 16f), p.dim), modifier = Modifier.clearAndSetSemantics {})
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (text.isEmpty()) Text(prompt, style = skinText(SkinFont.Body(if (pixel) 14f else 13f), p.dim), maxLines = 1,
                modifier = Modifier.clearAndSetSemantics {})
            BasicTextField(
                value = text, onValueChange = onChange, singleLine = true, textStyle = style, cursorBrush = SolidColor(p.accent),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false, imeAction = ImeAction.Search),
                modifier = Modifier.fillMaxWidth().semantics { contentDescription = prompt }.let { if (testTag != null) it.testTag(testTag) else it },
            )
        }
    }
}

/**
 * A row of choices, one picked (iPhone `SkinSegmented`, pills look): equal widths on the skin's container, the chosen one
 * filled. [tag] gives each segment a testTag (the iPhone identifier).
 */
@Composable
fun <T> SkinSegmented(
    options: List<T>,
    selected: T,
    onSelect: (T) -> Unit,
    title: (T) -> String,
    modifier: Modifier = Modifier,
    tag: ((T) -> String)? = null,
) {
    val skin = LocalSkin.current
    val p = skin.palette
    val container = when (skin.style.button) {
        ButtonKind.HEX -> Modifier.skinShape(hexagonShape(0.5f), fill = p.card, stroke = p.line, strokeWidth = 1.5.dp).padding(horizontal = 10.dp)
        ButtonKind.PIXEL_BLOCK -> Modifier.skinShape(RectangleShape, fill = p.extra(2, p.card), stroke = p.ink).padding(horizontal = 4.dp)
        ButtonKind.PAPER_STITCH -> Modifier.skinShape(RoundedCornerShape(12.dp), fill = p.card, shadow = PaperShadow, shadowOffset = Offset(2f, 3f))
            .padding(horizontal = 4.dp)
        ButtonKind.SKETCH_BOX -> Modifier.sketchStroke(p.ink, 33uL, 2.dp, 1.6f).padding(horizontal = 4.dp)
    }
    Row(modifier.fillMaxWidth().height(IntrinsicSize.Min).then(container), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        options.forEach { option ->
            val on = option == selected
            val name = title(option)
            val chosen = when (skin.style.button) {
                ButtonKind.HEX -> Modifier.skinShape(hexagonShape(0.5f), fill = p.ink)
                ButtonKind.PIXEL_BLOCK -> Modifier.skinShape(RectangleShape, fill = p.accent, shadow = p.extra(2, p.line), shadowOffset = Offset(2f, 2f))
                ButtonKind.PAPER_STITCH -> Modifier.skinShape(RoundedCornerShape(8.dp), fill = p.accent).stitchSeam(p.card, 8.dp, 3.dp, 1.2.dp)
                ButtonKind.SKETCH_BOX -> Modifier.skinShape(sketchBoxShape(SkinSeed.of(name), 1.6f), fill = p.accent)
                    .sketchStroke(p.ink, SkinSeed.of(name), 1.8.dp, 1.6f)
            }
            val fg = if (!on) p.sub else when (skin.style.button) {
                ButtonKind.HEX -> p.page
                ButtonKind.PIXEL_BLOCK, ButtonKind.SKETCH_BOX -> p.ink
                ButtonKind.PAPER_STITCH -> p.card
            }
            Box(
                Modifier.weight(1f).fillMaxHeight().defaultMinSize(minHeight = Spacing.touch)
                    .semantics { this.selected = on }
                    .clickable(role = Role.Tab) { if (!on) onSelect(option) }
                    .let { m -> tag?.let { m.testTag(it(option)) } ?: m }
                    .padding(vertical = 5.dp),
                contentAlignment = Alignment.Center,
            ) {
                Box(Modifier.fillMaxSize().then(if (on) chosen else Modifier).padding(horizontal = 8.dp, vertical = 6.dp), contentAlignment = Alignment.Center) {
                    Text(name, style = skinText(SkinFont.Title(13f), fg), textAlign = TextAlign.Center, maxLines = 2)
                }
            }
        }
    }
}

/** How a [SkinBar] draws its value (iPhone `SkinBar.fraction` / `blocks`). */
object SkinBarMath {
    /** Clamped to 0…1; not-a-number as 0. */
    fun fraction(value: Double): Double = if (value.isFinite()) value.coerceIn(0.0, 1.0) else 0.0

    /** Lit blocks of [count]: none only at 0, all only at 1. */
    fun blocks(value: Double, count: Int): Int {
        if (count <= 0) return 0
        val f = fraction(value)
        if (f <= 0) return 0
        if (f >= 1) return count
        return minOf(count - 1, maxOf(1, (f * count).roundToInt()))
    }
}

/** A progress bar in the skin (iPhone `SkinBar`): hexagon, pixel blocks, paper capsule with a seam, pen box. */
@Composable
fun SkinBar(value: Double, modifier: Modifier = Modifier, tint: Color? = null, height: Dp = 12.dp, label: String = "進度") {
    val skin = LocalSkin.current
    val p = skin.palette
    val f = SkinBarMath.fraction(value).toFloat()
    val color = tint ?: p.accent
    val m = modifier.fillMaxWidth().height(height).clearAndSetSemantics {
        contentDescription = label
        stateDescription = "${(f * 100).roundToInt()}%"
    }
    when (skin.style.button) {
        ButtonKind.HEX -> Box(m.clip(hexagonShape(0.5f)).background(p.line)) { Box(Modifier.fillMaxHeight().fillMaxWidth(f).background(color)) }
        ButtonKind.PAPER_STITCH -> Box(m.clip(CircleShape).background(p.line)) { Box(Modifier.fillMaxHeight().fillMaxWidth(f).background(color)) }
        ButtonKind.SKETCH_BOX -> Box(m.clip(sketchBoxShape(29uL, 1.2f)).background(p.card).sketchStroke(p.ink, 29uL, 1.8.dp, 1.2f)) {
            Box(Modifier.fillMaxHeight().fillMaxWidth(f).background(color))
        }
        ButtonKind.PIXEL_BLOCK -> Box(m.background(p.extra(2, p.card)).drawBehind {
            val side = maxOf(3.dp.toPx(), size.height - 6.dp.toPx())
            val gap = 2.dp.toPx()
            val count = maxOf(1, ((size.width - 4.dp.toPx()) / (side + gap)).toInt())
            val lit = SkinBarMath.blocks(f.toDouble(), count)
            val inner = size.width - 6.dp.toPx()
            val w = (inner - gap * (count - 1)) / count
            for (i in 0 until count) {
                drawRect(if (i < lit) color else p.line, Offset(3.dp.toPx() + i * (w + gap), 3.dp.toPx()), Size(w, size.height - 6.dp.toPx()))
            }
            drawRect(p.ink, style = Stroke(2.dp.toPx()))
        })
    }
}

/** One line of a form (iPhone `SkinFormRow`): title (and note) on the left, any control on the right, at least 48dp. */
@Composable
fun SkinFormRow(title: String, modifier: Modifier = Modifier, subtitle: String? = null, trailing: @Composable RowScope.() -> Unit = {}) {
    val p = LocalSkin.current.palette
    Row(modifier.fillMaxWidth().defaultMinSize(minHeight = Spacing.touch).padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title, style = skinText(SkinFont.Body(15f), p.ink))
            if (subtitle != null) Text(subtitle, style = skinText(SkinFont.Body(11f), p.sub))
        }
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically, content = trailing)
    }
}

/** A form section (iPhone `SkinSection`): an optional heading, the rows on the skin's card, an optional note under it. */
@Composable
fun SkinSection(title: String? = null, modifier: Modifier = Modifier, subtitle: String? = null, footer: String? = null,
                content: @Composable ColumnScope.() -> Unit) {
    val p = LocalSkin.current.palette
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (title != null) {
            SkinSectionHeading(title, Modifier.semantics { heading() })
            if (subtitle != null) Text(subtitle, style = skinText(SkinFont.Body(12f), p.sub))
        }
        SkinCard(content = content)
        if (footer != null) Text(footer, style = skinText(SkinFont.Body(11f), p.sub), modifier = Modifier.padding(horizontal = 4.dp))
    }
}

/** A tool page's head (iPhone `ToolPageHeader`): a mono code, the big title and a line under it. */
@Composable
fun ToolPageHeader(code: String, title: String, subtitle: String? = null, modifier: Modifier = Modifier) {
    val p = LocalSkin.current.palette
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(code, style = skinText(SkinFont.Mono(11f), p.sub), modifier = Modifier.clearAndSetSemantics {})
        Text(title, style = skinText(SkinFont.Title(28f), p.ink), modifier = Modifier.semantics { heading() })
        if (subtitle != null) Text(subtitle, style = skinText(SkinFont.Body(13f), p.sub))
    }
}

/** A read-only result line (iPhone `ToolValueRow`): the name quiet on the left, the value on the right. */
@Composable
fun ToolValueRow(title: String, value: String, modifier: Modifier = Modifier, valueColor: Color? = null) {
    val p = LocalSkin.current.palette
    Row(modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = skinText(SkinFont.Body(13f), p.sub), modifier = Modifier.weight(1f))
        Text(value, style = skinText(SkinFont.Title(15f), valueColor ?: p.ink), maxLines = 1)
    }
}

/** Loading (iPhone `LoadingFloat`): the skin's object floating with 「讀取中」 in the mono face, instead of a spinner. */
@Composable
fun LoadingFloat(modifier: Modifier = Modifier, text: String = "讀取中", art: SkinArtName = SkinArtName.POCKET_ICON, size: Dp = 36.dp) {
    val p = LocalSkin.current.palette
    val transition = rememberInfiniteTransition(label = "float")
    val y by transition.animateFloat(-4f, 4f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "y")
    Row(modifier.testTag("loading-float").semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        SkinImage(art, Modifier.size(size).offset(y = y.dp))
        Text(text, style = skinText(SkinFont.Mono(12f), p.sub))
    }
}

/** The round stage a character stands on (iPhone `SkinStage`), or its dimmed outline when [locked]. */
@Composable
fun SkinStage(size: Dp, modifier: Modifier = Modifier, locked: Boolean = false, content: @Composable BoxScope.() -> Unit) {
    val skin = LocalSkin.current
    val p = skin.palette
    val back: Modifier = if (locked) when (skin.style.stage) {
        StageKind.DISC_RING -> Modifier.skinShape(CircleShape, fill = p.card, stroke = p.line)
        StageKind.PIXEL_FRAME -> Modifier.skinShape(steppedFrameShape(maxOf(4f, size.value / 18)), fill = p.card, stroke = p.dim)
        StageKind.PAPER_DISC -> Modifier.skinShape(CircleShape, fill = p.card, shadow = PaperShadow, shadowOffset = Offset(2f, 3f))
            .stitchSeam(p.dim, 0.dp, maxOf(4.dp, size / 14), 1.5.dp, circle = true)
        StageKind.NONE -> Modifier.padding(size * 0.06f).sketchStroke(p.dim, 41uL, 2.dp, dash = floatArrayOf(6f, 5f))
    } else when (skin.style.stage) {
        StageKind.DISC_RING -> Modifier.background(p.accent, CircleShape).padding(size * 0.07f).background(p.ink, CircleShape)
        StageKind.PIXEL_FRAME -> Modifier.skinShape(steppedFrameShape(12f), fill = p.extra(1, p.accent)).padding(18.dp)
            .skinShape(steppedFrameShape(12f), fill = p.card)
        StageKind.PAPER_DISC -> Modifier.skinShape(CircleShape, fill = p.card, shadow = PaperShadow, shadowOffset = Offset(3f, 4f))
            .stitchSeam(p.accent, 0.dp, 11.dp, 2.5.dp, circle = true)
        StageKind.NONE -> Modifier
    }
    Box(modifier.size(size), contentAlignment = Alignment.Center) {
        Box(Modifier.fillMaxSize().clearAndSetSemantics {}.then(back))
        content()
    }
}
