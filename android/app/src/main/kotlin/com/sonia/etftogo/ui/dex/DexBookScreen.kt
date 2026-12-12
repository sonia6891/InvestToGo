package com.sonia.etftogo.ui.dex

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sonia.etftogo.core.design.SkinArtName
import com.sonia.etftogo.core.game.Achievements
import com.sonia.etftogo.core.game.DexSeries
import com.sonia.etftogo.core.game.GameState
import com.sonia.etftogo.core.game.MonsterStage
import com.sonia.etftogo.nav.AppRoute
import com.sonia.etftogo.nav.LocalNavigator
import com.sonia.etftogo.ui.design.LocalGameBarSpace
import com.sonia.etftogo.ui.design.LocalSkin
import com.sonia.etftogo.ui.design.SkinBar
import com.sonia.etftogo.ui.design.SkinChip
import com.sonia.etftogo.ui.design.SkinFont
import com.sonia.etftogo.ui.design.SkinImage
import com.sonia.etftogo.ui.design.SkinSearchField
import com.sonia.etftogo.ui.design.SkinTag
import com.sonia.etftogo.ui.design.Spacing
import com.sonia.etftogo.ui.design.palette
import com.sonia.etftogo.ui.design.skinText
import com.sonia.etftogo.ui.shell.LocalAppStore

/**
 * 圖鑑收藏冊 (iPhone `DexBookView`, spec 6.4): every ETF as a card slot, by series. A collected card shows its code and
 * name and opens its 圖鑑卡; one not collected yet is an outline with its code and opens the fund's 詳情, which collects
 * it. A collected card the catalogue no longer lists stays, marked 「已下市」. The page is lazy: the book has hundreds of
 * character pictures.
 */
@Composable
fun DexBookScreen() {
    val store = LocalAppStore.current
    val navigator = LocalNavigator.current
    val skin = LocalSkin.current
    val p = skin.palette
    val portfolio by store.data.portfolio.collectAsStateWithLifecycle()
    val catalog by store.market.catalog.collectAsStateWithLifecycle()
    var series by rememberSaveable { mutableStateOf<String?>(null) }
    var onlyCollected by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    val game = portfolio.game ?: GameState()
    val shelves = remember(portfolio, catalog) {
        DexBook.shelves(store.market.dexFunds, game.collected, stage = { store.data.dexStage(it) }, fund = { store.market.dexFund(it) })
    }
    val held = remember(portfolio) { portfolio.holdings.map { it.symbol }.toSet() }
    val growth = remember(portfolio, catalog) { HashMap<String, MonsterStage>() }
    fun growthStage(code: String): MonsterStage? = if (code !in held) null else growth.getOrPut(code) { store.dexGrowth(code).stage }

    val got = shelves.sumOf { it.got }
    val total = shelves.sumOf { it.total }
    val lit = shelves.sumOf { it.lit }
    val foil = shelves.sumOf { it.foil }
    val searching = query.isNotBlank()
    val picked = shelves.filter { series == null || it.series.rawValue == series }
    val found = picked.any { DexBook.visible(it, onlyCollected, query).isNotEmpty() }

    LazyColumn(
        Modifier.fillMaxSize().background(p.page).testTag("dex-book"),
        contentPadding = PaddingValues(start = Spacing.page, end = Spacing.page, top = 12.dp, bottom = 12.dp + LocalGameBarSpace.current),
        verticalArrangement = Arrangement.spacedBy(Spacing.gap),
    ) {
        item(key = "header") {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("存股獸收藏冊", style = skinText(SkinFont.Body(12f), p.sub))
                    Text("ETF 圖鑑", style = skinText(SkinFont.Title(34f), p.ink))
                    Text(DexBook.countText(got, total), style = skinText(SkinFont.Mono(12f), p.sub), modifier = Modifier.testTag("dex-book-count"))
                    Text(DexBook.litText(lit, foil), style = skinText(SkinFont.Mono(12f), p.ink), modifier = Modifier.testTag("dex-book-lit"))
                    SkinBar(if (total > 0) got.toDouble() / total else 0.0, Modifier.width(180.dp).clearAndSetSemantics {}, height = 8.dp, label = "收集進度")
                }
                SkinImage(SkinArtName.FIND, Modifier.size(96.dp))
            }
        }
        item(key = "filters") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SkinSearchField(query, { query = it }, DexBook.searchPrompt, testTag = "dex-book-search")
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    SkinChip("全部", series == null, { series = null })
                    DexSeries.entries.forEach { item ->
                        SkinChip(item.rawValue, series == item.rawValue, { series = if (series == item.rawValue) null else item.rawValue })
                    }
                    SkinChip("只看已收集", onlyCollected, { onlyCollected = !onlyCollected }, Modifier.testTag("dex-book-only-collected"))
                }
            }
        }
        picked.forEach { shelf ->
            val shown = DexBook.visible(shelf, onlyCollected, query)
            if (searching && shown.isEmpty()) return@forEach
            val id = Achievements.seriesId(shelf.series)
            item(key = "series-$id") {
                Row(
                    Modifier.fillMaxWidth().padding(top = 6.dp).semantics(mergeDescendants = true) {}.testTag("dex-book-series-$id"),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    SkinTag(shelf.series.rawValue)
                    Text("${shelf.got} / ${shelf.total}", style = skinText(SkinFont.Mono(12f), p.sub))
                    Spacer(Modifier.weight(1f))
                    if (shelf.complete) Text("已收齊", style = skinText(SkinFont.Title(12f), p.accent))
                }
            }
            if (shown.isEmpty()) {
                item(key = "empty-$id") { Text(DexBook.emptyText(onlyCollected), style = skinText(SkinFont.Body(12f), p.sub)) }
            } else {
                shown.chunked(3).forEachIndexed { index, row ->
                    item(key = "row-$id-$index-${row.first().id}") {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top) {
                            row.forEach { slot ->
                                val stage = if (slot.collected) growthStage(slot.id) else null
                                val label = if (slot.collected) {
                                    (if (slot.delisted) "${slot.id} ${slot.fund.name}，已收集，已下市" else "${slot.id} ${slot.fund.name}，已收集") +
                                        (stage?.let { if (it == MonsterStage.UNHELD) "" else "，怪獸${it.label}" } ?: "")
                                } else "${slot.id}，尚未收集"
                                DexBookFace(
                                    slot, shelf.series, stage,
                                    Modifier.weight(1f)
                                        .clickable(role = Role.Button) {
                                            navigator.push(if (slot.collected) AppRoute.DexCard(slot.id) else AppRoute.FundDetail(slot.id))
                                        }
                                        .clearAndSetSemantics { contentDescription = label }
                                        .testTag("dex-slot-${slot.id}"),
                                )
                            }
                            repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
            }
        }
        if (searching && !found) {
            item(key = "no-match") {
                Text(DexBook.noMatch, style = skinText(SkinFont.Body(13f), p.sub), modifier = Modifier.testTag("dex-book-no-match"))
            }
        }
        item(key = "footnote") { Text(DexBook.footnote, style = skinText(SkinFont.Body(11f), p.sub)) }
    }
}

/**
 * 「我的圖鑑 N / M ›」 (iPhone `DexBookLink`): opens the 收藏冊 from 找 ETF and 成就. Counts what the book counts,
 * delisted cards included. testTag `dex-book-link`.
 */
@Composable
fun DexBookLink(modifier: Modifier = Modifier) {
    val store = LocalAppStore.current
    val navigator = LocalNavigator.current
    val skin = LocalSkin.current
    val portfolio by store.data.portfolio.collectAsStateWithLifecycle()
    val catalog by store.market.catalog.collectAsStateWithLifecycle()
    val (got, total) = remember(portfolio, catalog) { DexBook.count(store.market.dexFunds, (portfolio.game ?: GameState()).collected) }
    Text(
        DexBook.linkText(got, total),
        style = skinText(SkinFont.Mono(12f), if (skin.lightText) skin.palette.accent else skin.palette.ink),
        modifier = modifier.defaultMinSize(minHeight = Spacing.touch).clickable(role = Role.Button) { navigator.push(AppRoute.DexBook) }
            .semantics { contentDescription = DexBook.linkText(got, total).removeSuffix("　›") + "，打開圖鑑收藏冊" }
            .padding(vertical = 14.dp).testTag("dex-book-link"),
    )
}
