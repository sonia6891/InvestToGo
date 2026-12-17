package com.sonia.etftogo.ui.tools

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sonia.etftogo.core.analytics.Backtest
import com.sonia.etftogo.core.analytics.BacktestInput
import com.sonia.etftogo.core.analytics.BacktestLeg
import com.sonia.etftogo.core.analytics.BacktestResult
import com.sonia.etftogo.core.analytics.SymbolHistory
import com.sonia.etftogo.core.game.YearMonth
import com.sonia.etftogo.core.models.MemberFeature
import com.sonia.etftogo.core.support.AppDataError
import com.sonia.etftogo.core.support.DataChecks
import com.sonia.etftogo.core.support.KeyValueStore
import com.sonia.etftogo.core.support.decimal
import com.sonia.etftogo.core.support.money
import com.sonia.etftogo.core.support.percentText
import com.sonia.etftogo.core.support.regionDecimalSeparator
import com.sonia.etftogo.core.support.typedNumber
import com.sonia.etftogo.data.market.OfficialHistoryClient
import com.sonia.etftogo.ui.design.LocalSkin
import com.sonia.etftogo.ui.design.SkinBar
import com.sonia.etftogo.ui.design.SkinButton
import com.sonia.etftogo.ui.design.SkinCard
import com.sonia.etftogo.ui.design.SkinChip
import com.sonia.etftogo.ui.design.SkinDivider
import com.sonia.etftogo.ui.design.SkinFont
import com.sonia.etftogo.ui.design.SkinFormRow
import com.sonia.etftogo.ui.design.SkinPage
import com.sonia.etftogo.ui.design.SkinSection
import com.sonia.etftogo.ui.design.SkinSegmented
import com.sonia.etftogo.ui.design.ToolPageHeader
import com.sonia.etftogo.ui.design.palette
import com.sonia.etftogo.ui.design.skinText
import com.sonia.etftogo.ui.market.LoadFailed
import com.sonia.etftogo.ui.member.MemberLock
import com.sonia.etftogo.ui.member.memberHas
import com.sonia.etftogo.ui.shell.LocalAppStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.UnknownHostException
import java.time.Instant
import kotlin.math.abs
import kotlin.math.ceil

/**
 * Runs one 回測 (iPhone `BacktestModel`): downloads each ETF's history in turn, then hands it to `Backtest.run`. Leaving
 * the screen cancels it. While a run lasts the screen stays on ([keepAwake]), and however it ends it goes back.
 */
class BacktestModel(private val scope: CoroutineScope, private val keepAwake: (Boolean) -> Unit = {}) {
    private val _running = MutableStateFlow(false)
    val running: StateFlow<Boolean> = _running.asStateFlow()
    private val _progress = MutableStateFlow(0.0)
    val progress: StateFlow<Double> = _progress.asStateFlow()
    private val _result = MutableStateFlow<BacktestResult?>(null)
    val result: StateFlow<BacktestResult?> = _result.asStateFlow()
    /** The finished or running result reads 富果's adjusted closes; a run that fell back to the exchanges says the exchanges. */
    private val _fromFugle = MutableStateFlow(false)
    val fromFugle: StateFlow<Boolean> = _fromFugle.asStateFlow()
    /** A 富果 key is saved, so the next run asks 富果 first. */
    private val _keySaved = MutableStateFlow(false)
    val keySaved: StateFlow<Boolean> = _keySaved.asStateFlow()
    /** A download that failed, in plain words; shown with 「再試一次」. */
    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()
    /** A code neither exchange knows: the user's to fix, not a failed download. */
    private val _notFound = MutableStateFlow<String?>(null)
    val notFound: StateFlow<String?> = _notFound.asStateFlow()
    /** Seconds the next download is expected to take; null until worked out. */
    private val _estimate = MutableStateFlow<Int?>(null)
    val estimate: StateFlow<Int?> = _estimate.asStateFlow()
    private var job: Job? = null
    /** Only the latest run may report: a cancelled one stays silent. */
    private var runID = 0

    private fun setRunning(value: Boolean) {
        if (_running.value != value) { _running.value = value; keepAwake(value) }
    }

    companion object {
        /** `years` × 12 monthly buys, the last one this month (Taipei time). */
        fun window(years: Int, now: Instant = Instant.now()): Pair<YearMonth, YearMonth> {
            val end = YearMonth.of(now)
            return YearMonth(end.year - years, end.month).next() to end
        }

        /** What the wait will be like, said before and during the download. */
        fun estimateText(seconds: Int?, fugle: Boolean): String? {
            if (fugle) return "用富果下載，不到 1 分鐘，離開這頁會停止。"
            if (seconds == null) return null
            if (seconds <= 0) return "歷史資料已經在手機裡，不用再下載。"
            if (seconds < 60) return "下載不到 1 分鐘，離開這頁會停止。"
            val minutes = ceil(seconds / 60.0).toInt()
            return "第一次下載大約需要 $minutes 分鐘（之後會快很多），離開這頁會停止。"
        }
    }

    /** Reads the cache (no network) to see how much is left to download for these codes. */
    suspend fun refreshEstimate(symbols: List<String>, markets: Map<String, String>, listed: Map<String, YearMonth>, years: Int,
                                client: OfficialHistoryClient, keySaved: Boolean) {
        if (_running.value) return
        _keySaved.value = keySaved
        val (from, to) = window(years)
        val seconds = withContext(Dispatchers.IO) { symbols.sumOf { client.estimatedSeconds(it, markets[it], listed[it], from, to) } }
        currentCoroutineContext().ensureActive()
        if (_running.value) return
        _estimate.value = seconds
    }

    fun run(legs: List<BacktestLeg>, markets: Map<String, String>, listed: Map<String, YearMonth>, monthly: Double, years: Int, reinvest: Boolean,
            client: OfficialHistoryClient, keySaved: Boolean, offline: () -> Boolean) {
        job?.cancel()
        runID += 1
        val id = runID
        setRunning(true); _progress.value = 0.0; _error.value = null; _notFound.value = null; _result.value = null
        _fromFugle.value = keySaved
        _keySaved.value = keySaved
        job = scope.launch {
            val (start, end) = window(years)
            val count = maxOf(legs.size, 1).toDouble()
            val history = mutableMapOf<String, SymbolHistory>()
            var current = ""
            try {
                var fugle = keySaved
                var i = 0
                while (i < legs.size) {
                    val leg = legs[i]
                    val index = i
                    current = leg.symbol
                    val one = client.history(leg.symbol, markets[leg.symbol], listed[leg.symbol], start, end, fugle = fugle,
                        fellBack = { scope.launch { usesExchanges(id) } }) { part -> scope.launch { report(id, (index + part) / count) } }
                    if (fugle && !one.fromFugle) {
                        // 富果 did not answer for this one: every leg then reads the exchanges, a result has one source.
                        fugle = false
                        usesExchanges(id)
                        if (i > 0) { history.clear(); i = 0; continue }
                    }
                    history[leg.symbol] = one
                    i += 1
                }
                currentCoroutineContext().ensureActive()
                val result = withContext(Dispatchers.Default) { Backtest.run(BacktestInput(legs, monthly, start, end, reinvest), history) }
                finish(id, result)
            } catch (e: CancellationException) {
                finish(id, null)
            } catch (e: Exception) {
                if (e is AppDataError && e.text == OfficialHistoryClient.NOT_FOUND) finish(id, null, notFound = "找不到 $current 的歷史資料，請確認代號。")
                else finish(id, null, error = if (offline() || e is UnknownHostException) "目前沒有網路，稍後再試。" else "暫時取不到，稍後再試。")
            }
        }
    }

    fun cancel() {
        job?.cancel(); job = null
        runID += 1
        setRunning(false)
    }

    private fun report(id: Int, value: Double) {
        if (id != runID || !_running.value) return
        _progress.value = maxOf(_progress.value, minOf(1.0, value))
    }

    /** 富果 did not answer in this run: what is shown from here on is the exchanges' data; no wait is promised. */
    private fun usesExchanges(id: Int) {
        if (id != runID || !_running.value) return
        _fromFugle.value = false
        _estimate.value = null
    }

    private fun finish(id: Int, result: BacktestResult?, error: String? = null, notFound: String? = null) {
        if (id != runID) return
        _result.value = result; _error.value = error; _notFound.value = notFound
        setRunning(false)
    }
}

/** What 回測 remembers on the phone, outside the records: the last form (iPhone `BacktestSettings`), synced. */
object BacktestSettings {
    const val SYMBOLS_KEY = "backtest.symbols"
    const val WEIGHTS_KEY = "backtest.weights"
    const val MONTHLY_KEY = "backtest.monthly"
    const val YEARS_KEY = "backtest.years"
    const val REINVEST_KEY = "backtest.reinvest"
    val spans = listOf(1, 3, 5, 10)

    fun symbolsText(s: KeyValueStore) = s.getString(SYMBOLS_KEY) ?: "0050"
    fun weightsText(s: KeyValueStore) = s.getString(WEIGHTS_KEY) ?: "100"
    fun monthlyText(s: KeyValueStore) = s.getString(MONTHLY_KEY) ?: "10000"
    fun years(s: KeyValueStore) = s.getString(YEARS_KEY)?.toIntOrNull() ?: 5
    fun reinvest(s: KeyValueStore) = s.getString(REINVEST_KEY)?.let { it == "true" } ?: true
}

/**
 * What the 回測 form takes (iPhone `BacktestForm`). Only ETFs: the history has cash dividends and ETF splits, not a
 * stock's 配股 or 減資, so a stock would come out with wrong figures.
 */
object BacktestForm {
    const val ONLY_ETF = "回測只支援 ETF。"
    const val NEEDS_INPUT = "請選 1–3 檔，比例合計 100%，並輸入每月投入金額。"
    const val SOURCE_IDLE = "資料來源：證交所／櫃買中心；有儲存富果金鑰時先用富果還原價，取不到就用交易所資料。"
    const val SOURCE_FUGLE = "資料來源：富果（還原日收盤價）"
    const val SOURCE_EXCHANGES = "資料來源：證交所／櫃買中心（日收盤價、除權息、ETF 分割）"
    const val SLOW_NOTE = "年數越長、檔數越多就越久：每個月份要向交易所要一次資料，每次間隔 2 秒；下載過的月份會留在手機裡。"
    const val FUGLE_NOTE = "富果還原價已把配息算進價格，結果等同配息再投入"
    val DISCLAIMERS = listOf("過去績效不代表未來。", "情境試算，不是預測或保證。", "每月第一個交易日以收盤價買入，不含手續費與稅。")
    /** The locked preview's fixed sample. */
    val PREVIEW = listOf("投入總額" to "600,000 元", "累計領息" to "41,280 元", "年化報酬" to "+11.8%", "最大回落" to "23.4%")

    /** The code to add to the picked ones, or why it cannot be added. */
    fun adding(text: String, picked: List<String>, isETF: (String) -> Boolean): Result<String> {
        val code = text.trim().uppercase()
        if (!DataChecks.code(code)) return Result.failure(AppDataError("代號格式不符，請輸入像 0056 或 00679B 的代號。"))
        if (!isETF(code)) return Result.failure(AppDataError(ONLY_ETF))
        if (code in picked) return Result.failure(AppDataError("$code 已經在清單裡。"))
        if (picked.size >= 3) return Result.failure(AppDataError("最多 3 檔。"))
        return Result.success(code)
    }

    /** The person's own codes offered as one-tap choices: ETFs only, none picked already, at most eight. */
    fun candidates(own: List<String>, picked: List<String>, isETF: (String) -> Boolean): List<String> {
        val taken = picked.toSet()
        val seen = mutableSetOf<String>()
        return own.filter { DataChecks.code(it) && isETF(it) && it !in taken && seen.add(it) }.take(8)
    }

    /** The saved codes: valid, once each, at most three. */
    fun symbols(saved: String): List<String> {
        val seen = mutableSetOf<String>()
        return saved.split(",").filter { DataChecks.code(it) && seen.add(it) }.take(3)
    }

    /** The saved percentages lined up with [symbols] (missing ones empty). */
    fun weightTexts(saved: String, count: Int): List<String> {
        val list = saved.split(",")
        return (0 until count).map { if (it < list.size) list[it] else "" }
    }

    /** A new list of codes starts from equal shares. */
    fun equalWeights(count: Int): List<String> = when (count) {
        2 -> listOf("50", "50")
        3 -> listOf("34", "33", "33")
        else -> listOf("100")
    }

    /**
     * A typed percentage keeps digits and the point only. A percentage never needs grouping, so either mark is its decimal
     * point (a "," keypad in de-DE); it is kept as "." because the saved list is comma-separated.
     */
    fun cleanWeight(text: String): String = text.replace(',', '.').filter { it in "0123456789." }

    /**
     * The form as numbers, or null while something is missing: every weight above 0, 100% in all, a monthly amount.
     * Weights are kept with "."; the amount is read with the region's decimal separator.
     */
    fun input(symbols: List<String>, weights: List<String>, monthlyText: String, decimalSeparator: Char = regionDecimalSeparator()): Pair<List<BacktestLeg>, Double>? {
        val w = weights.map { typedNumber(it, '.') ?: 0.0 }
        val monthly = typedNumber(monthlyText, decimalSeparator) ?: return null
        if (symbols.isEmpty() || !w.all { it > 0 } || abs(w.sum() - 100) >= 0.01 || !(monthly > 0 && monthly <= 10_000_000)) return null
        return symbols.mapIndexed { i, code -> BacktestLeg(code, w[i] / 100) } to monthly
    }

    /** The span shown: the saved one, or 5 when what is saved is not a choice. */
    fun span(saved: Int): Int = if (saved in BacktestSettings.spans) saved else 5

    fun sourceLine(hasResultOrRunning: Boolean, fromFugle: Boolean): String =
        if (!hasResultOrRunning) SOURCE_IDLE else if (fromFugle) SOURCE_FUGLE else SOURCE_EXCHANGES

    fun reinvestNote(on: Boolean): String = if (on) "配息在除息日以收盤價買回。" else "配息領現金，計入期末市值。"

    /** Under 12 months a yearly rate overstates (3.9% in a few weeks would read 36.6%): not given (iPhone `annualText`). */
    const val SHORT_SPAN = "未滿一年，不換算年化"

    fun annualText(result: BacktestResult): String = when {
        result.curve.isNotEmpty() && result.curve.size < 12 -> SHORT_SPAN
        else -> result.xirr?.let { percentText(it * 100) } ?: "年化報酬不適用"
    }

    /** The result card's rows (iPhone `resultCard`). */
    fun rows(result: BacktestResult, fromFugle: Boolean): List<Pair<String, String>> = listOf(
        "投入總額" to "${money(result.invested)} 元",
        "累計領息" to if (fromFugle) "已含在還原價" else "${money(result.dividends)} 元",
        "年化報酬" to annualText(result),
        "最大回落" to "${decimal(result.maxDrawdown * 100)}%",
    )

    fun notes(result: BacktestResult, fromFugle: Boolean): List<String> = result.notes + if (fromFugle) listOf(FUGLE_NOTE) else emptyList()
}

/** 回測 (iPhone `BacktestView`, 怪獸會員): 1–3 ETFs bought every month from N years ago, on real past prices. */
@Composable
fun BacktestScreen() {
    val p = LocalSkin.current.palette
    val store = LocalAppStore.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val model = remember { BacktestModel(scope) { view.keepScreenOn = it } }
    DisposableEffect(model) { onDispose { model.cancel() } }
    SkinPage(testTag = "backtest") {
        ToolPageHeader("BACKTEST", "回測", "如果幾年前就開始每月投入")
        MemberLock(MemberFeature.BACKTEST, preview = { Preview() }) { Form(model) }
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            BacktestForm.DISCLAIMERS.forEach { Text(it, style = skinText(SkinFont.Body(11f), p.sub)) }
        }
    }
    @Suppress("UNUSED_EXPRESSION") store
}

@Composable
private fun Form(model: BacktestModel) {
    val store = LocalAppStore.current
    val p = LocalSkin.current.palette
    val settings = store.data.settings
    val portfolio by store.data.portfolio.collectAsStateWithLifecycle()
    val keySavedNow by store.market.keys.saved.collectAsStateWithLifecycle()
    val running by model.running.collectAsStateWithLifecycle()
    val progress by model.progress.collectAsStateWithLifecycle()
    val result by model.result.collectAsStateWithLifecycle()
    val fromFugle by model.fromFugle.collectAsStateWithLifecycle()
    val keySaved by model.keySaved.collectAsStateWithLifecycle()
    val error by model.error.collectAsStateWithLifecycle()
    val notFound by model.notFound.collectAsStateWithLifecycle()
    val estimate by model.estimate.collectAsStateWithLifecycle()
    val member = memberHas(MemberFeature.BACKTEST)
    var savedSymbols by remember { mutableStateOf(BacktestSettings.symbolsText(settings)) }
    var savedWeights by remember { mutableStateOf(BacktestSettings.weightsText(settings)) }
    var monthlyText by remember { mutableStateOf(BacktestSettings.monthlyText(settings)) }
    var years by remember { mutableStateOf(BacktestSettings.years(settings)) }
    var reinvest by remember { mutableStateOf(BacktestSettings.reinvest(settings)) }
    var codeText by remember { mutableStateOf("") }
    var formError by remember { mutableStateOf<String?>(null) }
    val span = BacktestForm.span(years)
    val symbols = BacktestForm.symbols(savedSymbols)
    val weights = BacktestForm.weightTexts(savedWeights, symbols.size)
    val input = BacktestForm.input(symbols, weights, monthlyText)
    val candidates = BacktestForm.candidates(portfolio.holdings.map { it.symbol } + portfolio.favorites.sorted(), symbols) { store.market.isETF(it) }
    val estimateLine = BacktestModel.estimateText(estimate, if (running) fromFugle else keySaved)

    fun facts(): Pair<Map<String, String>, Map<String, YearMonth>> {
        val markets = mutableMapOf<String, String>()
        val listed = mutableMapOf<String, YearMonth>()
        for (code in symbols) {
            val fund = store.market.fund(code) ?: continue
            fund.market?.let { markets[code] = it }
            fund.listingDate?.let { DataChecks.date(it) }?.let { listed[code] = YearMonth.of(it) }
        }
        return markets to listed
    }
    fun setSymbols(list: List<String>) {
        savedSymbols = list.joinToString(","); settings.putString(BacktestSettings.SYMBOLS_KEY, savedSymbols)
        savedWeights = BacktestForm.equalWeights(list.size).joinToString(","); settings.putString(BacktestSettings.WEIGHTS_KEY, savedWeights)
    }
    fun add(text: String) {
        BacktestForm.adding(text, symbols) { store.market.isETF(it) }.fold(
            onSuccess = { code -> formError = null; codeText = ""; setSymbols(symbols + code) },
            onFailure = { formError = (it as AppDataError).text },
        )
    }
    fun start() {
        val (legs, monthly) = input ?: return
        // A list saved before only ETFs were taken: a stock's 配股 and 減資 are not in the data, so it is not run.
        if (!legs.all { store.market.isETF(it.symbol) }) { formError = BacktestForm.ONLY_ETF; return }
        val (markets, listed) = facts()
        formError = null
        model.run(legs, markets, listed, monthly, span, reinvest, store.history, keySavedNow) { store.market.offline.value }
    }

    LaunchedEffect(Unit) { if (years != span) { years = span; settings.putString(BacktestSettings.YEARS_KEY, span.toString()) } }
    // Works out the wait from what is already on the phone; again when the codes or span change or a run ends.
    LaunchedEffect(savedSymbols, years, running, keySavedNow) {
        if (!member) return@LaunchedEffect
        val (markets, listed) = facts()
        try { model.refreshEstimate(symbols, markets, listed, span, store.history, keySavedNow) } catch (e: CancellationException) { throw e } catch (_: Exception) {}
    }

    SkinSection("回測標的", subtitle = "1–3 檔，比例合計 100%") {
        symbols.forEachIndexed { i, code ->
            if (i > 0) SkinDivider(seed = i.toULong())
            Row(Modifier.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(code, style = skinText(SkinFont.Mono(15f), p.ink))
                    Text(store.market.name(code), style = skinText(SkinFont.Body(12f), p.sub), maxLines = 1)
                }
                ToolField("比例", weights[i], { value ->
                    val texts = weights.toMutableList()
                    texts[i] = BacktestForm.cleanWeight(value)
                    savedWeights = texts.joinToString(","); settings.putString(BacktestSettings.WEIGHTS_KEY, savedWeights)
                }, Modifier.width(110.dp), unit = "%", keyboard = KeyboardType.Decimal, identifier = "backtest-weight-$code")
                if (symbols.size > 1) {
                    Box(Modifier.defaultMinSize(44.dp, 44.dp).clickable(role = Role.Button) { setSymbols(symbols.filter { it != code }) }
                        .semantics { contentDescription = "移除 $code" }, contentAlignment = Alignment.Center) {
                        Text("ⓧ", style = skinText(SkinFont.Title(16f), p.sub))
                    }
                }
            }
        }
        if (symbols.size < 3) {
            if (candidates.isNotEmpty()) {
                Row(Modifier.padding(top = 8.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    candidates.forEach { code ->
                        SkinChip("＋ $code", selected = false, onClick = { add(code) }, modifier = Modifier.semantics { contentDescription = "加入 $code" })
                    }
                }
            }
            Row(Modifier.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                ToolField("輸入代號，例如 0056", codeText, { codeText = it }, Modifier.weight(1f), identifier = "backtest-code", characters = true)
                SkinButton("加入", onClick = { add(codeText) }, primary = false, modifier = Modifier.testTag("backtest-add"))
            }
        }
        formError?.let { Text(it, style = skinText(SkinFont.Body(12f), p.up), modifier = Modifier.padding(vertical = 6.dp)) }
    }
    SkinSection("怎麼買") {
        SkinFormRow("每月投入") {
            ToolField("每月", monthlyText, { monthlyText = it; settings.putString(BacktestSettings.MONTHLY_KEY, it) }, FieldWidth, unit = "元",
                keyboard = KeyboardType.Decimal, identifier = "backtest-monthly")
        }
        SkinDivider(seed = 7uL)
        Column(Modifier.padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("起始", style = skinText(SkinFont.Body(15f), p.ink))
            SkinSegmented(BacktestSettings.spans, span, { years = it; settings.putString(BacktestSettings.YEARS_KEY, it.toString()) }, title = { "$it 年前" })
            estimateLine?.let { Text(it, style = skinText(SkinFont.Body(11f), p.sub), modifier = Modifier.testTag("backtest-estimate")) }
        }
        SkinDivider(seed = 8uL)
        ToolToggle("配息再投入", reinvest, { reinvest = it; settings.putBool(BacktestSettings.REINVEST_KEY, it) })
        Text(BacktestForm.reinvestNote(reinvest), style = skinText(SkinFont.Body(11f), p.sub), modifier = Modifier.padding(bottom = 6.dp))
    }
    if (running) {
        SkinCard {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                SkinBar(progress, label = "下載進度")
                Text("下載歷史資料 ${(progress * 100).toInt()}%", style = skinText(SkinFont.Title(14f), p.ink))
                estimateLine?.let { Text(it, style = skinText(SkinFont.Body(11f), p.sub)) }
                if (!fromFugle) Text(BacktestForm.SLOW_NOTE, style = skinText(SkinFont.Body(11f), p.sub))
                SkinButton("取消", onClick = { model.cancel() }, primary = false, modifier = Modifier.padding(top = 4.dp).testTag("backtest-cancel"))
            }
        }
    } else {
        SkinButton("開始回測", onClick = ::start, stretch = true, enabled = input != null, modifier = Modifier.testTag("backtest-run"))
        if (input == null) Text(BacktestForm.NEEDS_INPUT, style = skinText(SkinFont.Body(12f), p.up))
    }
    error?.let { LoadFailed(it, retry = ::start, lastUpdated = null) }
    notFound?.let { SkinCard { Text(it, style = skinText(SkinFont.Body(14f), p.up)) } }
    result?.let { ResultCard(it, fromFugle) }
    Text(BacktestForm.sourceLine(result != null || running, fromFugle), style = skinText(SkinFont.Body(11f), p.sub), modifier = Modifier.testTag("backtest-source"))
}

@Composable
private fun ResultCard(result: BacktestResult, fromFugle: Boolean) {
    val p = LocalSkin.current.palette
    SkinCard {
        if (result.invested <= 0 || result.curve.isEmpty()) {
            Text("沒有取得可用的歷史資料，這次沒有結果。", style = skinText(SkinFont.Body(14f), p.sub))
        } else {
            Text("期末市值", style = skinText(SkinFont.Body(12f), p.sub))
            Text("${money(result.endValue)} 元", style = skinText(SkinFont.Big(32f), p.ink), maxLines = 1, modifier = Modifier.testTag("backtest-end-value"))
            Text("${result.curve.first().month.key} 到 ${result.curve.last().month.key}", style = skinText(SkinFont.Mono(11f), p.sub))
            BacktestForm.rows(result, fromFugle).forEach { (title, value) -> ResultRow(title, value) }
            ToolLineChart(listOf(result.curve.map { it.value }, result.curve.map { it.invested }), Modifier.padding(top = 12.dp), height = 160.dp,
                description = "月度資產曲線")
            Text("實線：市值　虛線：投入總額", style = skinText(SkinFont.Body(10f), p.sub), modifier = Modifier.padding(top = 4.dp))
        }
        BacktestForm.notes(result, fromFugle).forEach { Text("・$it", style = skinText(SkinFont.Body(11f), p.sub), modifier = Modifier.padding(top = 6.dp)) }
    }
}

@Composable
private fun ResultRow(title: String, value: String) {
    val p = LocalSkin.current.palette
    Row(Modifier.fillMaxWidth().padding(top = 10.dp)) {
        Text(title, style = skinText(SkinFont.Body(14f), p.sub), modifier = Modifier.weight(1f))
        Text(value, style = skinText(SkinFont.Mono(14f), p.ink))
    }
}

@Composable
private fun Preview() {
    val p = LocalSkin.current.palette
    SkinCard {
        Text("期末市值", style = skinText(SkinFont.Body(12f), p.sub))
        Text("812,340 元", style = skinText(SkinFont.Big(32f), p.ink))
        BacktestForm.PREVIEW.forEach { (title, value) -> ResultRow(title, value) }
    }
}
