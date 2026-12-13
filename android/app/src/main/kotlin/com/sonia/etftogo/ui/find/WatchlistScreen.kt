package com.sonia.etftogo.ui.find

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sonia.etftogo.core.design.SkinArtName
import com.sonia.etftogo.core.models.Fund
import com.sonia.etftogo.core.support.priceText
import com.sonia.etftogo.nav.AppRoute
import com.sonia.etftogo.nav.Feature
import com.sonia.etftogo.nav.LocalNavigator
import com.sonia.etftogo.ui.design.LocalSkin
import com.sonia.etftogo.ui.design.SkinButton
import com.sonia.etftogo.ui.design.SkinCard
import com.sonia.etftogo.ui.design.SkinDivider
import com.sonia.etftogo.ui.design.SkinFont
import com.sonia.etftogo.ui.design.SkinImage
import com.sonia.etftogo.ui.design.SkinPageTitle
import com.sonia.etftogo.ui.design.SkinSeed
import com.sonia.etftogo.ui.design.SkinSegmented
import com.sonia.etftogo.ui.design.Spacing
import com.sonia.etftogo.ui.design.palette
import com.sonia.etftogo.ui.design.skinText
import com.sonia.etftogo.ui.market.SkinChange
import com.sonia.etftogo.ui.shell.LocalAppStore

/** 我的自選 (iPhone `WatchlistView`): the starred funds by market, each opening its 詳情; 編輯 picks up to three for 三檔比較. */
@Composable
fun WatchlistScreen() {
    val store = LocalAppStore.current
    val market = store.market
    val nav = LocalNavigator.current
    val p = LocalSkin.current.palette
    val portfolio by store.data.portfolio.collectAsStateWithLifecycle()
    val catalog by market.catalog.collectAsStateWithLifecycle()
    val daily by market.daily.collectAsStateWithLifecycle()
    market.liveQuotes.collectAsStateWithLifecycle().value // 盤中即時 prices redraw it
    var tab by rememberSaveable { mutableStateOf(0) }
    var editing by rememberSaveable { mutableStateOf(false) }
    var selection by rememberSaveable { mutableStateOf(listOf<String>()) }
    var message by rememberSaveable { mutableStateOf<String?>(null) }
    catalog; daily?.fetchedAt // read so a new list or close redraws
    val groups = Watchlist.groups(portfolio.favorites, market::dexFund)
    val favorites = groups[0]
    val chosen = Watchlist.chosen(selection, favorites)

    FindPage {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            SkinPageTitle("我的自選", Modifier.weight(1f))
            if (favorites.isNotEmpty()) {
                TextButton(if (editing) "完成" else "編輯", p.ink) {
                    if (!editing && selection.isEmpty()) selection = favorites.take(Watchlist.limit).map { it.id }
                    editing = !editing
                    message = null
                }
            }
        }
        if (favorites.isEmpty()) {
            EmptyWatchlist { nav.open(Feature.FIND) }
        } else {
            SkinSegmented(listOf(0, 1, 2), tab.coerceIn(0, 2), { tab = it }, { Watchlist.tabTitles(groups)[it] })
            SkinCard {
                val shown = groups[tab.coerceIn(0, 2)]
                if (shown.isEmpty()) {
                    Text("這一區還沒有自選的 ETF。", style = skinText(SkinFont.Body(13f), p.sub), textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp))
                }
                shown.forEachIndexed { index, fund ->
                    if (index > 0) SkinDivider(seed = SkinSeed.of(fund.id))
                    WatchRow(fund, editing, picked = fund.id in chosen) {
                        val (next, refused) = Watchlist.toggle(fund.id, chosen)
                        selection = next
                        message = refused
                    }
                }
            }
            if (editing) Text("點選要比較的 ETF，最多 3 檔。", style = skinText(SkinFont.Body(12f), p.sub))
            message?.let { Text(it, style = skinText(SkinFont.Body(12f), p.sub)) }
            SkinButton(Watchlist.compareTitle(chosen), onClick = {
                val failure = store.data.update { it.copy(comparison = chosen.take(Watchlist.limit)) }
                if (failure == null) { editing = false; message = null; nav.push(AppRoute.Comparison) } else message = failure
            }, primary = false, stretch = true, enabled = Watchlist.canCompare(chosen))
        }
    }
}

@Composable
private fun EmptyWatchlist(findETF: () -> Unit) {
    val p = LocalSkin.current.palette
    SkinCard {
        Column(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SkinImage(SkinArtName.FIND, Modifier.size(80.dp))
            Text("還沒有自選", style = skinText(SkinFont.Title(18f), p.ink))
            Text("在找 ETF 的清單或詳情頁點 ☆，就能把 ETF 加入自選。", style = skinText(SkinFont.Body(13f), p.sub), textAlign = TextAlign.Center)
            SkinButton("去找 ETF", onClick = findETF, horizontal = 24.dp)
        }
    }
}

@Composable
private fun WatchRow(fund: Fund, editing: Boolean, picked: Boolean, onPick: () -> Unit) {
    val store = LocalAppStore.current
    val nav = LocalNavigator.current
    val p = LocalSkin.current.palette
    store.market.liveQuotes.collectAsStateWithLifecycle().value // 盤中即時 prices redraw it
    val quote = store.market.quote(fund.id)
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        if (editing) {
            Box(Modifier.size(Spacing.touch).clickable(role = Role.Checkbox, onClick = onPick)
                .semantics { contentDescription = if (picked) "取消選取 ${fund.id}" else "選取 ${fund.id}" }, contentAlignment = Alignment.Center) {
                PickMark(picked)
            }
        }
        Row(Modifier.weight(1f).defaultMinSize(minHeight = Spacing.touch).clickable(role = Role.Button) { nav.push(AppRoute.FundDetail(fund.id)) },
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(fund.id, style = skinText(SkinFont.Big(20f), p.ink), maxLines = 1)
                Text(fund.name, style = skinText(SkinFont.Body(11f), p.sub), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(quote?.let { priceText(it.price) } ?: "—", style = skinText(SkinFont.Mono(14f), p.ink))
                SkinChange(quote, Modifier.testTag("watch-change-${fund.id}"), size = 11f)
            }
        }
        FavoriteStar(fund.id)
    }
}
