package com.sonia.etftogo.ui.pocket

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sonia.etftogo.core.analytics.SellCosts
import com.sonia.etftogo.core.design.SkinArtName
import com.sonia.etftogo.core.support.money
import com.sonia.etftogo.core.support.shown
import com.sonia.etftogo.data.AppSettings
import com.sonia.etftogo.data.market.ChangeText
import com.sonia.etftogo.nav.AppRoute
import com.sonia.etftogo.nav.Feature
import com.sonia.etftogo.nav.LocalNavigator
import com.sonia.etftogo.ui.design.LocalSkin
import com.sonia.etftogo.ui.design.SkinButton
import com.sonia.etftogo.ui.design.SkinCard
import com.sonia.etftogo.ui.design.SkinFont
import com.sonia.etftogo.ui.design.SkinImage
import com.sonia.etftogo.ui.design.SkinLinkRow
import com.sonia.etftogo.ui.design.SkinPage
import com.sonia.etftogo.ui.design.SkinTag
import com.sonia.etftogo.ui.design.palette
import com.sonia.etftogo.ui.design.skinCardSurface
import com.sonia.etftogo.ui.design.skinText
import com.sonia.etftogo.ui.detail.marketValue
import com.sonia.etftogo.ui.dividends.Line
import com.sonia.etftogo.ui.dividends.routeID
import com.sonia.etftogo.ui.market.SkinChange
import com.sonia.etftogo.ui.records.AppNotice
import com.sonia.etftogo.ui.shell.LocalAppStore
import kotlinx.coroutines.launch

/**
 * 怪獸 (iPhone `HomeView`, spec 5.7): the skin's pocket, 「我的怪獸 · N 檔」, the total value in the big face, the total gain
 * or loss as a tag, the allocation bar, a row per holding and 「＋ 加一檔」. An empty pocket is the object, one sentence and
 * one button — never an NT$ 0. Search, watchlist, the eye, notices and settings are small icons on one strip of the skin's
 * card. Pulling down refreshes prices.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PocketScreen() {
    val store = LocalAppStore.current
    val scope = rememberCoroutineScope()
    val portfolio by store.data.portfolio.collectAsStateWithLifecycle()
    val refreshing by store.market.refreshing.collectAsStateWithLifecycle()
    var pulled by remember { mutableStateOf(false) }
    var hidden by remember { mutableStateOf(store.data.settings.getBool(AppSettings.Keys.hideAmounts)) }
    val holdings = portfolio.holdings
    val summary = PocketSummary.of(holdings) { store.marketValue(it) }
    val count = holdings.map { it.symbol }.toSet().size
    PullToRefreshBox(isRefreshing = pulled && refreshing, onRefresh = {
        val symbols = holdings.map { it.symbol } + portfolio.favorites.sorted()
        if (symbols.isNotEmpty()) scope.launch { pulled = true; try { store.market.refresh(symbols) } finally { pulled = false } }
    }, modifier = Modifier.fillMaxSize()) {
        SkinPage(testTag = "pocket") {
            TopBar(count, filled = holdings.isNotEmpty(), hidden = hidden) {
                hidden = !hidden
                store.data.settings.putString(AppSettings.Keys.hideAmounts, if (hidden) "true" else "false")
            }
            if (holdings.isEmpty()) {
                Newbie(hasTrades = !portfolio.trades.isNullOrEmpty())
            } else {
                // A holding recorded before an ETF split: asked about here, one at a time.
                SplitQuestionCard()
                Hero(summary, count, hidden)
                Holdings(summary, hidden)
                More(holdings)
            }
        }
    }
}

@Composable
private fun TopBar(count: Int, filled: Boolean, hidden: Boolean, toggle: () -> Unit) {
    val store = LocalAppStore.current
    val nav = LocalNavigator.current
    val p = LocalSkin.current.palette
    val portfolio by store.data.portfolio.collectAsStateWithLifecycle()
    val alerts by store.data.alerts.collectAsStateWithLifecycle()
    val official by store.market.official.collectAsStateWithLifecycle()
    val s = store.data.settings
    val unread = AppNotice.unreadCount(AppNotice.all(portfolio, alerts, official, store.data.now()), s.getString(AppSettings.Keys.readNotices),
        s.getString(AppSettings.Keys.startedDay))
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text("PKT×%03d".format(count), style = skinText(SkinFont.Mono(11f), p.sub), modifier = Modifier.weight(1f))
        Row(Modifier.skinCardSurface().padding(horizontal = 4.dp)) {
            Glyph(GlyphKind.SEARCH, "搜尋 ETF", "home-search") { nav.open(Feature.FIND) }
            Glyph(GlyphKind.STAR, "我的自選", "home-watchlist") { nav.push(AppRoute.Watchlist) }
            if (filled) Glyph(if (hidden) GlyphKind.EYE_SLASH else GlyphKind.EYE, if (hidden) "顯示金額" else "隱藏金額", "home-hide", onClick = toggle)
            Glyph(GlyphKind.BELL, if (unread > 0) "通知中心，$unread 則未讀" else "通知中心", "home-notices", dot = unread > 0) { nav.push(AppRoute.Notices) }
            Glyph(GlyphKind.GEAR, "設定", "home-settings") { nav.push(AppRoute.Settings) }
        }
    }
}

/** The pocket, one sentence and one button: nothing to add up yet, so no number at all. */
@Composable
private fun Newbie(hasTrades: Boolean) {
    val nav = LocalNavigator.current
    val p = LocalSkin.current.palette
    Column(Modifier.fillMaxWidth().padding(top = 24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(18.dp)) {
        SkinImage(SkinArtName.POCKET, Modifier.size(220.dp), description = "空的怪獸")
        Text("怪獸還是空的，放進第一檔 ETF 開始追蹤。", style = skinText(SkinFont.Body(15f), p.ink), textAlign = TextAlign.Center,
            modifier = Modifier.testTag("pocket-newbie"))
        SkinButton("＋ 加一檔", onClick = { nav.push(AppRoute.HoldingForm()) }, modifier = Modifier.testTag("pocket-add"))
        if (hasTrades) {
            SkinCard(Modifier.padding(top = 8.dp)) {
                SkinLinkRow("交易紀錄", "買進、賣出、調整與匯入", { nav.push(AppRoute.Trades) }, Modifier.testTag("pocket-newbie-trades"))
                Line()
                SkinLinkRow("資產總覽", "報酬、配息與配置一次看", { nav.push(AppRoute.Overview) }, Modifier.testTag("pocket-newbie-overview"))
            }
        }
    }
}

@Composable
private fun Hero(summary: PocketSummary, count: Int, hidden: Boolean) {
    val p = LocalSkin.current.palette
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SkinImage(SkinArtName.POCKET, Modifier.size(200.dp), description = "我的怪獸，$count 檔 ETF")
        Text("我的怪獸 · $count 檔", style = skinText(SkinFont.Mono(11f), p.sub))
        Text(summary.total?.let { "NT$ ${shown(money(it), hidden)}" } ?: "NT$ —", style = skinText(SkinFont.Big(42f), p.ink), maxLines = 1,
            modifier = Modifier.testTag("portfolio-value"))
        summary.gainPercent?.let { percent ->
            if (hidden) {
                SkinTag("損益 ＊＊＊＊", Modifier.semantics { contentDescription = "總損益已隱藏" })
            } else {
                SkinTag(ChangeText.text(percent, summary.gain, ::money), Modifier.clearAndSetSemantics {
                    contentDescription = "總損益 " + ChangeText.spoken(percent, summary.gain, ::money)
                }.testTag("portfolio-gain"), tint = p.trend(ChangeText.rounded(percent)))
            }
        }
        if (summary.missing > 0) {
            Text("另有 ${summary.missing} 筆還沒有台幣報價，未計入總市值", style = skinText(SkinFont.Body(11f), p.sub), textAlign = TextAlign.Center)
        }
    }
}

@Composable
private fun Holdings(summary: PocketSummary, hidden: Boolean) {
    val store = LocalAppStore.current
    val nav = LocalNavigator.current
    val skin = LocalSkin.current
    val p = skin.palette
    val colors = skin.allocationColors
    val pixel = skin.style.button == com.sonia.etftogo.core.design.SkinStyle.ButtonKind.PIXEL_BLOCK
    Column(Modifier.fillMaxWidth()) {
        AllocationBar(summary.rows.mapIndexedNotNull { i, row -> row.share?.let { it to colors[i % colors.size] } }, Modifier.padding(bottom = 6.dp))
        summary.rows.forEachIndexed { i, row ->
            Row(Modifier.fillMaxWidth().defaultMinSize(minHeight = 44.dp)
                .clickable(role = Role.Button) { nav.push(AppRoute.HoldingDetail(row.holding.id.routeID())) }
                .padding(vertical = 10.dp).semantics(mergeDescendants = true) {}.testTag("pocket-row-${row.holding.symbol}"),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.size(10.dp).background(colors[i % colors.size], RoundedCornerShape(if (pixel) 0.dp else 5.dp)).clearAndSetSemantics {})
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(row.holding.symbol, style = skinText(SkinFont.Big(20f), p.ink), maxLines = 1)
                    Text(PocketSummary.detail(row), style = skinText(SkinFont.Body(11f), p.sub), maxLines = 1)
                }
                Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    val quoted = store.market.quote(row.holding.symbol) != null
                    Text(row.value?.let { shown(money(it), hidden) } ?: if (quoted) "外幣報價" else "還沒有報價",
                        style = skinText(SkinFont.Mono(13f), if (row.value == null) p.sub else p.ink))
                    if (hidden) Text("＊＊＊＊", style = skinText(SkinFont.Mono(11f), p.sub))
                    else SkinChange(row.gainPercent, Modifier.testTag("pocket-change-${row.holding.symbol}"))
                }
            }
            Line()
        }
        Box(Modifier.fillMaxWidth().padding(top = 18.dp), contentAlignment = Alignment.Center) {
            SkinButton("＋ 加一檔", onClick = { nav.push(AppRoute.HoldingForm()) }, primary = false, modifier = Modifier.testTag("pocket-add"))
        }
    }
}

/** The pocket's own records and tools, below the holdings. */
@Composable
private fun More(holdings: List<com.sonia.etftogo.core.models.Holding>) {
    val store = LocalAppStore.current
    val nav = LocalNavigator.current
    val p = LocalSkin.current.palette
    val dates = holdings.mapNotNull { store.market.quote(it.symbol)?.date }.sorted()
    val access by store.membership.access.collectAsStateWithLifecycle()
    Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        // The AI tools that read these holdings, where they are looked at (使用者 2026-12-19: the AI tools were too hard to find).
        if (access.aiOnSale || access.hasAI) SkinCard(Modifier.testTag("pocket-ai")) {
            SkinLinkRow("問怪獸", com.sonia.etftogo.ui.member.AITools.pitch("ask"), { nav.push(AppRoute.AskPocket) }, Modifier.testTag("pocket-ai-ask"))
            Line()
            SkinLinkRow("組合體檢", com.sonia.etftogo.ui.member.AITools.pitch("checkup"), { nav.push(AppRoute.Checkup) }, Modifier.testTag("pocket-ai-checkup"))
        }
        SkinCard {
            SkinLinkRow("資產總覽", "報酬、配息與配置一次看", { nav.push(AppRoute.Overview) }, Modifier.testTag("home-overview"))
            Line()
            SkinLinkRow("交易紀錄", "買進、賣出、調整與匯入", { nav.push(AppRoute.Trades) }, Modifier.testTag("holdings-trades"))
            Line()
            SkinLinkRow("資產配置", "類型、產業分布與券商帳戶", { nav.push(AppRoute.Allocation) }, Modifier.testTag("holdings-allocation"))
            Line()
            SkinLinkRow("ETF 組合試算", "3、5、10 年資產預估", { nav.push(AppRoute.Combo) }, Modifier.testTag("home-combo"))
            Line()
            SkinLinkRow("提醒中心", "除息、入帳、扣款日通知你", { nav.push(AppRoute.Reminders) }, Modifier.testTag("home-reminders"))
        }
        Text("報價日期 ${dates.lastOrNull()?.replace("-", "/") ?: "—"} · 下拉更新 · 報價會更新，持股要自己記", style = skinText(SkinFont.Mono(10f), p.sub))
        if (SellCosts.enabled(store.data.settings) && holdings.any { !SellCosts.isSet(it.broker, store.data.settings) }) {
            Box(Modifier.fillMaxWidth().defaultMinSize(minHeight = 44.dp).clickable(role = Role.Button) { nav.push(AppRoute.Settings) }
                .testTag("home-fee-hint"), contentAlignment = Alignment.CenterStart) {
                Text("市值目前用原價手續費估算，到設定填入你的券商折扣會更準 ›", style = skinText(SkinFont.Body(11f), p.sub))
            }
        }
    }
}

private enum class GlyphKind { SEARCH, STAR, EYE, EYE_SLASH, BELL, GEAR }

/** A small line icon on the strip (the iPhone's SF Symbols magnifyingglass, star, eye, bell, gearshape), 44dp to tap. */
@Composable
private fun Glyph(kind: GlyphKind, label: String, tag: String, dot: Boolean = false, onClick: () -> Unit) {
    val p = LocalSkin.current.palette
    Box(Modifier.size(44.dp).clickable(role = Role.Button, onClick = onClick).semantics { contentDescription = label }.testTag(tag),
        contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(17.dp).clearAndSetSemantics {}) { drawGlyph(kind, p.sub) }
        if (dot) Box(Modifier.align(Alignment.TopEnd).padding(10.dp).size(8.dp).background(p.accent, CircleShape).clearAndSetSemantics {})
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawGlyph(kind: GlyphKind, color: Color) {
    val w = size.width
    val stroke = Stroke(w * 0.11f, cap = StrokeCap.Round)
    when (kind) {
        GlyphKind.SEARCH -> {
            drawCircle(color, w * 0.32f, Offset(w * 0.42f, w * 0.42f), style = stroke)
            drawLine(color, Offset(w * 0.66f, w * 0.66f), Offset(w * 0.92f, w * 0.92f), stroke.width, StrokeCap.Round)
        }
        GlyphKind.STAR -> {
            val path = Path()
            for (i in 0 until 10) {
                val r = if (i % 2 == 0) w * 0.48f else w * 0.2f
                val a = Math.toRadians(-90.0 + i * 36.0)
                val x = (w / 2 + r * Math.cos(a)).toFloat()
                val y = (w * 0.53f + r * Math.sin(a)).toFloat()
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            path.close()
            drawPath(path, color, style = Stroke(w * 0.09f, join = androidx.compose.ui.graphics.StrokeJoin.Round))
        }
        GlyphKind.EYE, GlyphKind.EYE_SLASH -> {
            val path = Path().apply {
                moveTo(0.04f * w, 0.5f * w)
                quadraticTo(0.5f * w, -0.05f * w, 0.96f * w, 0.5f * w)
                quadraticTo(0.5f * w, 1.05f * w, 0.04f * w, 0.5f * w)
                close()
            }
            drawPath(path, color, style = stroke)
            drawCircle(color, w * 0.14f, Offset(w / 2, w / 2))
            if (kind == GlyphKind.EYE_SLASH) drawLine(color, Offset(w * 0.12f, w * 0.1f), Offset(w * 0.88f, w * 0.9f), stroke.width, StrokeCap.Round)
        }
        GlyphKind.BELL -> {
            val path = Path().apply {
                moveTo(0.14f * w, 0.76f * w)
                lineTo(0.22f * w, 0.64f * w)
                lineTo(0.22f * w, 0.42f * w)
                cubicTo(0.22f * w, 0.18f * w, 0.36f * w, 0.1f * w, 0.5f * w, 0.1f * w)
                cubicTo(0.64f * w, 0.1f * w, 0.78f * w, 0.18f * w, 0.78f * w, 0.42f * w)
                lineTo(0.78f * w, 0.64f * w)
                lineTo(0.86f * w, 0.76f * w)
                close()
            }
            drawPath(path, color, style = stroke)
            drawLine(color, Offset(0.42f * w, 0.9f * w), Offset(0.58f * w, 0.9f * w), stroke.width, StrokeCap.Round)
        }
        GlyphKind.GEAR -> {
            val c = Offset(w / 2, w / 2)
            for (i in 0 until 8) rotate(i * 45f, c) {
                drawRect(color, Offset(w * 0.43f, w * 0.02f), Size(w * 0.14f, w * 0.2f))
            }
            drawCircle(color, w * 0.3f, c, style = stroke)
            drawCircle(color, w * 0.1f, c, style = stroke)
        }
    }
}

