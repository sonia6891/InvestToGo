package com.sonia.etftogo.data

import com.sonia.etftogo.core.models.OPEN_DATA_SOURCE
import com.sonia.etftogo.core.models.Quote
import com.sonia.etftogo.core.support.CoreJson
import com.sonia.etftogo.core.support.DataChecks
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlin.math.roundToLong

/**
 * The exchanges' last ETF closes bundled with the app (iPhone `MarketSnapshot`, `App/Resources/market-data.json`, copied
 * to `assets/` by the build). Only what 記一筆 needs: a code's last close as a [Quote], dated with its market's trading day.
 */
class MarketCloses(bytes: ByteArray) {
    private val closes: Map<String, List<Double?>>
    private val closeDate: Map<String, String>

    init {
        val root = CoreJson.json.parseToJsonElement(bytes.decodeToString()) as? JsonObject
        closes = (root?.get("close") as? JsonObject)?.mapValues { (_, row) ->
            (row as? JsonArray)?.map { (it as? JsonPrimitive)?.takeIf { p -> !p.isString }?.doubleOrNull?.takeIf { d -> d.isFinite() } } ?: emptyList()
        } ?: emptyMap()
        closeDate = (root?.get("closeDate") as? JsonObject)?.mapValues { (_, v) -> (v as? JsonPrimitive)?.content ?: "" } ?: emptyMap()
    }

    /** iPhone `MarketSnapshot.close(_:market:)`: the last close, fetched at 13:30 Taipei of its trading day. */
    fun close(symbol: String, market: String?): Quote? {
        val row = closes[symbol] ?: return null
        if (row.size < 6) return null
        val price = row[0]?.takeIf { it > 0 } ?: return null
        val day = closeDate[if (market == "TPEx") "tpex" else "twse"] ?: closeDate["twse"] ?: ""
        val change = row[1]
        val previous = change?.let { price - it }
        val percent = if ((previous ?: 0.0) > 0) (change ?: 0.0) / previous!! * 100 else null
        val fetched = DataChecks.date(day)?.plusSeconds((13.5 * 3600).toLong()) ?: java.time.Instant.EPOCH
        return Quote(symbol = symbol, price = price, changePercent = percent, date = day, fetchedAt = fetched, currency = "TWD", change = change,
            open = row[2], high = row[3], low = row[4], volume = row[5]?.let { (it / 1000).roundToLong().toDouble() }, source = OPEN_DATA_SOURCE)
            .takeIf { it.isValid }
    }
}
