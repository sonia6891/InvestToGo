package com.sonia.etftogo.ui.find

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sonia.etftogo.core.analytics.StockHolder
import com.sonia.etftogo.core.analytics.StockLookup
import com.sonia.etftogo.core.analytics.StockMatch
import com.sonia.etftogo.core.models.MemberFeature
import com.sonia.etftogo.core.support.AppDataError
import com.sonia.etftogo.core.support.decimal
import com.sonia.etftogo.data.market.failureText
import com.sonia.etftogo.nav.AppRoute
import com.sonia.etftogo.nav.LocalNavigator
import com.sonia.etftogo.ui.design.FixedColors
import com.sonia.etftogo.ui.design.LocalSkin
import com.sonia.etftogo.ui.design.SkinButton
import com.sonia.etftogo.ui.design.SkinCard
import com.sonia.etftogo.ui.design.SkinDivider
import com.sonia.etftogo.ui.design.SkinFont
import com.sonia.etftogo.ui.design.SkinFormRow
import com.sonia.etftogo.ui.design.SkinPageTitle
import com.sonia.etftogo.ui.design.SkinSearchField
import com.sonia.etftogo.ui.design.SkinSection
import com.sonia.etftogo.ui.design.SkinSeed
import com.sonia.etftogo.ui.design.Spacing
import com.sonia.etftogo.ui.design.palette
import com.sonia.etftogo.ui.design.skinText
import com.sonia.etftogo.ui.member.MemberLock
import com.sonia.etftogo.ui.shell.LocalAppStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** 成分股反查 on its own (iPhone `AppRoute.stockLookup`: `Page { StockLookupContent() }`, titled 成分股反查). */
@Composable
fun StockLookupScreen() {
    FindPage {
        SkinPageTitle("成分股反查")
        StockLookupContent()
    }
}

/**
 * 反查股票 (怪獸會員, iPhone `StockLookupContent`): 「這檔股票被哪些 ETF 持有」, by turning inside out the holdings saved on
 * this phone. It can only see the ETFs whose holdings were downloaded here, so it says how many those are and offers to
 * fetch the held and watched ones that are missing. Also 找 ETF's 反查股票 segment.
 */
@Composable
internal fun ColumnScope.StockLookupContent() {
    MemberLock(MemberFeature.REVERSE_LOOKUP, preview = { StockLookupPreview() }) { StockLookupSearch() }
}

/** What a non-member sees under the lock: a fixed sample, not anyone's holdings. */
@Composable
private fun StockLookupPreview() {
    val p = LocalSkin.current.palette
    SkinSection("2330 台積電", subtitle = "示意") {
        SkinFormRow("0050", subtitle = "資料日 2026-12-01") { Text("58.2%", style = skinText(SkinFont.Title(16f), p.ink)) }
        SkinDivider(seed = 1uL)
        SkinFormRow("006208", subtitle = "資料日 2026-12-01") { Text("58.0%", style = skinText(SkinFont.Title(16f), p.ink)) }
    }
}

@Composable
private fun StockLookupSearch() {
    val store = LocalAppStore.current
    val market = store.market
    val p = LocalSkin.current.palette
    val scope = rememberCoroutineScope()
    val portfolio by store.data.portfolio.collectAsStateWithLifecycle()
    val catalog by market.catalog.collectAsStateWithLifecycle()
    var query by rememberSaveable { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val failures = remember { mutableStateMapOf<String, String>() }

    val components = portfolio.components.orEmpty()
    val matches = StockLookup.search(query, components)
    val missing = catalog.let {
        StockLookupText.fetchable(
            held = portfolio.holdings.map { it.symbol }, favorites = portfolio.favorites, saved = components.keys,
            keySaved = store.history.usesFugle, isETF = market::isETF, fundType = { market.fund(it)?.fundType }, name = market::name,
        )
    }

    fun fetch(codes: List<String>) = scope.launch {
        busy = true
        try {
            for (code in codes) {
                try {
                    // iPhone `refreshComponents`: bond ETFs are already left out of `fetchable`.
                    if (market.forcedOffline) throw AppDataError(StockLookupText.offline)
                    val snapshot = store.holdings.components(code, market.name(code), market.fund(code)?.fundType)
                    store.data.saveComponents(snapshot)?.let { throw AppDataError(it) }
                    failures.remove(code)
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    failures[code] = failureText(error)
                }
            }
        } finally {
            busy = false
        }
    }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        SkinSearchField(query, { query = it }, StockLookupText.prompt, testTag = "stock-search")
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(StockLookupText.coverage(components.size), style = skinText(SkinFont.Body(12f), p.sub))
            if (missing.isNotEmpty()) {
                SkinButton(StockLookupText.fetchTitle(busy, missing.size), onClick = { fetch(missing) }, primary = false, stretch = true, enabled = !busy)
            }
            failures.keys.sorted().forEach { code ->
                Text("$code：${failures[code] ?: ""}", style = skinText(SkinFont.Body(11f), FixedColors.red))
            }
        }
        if (query.trim().isNotEmpty()) {
            if (matches.isEmpty()) {
                Text(StockLookupText.noMatch(query), style = skinText(SkinFont.Body(13f), p.sub), textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp))
            } else {
                matches.forEach { StockMatchCard(it) }
            }
        }
    }
}

/** One stock and the ETFs holding it, heaviest first; each row opens the ETF. */
@Composable
private fun StockMatchCard(match: StockMatch) {
    val p = LocalSkin.current.palette
    SkinCard {
        Row(Modifier.fillMaxWidth().padding(bottom = 6.dp), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(match.symbol, style = skinText(SkinFont.Big(22f), p.ink))
            Text(match.name, style = skinText(SkinFont.Title(15f), p.ink), maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f))
            Text("${match.holders.size} 檔 ETF", style = skinText(SkinFont.Mono(11f), p.sub))
        }
        match.holders.forEach { holder ->
            SkinDivider(seed = SkinSeed.of(holder.fund))
            HolderRow(holder)
        }
    }
}

@Composable
private fun HolderRow(holder: StockHolder) {
    val store = LocalAppStore.current
    val nav = LocalNavigator.current
    val p = LocalSkin.current.palette
    Row(
        Modifier.fillMaxWidth().defaultMinSize(minHeight = Spacing.touch).semantics(mergeDescendants = true) {}
            .clickable(role = Role.Button) { nav.push(AppRoute.FundDetail(holder.fund)) },
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(holder.fund, style = skinText(SkinFont.Title(15f), p.ink))
            Text(StockLookupText.holderLine(store.market.name(holder.fund), holder.date), style = skinText(SkinFont.Body(11f), p.sub),
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Text("${decimal(holder.weight)}%", style = skinText(SkinFont.Mono(14f), p.ink))
    }
}
