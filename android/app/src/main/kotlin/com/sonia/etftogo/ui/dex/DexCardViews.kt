package com.sonia.etftogo.ui.dex

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.center
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SweepGradientShader
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.sonia.etftogo.ui.shop.cardFrame
import com.sonia.etftogo.ui.shop.drawCardBack
import androidx.compose.ui.unit.sp
import com.sonia.etftogo.core.design.SkinArtName
import com.sonia.etftogo.core.design.SkinStyle.ButtonKind
import com.sonia.etftogo.core.game.CharacterFraming
import com.sonia.etftogo.core.game.Dex
import com.sonia.etftogo.core.game.DexCardStage
import com.sonia.etftogo.core.game.DexCharacters
import com.sonia.etftogo.core.game.DexFacts
import com.sonia.etftogo.core.game.DexSeries
import com.sonia.etftogo.core.game.MonsterGrowth
import com.sonia.etftogo.core.game.MonsterStage
import com.sonia.etftogo.core.models.Fund
import com.sonia.etftogo.core.models.riskLevel
import com.sonia.etftogo.core.sources.AnnualFeeCatalog
import com.sonia.etftogo.ui.design.AppSkin
import com.sonia.etftogo.ui.design.LocalSkin
import com.sonia.etftogo.ui.design.PaperShadow
import com.sonia.etftogo.ui.design.RegularHexagonShape
import com.sonia.etftogo.ui.design.SkinFont
import com.sonia.etftogo.ui.design.SkinImage
import com.sonia.etftogo.ui.design.SkinSeed
import com.sonia.etftogo.ui.design.cardShape
import com.sonia.etftogo.ui.design.onFill
import com.sonia.etftogo.ui.design.palette
import com.sonia.etftogo.ui.design.sharedImage
import com.sonia.etftogo.ui.design.sketchBoxPath
import com.sonia.etftogo.ui.design.sketchBoxShape
import com.sonia.etftogo.ui.design.sketchStroke
import com.sonia.etftogo.ui.design.skinColor
import com.sonia.etftogo.ui.design.skinShape
import com.sonia.etftogo.ui.design.skinText
import com.sonia.etftogo.ui.design.stitchSeam
import com.sonia.etftogo.ui.shell.LocalAppStore
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin

// The dex card and its pieces (iPhone App/Dex/DexCardView.swift DexCard/DexFoilGlint, CharacterArt.swift,
// DexRevealView.swift DexCardBack, DexBookView.swift DexBookFace, SkinComponents.swift SkinSlotFrame).

/** A series colour as a Compose colour. */
internal fun seriesColor(series: DexSeries): Color = Color(0xFF000000.toInt() or series.hue.toInt())

/** The series' object, drawn in the current skin: its emblem, and the art of a fund that has no character. */
fun dexArt(series: DexSeries): SkinArtName = when (series) {
    DexSeries.MARKET_CAP -> SkinArtName.POCKET_ICON
    DexSeries.HIGH_DIVIDEND -> SkinArtName.DIVIDENDS
    DexSeries.BOND -> SkinArtName.GOAL
    DexSeries.THEME -> SkinArtName.BADGE
}

/** A card not lit yet: the character as a dark outline (SwiftUI `.grayscale(1).brightness(-0.5)`). */
internal val ShadowFilter: ColorFilter = ColorFilter.colorMatrix(ColorMatrix().apply {
    setToSaturation(0f)
    this[0, 4] = -127.5f; this[1, 4] = -127.5f; this[2, 4] = -127.5f
})

private fun shadowed(color: Color): Color {
    val gray = (0.2126f * color.red + 0.7152f * color.green + 0.0722f * color.blue - 0.5f).coerceIn(0f, 1f)
    return Color(gray, gray, gray, color.alpha)
}

private val FoilGold = Color(0xFFF4C24E)
private val FoilGlow = Color(0xFFFBE7A8)
private val FoilRim = Brush.linearGradient(listOf(Color(0xFFF6D27A), Color(0xFFB8862E), Color(0xFFFBE7A8), Color(0xFF9C6B1E)))
private val CardDark = Color(0xFF1E1D22)
private val HeldGold = Color(0xFFFFE08A)

/**
 * A fund's character in a window of any shape, laid by core's [CharacterFraming] (iPhone `CharacterArt`): its head and
 * as much of it as [fit] asks; where the square render does not cover the window, the render's own backdrop colours,
 * with the square's edges faded into them. A character with no measured frame fills the window.
 */
@Composable
fun CharacterArt(
    code: String,
    modifier: Modifier = Modifier,
    foot: Dp = 0.dp,
    fit: CharacterFraming.Fit = CharacterFraming.Fit.whole,
    shadow: Boolean = false,
    label: String? = null,
    testTag: String? = null,
) {
    val asset = DexCharacters.asset(code)
    val id = asset?.let { sharedImage(it) }
    BoxWithConstraints(modifier.clipToBounds()) {
        if (id == null) return@BoxWithConstraints
        val density = LocalDensity.current
        val width = maxWidth.value.toDouble()
        val height = maxHeight.value.toDouble()
        val frame = DexCharacters.frame(code)
        val filter = if (shadow) ShadowFilter else null
        val semantics = Modifier.let { m -> if (label != null) m.semantics { contentDescription = label } else m.clearAndSetSemantics {} }
            .let { m -> if (testTag != null) m.testTag(testTag) else m }
        if (frame != null && width > 0 && height > 0 && width.isFinite() && height.isFinite()) {
            val spot = CharacterFraming.place(frame, width, height, foot.value.toDouble(), fit)
            val top = skinColor(frame.topColour.toUInt()).let { if (shadow) shadowed(it) else it }
            val bottom = skinColor(frame.footColour.toUInt()).let { if (shadow) shadowed(it) else it }
            val px = with(density) { 1.dp.toPx() }
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(top, bottom), startY = (spot.y * px).toFloat(),
                endY = ((spot.y + spot.side) * px).toFloat())))
            val sidePx = (spot.side * px).roundToInt().coerceAtLeast(1)
            val bitmap = rememberCharacterBitmap(id, sidePx)
            if (bitmap != null) {
                Image(bitmap, label, semantics
                    .layout { measurable, _ ->
                        val placeable = measurable.measure(Constraints.fixed(sidePx, sidePx))
                        layout(0, 0) { placeable.place((spot.x * px).roundToInt(), (spot.y * px).roundToInt()) }
                    }
                    .edgeFade(CharacterFraming.fade.toFloat()),
                    contentScale = ContentScale.FillBounds, colorFilter = filter)
            }
        } else {
            val bitmap = rememberCharacterBitmap(id, with(density) { maxOf(maxWidth, maxHeight).toPx() }.roundToInt())
            if (bitmap != null) Image(bitmap, label, semantics.fillMaxSize(), contentScale = ContentScale.Crop, colorFilter = filter)
        }
    }
}

/** Opaque in the middle, clear at the four edges over [share] of each side. */
private fun Modifier.edgeFade(share: Float): Modifier = graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen).drawWithContent {
    drawContent()
    val stops = arrayOf(0f to Color.Transparent, share to Color.Black, (1 - share) to Color.Black, 1f to Color.Transparent)
    drawRect(Brush.horizontalGradient(*stops), blendMode = BlendMode.DstIn)
    drawRect(Brush.verticalGradient(*stops), blendMode = BlendMode.DstIn)
}

/** Strokes [shape] inside the bounds (as SwiftUI's strokeBorder). */
private fun DrawScope.strokeInside(shape: Shape, brush: Brush, width: Float, alpha: Float = 1f) {
    val outline = shape.createOutline(Size(size.width - width, size.height - width), layoutDirection, this)
    translate(width / 2, width / 2) { drawOutline(outline, brush, alpha, style = Stroke(width)) }
}

/** Time for the foil glint: runs only while [active]. */
@Composable
private fun rememberFoilPhase(active: Boolean): Float {
    var phase by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(active) {
        if (!active) return@LaunchedEffect
        while (true) withFrameNanos { phase = DexFoil.phase(it / 1_000_000_000.0).toFloat() }
    }
    return phase
}

private fun glintBrush(degrees: Float): Brush = object : ShaderBrush() {
    override fun createShader(size: Size): Shader {
        val shader = SweepGradientShader(size.center,
            listOf(Color.Transparent, Color(0xFFFF9AD8), Color.White, Color(0xFF9AE8FF), Color(0xFFFFF6A0), Color.Transparent, Color.Transparent),
            listOf(0f, 0.05f, 0.09f, 0.13f, 0.17f, 0.23f, 1f))
        shader.setLocalMatrix(android.graphics.Matrix().apply { setRotate(degrees, size.width / 2, size.height / 2) })
        return shader
    }
}

/**
 * A foil card's shine, on its rim only (iPhone `DexFoilGlint`): the gold rim glows softly all the time; a short
 * rainbow-white glint runs once round it, then rests, every four seconds. Reduced motion and UI tests: the glow only.
 */
@Composable
private fun Modifier.foilGlint(rim: Shape, width: Dp, animate: Boolean): Modifier {
    val phase = rememberFoilPhase(animate)
    return drawWithContent {
        drawContent()
        val w = width.toPx()
        strokeInside(rim, Brush.linearGradient(listOf(FoilGlow, FoilGlow)), w * 3, alpha = 0.22f)
        strokeInside(rim, Brush.linearGradient(listOf(FoilGlow, FoilGlow)), w, alpha = 0.55f)
        if (animate) strokeInside(rim, glintBrush(phase * 360f - 45f), w, alpha = sin(PI * phase).toFloat().coerceIn(0f, 1f))
    }
}

/** Whether ambient motion (the foil glint) runs: not with reduced motion, not under UI tests (still screenshots). */
@Composable
internal fun ambientMotion(): Boolean {
    val reduce = rememberReduceMotion()
    val testing = LocalAppStore.current.args.testing
    return !reduce && !testing
}

/**
 * The card itself, drawn like a collectible game card (iPhone `DexCard`): the series emblem, the character's name and
 * the risk pips, the number; a big picture window with the code and the fund on a dark plate; five block bars in the
 * series' colour; the 特技 box; the collection line. A shadow card hides the picture and the name; a foil card has the
 * shining gold rim. [onArtMiddle] reports the picture window's middle (root y, px) for the ‹ › buttons.
 */
@Composable
fun DexCard(
    fund: Fund,
    facts: DexFacts,
    among: List<Fund>,
    modifier: Modifier = Modifier,
    art: Dp = 200.dp,
    held: Boolean = false,
    stage: DexCardStage = DexCardStage.LIT,
    growth: MonsterGrowth.Progress? = null,
    onArtMiddle: ((Float) -> Unit)? = null,
    /** The card frame worn from 金幣商店 (a band outside the rim, so the rim and the foil stay); null for the plain card. */
    cosmeticFrame: com.sonia.etftogo.ui.shop.CardFrameLook? = null,
) {
    val skin = LocalSkin.current
    val p = skin.palette
    val series = DexSeries.of(fund)
    val hue = seriesColor(series)
    val stats = remember(fund, among, facts) { Dex.stats(fund, among, facts) }
    val mates = remember(among, series) { among.filter { DexSeries.of(it) == series }.map { it.id }.distinct().sorted() }
    val number = mates.indexOf(fund.id).takeIf { it >= 0 }?.plus(1)
    val text = skin.onFill(skin.colors.card)
    val foil = stage == DexCardStage.FOIL
    val animate = ambientMotion()
    val seed = SkinSeed.of(fund.id)
    val framed: Modifier = when (skin.style.button) {
        ButtonKind.HEX -> Modifier.background(p.card, RoundedCornerShape(20.dp))
            .border(4.dp, if (foil) FoilRim else Brush.linearGradient(listOf(hue, hue)), RoundedCornerShape(20.dp))
            .let { if (foil) it.foilGlint(RoundedCornerShape(20.dp), 4.dp, animate) else it }
        ButtonKind.PIXEL_BLOCK -> Modifier.skinShape(RectangleShape, fill = p.card, shadow = p.extra(2, p.line))
            .border(4.dp, if (foil) FoilRim else Brush.linearGradient(listOf(hue, hue)), RectangleShape)
            .let { if (foil) it.foilGlint(RectangleShape, 4.dp, animate) else it }
        ButtonKind.PAPER_STITCH -> Modifier.skinShape(RoundedCornerShape(16.dp), fill = p.card, shadow = PaperShadow, shadowOffset = Offset(2f, 3f))
            .border(3.dp, if (foil) FoilRim else Brush.linearGradient(listOf(hue, hue)), RoundedCornerShape(16.dp))
            .let { if (foil) it.foilGlint(RoundedCornerShape(16.dp), 3.dp, animate) else it }
            .stitchSeam(p.dim, 12.dp, 6.dp, 1.2.dp)
            .padding(3.dp)
        ButtonKind.SKETCH_BOX -> Modifier.skinShape(sketchBoxShape(seed, 2f), fill = p.card)
            .let { m ->
                if (foil) m.drawWithContent {
                    drawContent()
                    drawPath(sketchBoxPath(size, density, seed, 2f), FoilRim, style = Stroke(3.dp.toPx()))
                }.foilGlint(sketchBoxShape(seed, 2f), 3.dp, animate)
                else m.sketchStroke(p.ink, seed, 3.dp, 2f)
            }
            .padding(2.dp)
    }
    Column(modifier.fillMaxWidth().cardFrame(cosmeticFrame, seed, still = !animate).then(framed).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        CardHeader(fund, series, hue, number, text, stage)
        CardWindow(fund, series, hue, art, held, stage, growth, onArtMiddle)
        Column(Modifier.padding(horizontal = 4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            DexText.bars(stats, fund, facts).forEach { BarRow(it, hue, text) }
        }
        SkillBox(fund, hue, text)
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp).clearAndSetSemantics {}) {
            Text("存股獸圖鑑", style = skinText(SkinFont.Mono(10f), text.copy(alpha = 0.55f)))
            Spacer(Modifier.weight(1f))
            Text(DexCardText.footer(series, number, mates.size), style = skinText(SkinFont.Mono(10f), text.copy(alpha = 0.55f)))
        }
    }
}

@Composable
private fun CardHeader(fund: Fund, series: DexSeries, hue: Color, number: Int?, text: Color, stage: DexCardStage) {
    val p = LocalSkin.current.palette
    Row(Modifier.fillMaxWidth().padding(horizontal = 2.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.size(34.dp).clearAndSetSemantics {}.background(hue, RegularHexagonShape), contentAlignment = Alignment.Center) {
            SkinImage(dexArt(series), Modifier.size(20.dp))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            // The names' rare characters are not in the skin fonts: the system face, as on iPhone.
            Text(if (stage == DexCardStage.SHADOW) "？？？" else (DexCharacters.name(fund.id) ?: fund.name),
                style = TextStyle(fontSize = 19.sp, fontWeight = FontWeight.ExtraBold, color = text), maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.testTag("dex-character-name"))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(series.rawValue, style = skinText(SkinFont.Mono(10f), text.copy(alpha = 0.7f)))
                RiskPips(fund, text.copy(alpha = 0.7f))
            }
        }
        val numberText = number?.let { String.format(java.util.Locale.ROOT, "%03d", it) } ?: "—"
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(2.dp),
            modifier = Modifier.clearAndSetSemantics { contentDescription = number?.let { "${series.rawValue}第 $it 號" } ?: series.rawValue }) {
            Text("No.", style = skinText(SkinFont.Mono(9f), p.accent))
            Text(numberText, style = skinText(SkinFont.Mono(15f), p.accent))
        }
    }
}

/** Five pips, neutral, never the accent: a risk level, and gold would read as "better". */
@Composable
private fun RiskPips(fund: Fund, text: Color) {
    val count = DexText.riskStars(fund)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp),
        modifier = Modifier.clearAndSetSemantics { contentDescription = "風險等級 ${fund.riskLevel}，依資產類型粗估，$count 格，共 5 格" }) {
        Text("風險", style = skinText(SkinFont.Mono(10f), text), modifier = Modifier.padding(end = 1.dp))
        for (i in 1..5) Box(Modifier.size(7.dp).background(if (i <= count) text else text.copy(alpha = text.alpha * 0.2f), RoundedCornerShape(1.5.dp)))
    }
}

@Composable
private fun CardWindow(
    fund: Fund, series: DexSeries, hue: Color, art: Dp, held: Boolean, stage: DexCardStage, growth: MonsterGrowth.Progress?,
    onArtMiddle: ((Float) -> Unit)?,
) {
    val skin = LocalSkin.current
    val shape: Shape = if (skin.style.button == ButtonKind.PIXEL_BLOCK) RectangleShape else RoundedCornerShape(12.dp)
    val shadow = stage == DexCardStage.SHADOW
    val scale = DexCardText.growthScale(growth?.stage)
    val glow = DexCardText.glowOpacity(growth?.stage)
    Box(
        // The window's rim in the series' colour is drawn over the picture (border draws after its content).
        Modifier.fillMaxWidth().height(art).clip(shape).background(CardDark).border(2.dp, hue, shape)
            .let { m -> if (onArtMiddle != null) m.onGloballyPositioned { onArtMiddle(it.positionInRoot().y + it.size.height / 2f) } else m },
        contentAlignment = Alignment.BottomCenter,
    ) {
        if (DexCharacters.asset(fund.id) != null) {
            CharacterArt(
                fund.id,
                Modifier.fillMaxSize().graphicsLayer { scaleX = scale; scaleY = scale; transformOrigin = TransformOrigin(0.5f, 1f) },
                foot = art * CharacterFraming.cardFoot.toFloat(), fit = CharacterFraming.Fit.upperBody, shadow = shadow,
                label = if (shadow) "還沒點亮的角色" else (DexCharacters.name(fund.id) ?: fund.id), testTag = "dex-character",
            )
            if (shadow) Box(Modifier.fillMaxSize().clearAndSetSemantics {}, contentAlignment = Alignment.Center) {
                Text("？", style = TextStyle(fontSize = (art.value * 0.4f).sp, fontWeight = FontWeight.Black, color = Color.White.copy(alpha = 0.22f)))
            }
        } else {
            SkinImage(dexArt(series), Modifier.size(96.dp).padding(bottom = 0.dp).align(Alignment.Center))
        }
        Box(Modifier.fillMaxSize().drawBehind {
            drawRect(Brush.radialGradient(listOf(hue.copy(alpha = glow), Color.Transparent), center = Offset(size.width / 2, size.height),
                radius = art.toPx() * 0.8f), blendMode = BlendMode.Screen)
        })
        Row(
            Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0f), Color.Black.copy(alpha = 0.8f))))
                .padding(start = 10.dp, end = 10.dp, top = 24.dp, bottom = 7.dp),
            verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(fund.id, style = skinText(SkinFont.Big(30f), Color.White), maxLines = 1, modifier = Modifier.testTag("dex-code"))
            Text(fund.name, style = skinText(SkinFont.Body(12f), Color.White), maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).padding(bottom = 4.dp))
        }
        if (held) {
            Text("持有中", style = TextStyle(fontSize = 10.sp, fontWeight = FontWeight.Bold, color = HeldGold),
                modifier = Modifier.align(Alignment.TopEnd).padding(8.dp).background(Color.Black.copy(alpha = 0.65f), CircleShape)
                    .border(1.dp, HeldGold.copy(alpha = 0.6f), CircleShape).padding(horizontal = 7.dp, vertical = 3.dp))
        }
        if (growth != null && growth.stage != MonsterStage.UNHELD) {
            Text(growth.stage.label, style = TextStyle(fontSize = 10.sp, fontWeight = FontWeight.Bold, color = Color.White),
                modifier = Modifier.align(Alignment.TopStart).padding(8.dp).background(Color.Black.copy(alpha = 0.65f), CircleShape)
                    .border(1.dp, hue.copy(alpha = 0.8f), CircleShape).padding(horizontal = 7.dp, vertical = 3.dp)
                    .semantics { contentDescription = "成長階段 ${growth.stage.label}" }.testTag("dex-growth-badge"))
        }
    }
}

@Composable
private fun BarRow(bar: DexBar, hue: Color, text: Color) {
    Row(
        Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = DexText.barSpoken(bar); stateDescription = bar.value }
            .testTag("dex-bar-${bar.id}"),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(bar.title, style = skinText(SkinFont.Body(11f), text), maxLines = 1, modifier = Modifier.defaultMinSize(minWidth = 52.dp))
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            for (i in 0 until 10) Box(Modifier.weight(1f).height(8.dp).background(if (i < bar.blocks) hue else text.copy(alpha = text.alpha * 0.1f), RoundedCornerShape(2.dp)))
        }
        Text(bar.value, style = skinText(SkinFont.Mono(11f), text), maxLines = 1, modifier = Modifier.defaultMinSize(minWidth = 56.dp),
            textAlign = androidx.compose.ui.text.style.TextAlign.End)
    }
}

@Composable
private fun SkillBox(fund: Fund, hue: Color, text: Color) {
    val skin = LocalSkin.current
    val shape: Shape = if (skin.style.button == ButtonKind.PIXEL_BLOCK) RectangleShape else RoundedCornerShape(10.dp)
    Column(
        Modifier.fillMaxWidth().clip(shape).background(text.copy(alpha = text.alpha * 0.07f))
            .drawBehind { drawRect(hue, size = Size(4.dp.toPx(), size.height)) }
            .padding(start = 14.dp, end = 10.dp, top = 9.dp, bottom = 9.dp)
            .semantics(mergeDescendants = true) {},
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Text("特技", style = skinText(SkinFont.Title(11f), hue))
        Text(DexText.skill(fund, AnnualFeeCatalog.bundled?.records?.get(fund.id)), style = skinText(SkinFont.Body(12f), text))
    }
}

/**
 * A slot in the skin's card shapes (iPhone `skinSlotFrame`): paper and an accent (or [rim]) edge when [filled], a dashed
 * outline when not.
 */
@Composable
fun Modifier.dexSlotFrame(filled: Boolean, fill: Color? = null, rim: Color? = null, cornerRadius: Dp = 12.dp, lineWidth: Dp = 2.dp, seed: ULong = 1uL): Modifier {
    val skin = LocalSkin.current
    val p = skin.palette
    val paper = fill ?: p.card
    val edge = if (!filled) p.dim else rim ?: (if (skin.style.button == ButtonKind.SKETCH_BOX) p.ink else p.accent)
    val dash = if (filled) null else floatArrayOf(5f, 4f)
    return when (skin.style.button) {
        ButtonKind.HEX -> skinShape(RoundedCornerShape(cornerRadius), fill = if (filled) paper else null, stroke = edge, strokeWidth = lineWidth, dash = dash)
        ButtonKind.PIXEL_BLOCK -> skinShape(RectangleShape, fill = if (filled) paper else null, stroke = edge, strokeWidth = lineWidth, dash = dash,
            shadow = if (filled) p.extra(2, p.line) else null)
        ButtonKind.PAPER_STITCH -> if (filled) {
            skinShape(RoundedCornerShape(cornerRadius), fill = paper, stroke = edge, strokeWidth = lineWidth, shadow = PaperShadow, shadowOffset = Offset(2f, 3f))
                .stitchSeam(p.dim, cornerRadius, 5.dp, 1.2.dp)
        } else stitchSeam(edge, cornerRadius, 1.dp, 1.5.dp)
        ButtonKind.SKETCH_BOX -> skinShape(sketchBoxShape(seed, 1.6f), fill = if (filled) paper else null)
            .sketchStroke(edge, seed, lineWidth, 1.6f, dash)
    }
}

/**
 * The back of a dex card (iPhone `DexCardBack`): the skin's card with its badge and 「ETF 圖鑑」. The skin's own pattern is
 * a light diagonal weave of its line colour; a back bought in 金幣商店 ([look]) fills the card instead, and the badge and
 * name then sit on a plate of the card colour so they read on any pattern.
 */
@Composable
fun DexCardBack(modifier: Modifier = Modifier, look: com.sonia.etftogo.ui.shop.CardBackLook? = null) {
    val skin = LocalSkin.current
    val p = skin.palette
    val seed = SkinSeed.of("dex-back")
    Box(
        modifier.size(260.dp, 380.dp).clearAndSetSemantics {}.dexSlotFrame(true, cornerRadius = 20.dp, lineWidth = 3.dp, seed = seed)
            .clip(skin.cardShape(20f, seed)).drawBehind {
                if (look != null) {
                    drawCardBack(look, p)
                    return@drawBehind
                }
                val step = 18.dp.toPx()
                var x = -size.height
                while (x < size.width) {
                    drawLine(p.line.copy(alpha = 0.6f), Offset(x, 0f), Offset(x + size.height, size.height), 1.5.dp.toPx())
                    drawLine(p.line.copy(alpha = 0.6f), Offset(x + size.height, 0f), Offset(x, size.height), 1.5.dp.toPx())
                    x += step
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        val plate = if (look == null) Modifier else Modifier.background(p.card.copy(alpha = 0.94f), skin.cardShape(18f, SkinSeed.of("dex-back-plate")))
            .padding(horizontal = 22.dp, vertical = 18.dp)
        Column(plate, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
            SkinImage(SkinArtName.BADGE, Modifier.size(120.dp))
            Text("ETF 圖鑑", style = skinText(SkinFont.Title(24f), p.ink))
        }
    }
}

/**
 * A small card in the book (iPhone `DexBookFace`): the light paper and accent edge when collected, a dashed outline when
 * not; a square picture (the character, a 「？」 before), No., code, name or 「？？？」, 「已下市」, and a held fund's growth.
 */
@Composable
fun DexBookFace(slot: DexBookSlot, series: DexSeries, growth: MonsterStage? = null, modifier: Modifier = Modifier) {
    val skin = LocalSkin.current
    val p = skin.palette
    val paperRgb = if (skin.lightText) skin.colors.ink else skin.colors.card
    val paper = skinColor(paperRgb)
    val text = if (slot.collected) skin.onFill(paperRgb) else p.sub
    val seed = SkinSeed.of(slot.fund.id)
    val tile = skin.cardShape(8f, seed)
    val foil = slot.stage == DexCardStage.FOIL
    Column(
        modifier.fillMaxWidth()
            .dexSlotFrame(slot.collected, fill = paper, rim = if (foil) FoilGold else null, cornerRadius = 12.dp, lineWidth = if (foil) 3.dp else 2.dp, seed = seed)
            .padding(10.dp).defaultMinSize(minHeight = 74.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        val picture = Modifier.fillMaxWidth().aspectRatio(1f).clip(tile)
        when {
            slot.collected && DexCharacters.asset(slot.fund.id) != null ->
                CharacterArt(slot.fund.id, picture, shadow = slot.stage == DexCardStage.SHADOW)
            slot.collected -> Box(picture.background(text.copy(alpha = 0.08f)).padding(14.dp), contentAlignment = Alignment.Center) {
                SkinImage(dexArt(series), Modifier.fillMaxSize())
            }
            else -> Box(picture.background(text.copy(alpha = 0.08f)), contentAlignment = Alignment.Center) {
                Text("？", style = skinText(SkinFont.Big(28f), text))
            }
        }
        Text(DexBook.slotNumber(slot.number), style = skinText(SkinFont.Mono(9f), text))
        Text(slot.fund.id, style = skinText(SkinFont.Big(22f), text), maxLines = 1)
        Text(if (slot.collected) slot.fund.name else "？？？", style = skinText(SkinFont.Body(10f), text), maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (slot.delisted) Text("已下市", style = skinText(SkinFont.Mono(9f), text.copy(alpha = 0.75f)))
        if (growth != null && growth != MonsterStage.UNHELD) Text(growth.label, style = skinText(SkinFont.Mono(9f), p.accent))
    }
}

/** A small round ‹ or › over the card's edge, in the skin's shapes (iPhone `DexArrowFace`). */
@Composable
internal fun DexArrowFace(glyph: String, seed: ULong) {
    val skin = LocalSkin.current
    val p = skin.palette
    val chrome: Modifier = when (skin.style.button) {
        ButtonKind.HEX, ButtonKind.PAPER_STITCH -> Modifier.size(32.dp).background(p.page.copy(alpha = 0.92f), CircleShape).border(1.dp, p.dim, CircleShape)
        ButtonKind.PIXEL_BLOCK -> Modifier.size(30.dp).skinShape(RectangleShape, fill = p.page, stroke = p.ink, shadow = p.extra(2, p.line), shadowOffset = Offset(2f, 2f))
        ButtonKind.SKETCH_BOX -> Modifier.size(32.dp).skinShape(com.sonia.etftogo.ui.design.sketchCircleShape(seed), fill = p.card, stroke = p.ink, strokeWidth = 1.8.dp)
    }
    Box(chrome, contentAlignment = Alignment.Center) {
        Text(glyph, style = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.Bold, color = p.ink))
    }
}

internal fun AppSkin.linkColor(): Color =
    if (style.button == ButtonKind.SKETCH_BOX) palette.ink else palette.accent
