package com.sonia.etftogo.ui.sources

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sonia.etftogo.core.sources.CatalogSnapshot
import com.sonia.etftogo.core.support.DataChecks
import com.sonia.etftogo.core.support.TaiwanMarket
import com.sonia.etftogo.core.support.decimal
import com.sonia.etftogo.core.support.ymdText
import com.sonia.etftogo.data.market.failureText
import com.sonia.etftogo.data.market.slashDay
import com.sonia.etftogo.data.market.taipeiFormat
import com.sonia.etftogo.nav.AppRoute
import com.sonia.etftogo.nav.LocalNavigator
import com.sonia.etftogo.ui.design.FixedColors
import com.sonia.etftogo.ui.design.LocalSkin
import com.sonia.etftogo.ui.design.SkinButton
import com.sonia.etftogo.ui.design.SkinCard
import com.sonia.etftogo.ui.design.SkinDivider
import com.sonia.etftogo.ui.design.SkinFont
import com.sonia.etftogo.ui.design.SkinFormRow
import com.sonia.etftogo.ui.design.SkinPage
import com.sonia.etftogo.ui.design.SkinSection
import com.sonia.etftogo.ui.design.SkinTag
import com.sonia.etftogo.ui.design.ToolPageHeader
import com.sonia.etftogo.ui.design.palette
import com.sonia.etftogo.ui.design.skinText
import com.sonia.etftogo.ui.shell.LocalAppStore
import kotlinx.coroutines.launch
import java.time.Instant

/** 資料更新's 市場報價 status (iPhone `QuoteFeedRow`): the feed's own state with a key (盤中即時 only while it runs), else each day's close. */
data class QuoteFeedStatus(val status: String, val tone: Tone, /** The feed's own words (key rejected, rate limit, key in use elsewhere). */ val note: String?) {
    enum class Tone { OK, INFO, WAITING, ALERT }

    companion object {
        fun of(hasKey: Boolean, status: com.sonia.etftogo.data.market.LiveStatus): QuoteFeedStatus = when {
            !hasKey -> QuoteFeedStatus("每日收盤", Tone.INFO, null)
            status.note.isNotEmpty() -> QuoteFeedStatus("連線提醒", Tone.ALERT, status.note)
            status.running -> QuoteFeedStatus("盤中即時", Tone.OK, null)
            !status.marketOpen -> QuoteFeedStatus("收盤後", Tone.INFO, null)
            status.connecting || status.reconnecting -> QuoteFeedStatus("連線中", Tone.WAITING, null)
            else -> QuoteFeedStatus("未連線", Tone.WAITING, null)
        }

    /** ETF 名單's lines. */
        fun catalogLines(catalog: CatalogSnapshot?): List<String> =
            listOf("上市資料日 ${catalog?.listedDate ?: "—"}・上櫃取得日 ${catalog?.fetchedDay ?: "—"}", "共 ${catalog?.funds?.size ?: 0} 個代號")
    }
}

/** 資料更新 (iPhone `SourcesView`): where each kind of data comes from, how fresh it is, and 立即更新. */
@Composable
fun SourcesScreen() {
    val store = LocalAppStore.current
    val market = store.market
    val nav = LocalNavigator.current
    val scope = rememberCoroutineScope()
    val p = LocalSkin.current.palette
    val portfolio by store.data.portfolio.collectAsStateWithLifecycle()
    val official by market.official.collectAsStateWithLifecycle()
    val catalog by market.catalog.collectAsStateWithLifecycle()
    val daily by market.daily.collectAsStateWithLifecycle()
    val refreshing by market.refreshing.collectAsStateWithLifecycle()
    val officialRefreshing by market.officialRefreshing.collectAsStateWithLifecycle()
    val catalogRefreshing by market.catalogRefreshing.collectAsStateWithLifecycle()
    val officialMessage by market.officialMessage.collectAsStateWithLifecycle()
    val catalogMessage by market.catalogMessage.collectAsStateWithLifecycle()
    val message by market.message.collectAsStateWithLifecycle()
    val hasKey by market.keys.saved.collectAsStateWithLifecycle()
    val noLive = remember { kotlinx.coroutines.flow.MutableStateFlow(com.sonia.etftogo.data.market.LiveStatus()) }
    val liveStatus by (market.live?.status ?: noLive).collectAsStateWithLifecycle()
    val lastTrade = portfolio.trades.orEmpty().maxByOrNull { it.date }
    SkinPage(testTag = "sources") {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("資料更新", style = skinText(SkinFont.Title(20f), p.ink), modifier = Modifier.weight(1f))
            SkinButton("全部更新", primary = false, onClick = {
                scope.launch { market.refreshOfficial(); if (portfolio.holdings.isNotEmpty()) market.refresh() }
            })
        }
        SkinCard {
            val feed = QuoteFeedStatus.of(hasKey, liveStatus)
            val latest = liveStatus.lastUpdate ?: portfolio.quotes.values.maxOfOrNull { it.fetchedAt }
            val lines = (if (hasKey) listOf("最後更新：${latest?.let { taipeiFormat("yyyy/MM/dd HH:mm").format(it) } ?: "—"}")
                else listOf("收盤資料日：${daily?.day?.let(::slashDay) ?: "—"}", "看盤中即時價：在「行情連線」貼上自己的金鑰")) + listOfNotNull(feed.note)
            val tint = when (feed.tone) {
                QuoteFeedStatus.Tone.OK -> FixedColors.green
                QuoteFeedStatus.Tone.INFO -> p.accent
                QuoteFeedStatus.Tone.WAITING -> FixedColors.orange
                QuoteFeedStatus.Tone.ALERT -> FixedColors.red
            }
            SourceRow("市場報價（台股）", feed.status, tint, lines,
                Modifier.testTag("sources-quotes"), if (refreshing) "更新中…" else "立即更新", !refreshing, alertLine = feed.note) { scope.launch { market.refresh() } }
            SkinDivider(seed = 32uL)
            SourceRow("我的持有", "已儲存", FixedColors.green, listOf("最後異動：${lastTrade?.let { ymdText(it.date) } ?: "—"}"),
                action = "匯入／更新") { nav.push(AppRoute.Broker) }
            SkinDivider(seed = 33uL)
            SourceRow("配息資料", "官方公告", FixedColors.green, listOf("更新：上市 ${official.sources["twse"] ?: "—"}・上櫃 ${official.sources["tpex"] ?: "—"}"),
                action = if (officialRefreshing) "更新中…" else "立即更新", enabled = !officialRefreshing,
                tag = "sources-official") { scope.launch { market.refreshOfficial() } }
            SkinDivider(seed = 34uL)
            SourceRow("ETF 名單", "官方名單", FixedColors.green, QuoteFeedStatus.catalogLines(catalog),
                action = if (catalogRefreshing) "更新中…" else "立即更新", enabled = !catalogRefreshing,
                tag = "sources-catalog") { scope.launch { market.refreshCatalog() } }
            SkinDivider(seed = 35uL)
            SourceRow("回測歷史資料", "官方資料", FixedColors.green, listOf("證交所：個股日成交資訊、除權除息計算結果表、ETF 分割",
                "櫃買中心：個股日成交資訊、除權除息計算結果表", "按下開始回測才下載，存在手機裡"))
            SkinDivider(seed = 36uL)
            SourceRow("ETF 成分股", "投信官網", FixedColors.green, listOf("投信官網公開的持股：元大、國泰、富邦、群益、復華、中國信託",
                "其他投信：存了富果金鑰時向富果查詢", "按下更新成分股才下載，每檔一天一次"))
        }
        (officialMessage ?: catalogMessage ?: message)?.let { Text(it, style = skinText(SkinFont.Body(11f), p.sub), modifier = Modifier.testTag("sources-message")) }
        Text("你自己的配息紀錄仍以券商入帳為準；官方資料用來帶入每單位金額與日期、推算配息頻率。上櫃 ETF 只有近期除權息預告，沒有歷史紀錄與發放日。",
            style = skinText(SkinFont.Body(11f), p.sub))
    }
}

@Composable
private fun SourceRow(
    title: String, status: String, tint: androidx.compose.ui.graphics.Color, lines: List<String>, modifier: Modifier = Modifier,
    action: String? = null, enabled: Boolean = true, tag: String? = null, alertLine: String? = null, onAction: () -> Unit = {},
) {
    val p = LocalSkin.current.palette
    Row(modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Top) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(title, style = skinText(SkinFont.Title(14f), p.ink))
                SkinTag("● $status", tint = tint)
            }
            lines.forEach { Text(it, style = skinText(SkinFont.Body(11f), if (it == alertLine) FixedColors.red else p.sub)) }
        }
        if (action != null) SkinButton(action, primary = false, enabled = enabled, onClick = onAction,
            modifier = if (tag != null) Modifier.testTag(tag) else Modifier)
    }
}

/** 行情連線 (iPhone `ConnectionView`): save, check and remove the viewer's own 富果 key. */
@Composable
fun ConnectionScreen() {
    val store = LocalAppStore.current
    val market = store.market
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val p = LocalSkin.current.palette
    val hasKey by market.keys.saved.collectAsStateWithLifecycle()
    val refreshing by market.refreshing.collectAsStateWithLifecycle()
    var key by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("") }
    fun open(url: String) { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) } }
    SkinPage(testTag = "connection") {
        ToolPageHeader("MARKET DATA", "行情連線", "富果金鑰與盤中報價")
        SkinSection("富果金鑰") {
            SkinFormRow(if (hasKey) "已儲存金鑰" else "尚未設定金鑰") { Text(if (hasKey) "🔑" else "—", style = skinText(SkinFont.Body(15f), if (hasKey) p.accent else p.sub)) }
            SkinDivider(seed = 1uL)
            BasicTextField(
                key, { key = it }, singleLine = true, textStyle = skinText(SkinFont.Body(15f), p.ink), cursorBrush = SolidColor(p.accent),
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
                modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp).defaultMinSize(minHeight = 48.dp)
                    .semantics { contentDescription = "貼上富果 API Key" }.testTag("connection-key"),
                decorationBox = { inner ->
                    Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp)) {
                        if (key.isEmpty()) Text("貼上富果 API Key", style = skinText(SkinFont.Body(15f), p.dim))
                        inner()
                    }
                },
            )
            SkinButton("安全儲存金鑰", stretch = true, modifier = Modifier.padding(bottom = 10.dp).testTag("connection-save"), onClick = {
                message = try {
                    if (key.isBlank()) "請先輸入金鑰。" else { market.keys.save(key); key = ""; market.live?.restart(); "已存入這支手機，以 Android Keystore 加密保存；尚未驗證行情權限。" }
                } catch (error: Exception) { failureText(error) }
            })
        }
        SkinSection("驗證") {
            Column(Modifier.padding(vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SkinButton(if (refreshing) "連線中…" else "驗證連線並取得 0050 報價", primary = false, stretch = true, enabled = hasKey && !refreshing,
                    modifier = Modifier.testTag("connection-verify"), onClick = {
                        scope.launch {
                            market.refresh(listOf("0050"))
                            val failed = market.message.value
                            message = failed ?: market.quote("0050")?.let { "已取得 ${it.date} ${if (it.trial == true) "試撮價" else "報價"}：${decimal(it.price)} 元。" } ?: ""
                        }
                    })
                if (hasKey) SkinButton("移除金鑰", primary = false, stretch = true, modifier = Modifier.testTag("connection-remove"),
                    onClick = { market.keys.remove(); market.live?.restart(); message = "已移除金鑰。" })
            }
        }
        if (message.isNotEmpty()) SkinCard { Text(message, style = skinText(SkinFont.Body(14f), p.ink), modifier = Modifier.testTag("connection-message")) }
        SkinSection("說明") {
            Column(Modifier.padding(vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Link("申請或管理富果行情金鑰") { open("https://developer.fugle.tw/docs/key/") }
                Text("沒有金鑰時顯示每個交易日的開盤與收盤價，收盤後更新。想看盤中即時價，請向富果申請你自己的個人金鑰貼在上方；金鑰只供你本人使用，請勿分享給他人。金鑰只傳送給富果官方 API，且不寫入備份；可用商品與請求額度依你的富果方案而定。",
                    style = skinText(SkinFont.Body(13f), p.sub))
                Link("查看富果行情 API 說明") { open("https://developer.fugle.tw/docs/data/http-api/getting-started/") }
            }
        }
    }
}

@Composable
private fun Link(title: String, onClick: () -> Unit) {
    val p = LocalSkin.current.palette
    Text(title, style = skinText(SkinFont.Body(14f), p.ink).copy(textDecoration = TextDecoration.Underline),
        modifier = Modifier.defaultMinSize(minHeight = 48.dp).clickable(role = Role.Button, onClick = onClick).padding(vertical = 12.dp))
}
