package com.sonia.etftogo.ui.find

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sonia.etftogo.core.game.GameState
import com.sonia.etftogo.core.models.Fund
import com.sonia.etftogo.core.models.Quote
import com.sonia.etftogo.core.support.priceText
import com.sonia.etftogo.nav.AppRoute
import com.sonia.etftogo.nav.LocalNavigator
import com.sonia.etftogo.ui.design.LocalSkin
import com.sonia.etftogo.ui.design.SkinFont
import com.sonia.etftogo.ui.design.SkinPage
import com.sonia.etftogo.ui.design.Spacing
import com.sonia.etftogo.ui.design.palette
import com.sonia.etftogo.ui.design.skinText
import com.sonia.etftogo.ui.market.OfflineBar
import com.sonia.etftogo.ui.market.SkinChange
import com.sonia.etftogo.ui.shell.LocalAppStore

/**
 * A 找 ETF page: while offline, the thin 「離線中」 strip across the top (the iPhone draws it above every screen in
 * `RootView`; the Android shell has no such strip yet, so these screens draw it themselves), then the [SkinPage].
 */
@Composable
internal fun FindPage(testTag: String? = null, content: @Composable ColumnScope.() -> Unit) {
    val market = LocalAppStore.current.market
    val offline by market.offline.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxSize()) {
        if (offline) {
            val stamp = market.lastDataStamp()
            OfflineBar(stamp?.first, timed = stamp?.second ?: true)
        }
        SkinPage(Modifier.weight(1f), testTag = testTag, content = content)
    }
}

/** One 找 ETF row (iPhone `FundRow`): code (big numerals) and name, price and the day's move. */
@Composable
internal fun FundRow(fund: Fund, quote: Quote?, changeTag: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val p = LocalSkin.current.palette
    Row(
        modifier.defaultMinSize(minHeight = Spacing.touch).clickable(role = Role.Button, onClick = onClick).padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(fund.id, style = skinText(SkinFont.Big(22f), p.ink), maxLines = 1)
            Text(fund.name, style = skinText(SkinFont.Body(12f), p.sub), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(quote?.let { priceText(it.price) } ?: "—", style = skinText(SkinFont.Mono(14f), p.ink))
            SkinChange(quote, Modifier.testTag(changeTag), size = 11f)
        }
    }
}

/** ☆ / ★ beside a fund (iPhone `FavoriteStar`): adds it to 自選 or takes it off, in place. */
@Composable
internal fun FavoriteStar(symbol: String) {
    val store = LocalAppStore.current
    val p = LocalSkin.current.palette
    val portfolio by store.data.portfolio.collectAsStateWithLifecycle()
    val on = symbol in portfolio.favorites
    Box(
        Modifier.size(Spacing.touch).clickable(role = Role.Button) { store.data.toggleFavorite(symbol) }
            .semantics { contentDescription = if (on) "取消自選 $symbol" else "加入自選 $symbol" },
        contentAlignment = Alignment.Center,
    ) {
        Text(if (on) "★" else "☆", style = skinText(SkinFont.Title(20f), if (on) p.accent else p.dim))
    }
}

/**
 * A sheet's top line in the skin's fonts (iPhone `SkinSheetHeader`): the title, with a text button on either side
 * (取消, 關閉).
 */
@Composable
internal fun SkinSheetHeader(title: String, leading: String? = null, onLeading: () -> Unit = {}, trailing: String? = null, onTrailing: () -> Unit = {}) {
    val p = LocalSkin.current.palette
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(top = 12.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        SheetSide(leading, onLeading, Alignment.CenterStart)
        Text(title, style = skinText(SkinFont.Title(17f), p.ink), maxLines = 1, modifier = Modifier.weight(1f).semantics { heading() },
            textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        SheetSide(trailing, onTrailing, Alignment.CenterEnd)
    }
}

@Composable
private fun SheetSide(text: String?, onClick: () -> Unit, alignment: Alignment) {
    val p = LocalSkin.current.palette
    Box(Modifier.width(72.dp).defaultMinSize(minHeight = Spacing.touch).let { if (text != null) it.clickable(role = Role.Button, onClick = onClick) else it },
        contentAlignment = alignment) {
        if (text != null) Text(text, style = skinText(SkinFont.Mono(13f), p.ink))
    }
}

/** 「我的圖鑑 N / M　›」 (iPhone `DexBookLink`): opens the 收藏冊. Counts what the book counts, delisted cards included. */
@Composable
internal fun DexBookLink() {
    val store = LocalAppStore.current
    val skin = LocalSkin.current
    val p = skin.palette
    val nav = LocalNavigator.current
    val portfolio by store.data.portfolio.collectAsStateWithLifecycle()
    // Read here so a new ETF list recounts.
    val catalog by store.market.catalog.collectAsStateWithLifecycle()
    val (got, total) = Discover.dexBookCount(catalog?.let { store.market.dexFunds } ?: emptyList(), (portfolio.game ?: GameState()).collected)
    Box(Modifier.defaultMinSize(minHeight = Spacing.touch).clickable(role = Role.Button, onClickLabel = "打開圖鑑收藏冊") { nav.push(AppRoute.DexBook) }
        .testTag("dex-book-link"), contentAlignment = Alignment.CenterStart) {
        Text(Discover.dexBookText(got, total), style = skinText(SkinFont.Mono(12f), if (skin.lightText) p.accent else p.ink))
    }
}

/** 編輯's pick mark (iPhone `SkinCheck` as 我的自選 uses it): a filled disc with a tick, or an empty ring. */
@Composable
internal fun PickMark(done: Boolean, size: Dp = 22.dp) {
    val p = LocalSkin.current.palette
    Box(
        Modifier.size(size).let { if (done) it.background(p.ink, CircleShape) else it.border(2.dp, p.dim, CircleShape) },
        contentAlignment = Alignment.Center,
    ) {
        if (done) Text("✓", style = skinText(SkinFont.Title(13f), p.page))
    }
}

/** A thin line between list rows (the iPhone list's 1pt rule). */
@Composable
internal fun RowRule() {
    val p = LocalSkin.current.palette
    Spacer(Modifier.fillMaxWidth().height(1.dp).background(p.line))
}

/** A section title with its note under it (iPhone `SectionHeading`). */
@Composable
internal fun FindHeading(title: String, subtitle: String?, modifier: Modifier = Modifier) {
    val p = LocalSkin.current.palette
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            com.sonia.etftogo.ui.design.SkinHeadingMark()
            Text(title, style = skinText(SkinFont.Title(16f), p.ink), modifier = Modifier.semantics { heading() })
        }
        if (subtitle != null) Text(subtitle, style = skinText(SkinFont.Body(12f), p.sub))
    }
}
