package com.sonia.etftogo.ui.dex

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.provider.Settings
import android.util.LruCache
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import com.sonia.etftogo.AppStore
import com.sonia.etftogo.core.analytics.SellCosts
import com.sonia.etftogo.core.game.DexCardStage
import com.sonia.etftogo.core.game.DexFacts
import com.sonia.etftogo.core.game.DexStage
import com.sonia.etftogo.core.game.GameState
import com.sonia.etftogo.core.game.MonsterGrowth
import com.sonia.etftogo.core.models.Fund
import com.sonia.etftogo.core.models.Holding
import com.sonia.etftogo.core.models.taxExemptBond
import com.sonia.etftogo.ui.shell.LocalAppStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// The dex's reads of the app's records and market data that AppData does not have yet (iPhone DexStore.swift
// `dexFacts`, `monsterGrowth(for:)`, `pendingDexReveal`, PortfolioViews.swift `marketValue(of:)`). Kept here so
// AppData stays untouched by this port; they can move there when another screen needs them.

/** 市值 as brokers show it (iPhone `marketValue(of:)`): after the estimated selling fee and tax unless turned off. */
fun AppStore.dexMarketValue(holding: Holding): Double? {
    val quote = market.quote(holding.symbol) ?: return null
    if (!quote.isTWD) return null
    val gross = quote.price * holding.shares
    if (!SellCosts.enabled(data.settings)) return gross
    val fund = market.fund(holding.symbol) ?: Fund(holding.symbol, holding.name, holding.strategy)
    return SellCosts.net(gross, stock = !market.isETF(holding.symbol), bond = fund.taxExemptBond,
        rate = SellCosts.rate(holding.broker, data.settings))
}

/** This ETF's monster growth on the real holding (iPhone `monsterGrowth(for:)`). */
fun AppStore.dexGrowth(symbol: String): MonsterGrowth.Progress {
    val p = data.portfolio.value
    return DexWiring.growth(symbol, p.holdings, p.dividends) { dexMarketValue(it) }
}

/** The whole catalogue's facts (iPhone `dexFacts`). */
fun AppStore.dexFacts(): DexFacts = DexWiring.facts(market.dexFunds, market.annualFees?.records)

/** The stage whose reveal is still to be shown for this card (iPhone `pendingDexReveal`). */
fun AppStore.pendingDexReveal(symbol: String): DexCardStage? =
    DexStage.pendingReveal(symbol, data.dexStage(symbol), (data.portfolio.value.game ?: GameState()).dexShown)

/**
 * Whether motion is reduced (iPhone 減少動態效果): the system animator duration scale is 0 (Settings › 開發人員選項 or
 * 協助工具 › 移除動畫), or `--reduce-motion` with `--ui-testing`.
 */
@Composable
fun rememberReduceMotion(): Boolean {
    val context = LocalContext.current
    val store = LocalAppStore.current
    return remember { reduceMotion(context) || store.args.has("--reduce-motion") }
}

fun reduceMotion(context: Context): Boolean =
    Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f

// MARK: - Character pictures

/**
 * The character renders are 1024 px JPEGs (27 MB in all): decoding each at full size for a book of 359 slots would run
 * out of memory, so they are read down-sampled to about the size shown and kept in a small cache.
 */
private object CharacterBitmaps {
    private val cache = object : LruCache<String, Bitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }

    fun get(context: Context, id: Int, targetPx: Int): Bitmap? {
        val sample = sampleFor(context, id, targetPx)
        val key = "$id/$sample"
        cache.get(key)?.let { return it }
        val bitmap = BitmapFactory.decodeResource(context.resources, id, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
        cache.put(key, bitmap)
        return bitmap
    }

    private fun sampleFor(context: Context, id: Int, targetPx: Int): Int {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeResource(context.resources, id, bounds)
        var sample = 1
        val side = maxOf(bounds.outWidth, bounds.outHeight)
        while (side / (sample * 2) >= maxOf(targetPx, 1)) sample *= 2
        return sample
    }
}

/** [id]'s picture read at about [targetPx] across, off the main thread; null until it is read. */
@Composable
fun rememberCharacterBitmap(id: Int, targetPx: Int): ImageBitmap? {
    val context = LocalContext.current.applicationContext
    val bucket = if (targetPx <= 128) 128 else if (targetPx <= 256) 256 else if (targetPx <= 512) 512 else 1024
    val state by produceState<ImageBitmap?>(null, id, bucket) {
        value = withContext(Dispatchers.IO) { CharacterBitmaps.get(context, id, bucket)?.asImageBitmap() }
    }
    return state
}
