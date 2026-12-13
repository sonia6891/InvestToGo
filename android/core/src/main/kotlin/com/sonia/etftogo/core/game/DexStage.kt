package com.sonia.etftogo.core.game

import com.sonia.etftogo.core.models.Portfolio
import com.sonia.etftogo.core.models.TradeAction
import java.time.Instant

/**
 * How far a collected dex card has grown. Opening a fund's page puts its card in the book as a shadow; holding the fund
 * lights it; holding it for `DexStage.foilDays` makes it a foil card. The fund's facts are never hidden: only the
 * card's picture and character name wait to be lit.
 */
enum class DexCardStage(val rawValue: Int) {
    /** In the book, never held: a dark outline and 「？？？」. */
    SHADOW(1),
    /** Held now, or bought at some time (a buy or a broker import on record): the card in colour. */
    LIT(2),
    /** Held continuously for `DexStage.foilDays` or more: the gold rim that shines. */
    FOIL(3);

    companion object {
        fun of(rawValue: Int): DexCardStage? = entries.firstOrNull { it.rawValue == rawValue }
    }
}

object DexStage {
    /** Days a fund must be held for its card to become a foil card. */
    const val foilDays = 90L

    /**
     * The card's stage for this player, or null while it is not in the book (`collected`). A card is lit by holding the
     * fund or by a buy on record, so selling later never darkens it again; a foil card needs a holding that is still
     * there and was bought `foilDays` or more ago.
     */
    fun stage(code: String, collected: Map<String, Instant>, portfolio: Portfolio, now: Instant): DexCardStage? {
        if (code !in collected) return null
        val since = heldSince(code, portfolio)
        if (since != null) {
            val cutoff = now.atZone(GameRules.taipei).minusDays(foilDays).toInstant()
            if (since <= cutoff) return DexCardStage.FOIL
        }
        return if (everHeld(code, portfolio)) DexCardStage.LIT else DexCardStage.SHADOW
    }

    /** The fund is held now, or a buy or broker import of it is on record. */
    fun everHeld(code: String, portfolio: Portfolio): Boolean =
        portfolio.holdings.any { it.symbol == code } ||
            (portfolio.trades ?: emptyList()).any { it.symbol == code && (it.action == TradeAction.BUY || it.action == TradeAction.BROKER_IMPORT) }

    /**
     * When the current holding of `code` began: the earliest purchase date of its holdings, else the earliest buy or
     * import on record. Null when it is not held, or when neither date is known.
     */
    fun heldSince(code: String, portfolio: Portfolio): Instant? {
        val holdings = portfolio.holdings.filter { it.symbol == code }
        if (holdings.isEmpty()) return null
        holdings.mapNotNull { it.purchaseDate }.minOrNull()?.let { return it }
        return (portfolio.trades ?: emptyList())
            .filter { it.symbol == code && (it.action == TradeAction.BUY || it.action == TradeAction.BROKER_IMPORT) }
            .map { it.date }.minOrNull()
    }

    /**
     * The stage whose reveal has not been shown yet, or null. A card collected before stages existed counts its shadow
     * as shown, so only lighting it and turning it foil play again.
     */
    fun pendingReveal(code: String, stage: DexCardStage?, shown: Map<String, Int>): DexCardStage? {
        if (stage == null) return null
        val seen = shown[code] ?: DexCardStage.SHADOW.rawValue
        return if (stage.rawValue > seen) stage else null
    }
}
