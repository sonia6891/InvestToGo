package com.sonia.etftogo.ui.shell

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.sonia.etftogo.core.design.SkinStyle.QuickKind
import com.sonia.etftogo.nav.Feature
import com.sonia.etftogo.ui.design.LocalSkin
import com.sonia.etftogo.ui.design.RegularHexagonShape
import com.sonia.etftogo.ui.design.SkinFont
import com.sonia.etftogo.ui.design.SkinImage
import com.sonia.etftogo.ui.design.Spacing
import com.sonia.etftogo.ui.design.onFill
import com.sonia.etftogo.ui.design.palette
import com.sonia.etftogo.ui.design.sketchCircleShape
import com.sonia.etftogo.ui.design.skinShape
import com.sonia.etftogo.ui.design.skinText
import com.sonia.etftogo.ui.design.stitchSeam
import com.sonia.etftogo.ui.design.PaperShadow

/**
 * The bar under every feature screen (iPhone `GameBottomBar`, spec 4.3 as changed 2026-12-07). Middle: the skin's big
 * button with a house and 「大廳」 (`bar-lobby`). Left: 「‹ 上一頁」 below a feature's first page (`bar-back`). Right: the
 * page's name with 「▴」 (`bar-title`), which opens the quick pick to switch feature and dims the screen. Drawn over the
 * screen at the bottom; screens keep `LocalGameBarSpace` clear (SkinPage does).
 */
@Composable
fun BoxScope.GameBottomBar(title: String, onLobby: () -> Unit, onPick: (Feature) -> Unit, onBack: (() -> Unit)?) {
    val skin = LocalSkin.current
    val p = skin.palette
    var open by rememberSaveable { mutableStateOf(false) }
    // The system back closes the quick pick first, instead of leaving the page under it.
    androidx.activity.compose.BackHandler(enabled = open) { open = false }
    AnimatedVisibility(open, Modifier.matchParentSize(), enter = fadeIn(), exit = fadeOut()) {
        QuickPick(onClose = { open = false }) { open = false; onPick(it) }
    }
    Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth()) {
        Spacer(Modifier.fillMaxWidth().height(Spacing.gameBarFade).background(Brush.verticalGradient(listOf(p.page.copy(alpha = 0f), p.page))))
        Row(
            Modifier.fillMaxWidth().background(p.page).navigationBarsPadding().height(Spacing.gameBar).padding(horizontal = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.width(96.dp), contentAlignment = Alignment.CenterStart) {
                if (onBack != null) {
                    Text("‹ 上一頁", style = skinText(SkinFont.Body(14f), p.ink),
                        modifier = Modifier.defaultMinSize(80.dp, Spacing.touch).clickable(role = Role.Button) { open = false; onBack() }
                            .semantics { contentDescription = "上一頁" }.testTag("bar-back").padding(vertical = 12.dp))
                }
            }
            Spacer(Modifier.weight(1f))
            Box(Modifier.clickable(role = Role.Button) { open = false; onLobby() }.semantics { contentDescription = "回大廳" }.testTag("bar-lobby")) {
                LobbyHomeButton()
            }
            Spacer(Modifier.weight(1f))
            Box(Modifier.width(96.dp), contentAlignment = Alignment.CenterEnd) {
                Row(
                    Modifier.defaultMinSize(minHeight = Spacing.touch).clickable(role = Role.Button) { open = !open }
                        .semantics { contentDescription = title; stateDescription = if (open) "收起功能選單" else "切換到其他功能" }
                        .testTag("bar-title"),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(Modifier.border(1.dp, p.sub.copy(alpha = 0.6f), CircleShape).padding(horizontal = 10.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(title, style = skinText(SkinFont.Body(13f), p.ink), maxLines = 1)
                        Text(if (open) "▾" else "▴", style = skinText(SkinFont.Body(10f), p.ink))
                    }
                }
            }
        }
    }
}

/** The quick pick (iPhone `QuickPick`): the screen dims and the five features come up as discs; `quick-<feature>`. */
@Composable
private fun QuickPick(onClose: () -> Unit, onPick: (Feature) -> Unit) {
    val p = LocalSkin.current.palette
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.55f)).clickable(onClick = onClose)) {
        Row(
            Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = Spacing.gameBar + 24.dp).fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
        ) {
            Feature.entries.forEach { feature ->
                Column(
                    Modifier.clickable(role = Role.Button) { onPick(feature) }.testTag("quick-${feature.rawValue}"),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(Modifier.size(56.dp).background(p.card, CircleShape), contentAlignment = Alignment.Center) {
                        SkinImage(feature.art, Modifier.size(38.dp))
                    }
                    Text(feature.title, style = skinText(SkinFont.Body(12f), Color.White), modifier = Modifier.padding(top = 4.dp))
                }
            }
        }
    }
}

/**
 * The lobby button in the skin's style (iPhone `LobbyHomeButton`, `style.quick`): a gold hexagon (black-gold), a pink
 * block with a frame and hard shadow (pixel), a red paper disc with a seam (stitch, 收成), a hand-drawn yellow circle
 * (sketch), with a house and 「大廳」 on it.
 */
@Composable
fun LobbyHomeButton() {
    val skin = LocalSkin.current
    val p = skin.palette
    val chrome = when (skin.style.quick) {
        QuickKind.GOLD_HEX -> Modifier.size(66.dp, 60.dp).skinShape(RegularHexagonShape, fill = p.accent)
        QuickKind.PINK_BLOCK -> Modifier.size(58.dp).skinShape(RectangleShape, fill = p.accent, stroke = p.ink, strokeWidth = 3.dp,
            shadow = p.extra(2, p.line), shadowOffset = Offset(5f, 5f))
        QuickKind.STITCH_DISC -> Modifier.size(62.dp).skinShape(CircleShape, fill = p.accent, shadow = PaperShadow.copy(alpha = 0.3f), shadowOffset = Offset(3f, 4f))
            .stitchSeam(p.card, 0.dp, 8.dp, 2.dp, circle = true)
        QuickKind.SKETCH_DOT -> Modifier.size(58.dp).skinShape(sketchCircleShape(58uL), fill = p.accent, stroke = p.ink, strokeWidth = 2.5.dp)
    }
    val ink = skin.onFill(skin.colors.accent)
    Box(Modifier.size(66.dp, 62.dp), contentAlignment = Alignment.Center) {
        Box(chrome)
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Spacer(Modifier.size(20.dp, 17.dp).drawBehind { drawPath(housePath(size.width, size.height), ink) })
            Text("大廳", style = skinText(SkinFont.Title(11f), ink))
        }
    }
}

private fun housePath(w: Float, h: Float) = Path().apply {
    moveTo(w / 2, 0f); lineTo(w, h * 0.48f); lineTo(w * 0.86f, h * 0.48f); lineTo(w * 0.86f, h)
    lineTo(w * 0.6f, h); lineTo(w * 0.6f, h * 0.66f); lineTo(w * 0.4f, h * 0.66f); lineTo(w * 0.4f, h)
    lineTo(w * 0.14f, h); lineTo(w * 0.14f, h * 0.48f); lineTo(0f, h * 0.48f); close()
}
