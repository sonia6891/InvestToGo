package com.sonia.etftogo.ui.tools

import androidx.compose.foundation.background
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sonia.etftogo.AppStore
import com.sonia.etftogo.core.design.SkinArtName
import com.sonia.etftogo.core.game.QuestTrigger
import com.sonia.etftogo.core.game.complete
import com.sonia.etftogo.core.models.ComboItem
import com.sonia.etftogo.core.models.ComboLine
import com.sonia.etftogo.core.models.ComboMath
import com.sonia.etftogo.core.models.ComboScenario
import com.sonia.etftogo.core.models.ComboSettings
import com.sonia.etftogo.core.models.Holding
import com.sonia.etftogo.core.models.MemberFeature
import com.sonia.etftogo.core.support.DataChecks
import com.sonia.etftogo.core.support.decimal
import com.sonia.etftogo.core.support.money
import com.sonia.etftogo.core.support.plainNumber
import com.sonia.etftogo.core.support.typedNumber
import com.sonia.etftogo.data.AppSettings
import com.sonia.etftogo.nav.AppRoute
import com.sonia.etftogo.nav.LocalNavigator
import com.sonia.etftogo.ui.design.FixedColors
import com.sonia.etftogo.ui.design.LocalSkin
import com.sonia.etftogo.ui.design.SkinButton
import com.sonia.etftogo.ui.design.SkinCard
import com.sonia.etftogo.ui.design.SkinDivider
import com.sonia.etftogo.ui.design.SkinFont
import com.sonia.etftogo.ui.design.SkinFormRow
import com.sonia.etftogo.ui.design.SkinImage
import com.sonia.etftogo.ui.design.SkinPage
import com.sonia.etftogo.ui.design.SkinSection
import com.sonia.etftogo.ui.design.SkinSegmented
import com.sonia.etftogo.ui.design.ToolPageHeader
import com.sonia.etftogo.ui.design.ToolValueRow
import com.sonia.etftogo.ui.design.onFill
import com.sonia.etftogo.ui.design.palette
import com.sonia.etftogo.ui.design.skinCardSurface
import com.sonia.etftogo.ui.design.skinText
import com.sonia.etftogo.ui.detail.marketValue
import com.sonia.etftogo.ui.member.MemberLock
import com.sonia.etftogo.ui.member.memberHas
import com.sonia.etftogo.ui.shell.LocalAppStore
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale
import kotlin.math.abs
import kotlin.math.floor

/** Which 組合試算 scenario a person lands on, and which choices wear the member's crown (iPhone `ComboGate`). */
object ComboGate {
    /** Read out on a crowned choice, where the crown itself is only a picture. */
    const val MEMBER_ONLY = "怪獸會員專屬"

    /** A choice other than 基準, shown to someone who is not a member. */
    fun crowned(scenario: ComboScenario, member: Boolean): Boolean = !member && scenario != ComboScenario.BASE

    /** The choice 試算設定 opens with. 壓力測試 is not offered there; a non-member starts on 基準. */
    fun preselected(saved: ComboScenario, member: Boolean): ComboScenario = if (member && saved != ComboScenario.STRESS) saved else ComboScenario.BASE

    /** The scenario 試算結果 opens on: from 試算設定 the one picked there, for anybody; otherwise a non-member starts on 基準. */
    fun opening(saved: ComboScenario, member: Boolean, fromSettings: Boolean): ComboScenario = if (member || fromSettings) saved else ComboScenario.BASE
}

/** The figures and words of 組合試算 (iPhone App/ComboViews.swift `PortfolioStore` extension and labels). */
object ComboLogic {
    /** Swift's `.rounded()` (half away from zero). */
    fun swiftRound(value: Double): Double = if (value < 0) -floor(-value + 0.5) else floor(value + 0.5)

    /** ETF lines only: records of other codes kept from older versions are left out (iPhone `comboLines`). */
    fun lines(c: ComboSettings, holdings: List<Holding>, isETF: (String) -> Boolean, value: (Holding) -> Double?): List<ComboLine> {
        if (c.source == 1) return c.simulated.filter { isETF(it.symbol) }.map { ComboLine(it.symbol, it.amount, false) }
        val totals = linkedMapOf<String, Double>()
        for (holding in holdings) if (isETF(holding.symbol)) totals[holding.symbol] = (totals[holding.symbol] ?: 0.0) + (value(holding) ?: holding.cost)
        return totals.filter { it.key !in c.excluded }.map { ComboLine(it.key, it.value, false) }.sortedByDescending { it.amount }
    }

    fun start(lines: List<ComboLine>): Double = lines.sumOf { it.amount }

    /** The holdings' last-year distributions as a yield once the records cover that year, else 4% (iPhone `comboDefaultYield`). */
    fun defaultYield(lines: List<ComboLine>, price: (String) -> Double?, trailing: (String) -> Double?): Double {
        var weight = 0.0
        var total = 0.0
        for (line in lines) {
            val p = price(line.symbol) ?: continue
            if (p <= 0) continue
            val y = (trailing(line.symbol) ?: 0.0) / p * 100
            if (y > 0) { total += y * line.amount; weight += line.amount }
        }
        val etf = if (weight > 0) total / weight else null
        return swiftRound((etf ?: 4.0) * 100) / 100
    }

    /** Copies the current holdings into the simulated mix, so it can be edited without touching real holdings. */
    fun withSimulation(c: ComboSettings, holdingsLines: List<ComboLine>, now: Instant): ComboSettings {
        if (c.source != 0) return c
        return c.copy(simulated = holdingsLines.map { ComboItem(it.symbol, swiftRound(it.amount)) }, source = 1, snapshotAt = c.snapshotAt ?: now)
    }

    fun scenarioLabel(c: ComboSettings, scenario: ComboScenario): String =
        if (scenario == ComboScenario.STRESS) "第 1 年 −30%" else "${decimal(scenario.rate(c.etfReturn))}%"

    /** The iPhone's `String(describing:)` of the case, for 試算設定's identifiers. */
    fun caseName(scenario: ComboScenario): String = when (scenario) {
        ComboScenario.CONSERVATIVE -> "conservative"
        ComboScenario.BASE -> "base"
        ComboScenario.OPTIMISTIC -> "optimistic"
        ComboScenario.STRESS -> "stress"
    }

    fun snapshotText(at: Instant, zone: ZoneId = ZoneId.systemDefault()): String {
        val local = at.atZone(zone)
        val time = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(Locale.TAIWAN).format(local)
        return "估值快照：%04d/%02d/%02d %s".format(local.year, local.monthValue, local.dayOfMonth, time)
    }

    fun heading(c: ComboSettings, current: ComboScenario): String =
        if (current == ComboScenario.STRESS) "壓力測試・第 1 年 −30%，之後 ${scenarioLabel(c, ComboScenario.BASE)}"
        else "${current.rawValue}情境・假設年總報酬 ${scenarioLabel(c, current)}"

    fun bullets(c: ComboSettings): List<String> = listOf(
        "逐月複利，${if (c.startOfMonth) "月初" else "月底"}投入，全數投入 ETF",
        if (c.reinvest) "總報酬包含股息，不重複加計" else "股息不再投入：依殖利率每月提出為現金，計入期末資產",
        if (c.buyFee) "每月投入扣除買進手續費 0.1425%；未計證交稅與股利所得稅" else "本例未計手續費、證交稅與股利所得稅",
        "保守＝基準 −7 個百分點，樂觀＝基準 +3 個百分點；壓力測試＝第 1 年 −30% 後回到基準",
    )

    /** 試算設定's 開始試算 (iPhone `ComboSettingsView.run`): the settings to save, or the error to show. */
    fun run(c: ComboSettings, monthly: String, etfReturn: String, etfYield: String, startOfMonth: Boolean, years: Int, reinvest: Boolean,
            buyFee: Boolean, scenario: ComboScenario): Result<ComboSettings> {
        // Read with the phone region's decimal separator: "4,5" is 4.5 in de-DE.
        fun number(text: String): Double? = typedNumber(text)
        val m = number(monthly)?.takeIf { it >= 0 && it <= 1e9 } ?: return Result.failure(IllegalArgumentException("每月投資金額請填 0 以上的金額。"))
        val re = number(etfReturn)?.takeIf { abs(it) < 50 } ?: return Result.failure(IllegalArgumentException("年總報酬請填 −50% 到 50% 之間。"))
        var next = c
        if (!reinvest) {
            val ye = number(etfYield)?.takeIf { it >= 0 && it < 30 } ?: return Result.failure(IllegalArgumentException("現金殖利率請填 0–30%。"))
            next = next.copy(etfYield = ye)
        }
        return Result.success(next.copy(monthly = m, stockPercent = 0.0, etfReturn = re, startOfMonth = startOfMonth, years = years,
            reinvest = reinvest, buyFee = buyFee, scenario = scenario))
    }

    /** 新增 ETF / 調整試算金額 (iPhone `ComboItemSheet.save`): the new settings or the error. */
    fun saveItem(c: ComboSettings, existing: ComboItem?, symbolText: String, amountText: String, name: (String) -> String,
                 isETF: (String) -> Boolean): Result<ComboSettings> {
        val code = existing?.symbol ?: symbolText.trim().uppercase()
        val value = typedNumber(amountText) ?: 0.0
        if (existing == null) {
            if (!(DataChecks.code(code) && name(code) != code)) return Result.failure(IllegalArgumentException("找不到這個代號，請確認。"))
            if (!isETF(code)) return Result.failure(IllegalArgumentException("這不是 ETF，試算只收 ETF。"))
        }
        if (!(value > 0 && value <= 1e12)) return Result.failure(IllegalArgumentException("請填寫大於 0 的試算金額。"))
        val list = c.simulated.toMutableList()
        val i = list.indexOfFirst { it.symbol == code }
        if (i >= 0) list[i] = list[i].copy(amount = value) else list += ComboItem(code, value)
        return Result.success(c.copy(simulated = list))
    }

    fun remove(c: ComboSettings, symbol: String): ComboSettings =
        if (c.source == 1) c.copy(simulated = c.simulated.filter { it.symbol != symbol })
        else if (symbol !in c.excluded) c.copy(excluded = c.excluded + symbol) else c
}

/** 試算結果 opened from 試算設定 (iPhone pushes `ComboResultView(fromSettings: true)`, not the route). */
internal object ComboNav {
    @Volatile var fromSettings = false
}

internal fun AppStore.combo(): ComboSettings = data.portfolio.value.combo ?: ComboSettings()
internal fun AppStore.saveCombo(value: ComboSettings): String? = data.update { it.copy(combo = value) }
internal fun AppStore.comboLines(c: ComboSettings): List<ComboLine> =
    ComboLogic.lines(c, data.portfolio.value.holdings, { market.isETF(it) }, { marketValue(it) })
internal fun AppStore.comboWithSimulation(c: ComboSettings): ComboSettings =
    ComboLogic.withSimulation(c, comboLines(c.copy(excluded = emptyList())), data.now())

private val etfColors = listOf(FixedColors.blue, Color(0.37f, 0.64f, 1f), FixedColors.teal, FixedColors.purple, Color(0.22f, 0.76f, 0.45f))

/**
 * ETF 組合試算 (iPhone `ComboView`). Opened for one fund (`comboAdding`, a 詳情's 「用 X 試算定期定額」) it is that fund's
 * own 定期定額試算 instead: the fund alone, and the simulated mix saved here is left as it was.
 */
@Composable
fun ComboScreen(addSymbol: String? = null) {
    if (addSymbol != null) CalculatorScreen(addSymbol) else ComboMixScreen()
}

@Composable
private fun ComboMixScreen() {
    val store = LocalAppStore.current
    val nav = LocalNavigator.current
    val p = LocalSkin.current.palette
    val message = rememberToolMessage()
    val portfolio by store.data.portfolio.collectAsStateWithLifecycle()
    store.market.liveQuotes.collectAsStateWithLifecycle().value
    val hidden = remember { store.data.settings.getBool(AppSettings.Keys.hideAmounts) }
    var editing by remember { mutableStateOf<ComboItem?>(null) }
    var adding by remember { mutableStateOf(false) }
    val c = portfolio.combo ?: ComboSettings()
    val etfs = store.comboLines(c)
    val start = ComboLogic.start(etfs)
    fun save(next: ComboSettings) { store.saveCombo(next)?.let(message) }

    SkinPage(testTag = "combo") {
        ToolPageHeader("COMBO", "ETF 組合試算", "ETF 組合一起試算 3、5、10 年")
        SkinSegmented(listOf(0, 1), c.source, { save(c.copy(source = it)) }, title = { if (it == 0) "我的持有" else "模擬組合" })
        SkinCard {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    SkinImage(SkinArtName.CALC, Modifier.size(80.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("ETF 組合一起試算", style = skinText(SkinFont.Title(16f), p.ink))
                        Text("結合你的持有標的，預估未來資產變化", style = skinText(SkinFont.Body(12f), p.sub))
                        SkinButton("帶入目前持有", onClick = {
                            var next = c.copy(excluded = emptyList(), snapshotAt = store.data.now())
                            if (next.source == 1) next = store.comboWithSimulation(next.copy(source = 0))
                            save(next)
                            message(if (portfolio.holdings.isEmpty()) "還沒有持有可以帶入。" else "已帶入目前持有與市值。")
                        }, primary = false, horizontal = 14.dp)
                    }
                }
                Text(ComboLogic.snapshotText(c.snapshotAt ?: Instant.now()), style = skinText(SkinFont.Mono(11f), p.sub), textAlign = TextAlign.End,
                    modifier = Modifier.fillMaxWidth())
            }
        }
        if (c.source == 0 && portfolio.holdings.isEmpty()) {
            SkinCard {
                Text("還沒有持有", style = skinText(SkinFont.Title(15f), p.ink))
                Text("先新增持有，或切換到「模擬組合」自己加入 ETF。", style = skinText(SkinFont.Body(13f), p.sub), modifier = Modifier.padding(top = 6.dp))
            }
        }
        SkinCard {
            Row(Modifier.padding(bottom = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("ETF", style = skinText(SkinFont.Title(16f), p.ink))
                Text("(${etfs.size} 檔)", style = skinText(SkinFont.Body(12f), p.sub), modifier = Modifier.weight(1f))
                Text(if (hidden) "＊＊＊＊" else money(start), style = skinText(SkinFont.Title(18f), p.ink))
            }
            etfs.forEachIndexed { index, line ->
                SkinDivider(seed = (index + 1).toULong())
                Row(Modifier.defaultMinSize(minHeight = 44.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.size(14.dp).background(etfColors[index % etfColors.size], RoundedCornerShape(4.dp)))
                    Row(Modifier.weight(1f).defaultMinSize(minHeight = 44.dp).clickable { if (c.source == 1) editing = ComboItem(line.symbol, line.amount) },
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(line.symbol, style = skinText(SkinFont.Title(14f), p.ink))
                        Text(store.market.name(line.symbol), style = skinText(SkinFont.Body(13f), p.ink), maxLines = 1, modifier = Modifier.weight(1f))
                        Text(money(line.amount), style = skinText(SkinFont.Title(14f), p.ink))
                    }
                    Box(Modifier.size(30.dp, 44.dp).clickable(role = Role.Button) { save(ComboLogic.remove(store.combo(), line.symbol)) }
                        .semantics { contentDescription = "從試算移除 ${line.symbol}" }, contentAlignment = Alignment.Center) {
                        Text("✕", style = skinText(SkinFont.Body(12f), p.sub))
                    }
                    Box(Modifier.size(20.dp, 44.dp).clickable(role = Role.Button) { nav.push(AppRoute.FundDetail(line.symbol)) }
                        .semantics { contentDescription = "${line.symbol} 詳情" }, contentAlignment = Alignment.Center) {
                        Text("›", style = skinText(SkinFont.Title(18f), p.sub))
                    }
                }
            }
            SkinButton("＋ 新增 ETF", onClick = {
                val now = store.combo()
                if (now.source == 0) { save(store.comboWithSimulation(now)); message("已切換到模擬組合，可以自由增減，不影響實際持有。") }
                adding = true
            }, primary = false, stretch = true, modifier = Modifier.padding(top = 10.dp))
        }
        SkinCard {
            Row(verticalAlignment = Alignment.Bottom) {
                Text("試算總資產", style = skinText(SkinFont.Title(16f), p.ink), modifier = Modifier.weight(1f))
                Text(if (hidden) "＊＊＊＊" else money(start), style = skinText(SkinFont.Big(28f), p.ink), maxLines = 1)
            }
        }
        Text("試算不修改實際持有，只用於模擬計算", style = skinText(SkinFont.Body(12f), p.sub), textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
        SkinButton("設定試算", onClick = { nav.push(AppRoute.ComboSettings) }, stretch = true, modifier = Modifier.testTag("combo-settings"))
    }
    editing?.let { item -> ComboItemSheet(item) { editing = null } }
    if (adding) ComboItemSheet(null) { adding = false }
}

/** 新增 ETF or 調整試算金額 (iPhone `ComboItemSheet`). */
@Composable
private fun ComboItemSheet(existing: ComboItem?, onClose: () -> Unit) {
    val store = LocalAppStore.current
    val p = LocalSkin.current.palette
    var symbol by remember { mutableStateOf("") }
    var amount by remember { mutableStateOf(existing?.let { ComboLogic.swiftRound(it.amount).toLong().toString() } ?: "") }
    var error by remember { mutableStateOf<String?>(null) }
    fun save() {
        ComboLogic.saveItem(store.combo(), existing, symbol, amount, { store.market.name(it) }, { store.market.isETF(it) }).fold(
            onSuccess = { next -> store.saveCombo(next); onClose() },
            onFailure = { error = it.message },
        )
    }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.fillMaxSize().background(p.page).testTag("combo-item-sheet")) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                LinkText("取消", onClose)
                Text(if (existing != null) "調整試算金額" else "新增 ETF", style = skinText(SkinFont.Title(17f), p.ink), textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f))
                LinkText("完成", ::save)
            }
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)) {
                if (existing != null) {
                    Text("${existing.symbol} ${store.market.name(existing.symbol)}", style = skinText(SkinFont.Title(18f), p.ink))
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        ToolField("ETF 代號，例如 0050", symbol, { symbol = it }, Modifier.fillMaxWidth(), identifier = "combo-symbol", characters = true)
                        val code = symbol.trim().uppercase()
                        if (code.isNotEmpty()) {
                            val name = store.market.name(code)
                            Text(if (name == code) "清單沒有這個代號" else name, style = skinText(SkinFont.Body(12f), p.sub))
                        }
                    }
                }
                SkinSection {
                    SkinFormRow("試算金額") { ToolField("試算金額", amount, { amount = it }, unit = "元", keyboard = KeyboardType.Decimal, identifier = "combo-amount") }
                }
                error?.let { Text(it, style = skinText(SkinFont.Body(12f), FixedColors.red)) }
                if (existing != null) {
                    SkinButton("從模擬組合移除", onClick = {
                        val c = store.combo()
                        store.saveCombo(c.copy(simulated = c.simulated.filter { it.symbol != existing.symbol })); onClose()
                    }, primary = false, stretch = true)
                }
            }
        }
    }
}

/** A scenario choice in the skin's button colours: the chosen one filled; the crown marks a member's choice. */
@Composable
private fun ScenarioChip(item: ComboScenario, rate: String?, on: Boolean, crowned: Boolean, modifier: Modifier = Modifier, tag: String? = null,
                         onClick: () -> Unit) {
    val skin = LocalSkin.current
    val p = skin.palette
    val fg = if (on) skin.onFill(skin.colors.accent) else p.ink
    val shape = RoundedCornerShape(12.dp)
    Column(modifier.defaultMinSize(minHeight = 48.dp)
        .then(if (on) Modifier.background(p.accent, shape) else Modifier.skinCardSurface())
        .clickable(role = Role.Button, onClick = onClick)
        .semantics { selected = on; if (crowned) stateDescription = ComboGate.MEMBER_ONLY }
        .let { if (tag != null) it.testTag(tag) else it }
        .padding(horizontal = 4.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            if (crowned) SkinImage(SkinArtName.CROWN, Modifier.size(13.dp))
            Text(item.rawValue, style = skinText(SkinFont.Title(14f), fg), maxLines = 1)
        }
        if (rate != null) Text(rate, style = skinText(SkinFont.Mono(11f), fg), maxLines = 1)
    }
}

/** 試算設定 (iPhone `ComboSettingsView`). */
@Composable
fun ComboSettingsScreen() {
    val store = LocalAppStore.current
    val nav = LocalNavigator.current
    val p = LocalSkin.current.palette
    val member = memberHas(MemberFeature.SCENARIOS)
    val portfolio by store.data.portfolio.collectAsStateWithLifecycle()
    var monthly by rememberSaveable { mutableStateOf("") }
    var etfReturn by rememberSaveable { mutableStateOf("") }
    var etfYield by rememberSaveable { mutableStateOf("") }
    var startOfMonth by rememberSaveable { mutableStateOf(false) }
    var years by rememberSaveable { mutableStateOf(5) }
    var reinvest by rememberSaveable { mutableStateOf(true) }
    var buyFee by rememberSaveable { mutableStateOf(false) }
    var scenario by rememberSaveable { mutableStateOf(ComboScenario.BASE) }
    var loaded by rememberSaveable { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val c = portfolio.combo ?: ComboSettings()
    LaunchedEffect(Unit) {
        if (loaded) return@LaunchedEffect
        loaded = true
        monthly = c.monthly.toLong().toString()
        // Plain numbers in the region's decimal mark, never display text (decimal(4.5) is "4,5" in de-DE).
        etfReturn = plainNumber(c.etfReturn, 2)
        etfYield = plainNumber(c.etfYield ?: ComboLogic.defaultYield(store.comboLines(c), { store.market.quote(it)?.price },
            { store.market.official.value.trailingAmount(it, splits = store.market.splits.events.value) }), 2)
        startOfMonth = c.startOfMonth; years = c.years; reinvest = c.reinvest; buyFee = c.buyFee
        scenario = ComboGate.preselected(c.scenario, member)
    }
    val draft = c.copy(etfReturn = typedNumber(etfReturn) ?: c.etfReturn)
    SkinPage(testTag = "combo-settings-page") {
        ToolPageHeader("SETTINGS", "試算設定", "填好假設，按「開始試算」")
        SkinSection("1 基本設定") {
            ToolValueRow("目前資產（估值快照）", money(ComboLogic.start(store.comboLines(c))))
            SkinDivider(seed = 1uL)
            SkinFormRow("每月投資金額") { ToolField("10,000", monthly, { monthly = it }, unit = "元", keyboard = KeyboardType.Number, identifier = "combo-monthly") }
        }
        SkinSection("2 投資條件") {
            Labeled("每月投入時間") { SkinSegmented(listOf(false, true), startOfMonth, { startOfMonth = it }, title = { if (it) "月初" else "月底" }) }
            SkinDivider(seed = 2uL)
            Labeled("試算年數") { SkinSegmented(listOf(3, 5, 10), years, { years = it }, title = { "${it}年" }) }
        }
        SkinSection("3 報酬與其他假設", subtitle = "預設值，可調整") {
            // A minus sign is allowed: a negative return is a scenario too.
            SkinFormRow("ETF 年總報酬") { ToolField("5", etfReturn, { etfReturn = it }, unit = "%", keyboard = KeyboardType.Text, identifier = "combo-etf-return") }
            SkinDivider(seed = 3uL)
            ToolToggle("股息再投入", reinvest, { reinvest = it })
            if (!reinvest) {
                SkinFormRow("ETF 現金殖利率", subtitle = "預設依持有 ETF 近一年配息，沒有資料時 4%。股息每月提出為現金，不再複利。") {
                    ToolField("4", etfYield, { etfYield = it }, unit = "%", keyboard = KeyboardType.Decimal, identifier = "combo-etf-yield")
                }
            }
            SkinDivider(seed = 4uL)
            Labeled("費用與稅務假設") { SkinSegmented(listOf(false, true), buyFee, { buyFee = it }, title = { if (it) "計入買進手續費" else "不計手續費與稅" }) }
        }
        SkinSection("4 情境設定", subtitle = "情境假設，非機率區間") {
            Row(Modifier.padding(vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(ComboScenario.CONSERVATIVE, ComboScenario.BASE, ComboScenario.OPTIMISTIC).forEach { item ->
                    // 保守 and 樂觀 are the member's: a non-member may pick one, and the crown says what 開始試算 will then show.
                    ScenarioChip(item, ComboLogic.scenarioLabel(draft, item), scenario == item, ComboGate.crowned(item, member), Modifier.weight(1f),
                        tag = "combo-scenario-${ComboLogic.caseName(item)}") { scenario = item }
                }
            }
        }
        error?.let { Text(it, style = skinText(SkinFont.Body(12f), FixedColors.red)) }
        SkinButton("開始試算", onClick = {
            error = null
            ComboLogic.run(store.combo(), monthly, etfReturn, etfYield, startOfMonth, years, reinvest, buyFee, scenario).fold(
                onSuccess = { next ->
                    store.saveCombo(next)
                    // A first simulation run is a plan too: it finishes the newbie quest 設定第一筆定投 (once ever).
                    val now = store.data.now()
                    store.data.updateGame { it.complete(QuestTrigger.FIRST_PLAN_SET, now).first }
                    ComboNav.fromSettings = true
                    nav.push(AppRoute.ComboResult)
                },
                onFailure = { error = it.message },
            )
        }, stretch = true, modifier = Modifier.testTag("combo-run"))
    }
}

@Composable
private fun Labeled(title: String, content: @Composable () -> Unit) {
    val p = LocalSkin.current.palette
    Column(Modifier.padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, style = skinText(SkinFont.Body(15f), p.ink))
        content()
    }
}

/** 試算結果 (iPhone `ComboResultView`). */
@Composable
fun ComboResultScreen() {
    val store = LocalAppStore.current
    val nav = LocalNavigator.current
    val p = LocalSkin.current.palette
    val fromSettings = rememberSaveable { ComboNav.fromSettings.also { ComboNav.fromSettings = false } }
    val member = memberHas(MemberFeature.SCENARIOS)
    val portfolio by store.data.portfolio.collectAsStateWithLifecycle()
    var picked by rememberSaveable { mutableStateOf<ComboScenario?>(null) }
    val c = portfolio.combo ?: ComboSettings()
    val current = picked ?: ComboGate.opening(c.scenario, member, fromSettings)
    // A member scenario seen during 前 7 天全開 counts for the summary afterwards.
    LaunchedEffect(current) { if (current != ComboScenario.BASE) store.membership.noteUse(MemberFeature.SCENARIOS) }
    SkinPage(testTag = "combo-result") {
        ToolPageHeader("RESULT", "試算結果")
        if (member || current == ComboScenario.BASE) Figures(c, current)
        else MemberLock(MemberFeature.SCENARIOS, preview = { Figures(c, ComboScenario.BASE) }) { Figures(c, current) }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("情境切換", style = skinText(SkinFont.Title(16f), p.ink), modifier = Modifier.weight(1f))
            Text("可為負報酬，不保證獲利", style = skinText(SkinFont.Body(11f), p.sub))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            ComboScenario.entries.forEach { item ->
                ScenarioChip(item, if (item == ComboScenario.STRESS) null else ComboLogic.scenarioLabel(c, item), item == current,
                    ComboGate.crowned(item, member), Modifier.weight(1f)) { picked = item }
            }
        }
        SkinCard {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("試算方法", style = skinText(SkinFont.Title(16f), p.ink))
                ComboLogic.bullets(c).forEach { line ->
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("•", style = skinText(SkinFont.Body(12f), p.ink))
                        Text(line, style = skinText(SkinFont.Body(12f), p.ink))
                    }
                }
                SkinButton("調整假設", onClick = { if (fromSettings) nav.back() else nav.push(AppRoute.ComboSettings) }, primary = false, stretch = true,
                    modifier = Modifier.padding(top = 8.dp))
            }
        }
        Text("這是依你設定的假設計算的情境，不是預測或保證；實際報酬可能為負。", style = skinText(SkinFont.Body(11f), p.sub))
    }
}

@Composable
private fun ColumnScope.Figures(c: ComboSettings, current: ComboScenario) {
    val store = LocalAppStore.current
    val skin = LocalSkin.current
    val p = skin.palette
    val start = ComboLogic.start(store.comboLines(c))
    val rows = listOf(3, 5, 10).map { it to ComboMath.project(0.0, start, c, 0.0, it, current) }
    SkinCard { Text(ComboLogic.heading(c, current), style = skinText(SkinFont.Title(16f), p.ink)) }
    SkinCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text("目前資產", style = skinText(SkinFont.Title(16f), p.ink))
                Text("（估值快照）", style = skinText(SkinFont.Body(12f), p.sub))
                Text(money(start), style = skinText(SkinFont.Big(30f), p.ink), maxLines = 1)
            }
            SkinImage(SkinArtName.DIVIDENDS, Modifier.size(84.dp))
        }
    }
    SkinCard {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(Modifier.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Header("試算期間", null, Modifier.weight(1f))
                Header("新增投入金額", "（每月 ${money(c.monthly)}）", Modifier.weight(1f))
                Header("期末資產", "（含原資產與新增投入）", Modifier.weight(1f))
            }
            rows.forEach { (years, result) ->
                val selected = years == c.years
                val fg = if (selected) skin.onFill(skin.colors.accent) else p.ink
                Row(Modifier.fillMaxWidth().background(if (selected) p.accent else Color.Transparent, RoundedCornerShape(10.dp))
                    .padding(vertical = 11.dp).semantics(mergeDescendants = true) {}) {
                    listOf("$years 年", money(result.invested), money(result.end)).forEach {
                        Text(it, style = skinText(SkinFont.Title(if (selected) 16f else 14f), fg), textAlign = TextAlign.Center, maxLines = 1,
                            modifier = Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

@Composable
private fun Header(title: String, note: String?, modifier: Modifier) {
    val p = LocalSkin.current.palette
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(1.dp)) {
        Text(title, style = skinText(SkinFont.Title(12f), p.ink), textAlign = TextAlign.Center)
        if (note != null) Text(note, style = skinText(SkinFont.Body(10f), p.sub), textAlign = TextAlign.Center)
    }
}

