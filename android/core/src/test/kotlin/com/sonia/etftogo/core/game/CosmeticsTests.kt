package com.sonia.etftogo.core.game

import com.sonia.etftogo.core.support.CoreJson
import com.sonia.etftogo.core.support.swiftInstant
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 金幣商店 (使用者 2026-12-06): the catalogue, buying, wearing, and what spending leaves alone. */
class CosmeticsTests {
    private val day = Instant.ofEpochSecond(1_796_000_000)

    /** Progress with `coins` coins, all of them listed by the last LEVEL×UP already. */
    private fun saver(coins: Int) = GameState(xp = coins, coins = coins, celebratedCoins = coins)

    private fun prefix(slot: CosmeticSlot): String = when (slot) {
        CosmeticSlot.CARD_FRAME -> "frame."
        CosmeticSlot.CARD_BACK -> "back."
        CosmeticSlot.LOBBY_DECOR -> "decor."
    }

    // Catalogue

    @Test fun catalogueHasSixFramesFourBacksAndFourDecorations() {
        assertEquals(6, Cosmetics.items(CosmeticSlot.CARD_FRAME).size)
        assertEquals(4, Cosmetics.items(CosmeticSlot.CARD_BACK).size)
        assertEquals(4, Cosmetics.items(CosmeticSlot.LOBBY_DECOR).size)
        assertEquals(14, Cosmetics.all.size)
        assertEquals(Cosmetics.all.size, Cosmetics.all.map { it.id }.toSet().size, "ids are unique")
        assertEquals(300, Cosmetics.all.minOf { it.price })
        assertEquals(1500, Cosmetics.all.maxOf { it.price })
        for (item in Cosmetics.all) {
            assertTrue(item.price in 300..1500, item.id)
            assertTrue(item.id.startsWith(prefix(item.slot)), item.id)
            assertEquals(item, Cosmetics.item(item.id))
            assertFalse(item.name.isEmpty(), item.id)
            assertFalse(item.summary.isEmpty(), item.id)
            assertFalse(item.summary.contains("\n"), "one line: ${item.id}")
            // Looks only: no word of strength, and nothing that ranks one look (or a fund) above another.
            for (word in listOf("推薦", "建議", "最好", "必買", "變強", "攻擊", "防禦", "速度", "訓練點")) {
                assertFalse(item.name.contains(word) || item.summary.contains(word), "${item.id}: $word")
            }
        }
        for (slot in CosmeticSlot.entries) {
            val prices = Cosmetics.items(slot).map { it.price }
            assertEquals(prices.sorted(), prices, "cheapest first")
            assertTrue(Cosmetics.items(slot).all { it.slot == slot })
        }
        assertNull(Cosmetics.item("frame.gold"), "an id this build does not sell")
    }

    /** The ids and slot keys travel in saves and syncs: renaming one would lose what was bought. */
    @Test fun idsAndSlotKeysNeverChange() {
        assertEquals(listOf(
            "frame.dots", "frame.double", "frame.ribbon", "frame.checker", "frame.vine", "frame.aurora",
            "back.plaid", "back.starry", "back.rings", "back.sunburst",
            "decor.bunting", "decor.meadow", "decor.rainbow", "decor.meteors",
        ), Cosmetics.all.map { it.id })
        assertEquals(listOf("cardFrame", "cardBack", "lobbyDecor"), CosmeticSlot.entries.map { it.rawValue })
        assertEquals(listOf("卡框", "卡背", "大廳裝飾"), CosmeticSlot.entries.map { it.title })
        assertEquals("", Cosmetics.emptySlot)
    }

    // Buying

    @Test fun buyingTakesThePriceAndKeepsTheLook() {
        var g = saver(1000)
        g.buyCosmetic("frame.dots", day).let { (next, e) -> g = next; assertNull(e) }
        assertEquals(700, g.coins)
        assertTrue(g.owns("frame.dots"))
        assertEquals(CosmeticPurchase(price = 300, at = day), g.cosmetics["frame.dots"])
        assertEquals(300, g.coinsSpent)
        assertEquals(1000, g.coinsEarned, "spending moves coins, it never changes what was earned")
        assertNull(g.equipped(CosmeticSlot.CARD_FRAME), "bought, not yet worn")
        assertEquals(1000, g.xp, "experience is untouched")
        assertEquals(0, g.trainingBalance, "coins never turn into training points")
    }

    @Test fun notEnoughCoinsAlreadyOwnedAndUnknownLeaveEverythingAsItWas() {
        var g = saver(299)
        g.buyCosmetic("frame.dots", day).let { (next, e) -> g = next; assertEquals(CosmeticError.NotEnoughCoins(need = 300, have = 299), e) }
        assertEquals(299, g.coins)
        assertTrue(g.cosmetics.isEmpty())
        assertEquals("金幣不夠：要 300 枚，現在有 299 枚。", CosmeticError.NotEnoughCoins(need = 300, have = 299).message)
        g = g.copy(coins = 300)
        g.buyCosmetic("frame.dots", day).let { (next, e) -> g = next; assertNull(e) }
        assertEquals(0, g.coins, "exactly enough")
        g = g.copy(coins = 5000)
        g.buyCosmetic("frame.dots", day).let { (next, e) -> g = next; assertEquals(CosmeticError.Owned, e) }
        assertEquals(5000, g.coins, "never charged twice")
        g.buyCosmetic("frame.gold", day).let { (next, e) -> g = next; assertEquals(CosmeticError.Unknown, e) }
        assertEquals(5000, g.coins)
        assertEquals(300, g.coinsSpent)
        val broke = GameState(coins = -5)
        assertEquals(CosmeticError.NotEnoughCoins(need = 300, have = 0), broke.buyCosmetic("frame.dots", day).second,
            "a negative balance reads as none")
        for (error in listOf(CosmeticError.Unknown, CosmeticError.Owned, CosmeticError.NotOwned, CosmeticError.NotEnoughCoins(need = 1, have = 0))) {
            assertFalse(error.message.isEmpty())
        }
    }

    // Wearing

    @Test fun equipAndUnequip() {
        var g = saver(3000)
        g.equipCosmetic("frame.dots").let { (next, e) -> g = next; assertEquals(CosmeticError.NotOwned, e) }
        g.equipCosmetic("frame.gold").let { (next, e) -> g = next; assertEquals(CosmeticError.Unknown, e) }
        assertNull(g.equipped(CosmeticSlot.CARD_FRAME))
        g = g.buyCosmetic("frame.dots", day).first
        g = g.buyCosmetic("frame.vine", day).first
        g = g.buyCosmetic("back.rings", day).first
        g.equipCosmetic("frame.dots").let { (next, e) -> g = next; assertNull(e) }
        assertEquals("frame.dots", g.equipped(CosmeticSlot.CARD_FRAME)?.id)
        g.equipCosmetic("frame.vine").let { (next, e) -> g = next; assertNull(e) }
        assertEquals("frame.vine", g.equipped(CosmeticSlot.CARD_FRAME)?.id, "one frame at a time")
        g.equipCosmetic("back.rings").let { (next, e) -> g = next; assertNull(e) }
        assertEquals("back.rings", g.equipped(CosmeticSlot.CARD_BACK)?.id, "each slot on its own")
        assertEquals("frame.vine", g.equipped(CosmeticSlot.CARD_FRAME)?.id)
        assertNull(g.equipped(CosmeticSlot.LOBBY_DECOR))
        val coins = g.coins
        g = g.unequipCosmetic(CosmeticSlot.CARD_FRAME)
        assertNull(g.equipped(CosmeticSlot.CARD_FRAME))
        assertEquals(Cosmetics.emptySlot, g.equippedCosmetics["cardFrame"], "emptied on purpose")
        assertTrue(g.owns("frame.vine"), "still owned")
        g.equipCosmetic("frame.vine").let { (next, e) -> g = next; assertNull(e, "worn again for free") }
        assertEquals(coins, g.coins)
        g = g.copy(equippedCosmetics = g.equippedCosmetics + ("cardBack" to "frame.vine"))
        assertNull(g.equipped(CosmeticSlot.CARD_BACK), "a look only counts in its own slot")
    }

    // LEVEL×UP

    @Test fun spendingNeverChangesTheCoinsLevelUpLists() {
        var g = GameState(xp = 1000, coins = 1000, celebratedCoins = 600)
        assertEquals(400, g.coinsSinceCelebration)
        g.buyCosmetic("frame.vine", day).let { (next, e) -> g = next; assertNull(e) }
        assertEquals(100, g.coins)
        assertEquals(400, g.coinsSinceCelebration, "LEVEL×UP lists the coins earned, not the balance after shopping")
        g = g.celebrate(GameRules.level(g.xp))
        assertEquals(0, g.coinsSinceCelebration)
        g = g.copy(coins = g.coins + 250)
        g.buyCosmetic("frame.dots", day).let { (next, e) -> g = next; assertNull(e) }
        assertEquals(50, g.coins)
        assertEquals(250, g.coinsSinceCelebration)
        // A damaged save's extreme figure does not trap.
        var odd = GameState(coins = 500, celebratedCoins = Int.MIN_VALUE + 10)
        odd.buyCosmetic("frame.dots", day).let { (next, e) -> odd = next; assertNull(e) }
        assertEquals(Int.MIN_VALUE, odd.celebratedCoins)
    }

    // Files

    @Test fun adoptionKeepsOnlyOwnedLooksWorn() {
        val g = saver(1000).copy(
            cosmetics = mapOf("frame.dots" to CosmeticPurchase(price = -40, at = day), "frame.future" to CosmeticPurchase(price = 700, at = day)),
            equippedCosmetics = mapOf("cardFrame" to "frame.dots", "cardBack" to "back.rings", "lobbyDecor" to Cosmetics.emptySlot),
        )
        val checked = g.checkedForAdoption()
        assertEquals(0, checked.cosmetics["frame.dots"]?.price, "no negative price")
        assertNotNull(checked.cosmetics["frame.future"], "a look a newer build sells is kept")
        assertEquals(mapOf("cardFrame" to "frame.dots", "lobbyDecor" to ""), checked.equippedCosmetics, "only owned looks stay worn")
        assertNull(checked.equipped(CosmeticSlot.CARD_BACK))
    }

    @Test fun aPurchaseFromADamagedFileReadsAsFree() {
        val json = """{"coins":10,"cosmetics":{"frame.dots":{"price":-3},"back.plaid":{"at":"x"}},"equippedCosmetics":{"cardFrame":"frame.dots"}}"""
        val g = CoreJson.decode(GameState.serializer(), json)
        assertEquals(CosmeticPurchase(price = 0, at = swiftInstant(0.0)), g.cosmetics["frame.dots"])
        assertEquals(0, g.cosmetics["back.plaid"]?.price)
        assertEquals("frame.dots", g.equipped(CosmeticSlot.CARD_FRAME)?.id)
        assertEquals(10, g.coins)
    }
}
