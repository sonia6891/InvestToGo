package com.sonia.etftogo.ui.find

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sonia.etftogo.core.game.DexSeries
import com.sonia.etftogo.core.game.DexSnapshot
import com.sonia.etftogo.core.models.Fund
import com.sonia.etftogo.core.models.PerformanceStats
import com.sonia.etftogo.core.models.riskLevel
import com.sonia.etftogo.core.models.riskSentence
import com.sonia.etftogo.core.support.DataChecks
import com.sonia.etftogo.data.market.PriceHistoryLoader
import com.sonia.etftogo.ui.design.LocalSkin
import com.sonia.etftogo.ui.design.SkinDivider
import com.sonia.etftogo.ui.design.SkinFont
import com.sonia.etftogo.ui.design.SkinFormRow
import com.sonia.etftogo.ui.design.SkinPageTitle
import com.sonia.etftogo.ui.design.SkinSection
import com.sonia.etftogo.ui.design.SkinTag
import androidx.compose.ui.text.style.TextAlign
import com.sonia.etftogo.ui.design.palette
import com.sonia.etftogo.ui.design.skinText
import com.sonia.etftogo.ui.shell.LocalAppStore

/**
 * 分類依據 (iPhone `BasisView`): which 圖鑑 series the fund is in and by which rule, the measured facets beside it (for
 * reference only), and what its risk label means.
 */
@Composable
fun BasisScreen(symbol: String) {
    val store = LocalAppStore.current
    val market = store.market
    val portfolio by store.data.portfolio.collectAsStateWithLifecycle()
    val catalog by market.catalog.collectAsStateWithLifecycle()
    val official by market.official.collectAsStateWithLifecycle()
    val p = LocalSkin.current.palette
    val fund = catalog.let { market.dexFund(symbol) }

    FindPage {
        SkinPageTitle("分類依據")
        Placement(fund)

        val history = portfolio.histories?.get(symbol) ?: PriceHistoryLoader.cached(symbol)
        val stats = history?.let { runCatching { PerformanceStats(it) }.getOrNull() }
        val dex = DexSnapshot.bundled?.funds?.get(symbol)
        val components = portfolio.components?.get(symbol)
        val recent = BasisText.recentCount(official, symbol, DataChecks.day())
        SkinSection("實際數據", subtitle = BasisText.facetsSubtitle,
            footer = BasisText.facetsNote(history, components, DexSnapshot.bundled?.asOf)) {
            DetailRows(listOf(
                "分散性" to BasisText.spread(components),
                "波動度" to BasisText.volatility(stats?.volatility, dex?.volatility),
                "最大回檔" to BasisText.drawdown(stats?.drawdown),
                "配息歷史" to BasisText.paying(official.frequency(symbol), recent, official.coversYear()),
            ))
        }

        SkinSection("系列怎麼分", footer = BasisText.rulesFooter) {
            SeriesBasis.rules.forEachIndexed { index, (series, text) ->
                if (index > 0) SkinDivider(seed = (index + 1).toULong())
                Column(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(BasisText.ruleTitle(index, series), style = skinText(SkinFont.Title(15f), p.ink))
                    Text(text, style = skinText(SkinFont.Body(12f), p.sub))
                }
            }
        }

        SkinSection("風險標示：${fund.riskLevel}") {
            Column(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(fund.riskSentence, style = skinText(SkinFont.Body(13f), p.ink))
                Text(BasisText.riskConvention, style = skinText(SkinFont.Body(12f), p.sub))
                Text(BasisText.seriesNote, style = skinText(SkinFont.Body(12f), p.sub))
            }
        }

        SkinSection {
            SkinFormRow("ETF 名單資料日") { Text(catalog?.listedDate ?: "—", style = skinText(SkinFont.Mono(13f), p.ink)) }
        }
    }
}

@Composable
private fun Placement(fund: Fund) {
    val p = LocalSkin.current.palette
    SkinSection("這檔的系列") {
        Column(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("${fund.id} ${fund.name}", style = skinText(SkinFont.Title(16f), p.ink), maxLines = 2, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false))
                SkinTag(DexSeries.of(fund).rawValue)
            }
            Text(SeriesBasis.reason(fund), style = skinText(SkinFont.Body(13f), p.sub))
        }
    }
}

/** Labels and values with the skin's divider between them (iPhone `DetailRows`). */
@Composable
private fun DetailRows(rows: List<Pair<String, String>>) {
    val p = LocalSkin.current.palette
    rows.forEachIndexed { index, (title, value) ->
        if (index > 0) SkinDivider(seed = index.toULong())
        SkinFormRow(title) { Text(value, style = skinText(SkinFont.Body(14f), p.ink), textAlign = TextAlign.End) }
    }
}
