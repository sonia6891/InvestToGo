package com.sonia.etftogo.ui.battle

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sonia.etftogo.core.game.Battle
import com.sonia.etftogo.core.game.BattleMoves
import com.sonia.etftogo.core.game.BattleStat
import com.sonia.etftogo.core.game.DeckCard
import com.sonia.etftogo.core.game.DexCharacters
import com.sonia.etftogo.core.game.DexSeries
import com.sonia.etftogo.ui.design.LocalSkin
import com.sonia.etftogo.ui.design.palette
import com.sonia.etftogo.ui.design.SkinCard
import com.sonia.etftogo.ui.design.SkinFont
import com.sonia.etftogo.ui.design.SkinImage
import com.sonia.etftogo.ui.design.SkinSeed
import com.sonia.etftogo.ui.design.SkinTag
import com.sonia.etftogo.ui.design.cardShape
import com.sonia.etftogo.ui.design.skinText
import com.sonia.etftogo.ui.dex.CharacterArt
import com.sonia.etftogo.ui.dex.dexArt
import com.sonia.etftogo.ui.dex.dexSlotFrame
import com.sonia.etftogo.ui.dex.seriesColor

// 對戰 (contract 2026-12-06 §C.5, iPhone BattleParts.swift): the pieces every battle screen shares. A card's battle
// numbers are game rules only (its code's move, its series and its training): no screen here shows a fund's price,
// fee, size or yield, and nothing says one fund is better than another.

/** One line at the foot of every battle screen: the numbers are a game. */
@Composable
fun BattleDisclaimer(modifier: Modifier = Modifier) {
    val p = LocalSkin.current.palette
    Text(Battle.disclaimer, style = skinText(SkinFont.Body(11f), p.sub), modifier = modifier.fillMaxWidth().testTag("battle-disclaimer"))
}

/** A failed call's message on the skin's card (identifier `battle-error`). */
@Composable
fun BattleErrorCard(message: String, modifier: Modifier = Modifier) {
    val p = LocalSkin.current.palette
    SkinCard(modifier.testTag("battle-error")) {
        Text(message, style = skinText(SkinFont.Body(14f), p.ink))
    }
}

/** A card's picture: its character, or its series' object while it has none. Decorative: the name says who it is. */
@Composable
fun BattleCharacterArt(code: String, series: DexSeries, modifier: Modifier = Modifier) {
    val skin = LocalSkin.current
    Box(modifier.clip(skin.cardShape(8f, SkinSeed.of(code))).background(Color(0xFF1E1D22)).clearAndSetSemantics {}) {
        if (DexCharacters.asset(code) != null) CharacterArt(code, Modifier.fillMaxSize())
        else SkinImage(dexArt(series), Modifier.fillMaxSize().padding(10.dp))
    }
}

/**
 * A battle card: its picture, code, name, series, moves and, when its training is known, its level and 攻守體速.
 * [card] null is a card seen in a challenge before accepting it (no level or stats: those stay hidden until the battle).
 */
@Composable
fun BattleCardTile(code: String, series: DexSeries, modifier: Modifier = Modifier, card: DeckCard? = null, name: String? = null,
                   compact: Boolean = false) {
    val p = LocalSkin.current.palette
    val moves = if (card != null) BattleMoves.moves(card) else listOf(BattleMoves.primary(code))
    val spoken = listOfNotNull(code, name, moves.joinToString("・") { it.label }, card?.let { "Lv${it.level}" }).joinToString("，")
    Column(
        modifier.fillMaxWidth()
            .dexSlotFrame(filled = true, rim = seriesColor(series), cornerRadius = 12.dp, lineWidth = 2.dp, seed = SkinSeed.of(code))
            .padding(if (compact) 6.dp else 10.dp)
            .clearAndSetSemantics { contentDescription = spoken },
        verticalArrangement = Arrangement.spacedBy(if (compact) 4.dp else 8.dp),
    ) {
        BattleCharacterArt(code, series, Modifier.fillMaxWidth().height(if (compact) 66.dp else 132.dp))
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(verticalAlignment = Alignment.Bottom) {
                Text(code, style = skinText(SkinFont.Mono(if (compact) 12f else 16f), p.ink), maxLines = 1)
                Spacer(Modifier.weight(1f).widthIn(min = 2.dp))
                if (card != null) Text("Lv${card.level}", style = skinText(SkinFont.Mono(if (compact) 10f else 13f), p.accent), maxLines = 1)
            }
            // The characters' names are in the system font: their rare characters are left out of the skin fonts.
            if (name != null) Text(name, style = TextStyle(fontSize = (if (compact) 10 else 14).sp, fontWeight = FontWeight.Bold, color = p.ink),
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (!compact) SkinTag(series.rawValue)
        }
        Text(moves.joinToString("・") { it.label }, style = skinText(SkinFont.Body(if (compact) 10f else 13f), p.sub), maxLines = 1,
            overflow = TextOverflow.Ellipsis)
        if (card != null) Row(horizontalArrangement = Arrangement.spacedBy(if (compact) 3.dp else 10.dp)) {
            for (stat in BattleStat.entries) {
                Text("${stat.label}${card.alloc.value(stat)}", style = skinText(SkinFont.Mono(if (compact) 9f else 12f), p.ink), maxLines = 1)
            }
        }
    }
}

/** The last deck sent, kept on this phone only (iPhone `BattleDeck.last`/`save`, the same key). */
object BattleLastDeck {
    private const val prefs = "battle"
    @Volatile private var clearedThisLaunch = false

    private fun store(context: Context) = context.getSharedPreferences(prefs, Context.MODE_PRIVATE)

    /** `--ui-testing --reset` starts without a last deck, as the app's other per-feature settings do. */
    fun resetForUITests(context: Context, reset: Boolean) {
        if (!reset || clearedThisLaunch) return
        clearedThisLaunch = true
        store(context).edit().remove(com.sonia.etftogo.core.game.BattleDeck.lastKey).apply()
    }

    fun last(context: Context): List<String> =
        store(context).getString(com.sonia.etftogo.core.game.BattleDeck.lastKey, null)?.split(',')?.filter { it.isNotEmpty() } ?: emptyList()

    fun save(context: Context, codes: List<String>) {
        store(context).edit().putString(com.sonia.etftogo.core.game.BattleDeck.lastKey, codes.joinToString(",")).apply()
    }
}
