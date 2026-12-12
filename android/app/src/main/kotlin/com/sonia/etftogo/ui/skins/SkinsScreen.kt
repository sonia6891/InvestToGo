package com.sonia.etftogo.ui.skins

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.ui.layout.layout
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PageSize
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sonia.etftogo.core.design.SkinArtName
import com.sonia.etftogo.core.design.SkinStyle
import com.sonia.etftogo.core.design.SkinUnlock
import com.sonia.etftogo.core.game.GameRules
import com.sonia.etftogo.core.game.GameState
import com.sonia.etftogo.lock.MascotPicture
import com.sonia.etftogo.nav.Feature
import com.sonia.etftogo.nav.LocalNavigator
import com.sonia.etftogo.ui.design.AppSkin
import com.sonia.etftogo.ui.design.AppSkins
import com.sonia.etftogo.ui.design.DecorPage
import com.sonia.etftogo.ui.design.LocalSkin
import com.sonia.etftogo.ui.design.SkinButton
import com.sonia.etftogo.ui.design.SkinDecor
import com.sonia.etftogo.ui.design.SkinFont
import com.sonia.etftogo.ui.design.SkinImage
import com.sonia.etftogo.ui.design.SkinPage
import com.sonia.etftogo.ui.design.SkinStage
import com.sonia.etftogo.ui.design.SkinTag
import com.sonia.etftogo.ui.design.SkinTheme
import com.sonia.etftogo.ui.design.palette
import com.sonia.etftogo.ui.design.rememberReduceMotion
import com.sonia.etftogo.ui.design.skinText
import com.sonia.etftogo.ui.design.stitchSeam
import com.sonia.etftogo.ui.lobby.rememberConfirm
import com.sonia.etftogo.ui.shell.LocalAppStore
import kotlinx.coroutines.launch
import kotlin.math.absoluteValue

// 外觀主題 (iPhone App/Skins/SkinCarousel.swift `SkinsView`, spec 5.13): the five skins as cards, then the focused
// one's name, status, a sentence, the style badges and one button. Holding a card tries the skin on full screen until
// the finger lifts; only 「換上這套」 changes the app.

/** Where a skin stands for this player (iPhone `SkinStatus`): worn now, free to put on, or locked behind something. */
sealed class SkinStatus {
    data object Wearing : SkinStatus()
    data object Unlocked : SkinStatus()
    data class NeedsLevel(val level: Int) : SkinStatus()
    data object NeedsMember : SkinStatus()
    data object NeedsAchievement : SkinStatus()

    /** The tag under the name, e.g. 「LV.5 已解鎖 · 你是 LV.7」. */
    fun tag(skin: AppSkin, level: Int, member: Boolean, achievements: Set<String> = emptySet()): String = when (this) {
        Wearing -> if (skin.unlock == SkinUnlock.Free) "預設外觀主題 · 使用中" else "使用中"
        Unlocked -> when (val unlock = skin.unlock) {
            SkinUnlock.Free -> "預設外觀主題 · 已解鎖"
            is SkinUnlock.Level -> if (member && level < unlock.level) "會員 · 已解鎖" else "LV.${unlock.level} 已解鎖 · 你是 LV.$level"
            SkinUnlock.Member -> "會員 · 已解鎖"
            is SkinUnlock.Achievement -> if (member && unlock.id !in achievements) "會員 · 已解鎖" else "除息季成就 · 已解鎖"
        }
        is NeedsLevel -> "LV.${this.level} 解鎖 · 你是 LV.$level"
        NeedsMember -> "會員專屬"
        NeedsAchievement -> "7–9 月記一筆配息解鎖"
    }

    /** The short caption under a style badge. */
    val caption: String get() = when (this) {
        Wearing -> "使用中"
        Unlocked -> "已解鎖"
        is NeedsLevel -> "LV.$level"
        NeedsMember -> "會員"
        NeedsAchievement -> "除息季"
    }

    /** The one button's words (iPhone `applyButton`). */
    val button: String get() = when (this) {
        Wearing -> "← 滑動試穿 →"
        Unlocked -> "換上這套"
        is NeedsLevel -> "去升級"
        NeedsMember -> "看會員"
        NeedsAchievement -> "看成就"
    }

    companion object {
        fun of(skin: AppSkin, current: String, level: Int, member: Boolean, achievements: Set<String>): SkinStatus = when {
            skin.id == current -> Wearing
            AppSkins.isUnlocked(skin, level, member, achievements) -> Unlocked
            skin.unlock is SkinUnlock.Level -> NeedsLevel((skin.unlock as SkinUnlock.Level).level)
            skin.unlock is SkinUnlock.Achievement -> NeedsAchievement
            else -> NeedsMember
        }

        /** One sentence about the look, under the name (iPhone `Skin.pitch`). */
        fun pitch(id: String): String = when (id) {
            "voxel" -> "方塊疊出來的世界，硬陰影配 8-bit 的「叮」。"
            "stitch" -> "牛皮紙剪貼，一圈縫線，硬幣被縫進寶箱。"
            "sketch" -> "白紙上的鉛筆塗鴉，最安靜的一套。"
            "harvest" -> "剪紙稻穗配米白紙底，風一吹就輕輕擺動。"
            else -> "啞光黑黏土配漆金，金幣掉進寶箱。"
        }
    }
}

private val cardWidth = 176.dp
private val cardHeight = 300.dp

@Composable
fun SkinsScreen() {
    val store = LocalAppStore.current
    val nav = LocalNavigator.current
    val p = LocalSkin.current.palette
    val worn by store.data.skin.collectAsStateWithLifecycle()
    val portfolio by store.data.portfolio.collectAsStateWithLifecycle()
    val access by store.membership.access.collectAsStateWithLifecycle()
    val confirm = rememberConfirm()
    val haptics = LocalHapticFeedback.current
    val reduce = rememberReduceMotion()
    val scope = rememberCoroutineScope()
    val order = AppSkins.carouselOrder
    val game = portfolio.game ?: GameState()
    val level = GameRules.level(game.xp)
    val member = access.wearsMemberSkins
    val achievements = game.unlocked.keys
    // The card in the middle starts on the skin being worn (LEVEL×UP's 「去換上」 wears it before opening this page).
    val pager = rememberPagerState(initialPage = order.indexOf(worn.id).coerceAtLeast(0)) { order.size }
    val focused = AppSkins.named(order[pager.currentPage])
    val status = SkinStatus.of(focused, worn.id, level, member, achievements)
    var tryOn by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(pager) { snapshotFlow { pager.currentPage }.collect { haptics.performHapticFeedback(HapticFeedbackType.SegmentTick) } }
    DisposableEffect(Unit) { onDispose { tryOn = null } }

    fun turnTo(index: Int) = scope.launch { if (reduce) pager.scrollToPage(index) else pager.animateScrollToPage(index) }

    SkinPage(testTag = "skins") {
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("外觀主題", style = skinText(SkinFont.Title(30f), p.ink))
            Text("SKINS", style = skinText(SkinFont.Mono(11f), p.sub).copy(letterSpacing = 1.5.sp), modifier = Modifier.padding(bottom = 6.dp))
        }
        // The page's side padding would cut the neighbours off: the carousel runs to the screen edges.
        BoxWithConstraints(Modifier.fillMaxWidth().layout { measurable, constraints ->
            val extra = 32.dp.roundToPx()
            val placeable = measurable.measure(constraints.copy(minWidth = constraints.maxWidth + extra, maxWidth = constraints.maxWidth + extra))
            layout(constraints.maxWidth, placeable.height) { placeable.place(-extra / 2, 0) }
        }) {
            val side = ((maxWidth - cardWidth) / 2).coerceAtLeast(0.dp)
            HorizontalPager(pager, Modifier.fillMaxWidth().height(cardHeight + 20.dp).testTag("skin-carousel"),
                contentPadding = PaddingValues(horizontal = side, vertical = 10.dp), pageSize = PageSize.Fixed(cardWidth), pageSpacing = 16.dp,
                beyondViewportPageCount = 2) { page ->
                val item = AppSkins.named(order[page])
                val offset = ((pager.currentPage - page) + pager.currentPageOffsetFraction).coerceIn(-1f, 1f)
                SkinCard(item, centred = page == pager.currentPage, onHold = { tryOn = it }, onTryOn = { tryOn = if (tryOn == item.id) null else item.id },
                    modifier = Modifier.graphicsLayer {
                        val s = 1f - 0.14f * offset.absoluteValue
                        scaleX = s; scaleY = s
                        rotationZ = if (reduce) 0f else -offset * 9f
                    })
            }
        }
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            PageDots(order, pager.currentPage)
            Text(focused.name, style = skinText(SkinFont.Title(28f), p.ink), modifier = Modifier.testTag("skin-name"))
            val tag = status.tag(focused, level, member, achievements)
            SkinTag(tag, Modifier.clearAndSetSemantics { contentDescription = tag }.testTag("skin-status"))
            Text(SkinStatus.pitch(focused.id), style = skinText(SkinFont.Body(13f), p.sub), textAlign = TextAlign.Center)
            Badges(order, pager.currentPage, worn.id, level, member, achievements) { index ->
                turnTo(index)
            }
            SkinButton(status.button, onClick = {
                when (status) {
                    SkinStatus.Wearing -> turnTo((pager.currentPage + 1) % order.size)
                    // The new skin answers with its own sound and touch (spec 7.1).
                    SkinStatus.Unlocked -> { confirm(focused); store.data.selectSkin(focused.id); nav.toLobby() }
                    // Levels come from the lobby's monthly quests and the DCA streak.
                    is SkinStatus.NeedsLevel -> nav.toLobby()
                    // 外觀主題 is opened from 會員, one step back.
                    SkinStatus.NeedsMember -> nav.back()
                    // 除息季 lives on the wall of achievements.
                    SkinStatus.NeedsAchievement -> nav.open(Feature.ACHIEVEMENTS)
                }
            }, primary = status == SkinStatus.Unlocked, modifier = Modifier.padding(top = 4.dp).testTag("skin-apply"))
        }
    }
    tryOn?.let { TryOnPreview(AppSkins.named(it)) { tryOn = null } }
}

/** One dot per skin, the focused one long, and 「n / m」. */
@Composable
private fun PageDots(order: List<String>, index: Int) {
    val p = LocalSkin.current.palette
    Row(Modifier.clearAndSetSemantics { contentDescription = "第 ${index + 1} 套，共 ${order.size} 套" }, verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp)) {
        order.forEachIndexed { i, _ ->
            val width by animateDpAsState(if (i == index) 18.dp else 7.dp, label = "dot")
            Box(Modifier.size(width, 7.dp).background(if (i == index) p.accent else p.line, RoundedCornerShape(50)))
        }
        Text("${index + 1} / ${order.size}", style = skinText(SkinFont.Mono(11f), p.sub), modifier = Modifier.padding(start = 6.dp))
    }
}

/** The five style badges, each in its own skin's drawing on its own page colour; tapping one turns to its card. */
@Composable
private fun Badges(order: List<String>, index: Int, current: String, level: Int, member: Boolean, achievements: Set<String>, onPick: (Int) -> Unit) {
    val p = LocalSkin.current.palette
    val haptics = LocalHapticFeedback.current
    Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
        order.forEachIndexed { i, id ->
            val item = AppSkins.named(id)
            val on = i == index
            val status = SkinStatus.of(item, current, level, member, achievements)
            Column(Modifier.clickable(role = Role.Button) { onPick(i); haptics.performHapticFeedback(HapticFeedbackType.SegmentTick) }
                .clearAndSetSemantics { contentDescription = "${item.name}，${status.caption}"; role = Role.Button; selected = on }
                .testTag("skin-badge-$id"), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(7.dp)) {
                Box(Modifier.border(if (on) 2.dp else 0.dp, if (on) p.ink else Color.Transparent, RoundedCornerShape(19.dp)).padding(3.dp)
                    .size(56.dp).background(item.palette.page, RoundedCornerShape(16.dp))
                    .border(1.5.dp, p.line, RoundedCornerShape(16.dp)), contentAlignment = Alignment.Center) {
                    SkinTheme(item) { SkinImage(SkinArtName.BADGE, Modifier.size(42.dp)) }
                }
                Text(status.caption, style = skinText(SkinFont.Mono(10f), if (on) p.ink else p.sub))
            }
        }
    }
}

/**
 * A card: the lobby in miniature in its own skin (the page colour and decoration, the monster on that skin's stage, the
 * four lobby entries in its own art and font). Holding it for 0.35 s tries the skin on until the finger lifts.
 */
@Composable
private fun SkinCard(item: AppSkin, centred: Boolean, onHold: (String?) -> Unit, onTryOn: () -> Unit, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(28.dp)
    val stitch = item.style.button == SkinStyle.ButtonKind.PAPER_STITCH
    SkinTheme(item) {
        val p = LocalSkin.current.palette
        Box(modifier.size(cardWidth, cardHeight).shadow(16.dp, shape, ambientColor = Color.Black.copy(alpha = 0.35f), spotColor = Color.Black.copy(alpha = 0.35f))
            .clip(shape).background(p.page)
            .then(if (stitch) Modifier.stitchSeam(p.dim, 22.dp, 7.dp, 1.5.dp) else Modifier)
            .border(if (centred) 3.dp else 0.dp, if (centred) Color.White else Color.Transparent, shape)
            .pointerInput(item.id) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    // Lifted, or taken by the carousel's scroll, before 0.35 s: no try-on.
                    val early = withTimeoutOrNull(350L) {
                        while (true) {
                            val event = awaitPointerEvent()
                            if (event.changes.none { it.pressed } || event.changes.any { it.isConsumed }) return@withTimeoutOrNull true
                        }
                    }
                    if (early == null) {
                        onHold(item.id)
                        do { val event = awaitPointerEvent() } while (event.changes.any { it.pressed })
                        onHold(null)
                    }
                }
            }
            .semantics {
                contentDescription = "${item.name}外觀主題的大廳，長按可以全螢幕試穿"
                customActions = listOf(CustomAccessibilityAction("試穿") { onTryOn(); true })
            }
            .testTag("skin-card-${item.id}")) {
            MiniLobby()
        }
    }
}

/** The lobby in miniature, in whatever skin is provided (iPhone `MiniLobby`). */
@Composable
private fun MiniLobby() {
    val p = LocalSkin.current.palette
    Column(Modifier.fillMaxSize().clearAndSetSemantics {}) {
        Box(Modifier.fillMaxWidth().height(210.dp), contentAlignment = Alignment.Center) {
            SkinDecor(DecorPage.LOBBY, Modifier.fillMaxSize())
            SkinStage(128.dp) { MascotPicture(Modifier.padding(8.dp)) }
        }
        Box(Modifier.padding(horizontal = 12.dp).fillMaxWidth().height(1.dp).background(p.line))
        Row(Modifier.fillMaxWidth().weight(1f).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            listOf(Feature.FIND, Feature.DIVIDENDS, Feature.POCKET, Feature.TOOLS).forEach { entry ->
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    SkinImage(entry.art, Modifier.size(30.dp))
                    Text(entry.title, style = skinText(SkinFont.Title(9f), p.ink), maxLines = 1)
                }
            }
        }
    }
}

/**
 * Holding a card: the whole screen in that skin, above the game bar, with the decoration, the monster, a tag and a
 * button, changing nothing (iPhone `TryOnPreview`). A popup window that takes no focus, so the finger that holds the
 * card keeps its touch; lifting it puts the page back. TalkBack's 「試穿」 opens it and a tap closes it.
 */
@Composable
private fun TryOnPreview(skin: AppSkin, onEnd: () -> Unit) {
    Popup(properties = PopupProperties(focusable = false, clippingEnabled = false), onDismissRequest = onEnd) {
        SkinTheme(skin) {
            val p = LocalSkin.current.palette
            Box(Modifier.fillMaxSize().background(p.page).clickable(onClickLabel = "結束試穿", onClick = onEnd)
                .semantics { contentDescription = "正在試穿${skin.name}" }.testTag("skin-try-on"), contentAlignment = Alignment.Center) {
                SkinDecor(DecorPage.LOBBY, Modifier.fillMaxSize())
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(18.dp)) {
                    Text("試穿中", style = skinText(SkinFont.Mono(11f), p.sub).copy(letterSpacing = 1.5.sp))
                    SkinStage(250.dp) { MascotPicture(Modifier.padding(18.dp)) }
                    Text(skin.name, style = skinText(SkinFont.Title(34f), p.ink))
                    SkinTag("放開就還原")
                    SkinButton("換上這套", onClick = {}, modifier = Modifier.clearAndSetSemantics {})
                }
            }
        }
    }
}
