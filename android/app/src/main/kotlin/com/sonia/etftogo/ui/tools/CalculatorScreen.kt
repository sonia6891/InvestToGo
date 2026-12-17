package com.sonia.etftogo.ui.tools

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sonia.etftogo.AppStore
import com.sonia.etftogo.core.game.GameState
import com.sonia.etftogo.core.game.QuestTrigger
import com.sonia.etftogo.core.game.complete
import com.sonia.etftogo.core.importing.LegacyPlan
import com.sonia.etftogo.core.models.Projection
import com.sonia.etftogo.core.support.decimal
import com.sonia.etftogo.core.support.money
import com.sonia.etftogo.core.support.plainNumber
import com.sonia.etftogo.core.support.regionDecimalSeparator
import com.sonia.etftogo.data.AppSettings
import com.sonia.etftogo.data.market.ChangeText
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
import com.sonia.etftogo.ui.design.ToolValueRow
import com.sonia.etftogo.ui.design.palette
import com.sonia.etftogo.ui.design.skinText
import com.sonia.etftogo.ui.find.Discover
import com.sonia.etftogo.ui.lobby.rememberConfirm
import com.sonia.etftogo.ui.shell.LocalAppStore
import java.time.Instant

/**
 * 定期定額試算 (iPhone `CalculatorView`, App/ToolsView.swift). Opened with a fund (its 詳情's 「用 X 試算定期定額」,
 * `comboAdding`), it works out that one fund alone: no starting amount, the onboarding's monthly amount, and the fund's
 * past-year yield as the first guess at the return. 「存成我的計畫」 keeps the numbers as 股息複利試算's plan.
 */
object CalculatorLogic {
    const val DISCLAIMER = "假設年化報酬率換算月複利、每月底投入，不含稅費與通膨。這是情境試算，不是預測或保證；負報酬情境下可能虧損本金。"
    const val INVALID = "請輸入有效且非負的本金與每月投入，年數 1–40 年。"
    const val SAVE_HINT = "存到「股息複利試算」，之後打開會帶出這組數字。"
    const val SAVED = "已存成我的計畫，可在「股息複利試算」看配息假設。"
    const val SAVE_FAILED = "請先填好有效的數字（年數 1–40 年、年報酬 −50% 到 50%），再存成計畫。"
    const val SINGLE_NOTE = "只試算這一檔，不影響你的模擬組合"

    data class Result(val valid: Boolean, val total: Double, val principal: Double)

    /** The figures for what is typed (iPhone `CalculatorView.body`'s `valid`, `total`, `principal`). */
    fun compute(initial: String, monthly: String, years: String, rate: String): Result {
        val a = ToolNumbers.parse(initial) ?: -1.0
        val b = ToolNumbers.parse(monthly) ?: -1.0
        val y = ToolNumbers.whole(years) ?: 0
        val r = ToolNumbers.parse(rate) ?: 0.0
        val valid = a >= 0 && b >= 0 && a <= 1e12 && b <= 1e9 && y in 1..40 && r > -50 && r < 50
        if (!valid) return Result(false, 0.0, 0.0)
        return Result(true, Projection.value(a, b, y, r), a + b * (y * 12))
    }

    fun subtitle(symbol: String?, name: String?): String = if (symbol != null) "只試算 $symbol $name" else "固定每月投入，試算累積成果"

    /**
     * The return a fund opens with and the note under the form (iPhone `CalculatorView.load`). The field gets a plain
     * number in the region's decimal mark, never display text ("4,5" reads back as 4.5 in de-DE).
     */
    fun singleRate(symbol: String, trailingYield: Double?, decimalSeparator: Char = regionDecimalSeparator()): Pair<String, String> =
        if (trailingYield != null && trailingYield > 0 && trailingYield < 30) {
            plainNumber(Math.round(trailingYield * 100) / 100.0, 2, decimalSeparator) to "報酬率先帶入 $symbol 近一年殖利率 ${decimal(trailingYield)}%（只算配息、不含價格漲跌），可自行調整。"
        } else {
            "4" to "$symbol 還沒有一整年的配息紀錄，報酬率先用 4%，可自行調整。"
        }

    /** 試算損益: "▲ 1,234 (+5.67%)" against what was put in, or just the arrow and amount without a cost. */
    fun gainText(change: Double, principal: Double): String {
        val pct = if (principal > 0 && change.isFinite()) change / principal * 100 else null
        return if (pct != null) ChangeText.text(pct, change, ::money) else arrowed(change)
    }

    fun arrowed(amount: Double): String = "${if (amount > 0) "▲" else if (amount < 0) "▼" else "－"} ${money(kotlin.math.abs(amount))}"

    /**
     * The plan 股息複利試算 opens with, these numbers in it (its distribution assumptions kept), or null when they are not
     * a valid plan (iPhone `CalculatorView.savePlan`).
     */
    fun plan(saved: LegacyPlan?, initial: String, monthly: String, years: String, rate: String): LegacyPlan? {
        val base = saved ?: LegacyPlan(0.0, 0.0, 10, 0.04, 0.04, 4, 1.0, 0.0)
        val plan = base.copy(principal = ToolNumbers.parse(initial) ?: -1.0, monthly = ToolNumbers.parse(monthly) ?: -1.0,
            years = ToolNumbers.whole(years) ?: 0, totalReturn = (ToolNumbers.parse(rate) ?: Double.NaN) / 100)
        return runCatching { plan.validate(); plan }.getOrNull()
    }
}

/** The monthly amount chosen in onboarding, when there is one (iPhone `Onboarding.monthlyDefault`). */
internal fun AppStore.onboardingMonthly(): Long? = data.settings.getString(AppSettings.Keys.monthly)?.toLongOrNull()?.takeIf { it > 0 }

/** Past-year official distributions per unit over the latest price, in % (iPhone `PortfolioStore.trailingYield`). */
internal fun AppStore.trailingYield(symbol: String): Double? =
    Discover.trailingYield(market.official.value, symbol, data.portfolio.value.quotes[symbol]?.price, splits = market.splits.events.value)

/** Saves [plan] as the plan and finishes 設定第一筆定投 in the same write. */
internal fun AppStore.savePlan(plan: LegacyPlan, now: Instant = data.now()): String? = data.update { p ->
    p.copy(legacyPlan = plan, game = (p.game ?: GameState()).complete(QuestTrigger.FIRST_PLAN_SET, now).first)
}

@Composable
fun CalculatorScreen(symbol: String? = null) {
    val store = LocalAppStore.current
    val p = LocalSkin.current.palette
    val portfolio by store.data.portfolio.collectAsStateWithLifecycle()
    val confirm = rememberConfirm()
    var initial by rememberSaveable { mutableStateOf("100000") }
    var monthly by rememberSaveable { mutableStateOf(store.onboardingMonthly()?.toString() ?: "5000") }
    var years by rememberSaveable { mutableStateOf("10") }
    var rate by rememberSaveable { mutableStateOf("4") }
    var loaded by rememberSaveable { mutableStateOf(false) }
    var rateNote by rememberSaveable { mutableStateOf<String?>(null) }
    var saved by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        if (loaded) return@LaunchedEffect
        loaded = true
        if (symbol == null) return@LaunchedEffect
        initial = "0"
        val (r, note) = CalculatorLogic.singleRate(symbol, store.trailingYield(symbol))
        rate = r; rateNote = note
    }
    val result = CalculatorLogic.compute(initial, monthly, years, rate)
    SkinPage(testTag = "calculator") {
        ToolPageHeader("DCA", "定期定額試算", CalculatorLogic.subtitle(symbol, symbol?.let { store.market.name(it) }))
        if (symbol != null) {
            Row(Modifier.testTag("calculator-single").semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SkinTag(symbol)
                Text(CalculatorLogic.SINGLE_NOTE, style = skinText(SkinFont.Body(12f), p.sub))
            }
        }
        SkinSection(footer = rateNote) {
            SkinFormRow("起始本金") { ToolField("本金", initial, { initial = it }, unit = "元", keyboard = KeyboardType.Number) }
            SkinDivider(seed = 1uL)
            SkinFormRow("每月投入") { ToolField("每月", monthly, { monthly = it }, unit = "元", keyboard = KeyboardType.Number) }
            SkinDivider(seed = 2uL)
            SkinFormRow("投資年期") { ToolField("年", years, { years = it }, unit = "年", keyboard = KeyboardType.Number) }
            SkinDivider(seed = 3uL)
            // A minus sign is allowed: a negative return is a scenario too.
            SkinFormRow("預估年報酬率") { ToolField("%", rate, { rate = it }, unit = "%", keyboard = KeyboardType.Text) }
        }
        SkinCard {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("試算結果", style = skinText(SkinFont.Title(16f), p.ink), modifier = Modifier.weight(1f))
                    SkinTag("假設試算")
                }
                if (result.valid) {
                    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("期末試算金額", style = skinText(SkinFont.Body(12f), p.sub))
                        Text("${money(result.total)} 元", style = skinText(SkinFont.Big(32f), p.ink), maxLines = 1, textAlign = TextAlign.Center)
                    }
                    ToolValueRow("累計投入", money(result.principal))
                    val change = result.total - result.principal
                    ToolValueRow("試算損益", CalculatorLogic.gainText(change, result.principal), valueColor = p.trend(change))
                } else {
                    Text(CalculatorLogic.INVALID, style = skinText(SkinFont.Body(13f), FixedColors.red))
                }
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            SkinButton("存成我的計畫", onClick = {
                val plan = CalculatorLogic.plan(portfolio.legacyPlan, initial, monthly, years, rate)
                if (plan != null && store.savePlan(plan) == null) { saved = CalculatorLogic.SAVED; confirm(null) } else saved = CalculatorLogic.SAVE_FAILED
            }, stretch = true, modifier = Modifier.testTag("calculator-save-plan"))
            Text(saved ?: CalculatorLogic.SAVE_HINT, style = skinText(SkinFont.Body(12f), p.sub))
        }
        Text(CalculatorLogic.DISCLAIMER, style = skinText(SkinFont.Body(11f), p.sub))
    }
}
