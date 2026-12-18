package com.sonia.etftogo.ui.lobby

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitLongPressOrCancellation
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.gestures.snapping.SnapPosition
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.sonia.etftogo.core.design.SkinArtName
import com.sonia.etftogo.core.game.GameState
import com.sonia.etftogo.core.game.checkedIn
import com.sonia.etftogo.core.game.gameDay
import com.sonia.etftogo.core.game.unseenBattles
import com.sonia.etftogo.nav.AppRoute
import com.sonia.etftogo.nav.Feature
import com.sonia.etftogo.ui.design.AppSkin
import com.sonia.etftogo.ui.design.LocalSkin
import com.sonia.etftogo.ui.design.SkinCard
import com.sonia.etftogo.ui.design.SkinFont
import com.sonia.etftogo.ui.design.SkinImage
import com.sonia.etftogo.ui.design.palette
import com.sonia.etftogo.ui.design.sharedImage
import com.sonia.etftogo.ui.design.skinText
import kotlinx.coroutines.launch
import java.time.Instant
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Everything the lobby's bottom bar holds (iPhone `DockItem`, 使用者 2026-12-13, the nav redesign): a bar that scrolls left
 * and right four at a time; a long press lifts any of them up onto 「我的常用」 under the stage. The tools come first and the
 * game after them (使用者: 「我們不是遊戲，只是看起來很像遊戲的存股」).
 */
enum class DockItem(val raw: String, val title: String) {
    FIND("find", "找 ETF"), DIVIDENDS("dividends", "配息"), POCKET("pocket", "怪獸"), TOOLS("tools", "工具"),
    // AI 助手 is the fifth, so its edge shows on the bar's first page (使用者 2026-12-19: the AI tools were too hard to find).
    AI("ai", "AI 助手"),
    COMPARE("compare", "三檔比較"), REMINDERS("reminders", "提醒中心"), GOAL("goal", "領息目標"), COMBO("combo", "組合試算"),
    DIVCAL("divcal", "配息行事曆"), CALC("calc", "定期定額"), DEX("dex", "圖鑑"), ACHIEVEMENTS("achievements", "成就"),
    BATTLE("battle", "對戰"), SHOP("shop", "金幣商店"), MEMBER("member", "訂閱"),
    SKINS("skins", "外觀主題"), BACKUP("backup", "備份");

    /** The black-gold skin's 3D object, standing on its own with no tile behind it (使用者 2026-12-13: every icon 3D; later the same day: take the frames off). */
    val tile: String get() = when (this) {
        REMINDERS -> "Dock/tile_reminder"
        MEMBER -> "Dock/tile_crown"
        SKINS -> "Dock/tile_skin"
        else -> "Dock/tile_$raw"
    }

    /** The other skins draw the nearest object of their own set. */
    val art: SkinArtName get() = when (this) {
        FIND -> SkinArtName.FIND
        DIVIDENDS, DIVCAL, SHOP -> SkinArtName.DIVIDENDS
        POCKET -> SkinArtName.POCKET_ICON
        TOOLS -> SkinArtName.TOOLS
        COMPARE -> SkinArtName.FEES
        REMINDERS -> SkinArtName.REMINDER
        GOAL, BATTLE -> SkinArtName.GOAL
        COMBO, CALC -> SkinArtName.CALC
        DEX -> SkinArtName.BADGE
        ACHIEVEMENTS -> SkinArtName.ACHIEVEMENTS
        AI -> SkinArtName.HERO_DOLLAR
        MEMBER, SKINS -> SkinArtName.CROWN
        BACKUP -> SkinArtName.IMPORT_DOC
    }

    /** Where a tap goes. */
    sealed interface Target {
        /** A feature's first screen. */
        data class OfFeature(val feature: Feature) : Target
        /** A screen on its own with the lobby one step back (LOBBY-BAR-TITLE). */
        data class Lobby(val route: AppRoute) : Target
        /** A screen inside a feature, the feature's first screen under it. */
        data class Inside(val feature: Feature, val route: AppRoute) : Target
    }

    val target: Target get() = when (this) {
        FIND -> Target.OfFeature(Feature.FIND)
        DIVIDENDS -> Target.OfFeature(Feature.DIVIDENDS)
        POCKET -> Target.OfFeature(Feature.POCKET)
        TOOLS -> Target.OfFeature(Feature.TOOLS)
        ACHIEVEMENTS -> Target.OfFeature(Feature.ACHIEVEMENTS)
        COMPARE -> Target.Inside(Feature.TOOLS, AppRoute.Comparison)
        REMINDERS -> Target.Lobby(AppRoute.Reminders)
        GOAL -> Target.Inside(Feature.TOOLS, AppRoute.Goal)
        COMBO -> Target.Inside(Feature.TOOLS, AppRoute.Combo)
        DIVCAL -> Target.Inside(Feature.DIVIDENDS, AppRoute.DividendCalendar)
        CALC -> Target.Inside(Feature.TOOLS, AppRoute.Calculator)
        DEX -> Target.Lobby(AppRoute.DexBook)
        BATTLE -> Target.Lobby(AppRoute.BattleHome)
        SHOP -> Target.Inside(Feature.TOOLS, AppRoute.CoinShop)
        AI -> Target.Inside(Feature.TOOLS, AppRoute.AskPocket)
        MEMBER -> Target.Lobby(AppRoute.Member)
        SKINS -> Target.Lobby(AppRoute.Skins)
        BACKUP -> Target.Inside(Feature.TOOLS, AppRoute.Backup)
    }

    companion object {
        /** 「我的常用」 for someone who never changed it (the approved mock). */
        val defaultFavorites = listOf(DEX, COMPARE, DIVCAL, ACHIEVEMENTS)
        /** 「最多 8 個」: two rows of four. */
        const val maxFavorites = 8
        /** The bar shows four at a time, with a sliver of the fifth so it reads as more to the right. */
        const val perPage = 4
        const val sliver = 0.35f

        fun of(raw: String): DockItem? = entries.firstOrNull { it.raw == raw }

        /** The bar's items in order. AI 助手 only when the AI tools lead somewhere (iPhone `showsAITools`). */
        fun bar(showsAI: Boolean): List<DockItem> = entries.filter { it != AI || showsAI }

        /**
         * 「我的常用」 as stored: ids joined by commas. Unknown ids are dropped, repeats kept once, at most [maxFavorites].
         * Nothing stored yet reads as the defaults; an emptied list stays empty.
         */
        fun favorites(stored: String?, showsAI: Boolean): List<DockItem> {
            // Never changed: the defaults, with AI 助手 first where its tools lead somewhere.
            if (stored == null) return if (showsAI) listOf(AI) + defaultFavorites else defaultFavorites
            return stored.split(",").mapNotNull(::of).distinct().filter { it != AI || showsAI }.take(maxFavorites)
        }

        fun encode(list: List<DockItem>): String = list.joinToString(",") { it.raw }

        /** [list] with [item] put before [before] (at the end when null), moved if it was there; unchanged past [maxFavorites]. */
        fun inserting(item: DockItem, before: DockItem?, list: List<DockItem>): List<DockItem> {
            val out = list.filter { it != item }.toMutableList()
            if (out.size >= maxFavorites) return list
            val i = before?.let { out.indexOf(it) } ?: -1
            if (i >= 0) out.add(i, item) else out.add(item)
            return out
        }

        /**
         * 底部列和「我的常用」上的紅點（iPhone `DockItem.badges`）。成就：上次看成就牆以後新達成的。對戰：還沒看的對戰，今天還沒
         * 簽到時再加 1（使用者 2026-12-13 導覽改版：每日簽到和每日一題從大廳的每日卡移到對戰頁最上面，紅點也跟著移到這裡）。
         * 開 App 就會簽到，所以簽到那一個只會出現在 App 一直開著跨過一天的時候。紀錄還沒讀到時（[recordsReady] false）遊戲讀起來是
         * 空的，簽到不算：不能為一個很可能已經做過的簽到亮紅點。
         */
        fun badges(achievements: Int, game: GameState, now: Instant, recordsReady: Boolean): Map<DockItem, Int> {
            val checkInWaiting = recordsReady && !game.checkedIn(gameDay(now))
            return mapOf(ACHIEVEMENTS to maxOf(0, achievements), BATTLE to game.unseenBattles + (if (checkInWaiting) 1 else 0))
        }

        /** What TalkBack hears: the name, and how many new things wait. */
        fun spoken(item: DockItem, count: Int): String = when {
            count <= 0 -> item.title
            item == ACHIEVEMENTS -> "${item.title}，$count 個新成就"
            else -> "${item.title}，$count 個新項目"
        }

        /** The page the bar is on: the first item in view, by pages; the last page once it can go no further. */
        fun page(firstItem: Float, pages: Int, atEnd: Boolean): Int =
            if (atEnd) pages - 1 else (firstItem / perPage).roundToInt().coerceIn(0, maxOf(0, pages - 1))
    }
}

/** The skins whose items are drawn with the 3D dock pictures. */
fun AppSkin.dockArt(): Boolean = id == "blackgold"

/** An item's picture: the black-gold skin's 3D object, or the worn skin's own object. */
@Composable
fun DockIcon(item: DockItem, modifier: Modifier = Modifier) {
    val skin = LocalSkin.current
    val tile = if (skin.dockArt()) sharedImage(item.tile) else null
    if (tile != null) Image(painterResource(tile), null, modifier, contentScale = ContentScale.Fit)
    else SkinImage(item.art, modifier.padding(4.dp))
}

/** Where a long press lifted an item from. */
enum class DragFrom { BAR, FAVORITES }

/**
 * An item being carried from the bar (or within 「我的常用」) to 「我的常用」 (iPhone `.draggable` / `.dropDestination`):
 * where the finger is, in root coordinates, and where the card and its slots are, to know where it lands.
 */
@Stable
class DockDrag {
    var item by mutableStateOf<DockItem?>(null); private set
    var from by mutableStateOf(DragFrom.BAR); private set
    var at by mutableStateOf(Offset.Zero); private set
    var moved by mutableStateOf(false); private set
    var card by mutableStateOf(Rect.Zero)
    val slots = mutableStateMapOf<DockItem, Rect>()
    private var travelled = 0f

    val overCard: Boolean get() = item != null && moved && card.contains(at)

    fun start(item: DockItem, from: DragFrom, at: Offset) { this.item = item; this.from = from; this.at = at; moved = false; travelled = 0f }
    fun move(by: Offset, slop: Float) { at += by; travelled += by.getDistance(); if (travelled > slop) moved = true }
    fun clear() { item = null; moved = false }

    /** The item it would go before if let go now: the slot under the finger (none over its own slot or empty card). */
    fun before(): DockItem? = slots.entries.firstOrNull { it.value.contains(at) }?.key
}

/**
 * A long press lifts the item; moved, it is carried and let go ([onEnd] with moved = true); let go where it was, its
 * menu opens instead ([onEnd] with moved = false). Taps and sideways scrolls pass through untouched. Put it after the
 * item's `clickable`, so the finger's release after a long press does not also count as a tap.
 */
fun Modifier.dockDrag(item: DockItem, from: DragFrom, drag: DockDrag, onEnd: (moved: Boolean) -> Unit): Modifier = composed {
    var bounds by remember { mutableStateOf(Rect.Zero) }
    val slop = LocalViewConfiguration.current.touchSlop
    onGloballyPositioned { bounds = it.boundsInRoot() }.pointerInput(item, from) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            val long = awaitLongPressOrCancellation(down.id) ?: return@awaitEachGesture
            long.consume()
            drag.start(item, from, bounds.topLeft + long.position)
            drag(long.id) { change -> drag.move(change.positionChange(), slop); change.consume() }
            currentEvent.changes.forEach { it.consume() }
            val moved = drag.moved
            onEnd(moved)
        }
    }
}

/** The bar's numbers (iPhone `LobbyDockBar`), in dp. */
object DockGeometry {
    const val icon = 56f
    const val arrow = 26f
    const val favoriteIcon = 54f
}

/**
 * The bottom bar (iPhone `LobbyDockBar`): every item in a row that scrolls sideways and settles on whole items, with ‹ ›
 * over the edges while there is more that way (a tap moves four) and a dot per page under it. A long press lifts an
 * item; carried onto 「我的常用」 it is added there, let go in place it opens a small menu with 加到我的常用.
 */
@Composable
fun LobbyDockBar(
    items: List<DockItem>, badges: Map<DockItem, Int>, favorites: List<DockItem>, drag: DockDrag,
    menu: DockItem?, onMenu: (DockItem?) -> Unit, open: (DockItem) -> Unit, addFavorite: (DockItem) -> Unit, onDragEnd: () -> Unit,
) {
    val p = LocalSkin.current.palette
    val pages = maxOf(1, ceil(items.size / DockItem.perPage.toDouble()).toInt())
    val state = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    BoxWithConstraints(Modifier.fillMaxWidth().height((DockGeometry.icon + 26 + 14).dp).testTag("lobby-dock")) {
        val itemWidth = (maxWidth - (2 * DockGeometry.arrow).dp) / (DockItem.perPage + DockItem.sliver)
        val itemPx = with(density) { itemWidth.toPx() }
        LazyRow(Modifier.fillMaxWidth().height((DockGeometry.icon + 26).dp), state = state,
            flingBehavior = rememberSnapFlingBehavior(state, SnapPosition.Start),
            contentPadding = PaddingValues(horizontal = DockGeometry.arrow.dp)) {
            itemsIndexed(items, key = { _, it -> it.raw }) { _, item ->
                Box(Modifier.width(itemWidth)) {
                    BarCell(item, badges[item] ?: 0, favorites, drag, open, addFavorite, onDragEnd, onMenu = { onMenu(item) })
                    DropdownMenu(menu == item, { onMenu(null) }, containerColor = p.card) {
                        when {
                            item in favorites -> DropdownMenuItem({ Text("✓ 已在我的常用", style = skinText(SkinFont.Body(14f), p.sub)) }, {}, enabled = false)
                            favorites.size < DockItem.maxFavorites -> DropdownMenuItem({ Text("＋ 加到我的常用", style = skinText(SkinFont.Body(14f), p.ink)) },
                                { onMenu(null); addFavorite(item) }, modifier = Modifier.testTag("dock-add-${item.raw}"))
                            else -> DropdownMenuItem({ Text("我的常用已滿 ${DockItem.maxFavorites} 個", style = skinText(SkinFont.Body(14f), p.sub)) }, {}, enabled = false)
                        }
                    }
                }
            }
        }
        val first = state.firstVisibleItemIndex + state.firstVisibleItemScrollOffset / maxOf(1f, itemPx)
        if (state.canScrollBackward) Arrow(left = true, Modifier.align(Alignment.TopStart)) {
            scope.launch { state.animateScrollToItem(maxOf(0, first.roundToInt() - DockItem.perPage)) }
        }
        if (state.canScrollForward) Arrow(left = false, Modifier.align(Alignment.TopEnd)) {
            scope.launch { state.animateScrollToItem(minOf(items.size - 1, first.roundToInt() + DockItem.perPage)) }
        }
        val current = DockItem.page(first, pages, atEnd = !state.canScrollForward && state.canScrollBackward)
        Row(Modifier.align(Alignment.BottomCenter).clearAndSetSemantics { }, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            repeat(pages) { i ->
                Box(Modifier.width(if (i == current) 14.dp else 5.dp).height(5.dp).background(p.accent.copy(alpha = if (i == current) 1f else 0.3f), RoundedCornerShape(50)))
            }
        }
    }
}

@Composable
private fun Arrow(left: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val p = LocalSkin.current.palette
    Box(modifier.width(DockGeometry.arrow.dp).height((DockGeometry.icon + 20).dp)
        .background(Brush.horizontalGradient(if (left) listOf(p.page, p.page.copy(alpha = 0f)) else listOf(p.page.copy(alpha = 0f), p.page)))
        .clickable(role = Role.Button, onClick = onClick)
        .clearAndSetSemantics { contentDescription = if (left) "上一頁" else "下一頁"; role = Role.Button; onClick { onClick(); true } }
        .testTag(if (left) "dock-prev" else "dock-next"), contentAlignment = Alignment.Center) {
        Text(if (left) "‹" else "›", style = skinText(SkinFont.Title(22f), p.accent))
    }
}

@Composable
private fun BarCell(item: DockItem, badge: Int, favorites: List<DockItem>, drag: DockDrag, open: (DockItem) -> Unit,
                    addFavorite: (DockItem) -> Unit, onDragEnd: () -> Unit, onMenu: () -> Unit) {
    val p = LocalSkin.current.palette
    val lifted = drag.item == item && drag.from == DragFrom.BAR && drag.moved
    Column(Modifier.fillMaxWidth()
        .clickable(role = Role.Button) { open(item) }
        .dockDrag(item, DragFrom.BAR, drag) { moved -> if (moved) onDragEnd() else { drag.clear(); onMenu() } }
        .alpha(if (lifted) 0.35f else 1f)
        .clearAndSetSemantics {
            contentDescription = DockItem.spoken(item, badge); role = Role.Button
            onClick { open(item); true }
            if (item !in favorites && favorites.size < DockItem.maxFavorites)
                customActions = listOf(CustomAccessibilityAction("加到我的常用") { addFavorite(item); true })
        // 對戰沿用 iPhone 的識別碼 dock-battle（以前每日卡上的對戰按鈕叫 lobby-battle）。
        }.testTag(if (item == DockItem.BATTLE) "dock-battle" else "lobby-${item.raw}"),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Box {
            DockIcon(item, Modifier.size(DockGeometry.icon.dp))
            LobbyShortcut.badgeText(badge)?.let { LobbyBadge(it, Modifier.align(Alignment.TopEnd).offset(2.dp, (-2).dp)) }
        }
        Text(item.title, style = skinText(SkinFont.Title(12f), p.ink), maxLines = 1, overflow = TextOverflow.Clip)
    }
}

/**
 * 「我的常用」 under the stage (iPhone `FavoritesCard`): the items a person carried up from the bar, floating gently over a
 * soft shadow. 「編輯」 makes them wiggle with a − to take one off; any of them can be carried to a new place; an item
 * carried up from the bar lands where it is let go.
 */
@Composable
fun FavoritesCard(
    items: List<DockItem>, badges: Map<DockItem, Int>, floating: Boolean, still: Boolean, drag: DockDrag,
    menu: DockItem?, onMenu: (DockItem?) -> Unit, open: (DockItem) -> Unit, update: (List<DockItem>) -> Unit, onDragEnd: () -> Unit,
) {
    val skin = LocalSkin.current
    val p = skin.palette
    var editing by remember { mutableStateOf(false) }
    val clock by com.sonia.etftogo.ui.design.rememberClock((floating || editing) && !still)
    val time = clock.toDouble()
    Box(Modifier.fillMaxWidth().onGloballyPositioned { drag.card = it.boundsInRoot() }.testTag("lobby-favorites")) {
        SkinCard(Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("我的常用", style = skinText(SkinFont.Title(14f), p.ink))
                    Spacer(Modifier.weight(1f))
                    Text(if (editing) "完成" else "編輯", style = skinText(SkinFont.Title(12f), p.accent),
                        modifier = Modifier.defaultMinSize(minHeight = 32.dp, minWidth = 44.dp).clickable(role = Role.Button) { editing = !editing }
                            .padding(top = 8.dp).testTag("favorites-edit"))
                }
                if (items.isEmpty() && !editing) {
                    Box(Modifier.fillMaxWidth().height((DockGeometry.favoriteIcon + 24).dp), contentAlignment = Alignment.Center) {
                        Text("長按底部的圖示，拉到這裡", style = skinText(SkinFont.Body(12f), p.sub))
                    }
                } else {
                    val cells: List<DockItem?> = items + if (editing && items.size < DockItem.maxFavorites) listOf(null) else emptyList()
                    cells.chunked(4).forEach { row ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            row.forEach { item ->
                                Box(Modifier.weight(1f)) {
                                    if (item == null) EmptySlot()
                                    else {
                                        val index = items.indexOf(item)
                                        Slot(item, index, badges[item] ?: 0, editing, if (floating && !editing && !still) time else null,
                                            if (editing && !still) time else null, drag, open, onDragEnd,
                                            remove = { update(items.filter { it != item }) }, onMenu = { onMenu(item) })
                                        DropdownMenu(menu == item, { onMenu(null) }, containerColor = p.card) {
                                            DropdownMenuItem({ Text("－ 從我的常用拿掉", style = skinText(SkinFont.Body(14f), p.down)) },
                                                { onMenu(null); update(items.filter { it != item }) })
                                        }
                                    }
                                }
                            }
                            repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
                if (editing) Text("長按底部的圖示拉上來，最多 ${DockItem.maxFavorites} 個", style = skinText(SkinFont.Body(11f), p.sub))
            }
        }
        // The card lights up with a dashed edge while an item is carried over it.
        if (drag.overCard) Canvas(Modifier.matchParentSize()) {
            drawRoundRect(p.accent, cornerRadius = CornerRadius(22.dp.toPx()),
                style = Stroke(2.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx()))))
        }
    }
}

@Composable
private fun Slot(item: DockItem, index: Int, badge: Int, editing: Boolean, floatTime: Double?, wiggleTime: Double?, drag: DockDrag,
                 open: (DockItem) -> Unit, onDragEnd: () -> Unit, remove: () -> Unit, onMenu: () -> Unit) {
    val p = LocalSkin.current.palette
    val lifted = drag.item == item && drag.from == DragFrom.FAVORITES && drag.moved
    val turn = wiggleTime?.let { 2.2f * sin(2 * PI * (it * 3.2 + index * 0.29)).toFloat() } ?: 0f
    Box(Modifier.fillMaxWidth().onGloballyPositioned { drag.slots[item] = it.boundsInRoot() }) {
        Column(Modifier.fillMaxWidth()
            .clickable(role = Role.Button) { if (!editing) open(item) }
            .dockDrag(item, DragFrom.FAVORITES, drag) { moved -> if (moved) onDragEnd() else { drag.clear(); onMenu() } }
            .graphicsLayer { rotationZ = turn }
            .alpha(if (lifted) 0.35f else 1f)
            .clearAndSetSemantics {
                contentDescription = DockItem.spoken(item, badge); role = Role.Button
                onClick { if (!editing) open(item); true }
                customActions = listOf(CustomAccessibilityAction("從我的常用拿掉") { remove(); true })
            }.testTag("favorite-${item.raw}"),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Box {
                FloatingIcon(floatTime, phase = index * 0.37) { DockIcon(item, Modifier.size(DockGeometry.favoriteIcon.dp)) }
                if (!editing) LobbyShortcut.badgeText(badge)?.let { LobbyBadge(it, Modifier.align(Alignment.TopEnd).offset(2.dp, (-2).dp)) }
            }
            Text(item.title, style = skinText(SkinFont.Title(12f), p.ink), maxLines = 1, overflow = TextOverflow.Clip)
        }
        if (editing) Box(Modifier.align(Alignment.TopStart).offset((-2).dp, (-8).dp).size(36.dp)
            .clickable(role = Role.Button, onClick = remove)
            .clearAndSetSemantics { contentDescription = "從我的常用拿掉${item.title}"; role = Role.Button; onClick { remove(); true } }
            .testTag("favorite-remove-${item.raw}"), contentAlignment = Alignment.Center) {
            Box(Modifier.size(22.dp).background(p.sub, CircleShape), contentAlignment = Alignment.Center) {
                Box(Modifier.width(10.dp).height(2.5.dp).background(p.page, RoundedCornerShape(50)))
            }
        }
    }
}

@Composable
private fun EmptySlot() {
    val p = LocalSkin.current.palette
    Column(Modifier.fillMaxWidth().clearAndSetSemantics { }, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(Modifier.padding(top = 3.dp).size(DockGeometry.favoriteIcon.dp).drawBehind {
            drawRoundRect(p.sub.copy(alpha = 0.6f), cornerRadius = CornerRadius(14.dp.toPx()),
                style = Stroke(1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx()))))
        }, contentAlignment = Alignment.Center) {
            Text("+", style = skinText(SkinFont.Title(20f), p.sub))
        }
        Spacer(Modifier.height(6.dp))
        Text("放這裡", style = skinText(SkinFont.Body(11f), p.sub))
    }
}

/** The float's numbers (iPhone `FloatingIcon`): how far it rises, one rise and sink in seconds. */
object FloatingGeometry {
    const val lift = 4f
    const val period = 2.6
    /** How high it is at [time]: 0 at rest, 1 at the top. */
    fun rise(time: Double, phase: Double): Double = (1 - cos(2 * PI * (time / period + phase))) / 2
}

/**
 * An icon hovering over a soft shadow (iPhone `FloatingIcon`): it rises and sinks a few dp on a slow beat ([time]), and
 * its shadow on the card shrinks and fades as it rises. Still, resting a little above its shadow, when [time] is null.
 */
@Composable
fun FloatingIcon(time: Double?, phase: Double, content: @Composable () -> Unit) {
    val up = time?.let { FloatingGeometry.rise(it, phase) }?.toFloat() ?: 0.3f
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.offset(y = (-3 - FloatingGeometry.lift * up).dp)) { content() }
        Canvas(Modifier.offset(y = 1.dp).size(40.dp, 8.dp)) {
            val w = 34.dp.toPx() * (1 - 0.22f * up)
            val h = 6.dp.toPx()
            val c = Offset(size.width / 2, size.height / 2)
            drawOval(Brush.radialGradient(listOf(Color.Black.copy(alpha = 0.4f - 0.18f * up), Color.Black.copy(alpha = 0f)), c, w / 2),
                Offset(c.x - w / 2, c.y - h / 2), Size(w, h))
        }
    }
}

/** The small round 通知 and 設定 buttons' pictures, drawn in [color]: a bell or a gear. */
@Composable
fun CornerGlyph(bell: Boolean, color: Color, modifier: Modifier) {
    Canvas(modifier) {
        val w = size.width; val h = size.height
        if (bell) {
            val body = Path().apply {
                moveTo(w * 0.18f, h * 0.74f)
                lineTo(w * 0.82f, h * 0.74f)
                lineTo(w * 0.72f, h * 0.6f)
                lineTo(w * 0.72f, h * 0.42f)
                cubicTo(w * 0.72f, h * 0.24f, w * 0.62f, h * 0.17f, w * 0.5f, h * 0.17f)
                cubicTo(w * 0.38f, h * 0.17f, w * 0.28f, h * 0.24f, w * 0.28f, h * 0.42f)
                lineTo(w * 0.28f, h * 0.6f)
                close()
            }
            drawPath(body, color)
            drawCircle(color, w * 0.07f, Offset(w / 2, h * 0.12f))
            drawCircle(color, w * 0.09f, Offset(w / 2, h * 0.83f))
        } else {
            val c = Offset(w / 2, h / 2)
            for (i in 0 until 8) rotate(i * 45f, c) {
                drawRect(color, Offset(c.x - w * 0.08f, h * 0.06f), Size(w * 0.16f, h * 0.2f))
            }
            drawCircle(color, w * 0.24f, c, style = Stroke(w * 0.16f))
        }
    }
}

/** The ghost of the carried item, under the finger. */
@Composable
fun DockGhost(drag: DockDrag, origin: Offset) {
    val item = drag.item ?: return
    if (!drag.moved) return
    val density = LocalDensity.current
    val half = with(density) { (DockGeometry.icon / 2).dp.toPx() }
    Box(Modifier.offset { androidx.compose.ui.unit.IntOffset((drag.at.x - origin.x - half).roundToInt(), (drag.at.y - origin.y - half * 1.4f).roundToInt()) }
        .size(DockGeometry.icon.dp).graphicsLayer { scaleX = 1.12f; scaleY = 1.12f; alpha = 0.92f }
        .clearAndSetSemantics { }) {
        DockIcon(item, Modifier.size(DockGeometry.icon.dp))
    }
}
