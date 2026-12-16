package com.sonia.etftogo.ui.detail

import com.sonia.etftogo.lock.launchExpecting
import android.app.DatePickerDialog
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sonia.etftogo.core.models.ComponentSnapshot
import com.sonia.etftogo.core.models.FeeRecord
import com.sonia.etftogo.core.models.Fund
import com.sonia.etftogo.core.models.FundComponent
import com.sonia.etftogo.core.models.PriceHistory
import com.sonia.etftogo.core.support.DataChecks
import com.sonia.etftogo.data.market.HoldingsClient
import com.sonia.etftogo.data.market.OfficialPriceHistory
import com.sonia.etftogo.data.market.PriceHistoryLoader
import com.sonia.etftogo.data.market.TAIPEI
import com.sonia.etftogo.data.market.failureText
import com.sonia.etftogo.nav.AppRoute
import com.sonia.etftogo.nav.LocalNavigator
import com.sonia.etftogo.ui.design.LocalSkin
import com.sonia.etftogo.ui.design.SkinBar
import com.sonia.etftogo.ui.design.SkinButton
import com.sonia.etftogo.ui.design.SkinCard
import com.sonia.etftogo.ui.design.SkinChip
import com.sonia.etftogo.ui.design.SkinDivider
import com.sonia.etftogo.ui.design.SkinFont
import com.sonia.etftogo.ui.design.SkinFormRow
import com.sonia.etftogo.ui.design.SkinSection
import com.sonia.etftogo.ui.design.palette
import com.sonia.etftogo.ui.design.skinCardSurface
import com.sonia.etftogo.ui.design.skinText
import com.sonia.etftogo.ui.shell.LocalAppStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate

/** Codes fetched by themselves on this run, so a failure is not repeated on every visit (iPhone `static var tried`). */
internal object RunTried {
    val components = mutableSetOf<String>()
    val trend = mutableSetOf<String>()
}

// MARK: - 成分股

/**
 * An ETF's holdings and weights (iPhone `ComponentsContent`). A stock ETF of the six fund companies the app reads is
 * fetched by itself the first time on a run; others need a 富果 key; a bond ETF has none. 進階 imports a JSON file.
 */
@Composable
fun ComponentsContent(symbol: String) {
    val store = LocalAppStore.current
    val nav = LocalNavigator.current
    val context = LocalContext.current
    val p = LocalSkin.current.palette
    val scope = rememberCoroutineScope()
    val portfolio by store.data.portfolio.collectAsStateWithLifecycle()
    val keySaved by store.market.keys.saved.collectAsStateWithLifecycle()
    val snapshot = portfolio.components?.get(symbol)
    var busy by remember { mutableStateOf(false) }
    var showImport by rememberSaveable { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    suspend fun refresh() {
        busy = true; error = null
        try { store.refreshComponents(symbol) } catch (e: CancellationException) { throw e } catch (e: Exception) { error = failureText(e) } finally { busy = false }
    }

    val importerLock = com.sonia.etftogo.ui.shell.LocalAppStore.current.lock
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            try {
                val bytes = withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.use { it.readNBytes(1_000_001) } ?: throw com.sonia.etftogo.core.support.AppDataError("無法讀取檔案。")
                }
                val value = ComponentSnapshot.imported(bytes, symbol)
                store.data.saveComponents(value)?.let { throw com.sonia.etftogo.core.support.AppDataError(it) }
                error = null
            } catch (e: CancellationException) { throw e } catch (e: Exception) { error = failureText(e) }
        }
    }

    LaunchedEffect(symbol) {
        val bond = store.isBondFund(symbol)
        if (ComponentsText.autoloads(store.automatic, store.data.portfolio.value.components?.get(symbol) != null, busy,
                symbol in RunTried.components, store.market.isETF(symbol), bond, store.holdingsSupported(symbol))) {
            RunTried.components += symbol
            refresh()
        }
    }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        SkinCard {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(ComponentsText.title(symbol), style = skinText(SkinFont.Title(18f), p.ink))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    // The label stays 「更新成分股」 while it works, so the button is always found by its name.
                    SkinButton("更新成分股", onClick = { scope.launch { refresh() } }, enabled = !busy, horizontal = 20.dp)
                    if (busy) Text("取得中…", style = skinText(SkinFont.Mono(12f), p.sub))
                }
                SubText(ComponentsText.INTRO, 11f)
            }
        }
        error?.let { ErrorText(it) }
        if (snapshot != null) {
            val sorted = snapshot.components.sortedByDescending { it.weight }
            SkinSection(footer = ComponentsText.detailsNote(snapshot)) { DetailRows(ComponentsText.summaryRows(snapshot)) }
            // Active ETFs' 持股異動 (iPhone HoldingChangesSection, 怪獸會員) belongs to the 主動式追蹤 port and is not here yet.
            SkinSection("全部持股", subtitle = ComponentsText.allSubtitle(sorted.size)) {
                sorted.forEach { ComponentRow(it) }
            }
        } else {
            val bond = store.isBondFund(symbol)
            val supported = store.holdingsSupported(symbol)
            SkinCard {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("尚無成分資料", style = skinText(SkinFont.Title(16f), p.ink))
                    SubText(ComponentsText.emptyReason(bond, supported, keySaved, busy, HoldingsClient.unsupportedMessage(store.market.name(symbol))))
                    if (ComponentsText.showsConnection(bond, supported, keySaved)) MonoLink("前往行情連線 ›") { nav.push(AppRoute.Connection) }
                    SubText(ComponentsText.NO_OVERLAP_NOTE, 11f)
                }
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp).clickable { showImport = !showImport }, verticalAlignment = Alignment.CenterVertically) {
                Text("進階：匯入成分檔", style = skinText(SkinFont.Mono(12f), p.sub))
                Spacer(Modifier.weight(1f))
                Text(if (showImport) "收起" else "展開", style = skinText(SkinFont.Mono(12f), p.sub))
            }
            if (showImport) {
                SubText(ComponentsText.IMPORT_NOTE, 11f)
                SkinButton("選擇成分檔 JSON", onClick = { importer.launchExpecting(importerLock, arrayOf("application/json")) }, primary = false)
            }
        }
    }
}

/** One holding: name and code, weight, and a bar of it (iPhone `ComponentRow`). */
@Composable
private fun ComponentRow(component: FundComponent) {
    val p = LocalSkin.current.palette
    val name = component.name ?: component.symbol
    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp).semantics(mergeDescendants = true) {}, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(name, style = skinText(SkinFont.Body(14f), p.ink), maxLines = 1)
                Text(component.symbol, style = skinText(SkinFont.Mono(10f), p.sub))
            }
            Text(ComponentsText.weight(component.weight), style = skinText(SkinFont.Mono(14f), p.ink))
        }
        SkinBar(ComponentsText.bar(component.weight), height = 8.dp, label = name)
    }
}

// MARK: - 歷史績效

/**
 * 走勢's 歷史績效 (iPhone `HistoryContent`): the span, 「更新歷史績效」 (saved with the records), the progress and the
 * statistics. Without a 富果 key the closes come from the exchanges; with one, from 富果 first.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HistoryContent(symbol: String, fund: Fund?, loader: PriceHistoryLoader) {
    val store = LocalAppStore.current
    val nav = LocalNavigator.current
    val p = LocalSkin.current.palette
    val portfolio by store.data.portfolio.collectAsStateWithLifecycle()
    val keySaved by store.market.keys.saved.collectAsStateWithLifecycle()
    val loaded by loader.history.collectAsStateWithLifecycle()
    val running by loader.running.collectAsStateWithLifecycle()
    val progress by loader.progress.collectAsStateWithLifecycle()
    val error by loader.error.collectAsStateWithLifecycle()
    val estimate by loader.estimate.collectAsStateWithLifecycle()
    var years by rememberSaveable { mutableStateOf(3) }
    val history: PriceHistory? = portfolio.histories?.get(symbol) ?: loaded ?: PriceHistoryLoader.cached(symbol)

    LaunchedEffect(years) { loader.refreshEstimate(symbol, fund, years) }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        SkinSection("歷史績效", footer = HistoryText.note(keySaved)) {
            Column(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    HistoryText.spans(keySaved, OfficialPriceHistory.officialYears, OfficialPriceHistory.fugleYears).forEach { span ->
                        SkinChip(HistoryText.chip(span), selected = years == span, onClick = { years = span })
                    }
                }
                // The label stays 「更新歷史績效」 while it works; the bar below shows the progress.
                SkinButton("更新歷史績效", onClick = { loader.start(symbol, fund, years) { store.data.saveHistory(it) } }, primary = false, enabled = !running)
                if (running) {
                    SkinBar(progress, height = 8.dp, label = "下載進度")
                    SubText(HistoryText.running(keySaved), 11f)
                }
                HistoryText.waitLine(keySaved, running, estimate, OfficialPriceHistory::waitText)?.let { SubText(it, 11f) }
                error?.let { ErrorText(it) }
                if (!keySaved) MonoLink(HistoryText.CONNECTION_LINK, size = 11f) { nav.push(AppRoute.Connection) }
            }
        }
        val stats = HistoryText.stats(history)
        if (history != null && stats != null) {
            SkinSection("績效統計", footer = HistoryText.statsFooter(history)) {
                HistoryText.statRows(stats).forEachIndexed { index, (title, value) ->
                    if (index > 0) SkinDivider(seed = (index + 1).toULong())
                    SkinFormRow(title) { Text(value, style = skinText(SkinFont.Mono(13f), p.ink)) }
                }
                SkinDivider(seed = 5uL)
                SkinFormRow("資料期間", subtitle = HistoryText.count(history)) {
                    Text(HistoryText.period(history), style = skinText(SkinFont.Mono(11f), p.ink))
                }
            }
        }
    }
}

// MARK: - 費用

/** 資訊's fees (iPhone `FeesContent`): the published annual expense, the contract fees recorded, and why they differ. */
@Composable
fun FeesContent(fund: Fund) {
    val store = LocalAppStore.current
    val context = LocalContext.current
    val p = LocalSkin.current.palette
    val portfolio by store.data.portfolio.collectAsStateWithLifecycle()
    var editing by remember { mutableStateOf(false) }
    val catalog = store.market.annualFees
    val fee = catalog?.records?.get(fund.id)
    val recorded = portfolio.fees?.get(fund.id)

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("已公布的年度實際費用", style = skinText(SkinFont.Title(16f), p.ink), modifier = Modifier.testTag("annual-fee-heading"))
            if (catalog != null && fee != null) {
                SkinCard {
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 8.dp).testTag("annual-fee-total").clearAndSetSemantics {
                            contentDescription = FeeText.totalTitle(fee); stateDescription = FeeText.totalValue(fee)
                        },
                        verticalAlignment = Alignment.Bottom,
                    ) {
                        Text(FeeText.totalTitle(fee), style = skinText(SkinFont.Body(15f), p.ink), modifier = Modifier.weight(1f))
                        Text(FeeText.totalValue(fee), style = skinText(SkinFont.Big(26f), p.ink))
                    }
                    SkinDivider(seed = 9uL)
                    DetailRows(FeeText.annualRows(fee))
                }
                SubText(FeeText.annualNote(fee, catalog), 11f)
            } else {
                SkinCard { Text(FeeText.NO_ANNUAL, style = skinText(SkinFont.Body(13f), p.sub)) }
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SkinSection("費用率與級距", footer = if (recorded == null) null else FeeText.RECORDED_FOOTER) {
                if (recorded != null) DetailRows(FeeText.recordedRows(recorded))
                else Text(FeeText.NO_RECORD, style = skinText(SkinFont.Body(13f), p.sub), modifier = Modifier.padding(vertical = 8.dp))
            }
            SkinButton("記錄／更新費用資料", onClick = { editing = true }, primary = false)
        }
        SkinSection("三種費用不能混用") {
            Text(FeeText.MIXING, style = skinText(SkinFont.Body(13f), p.ink), modifier = Modifier.padding(vertical = 8.dp))
        }
        MonoLink("前往官方 ETF 資料專區 ›") { openExternal(context, FeeText.officialURL(fund)) }
    }
    if (editing) FeeEditor(fund.id, recorded) { editing = false }
}

/** 記錄費用資料 (iPhone `FeeEditor`): the contract fees from the prospectus or the fund company's notice. */
@Composable
private fun FeeEditor(symbol: String, saved: FeeRecord?, onClose: () -> Unit) {
    val store = LocalAppStore.current
    val context = LocalContext.current
    val p = LocalSkin.current.palette
    val today = LocalDate.now(TAIPEI)
    var date by remember { mutableStateOf(saved?.effectiveDate?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: today) }
    var management by remember { mutableStateOf(saved?.management ?: "") }
    var custody by remember { mutableStateOf(saved?.custody ?: "") }
    var expense by remember { mutableStateOf(FeeText.field(saved?.annualExpensePercent)) }
    var year by remember { mutableStateOf(saved?.expenseYear?.toString() ?: "") }
    val source = saved?.sourceURL ?: ""
    var note by remember { mutableStateOf(saved?.note ?: "") }
    var error by remember { mutableStateOf<String?>(null) }

    fun save() {
        FeeText.record(symbol, date.toString(), management, custody, expense, year, source, note).fold(
            onSuccess = { record -> store.data.saveFee(record)?.let { error = it } ?: onClose() },
            onFailure = { error = it.message },
        )
    }

    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.fillMaxSize().background(p.page)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                MonoLink("取消", Modifier.padding(horizontal = 8.dp), size = 15f, onClick = onClose)
                Text("記錄費用資料", style = skinText(SkinFont.Title(17f), p.ink), modifier = Modifier.weight(1f), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                MonoLink("儲存", Modifier.padding(horizontal = 8.dp), size = 15f, onClick = ::save)
            }
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
                SkinSection("依公開說明書或投信公告填寫") {
                    SkinFormRow("有效／查核日期") {
                        Text(date.toString().replace("-", "/"), style = skinText(SkinFont.Mono(14f), p.ink), modifier = Modifier.clickable {
                            DatePickerDialog(context, { _, y, m, d -> date = LocalDate.of(y, m + 1, d) }, date.year, date.monthValue - 1, date.dayOfMonth).apply {
                                datePicker.maxDate = System.currentTimeMillis()
                            }.show()
                        }.padding(vertical = 12.dp))
                    }
                    SkinDivider(seed = 2uL)
                    NoteField("經理費與完整級距", management) { management = it }
                    SkinDivider(seed = 3uL)
                    NoteField("保管費與完整級距", custody) { custody = it }
                }
                SkinSection("選填：已公布的年度實際費用") {
                    NoteField("總費用率", expense, unit = "%", number = true) { expense = it }
                    NoteField("西元統計年度", year, number = true) { year = it }
                    NoteField("備註", note) { note = it }
                }
                error?.let { ErrorText(it) }
            }
        }
    }
}

/** A titled text box framed like the skin's other fields (iPhone `NoteField` / `SkinField`). */
@Composable
private fun NoteField(title: String, text: String, unit: String? = null, number: Boolean = false, onChange: (String) -> Unit) {
    val p = LocalSkin.current.palette
    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title, style = skinText(SkinFont.Body(13f), p.sub))
        Row(Modifier.fillMaxWidth().background(p.card, RoundedCornerShape(10.dp)).padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            BasicTextField(
                value = text, onValueChange = onChange, textStyle = skinText(SkinFont.Body(15f), p.ink), cursorBrush = SolidColor(p.accent),
                singleLine = number, minLines = if (number) 1 else 2, maxLines = if (number) 1 else 6,
                keyboardOptions = if (number) KeyboardOptions(keyboardType = KeyboardType.Decimal) else KeyboardOptions.Default,
                modifier = Modifier.weight(1f).semantics { contentDescription = title },
            )
            if (unit != null) { Spacer(Modifier.width(6.dp)); Text(unit, style = skinText(SkinFont.Body(15f), p.sub)) }
        }
    }
}

/** The fund the screen stands for: the catalogue's, else a bare one (iPhone `dexFund`). */
internal fun com.sonia.etftogo.AppStore.detailFund(symbol: String): Fund = market.dexFund(symbol)

/** A day as the iPhone writes it in the records. */
internal fun todayDay(): String = DataChecks.day()
