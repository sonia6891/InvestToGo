@file:OptIn(ExperimentalSerializationApi::class, InternalSerializationApi::class)

package com.sonia.etftogo.core.game

import com.sonia.etftogo.core.support.CoreJson
import com.sonia.etftogo.core.support.SwiftDate
import com.sonia.etftogo.core.support.swiftInstant
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.InternalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.KeepGeneratedSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.SerialKind
import kotlinx.serialization.descriptors.buildSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import java.time.Instant

// 金幣商店: coins buy looks and nothing else — card frames, card backs and lobby decorations. Nothing here is read by
// the battle rules (`Battle`, `BattleMoves`, `Training`), so a look never makes a card stronger, and nothing turns coins
// back into money or training points. Coins already held are kept as they are.

/** Where a look is worn. The raw value is the key of `GameState.equippedCosmetics` and travels in saves and syncs. */
@Serializable
enum class CosmeticSlot(val rawValue: String, val title: String) {
    @SerialName("cardFrame") CARD_FRAME("cardFrame", "卡框"),
    @SerialName("cardBack") CARD_BACK("cardBack", "卡背"),
    @SerialName("lobbyDecor") LOBBY_DECOR("lobbyDecor", "大廳裝飾"),
}

/** One look the shop sells. `id` is saved in progress and synced between phones, so it never changes once shipped. */
data class CosmeticItem(
    val id: String,
    val slot: CosmeticSlot,
    val name: String,
    /** One short line under the name. */
    val summary: String,
    /** In coins. */
    val price: Int,
)

/** A look that was bought: what it cost then and when. Kept per item, so a merge of two phones can tell them apart. */
@Serializable(with = CosmeticPurchaseSerializer::class)
@KeepGeneratedSerializer
data class CosmeticPurchase(val price: Int, val at: SwiftDate)

/**
 * A purchase from a damaged or partial file reads as free and as bought at the reference date (2001-01-01), rather than
 * failing the whole progress.
 */
object CosmeticPurchaseSerializer : KSerializer<CosmeticPurchase> {
    private val plain = CosmeticPurchase.generatedSerializer()
    // Not a class descriptor: `StrictShape` would refuse `"at":"x"` before this decoder could read it as Swift's `try?` does.
    override val descriptor: SerialDescriptor = buildSerialDescriptor("com.sonia.etftogo.core.game.CosmeticPurchase", SerialKind.CONTEXTUAL)
    override fun serialize(encoder: Encoder, value: CosmeticPurchase) = plain.serialize(encoder, value)
    override fun deserialize(decoder: Decoder): CosmeticPurchase {
        val obj = (decoder as JsonDecoder).decodeJsonElement() as? JsonObject ?: throw SerializationException("purchase is not an object")
        fun <T> lenient(key: String, serializer: KSerializer<T>): T? = try {
            obj[key]?.takeIf { it !is JsonNull }?.let { CoreJson.decode(serializer, it) }
        } catch (_: Exception) {
            null
        }
        return CosmeticPurchase(
            price = maxOf(0, lenient("price", Int.serializer()) ?: 0),
            at = lenient("at", Double.serializer())?.let(::swiftInstant) ?: swiftInstant(0.0),
        )
    }
}

object Cosmetics {
    /** The catalogue, by slot and then by price. Six frames, four backs, four decorations; 300 to 1,500 coins. */
    val all: List<CosmeticItem> = listOf(
        CosmeticItem("frame.dots", CosmeticSlot.CARD_FRAME, "點點框", "一圈小圓點，簡單又可愛。", 300),
        CosmeticItem("frame.double", CosmeticSlot.CARD_FRAME, "雙線框", "內外兩條細線，像精裝書的封面。", 400),
        CosmeticItem("frame.ribbon", CosmeticSlot.CARD_FRAME, "緞帶框", "斜紋緞帶繞卡片一圈。", 500),
        CosmeticItem("frame.checker", CosmeticSlot.CARD_FRAME, "格紋框", "一格一格的棋盤邊。", 700),
        CosmeticItem("frame.vine", CosmeticSlot.CARD_FRAME, "藤蔓框", "細細的藤蔓繞一圈，長出小葉子。", 900),
        CosmeticItem("frame.aurora", CosmeticSlot.CARD_FRAME, "極光框", "顏色會慢慢流動的光邊。", 1500),
        CosmeticItem("back.plaid", CosmeticSlot.CARD_BACK, "格紋卡背", "交錯的格紋布。", 400),
        CosmeticItem("back.starry", CosmeticSlot.CARD_BACK, "星空卡背", "滿天的小星星。", 600),
        CosmeticItem("back.rings", CosmeticSlot.CARD_BACK, "漣漪卡背", "一圈一圈往外擴散。", 800),
        CosmeticItem("back.sunburst", CosmeticSlot.CARD_BACK, "放射卡背", "從中間放射出去的光芒。", 1100),
        CosmeticItem("decor.bunting", CosmeticSlot.LOBBY_DECOR, "彩旗串", "台子上方掛起一串小旗子。", 500),
        CosmeticItem("decor.meadow", CosmeticSlot.LOBBY_DECOR, "小花園", "台子後面冒出小花小草。", 700),
        CosmeticItem("decor.rainbow", CosmeticSlot.LOBBY_DECOR, "彩虹", "存股獸背後一道淡淡的彩虹。", 1000),
        CosmeticItem("decor.meteors", CosmeticSlot.LOBBY_DECOR, "流星雨", "偶爾有流星劃過天空。", 1300),
    )

    /** The catalogue's item with this id; null for an id this build does not sell (one a newer build added). */
    fun item(id: String): CosmeticItem? = all.firstOrNull { it.id == id }

    /** One slot's items, cheapest first. */
    fun items(slot: CosmeticSlot): List<CosmeticItem> =
        all.filter { it.slot == slot }.sortedWith(compareBy<CosmeticItem> { it.price }.thenBy { it.id })

    /** What `GameState.equippedCosmetics` holds for a slot emptied on purpose: the default look. */
    const val emptySlot = ""
}

/** Why a shop action did not happen. Returned rather than thrown, like `TrainingError`. */
sealed class CosmeticError {
    data object Unknown : CosmeticError()
    data object Owned : CosmeticError()
    data object NotOwned : CosmeticError()
    data class NotEnoughCoins(val need: Int, val have: Int) : CosmeticError()

    val message: String get() = when (this) {
        Unknown -> "找不到這個造型，更新 App 後再試試。"
        Owned -> "已經買過了，直接換上就好。"
        NotOwned -> "還沒有這個造型，買下來才能換上。"
        is NotEnoughCoins -> "金幣不夠：要 $need 枚，現在有 $have 枚。"
    }
}

/** Every coin spent in the shop: the prices of the looks owned. Derived, so it can never disagree with them. */
val GameState.coinsSpent: Int get() = Training.saturatingSum(cosmetics.values.map { maxOf(0, it.price) })

/** Every coin earned: what is held plus what was spent. Spending never changes this, so it is what a merge compares. */
val GameState.coinsEarned: Int get() = Training.saturatingSum(listOf(coins, coinsSpent))

fun GameState.owns(id: String): Boolean = id in cosmetics

/**
 * The look worn in a slot: a catalogue item of that slot that is owned; null for the default look (nothing worn, emptied
 * on purpose, or an id this build does not know).
 */
fun GameState.equipped(slot: CosmeticSlot): CosmeticItem? {
    val id = equippedCosmetics[slot.rawValue] ?: return null
    val item = Cosmetics.item(id) ?: return null
    return if (item.slot == slot && owns(id)) item else null
}

private fun saturating(value: Long): Int = value.coerceIn(Int.MIN_VALUE.toLong(), Int.MAX_VALUE.toLong()).toInt()

/**
 * Buys a look for its price. The coins earned since the last LEVEL×UP (`coins - celebratedCoins`) stay what they were:
 * `celebratedCoins` goes down with the balance. It is not worn yet (`equipCosmetic`).
 */
fun GameState.buyCosmetic(id: String, now: Instant = Instant.now()): Pair<GameState, CosmeticError?> {
    val item = Cosmetics.item(id) ?: return this to CosmeticError.Unknown
    if (owns(id)) return this to CosmeticError.Owned
    val have = maxOf(0, coins)
    if (have < item.price) return this to CosmeticError.NotEnoughCoins(item.price, have)
    // Saturating: a damaged save's extreme figure must not wrap around here.
    return copy(
        coins = coins - item.price,
        celebratedCoins = saturating(celebratedCoins.toLong() - item.price),
        cosmetics = cosmetics + (id to CosmeticPurchase(item.price, now)),
    ) to null
}

/** Wears an owned look in its slot, in place of whatever was there. */
fun GameState.equipCosmetic(id: String): Pair<GameState, CosmeticError?> {
    val item = Cosmetics.item(id) ?: return this to CosmeticError.Unknown
    if (!owns(id)) return this to CosmeticError.NotOwned
    return copy(equippedCosmetics = equippedCosmetics + (item.slot.rawValue to id)) to null
}

/** Back to the default look in this slot. The look stays owned and can be worn again for free. */
fun GameState.unequipCosmetic(slot: CosmeticSlot): GameState =
    copy(equippedCosmetics = equippedCosmetics + (slot.rawValue to Cosmetics.emptySlot))

/**
 * The shop's part of putting two phones' progress together (`SyncMerge.game`), applied to this state:
 * - coins earned (`coinsEarned`) take the larger of the two, as experience does;
 * - purchases are a union by item id; an item bought on both phones counts once, as the earlier purchase;
 * - the balance is what was earned less what the union cost, never below 0;
 * - the coins LEVEL×UP lists are the coins earned since the later celebration on either phone, never fewer than 0;
 * - the look worn in each slot is this phone's (`a`) choice, including a slot emptied on purpose; the other phone's fills
 *   a slot this one never chose.
 */
fun GameState.mergeCoins(a: GameState, b: GameState): GameState {
    val earned = maxOf(a.coinsEarned, b.coinsEarned)
    // Each phone's celebration in the same terms as `earned`: buying moves `coins` and `celebratedCoins` together.
    val celebrated = minOf(maxOf(Training.saturatingSum(listOf(a.celebratedCoins, a.coinsSpent)),
        Training.saturatingSum(listOf(b.celebratedCoins, b.coinsSpent))), earned)
    val merged = a.cosmetics.toMutableMap()
    for ((id, theirs) in b.cosmetics) {
        val mine = merged[id]
        merged[id] = if (mine == null || theirs.at < mine.at) theirs else mine
    }
    var game = copy(cosmetics = merged)
    val spent = game.coinsSpent
    val coins = if (earned > spent) earned - spent else 0
    val difference = earned.toLong() - celebrated
    val since = if (difference > Int.MAX_VALUE) Int.MAX_VALUE.toLong() else maxOf(0L, difference)
    val equipped = b.equippedCosmetics.toMutableMap().apply { putAll(a.equippedCosmetics) }
    game = game.copy(coins = coins, celebratedCoins = saturating(coins.toLong() - since), equippedCosmetics = equipped)
    return game
}

/**
 * The shop's part of `checkedForAdoption`: no negative price, and a slot only wears what is owned (an empty slot stays
 * empty). Ids this build does not know are kept: a newer build on another phone may still draw them.
 */
fun GameState.checkCosmetics(): GameState {
    val fixed = cosmetics.mapValues { if (it.value.price < 0) it.value.copy(price = 0) else it.value }
    val owned = fixed.keys
    return copy(cosmetics = fixed, equippedCosmetics = equippedCosmetics.filter { it.value == Cosmetics.emptySlot || it.value in owned })
}
