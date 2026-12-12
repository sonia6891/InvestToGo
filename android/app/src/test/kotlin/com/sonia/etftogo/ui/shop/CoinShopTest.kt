package com.sonia.etftogo.ui.shop

import com.sonia.etftogo.core.game.CosmeticSlot
import com.sonia.etftogo.core.game.Cosmetics
import com.sonia.etftogo.core.game.GameState
import com.sonia.etftogo.core.game.LobbySnapshot
import com.sonia.etftogo.core.game.buyCosmetic
import com.sonia.etftogo.core.game.equipCosmetic
import com.sonia.etftogo.core.support.MemoryKeyValueStore
import com.sonia.etftogo.ui.lobby.LobbyShownStore
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 金幣商店 as on the iPhone (`CoinShop`, CosmeticRendering's looks and motion). */
class CoinShopTest {
    private val now = Instant.parse("2026-12-13T00:00:00Z")
    private val dots = Cosmetics.item("frame.dots")!!

    @Test fun offers() {
        assertEquals(CoinShop.Offer.Short(300), CoinShop.offer(dots, GameState()))
        assertEquals(CoinShop.Offer.Short(100), CoinShop.offer(dots, GameState(coins = 200)))
        assertEquals(CoinShop.Offer.Buy, CoinShop.offer(dots, GameState(coins = 300)))
        val bought = GameState(coins = 300).buyCosmetic(dots.id, now).first
        assertEquals(CoinShop.Offer.Owned, CoinShop.offer(dots, bought))
        assertEquals(CoinShop.Offer.Wearing, CoinShop.offer(dots, bought.equipCosmetic(dots.id).first))
        assertEquals(CoinShop.Offer.Short(300), CoinShop.offer(dots, GameState(coins = -5)), "a negative balance counts as none")
    }

    @Test fun thePreviewCardIsTheOneCollectedLast() {
        assertNull(CoinShop.previewCard(GameState()))
        val g = GameState(collected = mapOf("0050" to now, "0056" to now.plusSeconds(10), "00878" to now.plusSeconds(10)))
        assertEquals("0056", CoinShop.previewCard(g), "a tie goes to the lower code")
    }

    @Test fun wordsAndTheShownLook() {
        assertEquals("用 300 枚金幣買下", CoinShop.buyTitle(dots))
        assertEquals("「點點框」要 300 枚金幣，買下後馬上換上。造型只改變外觀，買了不能退回金幣。", CoinShop.question(dots))
        assertEquals("試穿：點點框", CoinShop.caption(dots))
        assertEquals("目前：預設樣式", CoinShop.caption(null))
        assertEquals("造型只改變外觀：不會讓卡片變強，也不能換成錢或訓練點。", CoinShop.note)
        val worn = GameState(coins = 300).buyCosmetic(dots.id, now).first.equipCosmetic(dots.id).first
        assertEquals(dots, CoinShop.shown(CosmeticSlot.CARD_FRAME, null, worn))
        assertEquals("frame.aurora", CoinShop.shown(CosmeticSlot.CARD_FRAME, "frame.aurora", worn)?.id)
        assertNull(CoinShop.shown(CosmeticSlot.CARD_BACK, "frame.aurora", worn), "a try-on from another slot is not shown")
    }

    @Test fun aPurchaseLowersTheLobbysMemoryOfItsCoins() {
        val settings = MemoryKeyValueStore()
        CoinShop.spendShown(300, settings)
        assertNull(LobbyShownStore(settings).load(), "nothing remembered, nothing to lower")
        LobbyShownStore(settings).save(LobbySnapshot(xp = 10, coins = 500, month = "2026-12", quests = emptySet()))
        CoinShop.spendShown(300, settings)
        assertEquals(200, LobbyShownStore(settings).load()?.coins)
        CoinShop.spendShown(900, settings)
        assertEquals(0, LobbyShownStore(settings).load()?.coins)
    }

    @Test fun everyLookInTheCatalogueIsDrawn() {
        val drawn = CardFrameLook.entries.map { it.id } + CardBackLook.entries.map { it.id } + LobbyDecorLook.entries.map { it.id }
        assertEquals(Cosmetics.all.map { it.id }.toSet(), drawn.toSet())
        assertNull(CardFrameLook.of("frame.unknown"))
        val worn = GameState(coins = 9999).buyCosmetic("decor.rainbow", now).first.equipCosmetic("decor.rainbow").first
        assertEquals(LobbyDecorLook.RAINBOW, LobbyDecorLook.of(worn))
        assertNull(CardBackLook.of(worn))
    }

    @Test fun motionRestsWhenStill() {
        assertEquals(0.0, CosmeticMotion.sway(5.0, still = true))
        assertEquals(1.0, CosmeticMotion.breeze(5.0, still = true))
        assertEquals(0.3, CosmeticMotion.rainbowGlow(5.0, still = true))
        assertEquals(0.0, CosmeticMotion.auroraTurn(0.0))
        assertEquals(180.0, CosmeticMotion.auroraTurn(7.0), 1e-9)
        assertEquals(CosmeticMotion.auroraTurn(1.0), CosmeticMotion.auroraTurn(15.0), 1e-9)
        val rest = (0..2).map { CosmeticMotion.meteor(it, 0.0, still = true) }
        assertTrue(rest[0].opacity > 0 && rest[1].opacity > 0)
        assertEquals(0.0, rest[2].opacity, "at rest the third meteor is not shown")
        assertEquals(CosmeticMotion.Meteor(56f, -120f, 0.85), rest[0])
        assertEquals(0.0, CosmeticMotion.meteor(0, 3.0, still = false).opacity, "between flights a meteor is not seen")
        assertEquals(153.43, CosmeticMotion.meteorAngle, 0.01)
    }
}
