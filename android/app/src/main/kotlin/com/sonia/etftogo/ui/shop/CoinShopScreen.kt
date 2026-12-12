package com.sonia.etftogo.ui.shop

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sonia.etftogo.core.design.SkinArtName
import com.sonia.etftogo.core.design.SkinStyle.ButtonKind
import com.sonia.etftogo.core.game.CosmeticError
import com.sonia.etftogo.core.game.CosmeticItem
import com.sonia.etftogo.core.game.CosmeticSlot
import com.sonia.etftogo.core.game.Cosmetics
import com.sonia.etftogo.core.game.GameState
import com.sonia.etftogo.core.game.buyCosmetic
import com.sonia.etftogo.core.game.equipCosmetic
import com.sonia.etftogo.core.game.equipped
import com.sonia.etftogo.core.game.owns
import com.sonia.etftogo.core.game.unequipCosmetic
import com.sonia.etftogo.core.support.KeyValueStore
import com.sonia.etftogo.ui.design.LocalSkin
import com.sonia.etftogo.ui.design.SkinButton
import com.sonia.etftogo.ui.design.SkinCard
import com.sonia.etftogo.ui.design.SkinDivider
import com.sonia.etftogo.ui.design.SkinFont
import com.sonia.etftogo.ui.design.SkinImage
import com.sonia.etftogo.ui.design.SkinPage
import com.sonia.etftogo.ui.design.SkinPageTitle
import com.sonia.etftogo.ui.design.SkinSection
import com.sonia.etftogo.ui.design.SkinSeed
import com.sonia.etftogo.ui.design.SkinSegmented
import com.sonia.etftogo.ui.design.SkinTag
import com.sonia.etftogo.ui.design.ambientAllowed
import com.sonia.etftogo.ui.design.cardShape
import com.sonia.etftogo.ui.design.palette
import com.sonia.etftogo.ui.design.skinShape
import com.sonia.etftogo.ui.design.skinText
import com.sonia.etftogo.ui.dex.DexCard
import com.sonia.etftogo.ui.dex.DexCardBack
import com.sonia.etftogo.ui.dex.dexFacts
import com.sonia.etftogo.ui.lobby.LobbyShownStore
import com.sonia.etftogo.ui.lobby.LobbyStage
import com.sonia.etftogo.ui.lobby.LobbyStageGeometry
import com.sonia.etftogo.ui.lobby.rememberConfirm
import com.sonia.etftogo.ui.shell.LocalAppStore
import java.text.NumberFormat
import java.time.Instant
import java.util.Locale
import kotlin.math.roundToInt

/** What 金幣商店 decides without the screen, so it is unit-tested (iPhone `CoinShop`). */
object CoinShop {
    /** Said on the page (2026-12-06): coins buy looks and nothing else. */
    const val note = "造型只改變外觀：不會讓卡片變強，也不能換成錢或訓練點。"
    const val empty = "還沒有金幣也沒關係！記下每月定投、完成任務，金幣就會慢慢存起來，存夠了再來逛逛。"
    const val placeholderNote = "還沒有收集圖鑑卡，先用空白卡試穿；在 ETF 頁面收進第一張卡後，就能看到自己的卡穿上它。"

    /** What a look's row offers. */
    sealed class Offer {
        /** Owned and worn: 取下. */
        data object Wearing : Offer()
        /** Owned, not worn: 換上. */
        data object Owned : Offer()
        /** Not owned, and the coins are there: 買. */
        data object Buy : Offer()
        /** Not owned, and this many coins are missing. */
        data class Short(val missing: Int) : Offer()
    }

    fun offer(item: CosmeticItem, game: GameState): Offer {
        if (game.owns(item.id)) return if (game.equipped(item.slot)?.id == item.id) Offer.Wearing else Offer.Owned
        val have = maxOf(0, game.coins)
        return if (have >= item.price) Offer.Buy else Offer.Short(item.price - have)
    }

    /** The collected card the frame is tried on: the one collected last (a tie goes to the lower code); null before any. */
    fun previewCard(game: GameState): String? =
        game.collected.entries.maxWithOrNull(compareBy<Map.Entry<String, Instant>> { it.value }.thenByDescending { it.key })?.key

    /**
     * The lobby remembers the coins it last showed and replays only a rise; after a purchase that memory goes down by the
     * price too, so coins earned meanwhile are still replayed when the lobby comes back.
     */
    fun spendShown(price: Int, settings: KeyValueStore) {
        if (price <= 0) return
        val shown = LobbyShownStore(settings)
        val snapshot = shown.load() ?: return
        shown.save(snapshot.copy(coins = maxOf(0, snapshot.coins - price)))
    }

    fun buyTitle(item: CosmeticItem) = "用 ${item.price} 枚金幣買下"
    fun question(item: CosmeticItem) = "「${item.name}」要 ${item.price} 枚金幣，買下後馬上換上。造型只改變外觀，買了不能退回金幣。"

    /** What the preview says it shows. */
    fun caption(item: CosmeticItem?) = item?.let { "試穿：${it.name}" } ?: "目前：預設樣式"

    /** The look in the preview: the one being tried on (in this slot), else the one worn, else none (the default). */
    fun shown(slot: CosmeticSlot, trying: String?, game: GameState): CosmeticItem? =
        trying?.let(Cosmetics::item)?.takeIf { it.slot == slot } ?: game.equipped(slot)
}

/**
 * 金幣商店 (iPhone App/Shop/CoinShopView.swift, 2026-12-06): card frames, card backs and lobby decorations for coins.
 * Looks only: nothing here changes a card's battle strength, and coins never turn back into money or training points.
 * A tap on a look tries it on in the preview; buying asks first, then wears the look at once.
 */
@Composable
fun CoinShopScreen() {
    val store = LocalAppStore.current
    val p = LocalSkin.current.palette
    val skin = LocalSkin.current
    val confirm = rememberConfirm()
    val portfolio by store.data.portfolio.collectAsStateWithLifecycle()
    val game = portfolio.game ?: GameState()
    var slot by remember { mutableStateOf(CosmeticSlot.CARD_FRAME) }
    var trying by remember { mutableStateOf<String?>(null) }
    var asking by remember { mutableStateOf<CosmeticItem?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }

    /** Runs one shop rule and saves it; the rule's reason (or the save's error) shows when nothing happened. */
    fun apply(change: (GameState) -> Pair<GameState, CosmeticError?>): Boolean {
        var failure: CosmeticError? = null
        val saveError = store.data.updateGame { g -> change(g).also { failure = it.second }.first }
        if (saveError != null) { problem = saveError; return false }
        problem = failure?.message
        return failure == null
    }

    fun buy(item: CosmeticItem) {
        val done = apply { g ->
            val (bought, failure) = g.buyCosmetic(item.id, Instant.now())
            if (failure != null) g to failure else bought.equipCosmetic(item.id)
        }
        if (!done) return
        trying = null
        CoinShop.spendShown(item.price, store.data.settings)
        confirm(skin)
    }

    SkinPage(testTag = "coin-shop") {
        SkinPageTitle("金幣商店")
        Balance(maxOf(0, game.coins))
        SkinSegmented(CosmeticSlot.entries, slot, { slot = it; trying = null; problem = null }, { it.title }, tag = { "shop-tab-${it.rawValue}" })
        Preview(slot, CoinShop.shown(slot, trying, game), game)
        problem?.let { Text(it, style = skinText(SkinFont.Body(13f), p.accent), modifier = Modifier.fillMaxWidth().testTag("shop-error")) }
        if (game.coins <= 0 && game.cosmetics.isEmpty()) {
            SkinCard(Modifier.semantics(mergeDescendants = true) {}.testTag("shop-empty")) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Top) {
                    SkinImage(SkinArtName.BADGE, Modifier.size(40.dp))
                    Text(CoinShop.empty, style = skinText(SkinFont.Body(13f), p.ink))
                }
            }
        }
        SkinSection(slot.title, subtitle = "點名字可以先試穿") {
            Cosmetics.items(slot).forEachIndexed { index, item ->
                if (index > 0) SkinDivider(seed = (90 + index).toULong())
                ShopRow(item, CoinShop.offer(item, game), trying == item.id,
                    onTry = { trying = item.id; problem = null },
                    onBuy = { asking = item },
                    onEquip = { if (apply { it.equipCosmetic(item.id) }) trying = null },
                    onUnequip = { if (apply { it.unequipCosmetic(item.slot) to null }) trying = null })
            }
        }
        Text(CoinShop.note, style = skinText(SkinFont.Body(11f), p.sub), modifier = Modifier.testTag("shop-note"))
    }

    asking?.let { item ->
        AlertDialog(onDismissRequest = { asking = null }, containerColor = p.card,
            title = { Text("買下這個造型？", style = skinText(SkinFont.Title(17f), p.ink)) },
            text = { Text(CoinShop.question(item), style = skinText(SkinFont.Body(14f), p.sub)) },
            confirmButton = {
                TextButton(onClick = { asking = null; buy(item) }, modifier = Modifier.testTag("shop-confirm-buy")) {
                    Text(CoinShop.buyTitle(item), style = skinText(SkinFont.Title(15f), p.accent))
                }
            },
            dismissButton = {
                TextButton(onClick = { asking = null }, modifier = Modifier.testTag("shop-confirm-cancel")) {
                    Text("取消", style = skinText(SkinFont.Title(15f), p.ink))
                }
            },
            modifier = Modifier.testTag("shop-confirm"))
    }
}

/** The coins there are, at the top of the shop. */
@Composable
private fun Balance(coins: Int) {
    val p = LocalSkin.current.palette
    val text = NumberFormat.getIntegerInstance(Locale.TAIWAN).format(coins)
    SkinCard(Modifier.clearAndSetSemantics { contentDescription = "我的金幣 $text" }.testTag("shop-balance")) {
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
            SkinImage(SkinArtName.DIVIDENDS, Modifier.size(44.dp))
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("我的金幣", style = skinText(SkinFont.Title(14f), p.sub))
                Text(text, style = skinText(SkinFont.Big(26f), p.ink), maxLines = 1)
            }
        }
    }
}

/** One look: its name and line (a tap tries it on), and what can be done with it. */
@Composable
private fun ShopRow(item: CosmeticItem, offer: CoinShop.Offer, trying: Boolean, onTry: () -> Unit, onBuy: () -> Unit, onEquip: () -> Unit, onUnequip: () -> Unit) {
    val p = LocalSkin.current.palette
    val coin: @Composable () -> Unit = { SkinImage(SkinArtName.DIVIDENDS, Modifier.size(16.dp)) }
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).defaultMinSize(minHeight = 44.dp).clickable(role = Role.Button, onClickLabel = "在上面試穿", onClick = onTry)
            .testTag("shop-item-${item.id}"), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(item.name, style = skinText(SkinFont.Body(15f), p.ink))
                if (trying) Text("試穿中", style = skinText(SkinFont.Mono(10f), p.accent))
            }
            Text(item.summary, style = skinText(SkinFont.Body(11f), p.sub))
        }
        when (offer) {
            CoinShop.Offer.Wearing -> Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                SkinTag("使用中")
                SkinButton("取下", onUnequip, primary = false, horizontal = 14.dp, modifier = Modifier.testTag("shop-unequip-${item.id}"))
            }
            CoinShop.Offer.Owned -> SkinButton("換上", onEquip, horizontal = 16.dp, modifier = Modifier.testTag("shop-equip-${item.id}"))
            CoinShop.Offer.Buy -> SkinButton("${item.price}", onBuy, horizontal = 14.dp, leading = coin,
                modifier = Modifier.semantics { contentDescription = "用 ${item.price} 枚金幣買${item.name}" }.testTag("shop-buy-${item.id}"))
            is CoinShop.Offer.Short -> Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                SkinButton("${item.price}", onBuy, primary = false, enabled = false, horizontal = 14.dp, leading = coin,
                    modifier = Modifier.semantics { contentDescription = "${item.name}，${item.price} 枚金幣，還差 ${offer.missing} 枚" }.testTag("shop-buy-${item.id}"))
                Text("還差 ${offer.missing} 枚", style = skinText(SkinFont.Mono(10f), p.sub), modifier = Modifier.clearAndSetSemantics {})
            }
        }
    }
}

/** Lays [content] out at [width] and shows it scaled by [scale] from its top-left corner, taking only the scaled room. */
private fun Modifier.scaledFrom(width: Dp, scale: Float): Modifier = layout { measurable, _ ->
    val placeable = measurable.measure(Constraints.fixedWidth(width.roundToPx()))
    layout((placeable.width * scale).roundToInt(), (placeable.height * scale).roundToInt()) {
        placeable.placeWithLayer(0, 0) { scaleX = scale; scaleY = scale; transformOrigin = TransformOrigin(0f, 0f) }
    }
}

/** The try-on: the frame on the player's own card collected last, the back as the reveal shows it, the decoration on a small lobby stage. */
@Composable
private fun Preview(slot: CosmeticSlot, item: CosmeticItem?, game: GameState) {
    val p = LocalSkin.current.palette
    SkinCard(Modifier.testTag("shop-preview")) {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            when (slot) {
                CosmeticSlot.CARD_FRAME -> FramePreview(CardFrameLook.of(item?.id), game)
                CosmeticSlot.CARD_BACK -> Box(Modifier.scaledFrom(260.dp, 0.6f)) { DexCardBack(look = CardBackLook.of(item?.id)) }
                CosmeticSlot.LOBBY_DECOR -> StagePreview(LobbyDecorLook.of(item?.id))
            }
            Text(CoinShop.caption(item), style = skinText(SkinFont.Body(12f), p.sub), modifier = Modifier.testTag("shop-preview-caption"))
        }
    }
}

/** The frame on the card collected last; before any card, on a blank card with a word on where cards come from. */
@Composable
private fun FramePreview(look: CardFrameLook?, game: GameState) {
    val store = LocalAppStore.current
    val p = LocalSkin.current.palette
    val code = CoinShop.previewCard(game)
    if (code == null) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            CardPlaceholder(look)
            Text(CoinShop.placeholderNote, style = skinText(SkinFont.Body(11f), p.sub), textAlign = TextAlign.Center)
        }
        return
    }
    val catalog by store.market.catalog.collectAsStateWithLifecycle()
    val ranking = remember(catalog) { store.dexFacts() to store.market.dexFunds }
    val fund = store.market.dexFund(code)
    val portfolio by store.data.portfolio.collectAsStateWithLifecycle()
    Box(Modifier.scaledFrom(300.dp, 0.72f).clearAndSetSemantics { contentDescription = "試穿的卡片：${fund.id}" }) {
        DexCard(fund, ranking.first, ranking.second, art = 140.dp, held = portfolio.holdings.any { it.symbol == fund.id },
            stage = store.data.dexLook(fund.id), cosmeticFrame = look)
    }
}

/** A blank card in the skin's card shape, to try a frame on before any card is collected (iPhone `CardPlaceholder`). */
@Composable
private fun CardPlaceholder(look: CardFrameLook?) {
    val skin = LocalSkin.current
    val p = skin.palette
    val seed = SkinSeed.of("shop-placeholder")
    val shape: Shape = when (skin.style.button) {
        ButtonKind.HEX -> androidx.compose.foundation.shape.RoundedCornerShape(20.dp)
        ButtonKind.PIXEL_BLOCK -> RectangleShape
        ButtonKind.PAPER_STITCH -> androidx.compose.foundation.shape.RoundedCornerShape(16.dp)
        ButtonKind.SKETCH_BOX -> com.sonia.etftogo.ui.design.sketchBoxShape(seed, 2f)
    }
    Box(Modifier.cardFrame(look, seed).clearAndSetSemantics {}) {
        Column(Modifier.size(150.dp, 210.dp).skinShape(shape, fill = p.card, stroke = p.dim, strokeWidth = 2.dp, dash = floatArrayOf(5f, 4f)),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterVertically)) {
            SkinImage(SkinArtName.BADGE, Modifier.size(64.dp))
            Text("圖鑑卡", style = skinText(SkinFont.Title(15f), p.sub))
        }
    }
}

/** A small lobby stage wearing the decoration, moving only when the lobby's own would (iPhone `CoinShopStagePreview`). */
@Composable
private fun StagePreview(look: LobbyDecorLook?) {
    val skin = LocalSkin.current
    val shape = skin.cardShape(16f, SkinSeed.of("shop-stage"))
    val moving = ambientAllowed()
    Box(Modifier.scaledFrom(340.dp, 0.7f).clip(shape).background(skin.palette.page, shape)
        .clearAndSetSemantics { contentDescription = if (look == null) "大廳：預設樣式" else "大廳裝飾試穿" }) {
        LobbyStage(moving, null, Modifier.height(LobbyStageGeometry.height.dp), decoration = look)
    }
}
