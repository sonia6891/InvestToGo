package com.sonia.etftogo.ui.member

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sonia.etftogo.AppStore
import com.sonia.etftogo.core.analytics.SnapshotChange
import com.sonia.etftogo.core.analytics.SnapshotDiff
import com.sonia.etftogo.core.analytics.WeightChange
import com.sonia.etftogo.core.models.ComponentSnapshot
import com.sonia.etftogo.core.models.Fund
import com.sonia.etftogo.core.models.FundComponent
import com.sonia.etftogo.core.models.MemberFeature
import com.sonia.etftogo.core.models.Portfolio
import com.sonia.etftogo.core.models.isActive
import com.sonia.etftogo.core.support.decimal
import com.sonia.etftogo.core.support.signed
import com.sonia.etftogo.data.market.HoldingsClient
import com.sonia.etftogo.data.market.failureText
import com.sonia.etftogo.nav.Feature
import com.sonia.etftogo.nav.LocalNavigator
import com.sonia.etftogo.ui.design.LocalSkin
import com.sonia.etftogo.ui.design.LocalUiTesting
import com.sonia.etftogo.ui.design.SkinButton
import com.sonia.etftogo.ui.design.SkinCard
import com.sonia.etftogo.ui.design.SkinFont
import com.sonia.etftogo.ui.design.SkinHeadingMark
import com.sonia.etftogo.ui.design.SkinPage
import com.sonia.etftogo.ui.design.ToolPageHeader
import com.sonia.etftogo.ui.design.palette
import com.sonia.etftogo.ui.design.skinText
import com.sonia.etftogo.ui.detail.holdingsSupported
import com.sonia.etftogo.ui.detail.isBondFund
import com.sonia.etftogo.ui.detail.refreshComponents
import com.sonia.etftogo.ui.shell.LocalAppStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** 主動式追蹤's rules and words (iPhone `ActiveTrackingView` statics, `trackedActiveFunds`). */
object ActiveTracking {
    const val supported = "目前支援元大、國泰、富邦、群益、復華、中信六家投信。"
    const val unsupportedNote = "統一、野村、安聯、摩根、聯博、凱基、第一金、永豐、台新、兆豐等投信暫不支援；在設定的「富果行情連線」存自己的金鑰，就能讀到它們的成分股。"

    fun refreshesOnAppear(member: Boolean, testing: Boolean, offline: Boolean) = member && !testing && !offline

    /** The active ETFs held or in the favourites, by code; active bond ETFs are left out (they hold no stocks). */
    fun tracked(p: Portfolio, isETF: (String) -> Boolean, isBond: (String) -> Boolean, fund: (String) -> Fund): List<Fund> =
        (p.holdings.map { it.symbol }.toSet() + p.favorites).sorted()
            .filter { isETF(it) && !isBond(it) }.map(fund).filter { it.isActive }

    /** Newest first (iPhone `componentHistory(for:)`). */
    fun history(p: Portfolio, symbol: String): List<ComponentSnapshot> = p.componentHistory?.get(symbol).orEmpty().sortedByDescending { it.date }

    /** Made-up names and numbers for the preview behind the lock. */
    val sample = SnapshotChange(
        from = "2026-11-11", to = "2026-11-13",
        added = listOf(FundComponent("1001", "範例股票 A", 3.2)),
        removed = listOf(FundComponent("1002", "範例股票 B", 1.8)),
        changed = listOf(WeightChange(FundComponent("1003", "範例股票 C", 12.4), 2.1), WeightChange(FundComponent("1004", "範例股票 D", 4.6), -1.2)),
    )
}

/** What changed between two days of an ETF's holdings (iPhone `HoldingChangeList`). */
@Composable
fun HoldingChangeList(change: SnapshotChange, modifier: Modifier = Modifier) {
    val p = LocalSkin.current.palette
    Column(modifier.fillMaxWidth()) {
        if (change.mixedSources) {
            Text(SnapshotDiff.mixedSources, style = skinText(SkinFont.Body(14f), p.sub), modifier = Modifier.testTag("holding-changes-mixed"))
        } else {
            Text(change.title, style = skinText(SkinFont.Title(15f), p.ink))
            if (change.isEmpty) Text("這兩次公布的持股沒有變化。", style = skinText(SkinFont.Body(12f), p.sub), modifier = Modifier.padding(top = 6.dp))
        }
        @Composable fun heading(text: String) = Row(Modifier.padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            SkinHeadingMark(); Text(text, style = skinText(SkinFont.Title(13f), p.accent))
        }
        @Composable fun row(c: FundComponent, value: String, note: String) = Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(Modifier.weight(1f)) {
                Text(c.name ?: c.symbol, style = skinText(SkinFont.Title(14f), p.ink))
                Text(c.symbol, style = skinText(SkinFont.Mono(11f), p.sub))
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(value, style = skinText(SkinFont.Mono(14f), p.ink))
                Text(note, style = skinText(SkinFont.Body(11f), p.sub))
            }
        }
        if (change.added.isNotEmpty()) { heading("新增 ${change.added.size} 檔"); change.added.forEach { row(it, "${decimal(it.weight)}%", "目前權重") } }
        if (change.removed.isNotEmpty()) { heading("剔除 ${change.removed.size} 檔"); change.removed.forEach { row(it, "${decimal(it.weight)}%", "原本權重") } }
        if (change.changed.isNotEmpty()) {
            heading(if (change.changedCut) "權重變化（變動最大的前 ${SnapshotDiff.limit} 檔）" else "權重變化")
            change.changed.forEach { row(it.component, "${signed(it.delta, ::decimal)} 個百分點", "目前 ${decimal(it.component.weight)}%") }
        }
    }
}

/** 主動式追蹤 (iPhone `ActiveTrackingView`, 怪獸會員). A member's list refreshes itself quietly when the screen opens. */
@Composable
fun ActiveTrackingScreen() {
    val store = LocalAppStore.current
    val nav = LocalNavigator.current
    val testing = LocalUiTesting.current
    val p = LocalSkin.current.palette
    val scope = rememberCoroutineScope()
    val portfolio by store.data.portfolio.collectAsStateWithLifecycle()
    val access by store.membership.access.collectAsStateWithLifecycle()
    val offline by store.market.offline.collectAsStateWithLifecycle()
    var busy by remember { mutableStateOf(false) }
    val errors = remember { mutableStateMapOf<String, String>() }
    var job by remember { mutableStateOf<Job?>(null) }
    val funds = ActiveTracking.tracked(portfolio, store.market::isETF, store::isBondFund, store.market::dexFund)

    fun refresh(symbols: List<String>, quiet: Boolean) {
        job?.cancel()
        job = scope.launch {
            busy = true
            if (!quiet) errors.clear()
            for (symbol in symbols) {
                try { store.refreshComponents(symbol) } catch (e: CancellationException) { throw e } catch (e: Exception) { if (!quiet) errors[symbol] = failureText(e) }
            }
            busy = false
        }
    }
    LaunchedEffect(Unit) {
        val ids = funds.map { it.id }.filter { store.holdingsSupported(it) }
        if (ids.isNotEmpty() && ActiveTracking.refreshesOnAppear(access.has(MemberFeature.ACTIVE_TRACKING), testing, offline)) refresh(ids, true)
    }
    DisposableEffect(Unit) { onDispose { job?.cancel() } }

    SkinPage(testTag = "active-tracking") {
        ToolPageHeader("ACTIVE", "主動式追蹤", "主動式 ETF 前後兩次持股的變化")
        MemberLock(MemberFeature.ACTIVE_TRACKING, preview = {
            SkinCard {
                Row(Modifier.fillMaxWidth()) {
                    Column(Modifier.weight(1f)) {
                        Text("範例主動式 ETF", style = skinText(SkinFont.Title(16f), p.ink))
                        Text("00000A", style = skinText(SkinFont.Mono(11f), p.sub))
                    }
                    Text("最新資料 11/13", style = skinText(SkinFont.Mono(11f), p.sub))
                }
                HoldingChangeList(ActiveTracking.sample, Modifier.padding(top = 12.dp))
            }
        }) {
            if (funds.isEmpty()) {
                SkinCard {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("你持有或收藏的 ETF 裡還沒有主動式 ETF。", style = skinText(SkinFont.Title(15f), p.ink), modifier = Modifier.testTag("active-tracking-empty"))
                        Text("把主動式 ETF 加進收藏或持有，就會出現在這裡。", style = skinText(SkinFont.Body(12f), p.sub))
                        SkinButton("去找主動式 ETF", onClick = { nav.open(Feature.FIND) }, primary = false, modifier = Modifier.testTag("active-tracking-find"))
                    }
                }
            } else {
                SkinCard {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        SkinButton(if (busy) "更新中…" else "更新", onClick = { refresh(funds.map { it.id }, false) }, enabled = !busy,
                            modifier = Modifier.testTag("active-tracking-refresh"))
                        Text("每檔一天更新一次；變化是最新兩次持股的比較。", style = skinText(SkinFont.Body(11f), p.sub))
                    }
                }
                funds.forEach { fund -> FundCard(store, portfolio, fund, errors[fund.id]) }
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            val style = skinText(SkinFont.Body(11f), p.sub)
            Text(ActiveTracking.supported, style = style, modifier = Modifier.testTag("active-tracking-supported"))
            Text(ActiveTracking.unsupportedNote, style = style)
            Text("資料來自各投信官網公開的持股，更新時間依投信而定。", style = style)
            Text("這裡只整理公開持股的變動，不是投資建議。", style = style)
        }
    }
}

@Composable
private fun FundCard(store: AppStore, portfolio: Portfolio, fund: Fund, error: String?) {
    val p = LocalSkin.current.palette
    val history = ActiveTracking.history(portfolio, fund.id)
    val latest = history.firstOrNull() ?: portfolio.components?.get(fund.id)
    SkinCard {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(Modifier.weight(1f)) {
                Text(fund.name, style = skinText(SkinFont.Title(16f), p.ink))
                Text(fund.id, style = skinText(SkinFont.Mono(11f), p.sub))
            }
            latest?.let { Text("最新資料 ${SnapshotDiff.shortDay(it.date)}", style = skinText(SkinFont.Mono(11f), p.sub)) }
        }
        error?.let { Text(it, style = skinText(SkinFont.Body(12f), p.up), modifier = Modifier.padding(top = 8.dp)) }
        val change = SnapshotDiff.latest(history)
        when {
            change != null -> HoldingChangeList(change, Modifier.padding(top = 12.dp))
            latest != null -> Text("下次更新後就能看到變化", style = skinText(SkinFont.Body(14f), p.sub), modifier = Modifier.padding(top = 12.dp))
            error == null && !store.holdingsSupported(fund.id) ->
                Text(HoldingsClient.unsupportedMessage(fund.name), style = skinText(SkinFont.Body(14f), p.sub), modifier = Modifier.padding(top = 12.dp))
            else -> Text("還沒有這檔的持股資料，按「更新」取得。", style = skinText(SkinFont.Body(14f), p.sub), modifier = Modifier.padding(top = 12.dp))
        }
    }
}
