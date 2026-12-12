@file:OptIn(ExperimentalSerializationApi::class)

package com.sonia.etftogo.core.game

import com.sonia.etftogo.core.support.CoreJson
import java.util.Locale
import com.sonia.etftogo.core.support.SwiftDate
import com.sonia.etftogo.core.support.TAIPEI
import com.sonia.etftogo.core.support.swiftInstant
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.KeepGeneratedSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.SetSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import java.time.Instant
import java.time.ZoneId

/** A calendar month in Taipei time; the unit the DCA streak counts in. JSON is `{"year":2026,"month":11}`, as on iPhone. */
@Serializable
data class YearMonth(val year: Int, val month: Int) : Comparable<YearMonth> {
    fun next(): YearMonth = if (month == 12) YearMonth(year + 1, 1) else YearMonth(year, month + 1)
    fun previous(): YearMonth = if (month == 1) YearMonth(year - 1, 12) else YearMonth(year, month - 1)

    /** "2026-11", the key used by `GameState.questsDone`. */
    val key: String get() = "%04d-%02d".format(Locale.ROOT, year, month)

    override fun compareTo(other: YearMonth): Int = compareValuesBy(this, other, { it.year }, { it.month })

    companion object {
        /** The Taipei month of `at` (or of `zone`, for callers that pass one). */
        fun of(at: Instant, zone: ZoneId = TAIPEI): YearMonth = at.atZone(zone).let { YearMonth(it.year, it.monthValue) }

        /** Reads a `key` back; null for anything else. */
        fun fromKey(key: String): YearMonth? {
            val parts = key.split("-")
            if (parts.size != 2 || parts[0].length != 4 || parts[1].length != 2) return null
            if (!key.all { it == '-' || it in '0'..'9' }) return null
            val year = parts[0].toIntOrNull() ?: return null
            val month = parts[1].toIntOrNull() ?: return null
            return if (month in 1..12) YearMonth(year, month) else null
        }
    }
}

@Serializable
enum class Habit {
    @SerialName("dca") DCA,
    @SerialName("dividends") DIVIDENDS,
    @SerialName("savingGoal") SAVING_GOAL,
}

@Serializable
enum class XPEvent {
    @SerialName("monthlyDCA") MONTHLY_DCA,
    @SerialName("questDone") QUEST_DONE,
    @SerialName("firstDexCard") FIRST_DEX_CARD,
    @SerialName("dividendLogged") DIVIDEND_LOGGED,
    @SerialName("reconciled") RECONCILED;

    /** The counter `award` increments. */
    val counterKey: CounterKey get() = when (this) {
        MONTHLY_DCA -> CounterKey.MONTHLY_DCA
        QUEST_DONE -> CounterKey.QUEST_DONE
        FIRST_DEX_CARD -> CounterKey.FIRST_DEX_CARD
        DIVIDEND_LOGGED -> CounterKey.DIVIDEND_LOGGED
        RECONCILED -> CounterKey.RECONCILED
    }
}

/** Keys of `GameState.counts`; shared by `award`, later feature code and the achievements. */
enum class CounterKey(val rawValue: String) {
    MONTHLY_DCA("monthlyDCA"), QUEST_DONE("questDone"), FIRST_DEX_CARD("firstDexCard"), DIVIDEND_LOGGED("dividendLogged"), RECONCILED("reconciled"),
    FEE_COMPARED("feeCompared"), CHECKUP("checkup"), EX_DIVIDEND_SEASON("exDividendSeason"), YEAR_REPORT("yearReport"),
    /** Battles recorded, and battles won (contract §A.15). */
    BATTLE_PLAYED("battlePlayed"), BATTLE_WON("battleWon"),
}

object GameRules {
    /** Months are always counted in Taipei time so a debit near midnight lands in the month the user sees. */
    val taipei: ZoneId = TAIPEI
    val xp: Map<XPEvent, Int> = mapOf(XPEvent.MONTHLY_DCA to 100, XPEvent.QUEST_DONE to 40, XPEvent.FIRST_DEX_CARD to 30, XPEvent.DIVIDEND_LOGGED to 20, XPEvent.RECONCILED to 20)
    /** New dex cards that earn experience in one Taipei calendar month; later ones are collected for nothing (R34). */
    const val dexXPPerMonth = 3
    /** 記一筆配息 experience paid at most this many times in one Taipei month. */
    const val dividendXPPerMonth = 3

    /** Experience at which `level` starts: front-loaded 100, 250, 450, 700, then 300 per level. */
    fun xpToReach(level: Int): Int = when {
        level <= 1 -> 0
        level == 2 -> 100
        level == 3 -> 250
        level == 4 -> 450
        else -> 700 + (level - 5) * 300
    }

    /** Starts at 1, no cap. */
    fun level(xp: Int): Int {
        val x = maxOf(0, xp)
        return when {
            x >= 700 -> 5 + (x - 700) / 300
            x >= 450 -> 4
            x >= 250 -> 3
            x >= 100 -> 2
            else -> 1
        }
    }

    data class Progress(val into: Int, val needed: Int)

    fun progress(xp: Int): Progress {
        val x = maxOf(0, xp)
        val level = level(x)
        val start = xpToReach(level)
        return Progress(x - start, xpToReach(level + 1) - start)
    }
}

