package com.sonia.etftogo.ui.lobby

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sonia.etftogo.core.design.SkinStyle.ButtonKind
import com.sonia.etftogo.core.design.SkinStyle.QuickKind
import com.sonia.etftogo.core.design.SkinStyle.StageKind
import com.sonia.etftogo.ui.design.LocalSkin
import com.sonia.etftogo.ui.design.PaperShadow
import com.sonia.etftogo.ui.design.RegularHexagonShape
import com.sonia.etftogo.ui.design.SkinButton
import com.sonia.etftogo.ui.design.SkinFont
import com.sonia.etftogo.ui.design.Spacing
import com.sonia.etftogo.ui.design.hexagonShape
import com.sonia.etftogo.ui.design.onFill
import com.sonia.etftogo.ui.design.palette
import com.sonia.etftogo.ui.design.sketchBoxShape
import com.sonia.etftogo.ui.design.sketchCirclePath
import com.sonia.etftogo.ui.design.sketchCircleShape
import com.sonia.etftogo.ui.design.sketchStroke
import com.sonia.etftogo.ui.design.skinShape
import com.sonia.etftogo.ui.design.skinText
import com.sonia.etftogo.ui.design.steppedFrameShape
import com.sonia.etftogo.ui.design.stitchSeam

// The lobby's game chrome in each skin's own outline (iPhone App/Lobby/LobbyChrome.swift).

/** A resource plate along the lobby's top (iPhone `LobbyPlate`); [strong] edges it in the accent. */
@Composable
fun LobbyPlate(modifier: Modifier = Modifier, strong: Boolean = false, seed: ULong = 7uL, content: @Composable RowScope.() -> Unit) {
    val skin = LocalSkin.current
    val p = skin.palette
    val edge = if (strong) p.accent else p.line
    val chrome = when (skin.style.button) {
        ButtonKind.HEX -> Modifier.skinShape(hexagonShape(), fill = p.card, stroke = edge, strokeWidth = 1.5.dp).padding(horizontal = 5.dp)
        ButtonKind.PIXEL_BLOCK -> Modifier.skinShape(RectangleShape, fill = p.card, stroke = if (strong) p.accent else p.ink, shadow = p.extra(2, p.line), shadowOffset = Offset(3f, 3f))
        ButtonKind.PAPER_STITCH -> Modifier.skinShape(RoundedCornerShape(10.dp), fill = p.card, shadow = PaperShadow, shadowOffset = Offset(2f, 3f))
            .stitchSeam(if (strong) p.accent else p.dim, 10.dp, 3.dp, 1.2.dp).padding(horizontal = 2.dp)
        ButtonKind.SKETCH_BOX -> Modifier.skinShape(sketchBoxShape(seed, 1.6f), fill = p.card).sketchStroke(p.ink, seed, if (strong) 2.2.dp else 1.6.dp, 1.6f)
    }
    Row(modifier.then(chrome), verticalAlignment = Alignment.CenterVertically, content = content)
}

/** The skin's stage backdrop, small: the ring behind a round lobby object (iPhone `LobbyFrame`). */
@Composable
fun LobbyFrame(size: Dp, seed: ULong = 3uL, content: @Composable BoxScope.() -> Unit) {
    val skin = LocalSkin.current
    val p = skin.palette
    Box(Modifier.size(size), contentAlignment = Alignment.Center) {
        Box(Modifier.matchParentSize().clearAndSetSemantics { }.let {
            when (skin.style.stage) {
                StageKind.DISC_RING -> it.background(p.accent, CircleShape).padding(3.dp).background(p.card, CircleShape)
                StageKind.PIXEL_FRAME -> it.background(p.extra(1, p.accent), steppedFrameShape(5f)).padding(4.dp).background(p.card, steppedFrameShape(4f))
                StageKind.PAPER_DISC -> it.skinShape(CircleShape, fill = p.card, shadow = PaperShadow, shadowOffset = Offset(2f, 3f))
                    .stitchSeam(p.accent, 0.dp, 4.dp, 1.5.dp, circle = true)
                StageKind.NONE -> it.skinShape(sketchCircleShape(seed), fill = p.card)
            }
        })
        if (skin.style.stage == StageKind.NONE) Canvas(Modifier.matchParentSize()) {
            drawPath(sketchCirclePath(this.size, seed), p.ink, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round))
        }
        content()
    }
}

/** The round level medal (iPhone `LobbyMedal`): gold hexagon, pink block, stitched disc, sketched dot. */
@Composable
fun LobbyMedal(size: Dp, modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    val skin = LocalSkin.current
    val p = skin.palette
    val chrome = when (skin.style.quick) {
        QuickKind.GOLD_HEX -> Modifier.background(p.accent, RegularHexagonShape)
        QuickKind.PINK_BLOCK -> Modifier.padding(3.dp).skinShape(RectangleShape, fill = p.accent, stroke = p.ink, shadow = p.extra(2, p.line), shadowOffset = Offset(3f, 3f))
        QuickKind.STITCH_DISC -> Modifier.skinShape(CircleShape, fill = p.accent, shadow = PaperShadow, shadowOffset = Offset(2f, 3f))
            .stitchSeam(p.card, 0.dp, 4.dp, 1.5.dp, circle = true)
        QuickKind.SKETCH_DOT -> Modifier.padding(2.dp).skinShape(sketchCircleShape(58uL), fill = p.accent)
    }
    Box(modifier.size(size), contentAlignment = Alignment.Center) {
        Box(Modifier.matchParentSize().then(chrome))
        if (skin.style.quick == QuickKind.SKETCH_DOT) Canvas(Modifier.matchParentSize().padding(2.dp)) {
            drawPath(sketchCirclePath(this.size, 58uL), p.ink, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round))
        }
        content()
    }
}

/** The medal's level: 「17」 over 「LV」, in the colour that reads on the accent. */
@Composable
fun MedalLevel(level: Int, big: Float) {
    val skin = LocalSkin.current
    val color = skin.onFill(skin.colors.accent)
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text("$level", style = skinText(SkinFont.Big(big), color).copy(lineHeight = big.sp), maxLines = 1)
        Text("LV", style = skinText(SkinFont.Mono(8f), color).copy(lineHeight = 9.sp), modifier = Modifier.offset(y = (-2).dp))
    }
}

/** The red dot with a number on a lobby object (iPhone `LobbyBadge`). */
@Composable
fun LobbyBadge(text: String, modifier: Modifier = Modifier) {
    val skin = LocalSkin.current
    val p = skin.palette
    val chrome = when (skin.style.button) {
        ButtonKind.PIXEL_BLOCK -> Modifier.skinShape(RectangleShape, fill = p.up, stroke = p.ink, strokeWidth = 1.5.dp)
        ButtonKind.SKETCH_BOX -> Modifier.skinShape(sketchCircleShape(9uL), fill = p.up)
        else -> Modifier.skinShape(RoundedCornerShape(50), fill = p.up, stroke = p.page, strokeWidth = 1.5.dp)
    }
    Box(modifier.clearAndSetSemantics { }.defaultMinSize(17.dp, 17.dp).then(chrome).padding(horizontal = 4.dp), contentAlignment = Alignment.Center) {
        Text(text, style = skinText(SkinFont.Mono(10f), skin.onFill(skin.colors.up)), maxLines = 1)
    }
}

/** The lobby's own coin (iPhone `LobbyCoin`), with a small sparkle. */
@Composable
fun LobbyCoin(modifier: Modifier = Modifier) {
    val skin = LocalSkin.current
    val p = skin.palette
    val sparkle = skin.onFill(skin.colors.accent).copy(alpha = 0.55f)
    Canvas(modifier.clearAndSetSemantics { }) {
        val side = minOf(size.width, size.height)
        val tl = Offset((size.width - side) / 2, (size.height - side) / 2)
        val box = Size(side, side)
        when (skin.style.button) {
            ButtonKind.HEX -> {
                drawOval(p.accent, tl, box)
                val w = maxOf(1f, side * 0.09f)
                drawOval(Color.Black.copy(alpha = 0.3f), tl + Offset(w / 2, w / 2), Size(side - w, side - w), style = Stroke(w))
                val i = side * 0.18f
                drawOval(Color.White.copy(alpha = 0.35f), tl + Offset(i, i), Size(side - 2 * i, side - 2 * i), style = Stroke(1.dp.toPx()))
            }
            ButtonKind.PIXEL_BLOCK -> {
                val outline = steppedFrameShape(side * 0.25f / density).createOutline(box, layoutDirection, this)
                val path = Path().apply { addOutline(outline); translate(tl) }
                drawPath(path, p.accent)
                drawPath(path, p.ink, style = Stroke(maxOf(1f, side * 0.08f)))
            }
            ButtonKind.PAPER_STITCH -> {
                drawOval(p.accent, tl, box)
                val i = side * 0.14f
                drawOval(p.card, tl + Offset(i, i), Size(side - 2 * i, side - 2 * i), style = Stroke(1.dp.toPx(),
                    pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(3 * density, 2.5f * density))))
            }
            ButtonKind.SKETCH_BOX -> {
                val path = sketchCirclePath(box, 41uL).apply { translate(tl) }
                drawPath(path, p.accent)
                drawPath(path, p.ink, style = Stroke(1.5.dp.toPx(), cap = StrokeCap.Round))
            }
        }
        // A four-pointed sparkle in the middle.
        val c = tl + Offset(side / 2, side / 2)
        val r = side * 0.22f
        val star = Path().apply {
            moveTo(c.x, c.y - r); quadraticTo(c.x, c.y, c.x + r, c.y); quadraticTo(c.x, c.y, c.x, c.y + r)
            quadraticTo(c.x, c.y, c.x - r, c.y); quadraticTo(c.x, c.y, c.x, c.y - r); close()
        }
        drawPath(star, sparkle)
    }
}

/** The speech bubble over 存股獸's head (iPhone `LobbyBubble`). */
@Composable
fun LobbyBubble(text: String, modifier: Modifier = Modifier) {
    val skin = LocalSkin.current
    val p = skin.palette
    val fill = if (skin.lightText) p.ink else p.card
    val chrome = when (skin.style.button) {
        ButtonKind.HEX -> Modifier.background(fill, RoundedCornerShape(12.dp))
        ButtonKind.PIXEL_BLOCK -> Modifier.skinShape(RectangleShape, fill = fill, shadow = p.extra(2, p.line), shadowOffset = Offset(3f, 3f))
        ButtonKind.PAPER_STITCH -> Modifier.skinShape(RoundedCornerShape(10.dp), fill = fill, shadow = PaperShadow, shadowOffset = Offset(2f, 3f))
            .stitchSeam(p.accent, 10.dp, 3.dp, 1.2.dp)
        ButtonKind.SKETCH_BOX -> Modifier.skinShape(sketchBoxShape(77uL, 1.4f), fill = fill).sketchStroke(p.ink, 77uL, 1.6.dp, 1.4f)
    }
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(text, style = skinText(SkinFont.Title(13f), if (skin.lightText) p.page else p.ink), maxLines = 1,
            modifier = chrome.padding(horizontal = 12.dp, vertical = 6.dp))
        Canvas(Modifier.size(14.dp, 7.dp).offset(y = (-1.5).dp)) {
            val tail = Path().apply { moveTo(0f, 0f); lineTo(size.width / 2, size.height); lineTo(size.width, 0f); close() }
            drawPath(tail, fill)
        }
    }
}

/** 「＋ 記一筆本月定投」: black-gold's big gold call, the skin's own primary or secondary button elsewhere (iPhone `LobbyCallStyle`). */
@Composable
fun LobbyCallButton(title: String, primary: Boolean, enabled: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val skin = LocalSkin.current
    val p = skin.palette
    if (primary && skin.style.button == ButtonKind.HEX) {
        val source = remember { MutableInteractionSource() }
        val pressed by source.collectIsPressedAsState()
        Box(modifier.fillMaxWidth().defaultMinSize(minHeight = Spacing.touch).scale(if (pressed) 0.96f else 1f)
            .clickable(source, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
            .background(p.accent, hexagonShape(0.5f)).padding(horizontal = 34.dp, vertical = 15.dp), contentAlignment = Alignment.Center) {
            Text(title, style = skinText(SkinFont.Title(17f), skin.onFill(skin.colors.accent)).copy(letterSpacing = 2.sp), textAlign = TextAlign.Center, maxLines = 2)
        }
    } else {
        SkinButton(title, onClick = onClick, modifier = modifier, primary = primary, stretch = true, enabled = enabled)
    }
}

/** One 本月任務 as a small chip, filled with a ✓ once done (iPhone `QuestChipFace`). */
@Composable
fun QuestChipFace(title: String, done: Boolean, modifier: Modifier = Modifier) {
    val skin = LocalSkin.current
    val p = skin.palette
    val filled = skin.onFill(skin.colors.accent)
    val label = if (done) "✓ $title" else title
    val (color, chrome) = when (skin.style.button) {
        ButtonKind.HEX -> (if (done) p.accent else p.ink) to Modifier.skinShape(hexagonShape(), fill = if (done) p.accent.copy(alpha = 0.16f) else p.page,
            stroke = if (done) p.accent else p.dim, strokeWidth = 1.5.dp).padding(horizontal = 13.dp, vertical = 6.dp)
        ButtonKind.PIXEL_BLOCK -> (if (done) filled else p.sub) to (if (done) Modifier.skinShape(RectangleShape, fill = p.accent, shadow = p.extra(2, p.line), shadowOffset = Offset(3f, 3f))
            else Modifier.skinShape(RectangleShape, stroke = p.dim)).padding(horizontal = 10.dp, vertical = 5.dp)
        ButtonKind.PAPER_STITCH -> (if (done) filled else p.sub) to Modifier.skinShape(RoundedCornerShape(8.dp), fill = if (done) p.accent else p.card, shadow = PaperShadow,
            shadowOffset = Offset(2f, 3f)).stitchSeam(if (done) p.card else p.dim, 8.dp, 3.dp, 1.2.dp).padding(horizontal = 12.dp, vertical = 6.dp)
        ButtonKind.SKETCH_BOX -> {
            val seed = com.sonia.etftogo.ui.design.SkinSeed.of(title)
            (if (done) p.ink else p.sub) to Modifier.skinShape(sketchBoxShape(seed, 1.4f), fill = if (done) p.accent else null)
                .sketchStroke(if (done) p.ink else p.dim, seed, 1.8.dp, 1.4f).padding(horizontal = 12.dp, vertical = 5.dp)
        }
    }
    Text(label, style = skinText(SkinFont.Title(12f), color), maxLines = 1, modifier = modifier.then(chrome))
}

