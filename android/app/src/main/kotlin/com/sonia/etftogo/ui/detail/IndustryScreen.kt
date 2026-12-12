package com.sonia.etftogo.ui.detail

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sonia.etftogo.AppStore
import com.sonia.etftogo.core.analytics.IndustryExposure
import com.sonia.etftogo.core.analytics.SellCosts
import com.sonia.etftogo.core.models.Holding
import com.sonia.etftogo.core.models.MemberFeature
import com.sonia.etftogo.core.models.ResearchMath
import com.sonia.etftogo.core.models.assetKind
import com.sonia.etftogo.core.sources.ValuationCore
import com.sonia.etftogo.data.market.failureText
import com.sonia.etftogo.ui.design.LocalSkin
import com.sonia.etftogo.ui.design.SkinBar
import com.sonia.etftogo.ui.design.SkinCard
import com.sonia.etftogo.ui.design.SkinFont
import com.sonia.etftogo.ui.design.SkinPage
import com.sonia.etftogo.ui.design.SkinSection
import com.sonia.etftogo.ui.design.palette
import com.sonia.etftogo.ui.design.skinText
import com.sonia.etftogo.ui.member.MemberLock
import com.sonia.etftogo.ui.shell.LocalAppStore
import kotlinx.coroutines.CancellationException

/**
 * 產業分布 (iPhone `AppRoute.industry`, 【怪獸會員】). The iPhone opens 持股透視 on its 產業分布 tab; until 持股透視 is ported
 * this page shows that tab's content ([IndustryBreakdown]) on its own, so the tool list's entry works.
 */
@Composable
fun IndustryScreen() {
    SkinPage { IndustryBreakdown() }
}

/**
 * 產業分布 in 持股透視 (iPhone `IndustryBreakdown`, 怪獸會員): what the look-through holdings add up to per industry, by the
 * exchanges' own industry of each listed company. Stocks the lists do not have are shown together as 未分類.
 */
@Composable
fun ColumnScope.IndustryBreakdown() {
    MemberLock(MemberFeature.INDUSTRY, preview = { IndustryPreview() }) { IndustryBreakdownContent() }
}

/** What a non-member sees under the lock: a fixed sample, not the person's holdings. */
@Composable
private fun IndustryPreview() {
    SkinSection("產業分布", subtitle = "示意") {
        IndustryText.PREVIEW.forEach { (name, share) -> IndustryRow(name, share, null) }
    }
}

@Composable
private fun IndustryBreakdownContent() {
    val store = LocalAppStore.current
    val p = LocalSkin.current.palette
    val portfolio by store.data.portfolio.collectAsStateWithLifecycle()
    store.market.daily.collectAsStateWithLifecycle().value
    store.market.liveQuotes.collectAsStateWithLifecycle().value // 盤中即時 prices redraw it
    var industries by remember { mutableStateOf<Map<String, String>?>(null) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val rows = ResearchMath.exposures(portfolio, emptySet()) { store.market.quote(it) }

    LaunchedEffect(Unit) {
        if (industries == null && !loading) {
            loading = true
            try { industries = store.valuation.industries() } catch (e: CancellationException) { throw e } catch (e: Exception) { error = IndustryText.failure(failureText(e)) }
            finally { loading = false }
        }
    }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        if (rows.isEmpty()) {
            SkinCard { Text(IndustryText.EMPTY, style = skinText(SkinFont.Body(13f), p.sub)) }
        } else {
            val known = industries ?: emptyMap()
            val shares = IndustryExposure.breakdown(rows) { code -> known[code]?.let(ValuationCore::industryName) }
            val held = portfolio.holdings.fold(0.0) { sum, h -> sum + (store.marketValue(h) ?: 0.0) }
            val total = maxOf(held, 0.000001)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SkinSection("產業分布", subtitle = IndustryText.subtitle(industries != null, loading)) {
                    shares.forEach { IndustryRow(it.name, it.value / total, it.stocks) }
                }
                SubText(IndustryText.footer(IndustryExposure.unknown), 11f)
            }
        }
        error?.let { ErrorText(it) }
    }
}

/** One industry: its name, how many stocks, its share and a bar. */
@Composable
private fun IndustryRow(name: String, share: Double, stocks: Int?) {
    val p = LocalSkin.current.palette
    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp).semantics(mergeDescendants = true) {}, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(name, style = skinText(SkinFont.Body(14f), p.ink), maxLines = 1)
            if (stocks != null) Text(IndustryText.stocks(stocks), style = skinText(SkinFont.Mono(10f), p.sub))
            Row(Modifier.weight(1f)) {}
            Text(IndustryText.share(share), style = skinText(SkinFont.Mono(14f), p.ink))
        }
        SkinBar(share, height = 8.dp, label = name)
    }
}

/** 市值 as brokers show it: after the estimated selling fee and tax unless turned off (iPhone `marketValue(of:)`). */
internal fun AppStore.marketValue(holding: Holding): Double? {
    val quote = market.quote(holding.symbol)?.takeIf { it.isTWD } ?: return null
    val gross = quote.price * holding.shares
    if (!SellCosts.enabled(data.settings)) return gross
    val fund = market.fund(holding.symbol)
    val bond = (fund?.assetKind ?: com.sonia.etftogo.core.models.Fund(holding.symbol, holding.name, holding.strategy).assetKind) == "債券"
    return SellCosts.net(gross, stock = !market.isETF(holding.symbol), bond = bond, rate = SellCosts.rate(holding.broker, data.settings))
}
