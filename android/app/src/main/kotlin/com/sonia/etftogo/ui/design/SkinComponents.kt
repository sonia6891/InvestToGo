package com.sonia.etftogo.ui.design

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.graphics.addOutline
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.invisibleToUser
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.sonia.etftogo.core.design.SkinArtName
import com.sonia.etftogo.core.design.SkinStyle.ButtonKind
import com.sonia.etftogo.core.design.SkinStyle.TagKind
import com.sonia.etftogo.generated.SharedImages

// The skin component kit (iPhone App/Design/SkinComponents.swift, SkinControls.swift). Each component reads LocalSkin and
// switches on `skin.style.<kind>`; screens use these and never ask which skin is worn. Chips and cards follow
// `style.button`, as on iPhone.

// MARK: - Drawing helpers

/** The stitch skin's paper shadow: rgba(80,52,24,.22) offset (2,3), no blur. */
val PaperShadow = Color(80, 52, 24, (0.22f * 255).toInt())

/** Draws [shape] behind the content: an offset hard shadow, a fill, then an inside stroke (dashed with [dash]). */
fun Modifier.skinShape(
    shape: Shape,
    fill: Color? = null,
    stroke: Color? = null,
    strokeWidth: Dp = 2.dp,
    dash: FloatArray? = null,
    shadow: Color? = null,
    shadowOffset: Offset = Offset(4f, 4f),
): Modifier = drawWithCache {
    val outline = shape.createOutline(size, layoutDirection, this)
    val path = Path().apply { addOutline(outline) }
    val sw = strokeWidth.toPx()
    val inner = Path().apply {
        addOutline(shape.createOutline(Size(size.width - sw, size.height - sw), layoutDirection, this@drawWithCache))
        translate(Offset(sw / 2, sw / 2))
    }
    onDrawBehind {
        if (shadow != null) translate(shadowOffset.x.dp.toPx(), shadowOffset.y.dp.toPx()) { drawPath(path, shadow) }
        if (fill != null) drawPath(path, fill)
        if (stroke != null) drawPath(inner, stroke, style = Stroke(sw, cap = StrokeCap.Round, join = StrokeJoin.Round,
            pathEffect = dash?.let { d -> PathEffect.dashPathEffect(FloatArray(d.size) { d[it] * density }) }))
    }
}

/** The dashed seam sewn into stitch's paper pieces: [6, 5] dashes, [inset] in from the edge. */
fun Modifier.stitchSeam(color: Color, cornerRadius: Dp, inset: Dp = 6.dp, lineWidth: Dp = 1.5.dp, circle: Boolean = false): Modifier =
    drawBehind { drawSeam(color, cornerRadius, inset, lineWidth, circle) }

private fun DrawScope.drawSeam(color: Color, cornerRadius: Dp, inset: Dp, lineWidth: Dp, circle: Boolean) {
    val i = inset.toPx()
    val style = Stroke(lineWidth.toPx(), cap = StrokeCap.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(6 * density, 5 * density)))
    val s = Size(size.width - 2 * i, size.height - 2 * i)
    if (s.width <= 0 || s.height <= 0) return
    if (circle) drawOval(color, Offset(i, i), s, style = style)
    else {
        val r = maxOf(0f, cornerRadius.toPx() - i)
        drawRoundRect(color, Offset(i, i), s, CornerRadius(r, r), style = style)
    }
}

/** A hand-drawn outline (sketch skin) with the pen's overshoot. */
fun Modifier.sketchStroke(color: Color, seed: ULong, width: Dp = 2.dp, wobbleDp: Float = 2.2f, dash: FloatArray? = null): Modifier =
    drawBehind {
        drawPath(sketchBoxPath(size, density, seed, wobbleDp), color, style = Stroke(width.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round,
            pathEffect = dash?.let { d -> PathEffect.dashPathEffect(FloatArray(d.size) { d[it] * density }) }))
    }

// MARK: - Buttons

/**
 * The skin's button (iPhone `SkinButtonChrome`/`SkinButton`): hexagon (black-gold), block with hard shadow and frame
 * (pixel), paper with a sewn seam (stitch, 收成), wobbly hand-drawn box (sketch). Primary is the filled call to action;
 * [stretch] spreads it over the width offered (a form's main action); [accent] fills black-gold's primary with the accent.
 * At least 48dp tall; pressing shrinks it slightly.
 */
@Composable
fun SkinButton(
    title: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    primary: Boolean = true,
    stretch: Boolean = false,
    accent: Boolean = false,
    enabled: Boolean = true,
    horizontal: Dp? = null,
    /** A small picture before the title (金幣商店's price: the coin, then the number). */
    leading: (@Composable () -> Unit)? = null,
) {
    val skin = LocalSkin.current
    val p = skin.palette
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val seed = SkinSeed.of(title)
    val base = modifier
        .defaultMinSize(minWidth = Spacing.touch, minHeight = Spacing.touch)
        .scale(if (pressed) 0.96f else 1f)
        .clickable(source, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
    val width = if (stretch) Modifier.fillMaxWidth() else Modifier
    var fg: Color
    val chrome: Modifier
    val pad: Pair<Dp, Dp>
    var lead = ""
    val role: SkinFont
    when (skin.style.button) {
        ButtonKind.HEX -> {
            val filled = primary || pressed
            val gold = primary && accent
            val fill = if (gold) p.accent else p.ink
            fg = if (gold) skin.onFill(skin.colors.accent) else if (filled) p.page else p.ink
            val hex = hexagonShape()
            chrome = Modifier.skinShape(hex, fill = if (filled) fill else p.page, stroke = fill)
            pad = (horizontal ?: if (primary) 46.dp else 32.dp) to (if (primary) 13.dp else 11.dp)
            role = SkinFont.Title(if (primary) 16f else 15f)
        }
        ButtonKind.PIXEL_BLOCK -> {
            val cyan = p.extra(1, p.accent)
            fg = if (primary) p.ink else cyan
            chrome = Modifier.skinShape(RectangleShape, fill = if (primary) p.accent else p.page, stroke = if (primary) p.ink else cyan,
                strokeWidth = if (primary) 2.dp else 3.dp, shadow = p.extra(2, p.line))
            pad = (horizontal ?: if (primary) 30.dp else 24.dp) to (if (primary) 11.dp else 9.dp)
            if (primary) lead = "▶︎ "
            role = SkinFont.Title(if (primary) 18f else 16f)
        }
        ButtonKind.PAPER_STITCH -> {
            val navy = p.extra(0, p.ink)
            fg = if (primary) p.card else navy
            chrome = Modifier.skinShape(RoundedCornerShape(10.dp), fill = if (primary) p.accent else p.card, shadow = PaperShadow,
                shadowOffset = Offset(2f, 3f)).stitchSeam(if (primary) p.card else navy, 10.dp, 6.dp, 2.dp)
            pad = (horizontal ?: if (primary) 40.dp else 26.dp) to (if (primary) 13.dp else 10.dp)
            role = SkinFont.Title(if (primary) 16f else 15f)
        }
        ButtonKind.SKETCH_BOX -> {
            fg = p.ink
            chrome = Modifier.skinShape(sketchBoxShape(seed), fill = if (primary) p.accent else if (pressed) p.line else null)
                .sketchStroke(p.ink, seed, if (primary) 2.5.dp else 2.dp)
            pad = (horizontal ?: if (primary) 40.dp else 26.dp) to (if (primary) 12.dp else 9.dp)
            role = SkinFont.Title(if (primary) 17f else 15f)
        }
    }
    if (!enabled) fg = fg.copy(alpha = 0.45f)
    Box(base.then(width).then(chrome).padding(horizontal = pad.first, vertical = pad.second), contentAlignment = Alignment.Center) {
        if (leading == null) Text(lead + title, style = skinText(role, fg), textAlign = TextAlign.Center, maxLines = 2)
        else Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            leading()
            Text(lead + title, style = skinText(role, fg), textAlign = TextAlign.Center, maxLines = 1)
        }
    }
}

// MARK: - Cards

/** The skin's card surface behind content that brings its own padding (iPhone `skinCardSurface()`). */
@Composable
fun Modifier.skinCardSurface(): Modifier {
    val skin = LocalSkin.current
    val p = skin.palette
    return when (skin.style.button) {
        ButtonKind.HEX, ButtonKind.SKETCH_BOX -> this.background(p.card, RoundedCornerShape(22.dp))
        ButtonKind.PIXEL_BLOCK -> this.skinShape(RectangleShape, fill = p.card, shadow = p.extra(2, p.line))
        ButtonKind.PAPER_STITCH -> this.skinShape(RoundedCornerShape(16.dp), fill = p.card, shadow = PaperShadow, shadowOffset = Offset(2f, 3f))
            .stitchSeam(p.dim, 16.dp, 6.dp, 1.5.dp).padding(4.dp)
    }
}

/** A content card (iPhone `SkinCard`): full width, 16×12 padding, in the skin's card surface. */
@Composable
fun SkinCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.fillMaxWidth().skinCardSurface().padding(horizontal = Spacing.cardH, vertical = Spacing.cardV), content = content)
}

// MARK: - Tags and chips

/**
 * A small label (iPhone `SkinTag`): hexagon outline, yellow block with hard shadow, cream paper strip with a seam,
 * highlighter stroke. [tint] colours the text (a gain or loss).
 */
@Composable
fun SkinTag(text: String, modifier: Modifier = Modifier, tint: Color? = null) {
    val skin = LocalSkin.current
    val p = skin.palette
    when (skin.style.tag) {
        TagKind.HEX_OUTLINE -> Text(text, style = skinText(SkinFont.Title(11f), tint ?: p.ink),
            modifier = modifier.skinShape(hexagonShape(0.5f), fill = p.page, stroke = p.ink, strokeWidth = 1.5.dp).padding(horizontal = 15.dp, vertical = 4.dp))
        TagKind.PIXEL_BLOCK -> if (tint != null) {
            Text(text, style = skinText(SkinFont.Title(12f), tint),
                modifier = modifier.skinShape(RectangleShape, fill = p.page, stroke = tint, shadow = p.accent, shadowOffset = Offset(3f, 3f)).padding(horizontal = 10.dp, vertical = 3.dp))
        } else {
            Text(text, style = skinText(SkinFont.Title(12f), p.page),
                modifier = modifier.skinShape(RectangleShape, fill = p.extra(0, p.accent), shadow = p.accent, shadowOffset = Offset(3f, 3f)).padding(horizontal = 10.dp, vertical = 3.dp))
        }
        TagKind.PAPER_STRIP -> Text(text, style = skinText(SkinFont.Title(11f), tint ?: p.accent),
            modifier = modifier.skinShape(RoundedCornerShape(4.dp), fill = p.card, shadow = PaperShadow, shadowOffset = Offset(2f, 3f))
                .stitchSeam(p.accent, 4.dp, 3.dp, 1.2.dp).padding(horizontal = 13.dp, vertical = 5.dp))
        TagKind.HIGHLIGHTER -> Text(text, style = skinText(SkinFont.Title(13f), tint ?: p.ink),
            modifier = modifier.drawBehind { drawRect(p.accent, Offset(0f, size.height * 0.55f), Size(size.width, size.height * 0.35f)) }
                .padding(horizontal = 6.dp))
    }
}

/** A filter chip (iPhone `SkinChip`): compact, with a tap area of at least 48dp. */
@Composable
fun SkinChip(text: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val skin = LocalSkin.current
    val p = skin.palette
    val chrome: Modifier
    val color: Color
    val role: SkinFont
    val pad: Pair<Dp, Dp>
    when (skin.style.button) {
        ButtonKind.HEX -> {
            color = if (selected) p.page else p.sub
            chrome = Modifier.skinShape(hexagonShape(), fill = if (selected) p.ink else p.page, stroke = if (selected) p.ink else p.dim)
            role = SkinFont.Title(12f); pad = 14.dp to 7.dp
        }
        ButtonKind.PIXEL_BLOCK -> {
            color = if (selected) p.page else p.sub
            chrome = if (selected) Modifier.skinShape(RectangleShape, fill = p.extra(1, p.accent), shadow = p.extra(2, p.line), shadowOffset = Offset(3f, 3f))
            else Modifier.skinShape(RectangleShape, stroke = p.dim)
            role = SkinFont.Title(13f); pad = 11.dp to 6.dp
        }
        ButtonKind.PAPER_STITCH -> {
            color = if (selected) p.card else p.sub
            chrome = Modifier.skinShape(RoundedCornerShape(8.dp), fill = if (selected) p.extra(0, p.accent) else p.card, shadow = PaperShadow,
                shadowOffset = Offset(2f, 3f)).stitchSeam(if (selected) p.card else p.dim, 8.dp, 3.dp, 1.2.dp)
            role = SkinFont.Title(12f); pad = 13.dp to 7.dp
        }
        ButtonKind.SKETCH_BOX -> {
            val seed = SkinSeed.of(text)
            color = if (selected) p.ink else p.sub
            chrome = Modifier.skinShape(sketchBoxShape(seed, 1.6f), fill = if (selected) p.accent else null)
                .sketchStroke(if (selected) p.ink else p.dim, seed, 2.dp, 1.6f)
            role = SkinFont.Title(13f); pad = 13.dp to 6.dp
        }
    }
    Box(
        modifier.defaultMinSize(Spacing.touch, Spacing.touch).semantics { this.selected = selected }
            .clickable(role = Role.Tab, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Text(text, style = skinText(role, color), modifier = chrome.padding(horizontal = pad.first, vertical = pad.second)) }
}

// MARK: - Rows, dividers, headings

/** A line between rows (iPhone `SkinDivider`): hairline, dashed block line, seam, or a pencil stroke. */
@Composable
fun SkinDivider(modifier: Modifier = Modifier, seed: ULong = 1uL) {
    val skin = LocalSkin.current
    val p = skin.palette
    Spacer(modifier.fillMaxWidth().height(4.dp).clearAndSetSemantics {}.drawBehind {
        val y = size.height / 2
        when (skin.style.button) {
            ButtonKind.HEX -> drawLine(p.line, Offset(0f, y), Offset(size.width, y), 1.dp.toPx())
            ButtonKind.PIXEL_BLOCK -> drawLine(p.dim, Offset(0f, y), Offset(size.width, y), 2.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(4 * density, 4 * density)))
            ButtonKind.PAPER_STITCH -> drawLine(p.dim, Offset(0f, y), Offset(size.width, y), 1.2.dp.toPx(), StrokeCap.Round,
                PathEffect.dashPathEffect(floatArrayOf(6 * density, 5 * density)))
            ButtonKind.SKETCH_BOX -> drawPath(sketchLinePath(size, density, seed), p.dim, style = Stroke(1.5.dp.toPx(), cap = StrokeCap.Round))
        }
    })
}

/** The small mark before a section title (iPhone `SkinHeadingMark`). Decorative. */
@Composable
fun SkinHeadingMark(modifier: Modifier = Modifier) {
    val skin = LocalSkin.current
    val p = skin.palette
    val m = modifier.clearAndSetSemantics {}
    when (skin.style.button) {
        ButtonKind.HEX -> Spacer(m.size(14.dp, 10.dp).skinShape(hexagonShape(0.5f), fill = p.accent))
        ButtonKind.PIXEL_BLOCK -> Spacer(m.size(8.dp).skinShape(RectangleShape, fill = p.accent, shadow = p.extra(0, p.ink), shadowOffset = Offset(2f, 2f)))
        ButtonKind.PAPER_STITCH -> Spacer(m.size(10.dp).drawBehind {
            val s = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round).width
            drawLine(p.accent, Offset.Zero, Offset(size.width, size.height), s, StrokeCap.Round)
            drawLine(p.accent, Offset(size.width, 0f), Offset(0f, size.height), s, StrokeCap.Round)
        })
        ButtonKind.SKETCH_BOX -> Spacer(m.size(12.dp).skinShape(sketchCircleShape(13uL), fill = p.accent, stroke = p.ink, strokeWidth = 1.6.dp))
    }
}

/** A section title with the skin's mark in front. */
@Composable
fun SkinSectionHeading(title: String, modifier: Modifier = Modifier, trailing: (@Composable () -> Unit)? = null) {
    val p = LocalSkin.current.palette
    Row(modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        SkinHeadingMark()
        Text(title, style = skinText(SkinFont.Title(17f), p.ink), modifier = Modifier.weight(1f))
        trailing?.invoke()
    }
}

/**
 * A row that opens another screen (iPhone `SkinLinkLabel`): the skin's picture or nothing, the title, a note under it and
 * a chevron, at least 48dp tall. [tint] colours the note and puts a dot before it (a state that wants attention).
 */
@Composable
fun SkinLinkRow(
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    art: SkinArtName? = null,
    tint: Color? = null,
) {
    val p = LocalSkin.current.palette
    Row(
        modifier.fillMaxWidth().defaultMinSize(minHeight = Spacing.touch).clickable(role = Role.Button, onClick = onClick).padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (art != null) SkinImage(art, Modifier.size(28.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = skinText(SkinFont.Title(15f), p.ink))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                if (tint != null) Box(Modifier.size(7.dp).background(tint, CircleShape))
                Text(subtitle, style = skinText(SkinFont.Body(12f), tint ?: p.sub))
            }
        }
        Text("›", style = skinText(SkinFont.Title(18f), p.dim))
    }
}

// MARK: - Images

/** The drawable for an iPhone image name ("Skins/stitch/find", "Characters/00400A"), or null if the build has none. */
fun sharedImage(name: String): Int? = SharedImages.byName[name]

/** One of the current skin's pictures, fitted into the frame it is given (iPhone `SkinImage`). Decorative by default. */
@Composable
fun SkinImage(name: SkinArtName, modifier: Modifier = Modifier, description: String? = null) =
    SkinImage(name.rawValue, modifier, description)

/** A skin picture outside [SkinArtName], e.g. the vector skins' "digit_0"…"digit_9". */
@Composable
fun SkinImage(named: String, modifier: Modifier = Modifier, description: String? = null) {
    val id = sharedImage(LocalSkin.current.art.image(named))
    if (id == null) { Spacer(modifier); return }
    Image(painterResource(id), description, modifier, contentScale = ContentScale.Fit)
}

// MARK: - Pages

/** Room a page keeps clear at the bottom for the game bar; the shell sets it (0 on the lobby and under forms). */
val LocalGameBarSpace = compositionLocalOf { 0.dp }

/**
 * A scrolling page in the skin's page colour (iPhone `Page`): 16dp margins, 14dp between pieces, and room for the game
 * bar at the bottom. [testTag] is the screen's identifier.
 */
@Composable
fun SkinPage(modifier: Modifier = Modifier, testTag: String? = null, content: @Composable ColumnScope.() -> Unit) {
    val p = LocalSkin.current.palette
    val tagged = if (testTag != null) modifier.testTag(testTag) else modifier
    Column(
        tagged.fillMaxSize().background(p.page).verticalScroll(rememberScrollState())
            .padding(horizontal = Spacing.page).padding(top = 12.dp, bottom = 12.dp + LocalGameBarSpace.current),
        verticalArrangement = Arrangement.spacedBy(Spacing.gap),
        content = content,
    )
}

/** A page title in the skin's title face (iPhone's inline navigation title). */
@Composable
fun SkinPageTitle(title: String, modifier: Modifier = Modifier) {
    Text(title, style = skinText(SkinFont.Title(20f), LocalSkin.current.palette.ink), modifier = modifier.padding(top = 8.dp))
}

