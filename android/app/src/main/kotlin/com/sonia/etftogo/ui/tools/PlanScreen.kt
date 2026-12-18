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
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.sonia.etftogo.core.importing.LegacyPlan
import com.sonia.etftogo.core.models.PlanMath
import com.sonia.etftogo.core.models.PlanYear
import com.sonia.etftogo.core.support.AppDataError
import com.sonia.etftogo.core.support.decimal
import com.sonia.etftogo.core.support.money
import com.sonia.etftogo.core.support.plainNumber
import com.sonia.etftogo.core.support.regionDecimalSeparator
import com.sonia.etftogo.core.support.typedInt
import com.sonia.etftogo.core.support.typedNumber
import com.sonia.etftogo.ui.design.FixedColors
import com.sonia.etftogo.ui.design.LocalSkin
import com.sonia.etftogo.ui.design.SkinButton
import com.sonia.etftogo.ui.design.SkinCard
import com.sonia.etftogo.ui.design.SkinDivider
import com.sonia.etftogo.ui.design.SkinFont
import com.sonia.etftogo.ui.design.SkinFormRow
import com.sonia.etftogo.ui.design.SkinPage
import com.sonia.etftogo.ui.design.SkinSection
import com.sonia.etftogo.ui.design.SkinSegmented
import com.sonia.etftogo.ui.design.SkinTag
import com.sonia.etftogo.ui.design.ToolPageHeader
import com.sonia.etftogo.ui.design.ToolValueRow
import com.sonia.etftogo.ui.design.palette
import com.sonia.etftogo.ui.design.skinText
import com.sonia.etftogo.ui.shell.LocalAppStore

/** 股息複利試算 (iPhone `PlanView`): the legacy plan model (monthly compounding, distributions paid out of the position). */
object PlanLogic {
    val defaultPlan = LegacyPlan(300000.0, 10000.0, 20, 0.06, 0.04, 4, 1.0, 0.0)
    const val OUT_OF_RANGE = "輸入超出範圍，請檢查金額、年數（1–50 年）與比率。"
    const val SAVED = "算好了，設定也存起來了。"
    const val DISCLAIMER = "配息不是額外報酬。僅供參考，不是投資建議。"
    val frequencies = listOf(1, 2, 4, 12)

    /** The plan the page opens with: the saved one, else the default with onboarding's monthly amount. */
    fun opening(saved: LegacyPlan?, onboardingMonthly: Long?): LegacyPlan =
        saved ?: onboardingMonthly?.let { defaultPlan.copy(monthly = it.toDouble()) } ?: defaultPlan

    data class Fields(val principal: String, val monthly: String, val years: String, val returnPercent: String, val yieldPercent: String,
                      val deductionPercent: String, val reinvest: Boolean)

    /** The fields for [plan]: plain numbers in the region's decimal mark, never display text (decimal(4.5) is "4,5" in de-DE). */
    fun fields(plan: LegacyPlan, decimalSeparator: Char = regionDecimalSeparator()) = Fields(plan.principal.toLong().toString(),
        plan.monthly.toLong().toString(), plan.years.toString(), plainNumber(plan.totalReturn * 100, 2, decimalSeparator),
        plainNumber(plan.distributionRate * 100, 2, decimalSeparator), plainNumber(plan.deductionRate * 100, 2, decimalSeparator), plan.reinvest > 0)

    /** 開始試算 (iPhone `PlanView.run`): the plan typed, read with the region's decimal separator, or the error to show. */
    fun plan(base: LegacyPlan, f: Fields, frequency: Int, decimalSeparator: Char = regionDecimalSeparator()): Result<LegacyPlan> {
        fun number(text: String) = typedNumber(text, decimalSeparator)
        val next = base.copy(
            principal = number(f.principal) ?: -1.0,
            monthly = number(f.monthly) ?: -1.0,
            years = typedInt(f.years, decimalSeparator) ?: 0,
            totalReturn = (number(f.returnPercent) ?: 0.0) / 100,
            distributionRate = (number(f.yieldPercent) ?: 0.0) / 100,
            deductionRate = (number(f.deductionPercent) ?: 0.0) / 100,
            frequency = frequency,
            reinvest = if (f.reinvest) 1.0 else 0.0,
        )
        return runCatching { next.validate(); next }
    }

    fun rows(plan: LegacyPlan): List<PlanYear>? = runCatching { PlanMath.project(plan) }.getOrNull()

    /** The cash kept when distributions are not reinvested; nothing to say when they are. */
    fun reinvestNote(plan: LegacyPlan, last: PlanYear): String? =
        if (plan.reinvest > 0) null else "最終資產含保留現金 ${money(last.cash)} 元。"
}

@Composable
fun PlanScreen() {
    val store = LocalAppStore.current
    val p = LocalSkin.current.palette
    var plan by remember { mutableStateOf(PlanLogic.defaultPlan) }
    var principal by rememberSaveable { mutableStateOf("300000") }
    var monthly by rememberSaveable { mutableStateOf("10000") }
    var years by rememberSaveable { mutableStateOf("20") }
    var returnPercent by rememberSaveable { mutableStateOf("6") }
    var yieldPercent by rememberSaveable { mutableStateOf("4") }
    var deductionPercent by rememberSaveable { mutableStateOf("0") }
    var reinvest by rememberSaveable { mutableStateOf(true) }
    var frequency by rememberSaveable { mutableStateOf(4) }
    var advanced by rememberSaveable { mutableStateOf(false) }
    var message by rememberSaveable { mutableStateOf<String?>(null) }
    var loaded by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        // Back after the system closed the app in the background: the fields are kept, and the result is the plan last
        // saved (開始試算 saves it), not the default one.
        if (loaded) { plan = PlanLogic.opening(store.data.portfolio.value.legacyPlan, store.onboardingMonthly()); return@LaunchedEffect }
        loaded = true
        plan = PlanLogic.opening(store.data.portfolio.value.legacyPlan, store.onboardingMonthly())
        val f = PlanLogic.fields(plan)
        principal = f.principal; monthly = f.monthly; years = f.years; returnPercent = f.returnPercent
        yieldPercent = f.yieldPercent; deductionPercent = f.deductionPercent; reinvest = f.reinvest; frequency = plan.frequency
    }
    SkinPage(testTag = "plan") {
        ToolPageHeader("PLAN", "股息複利試算")
        SkinSection {
            SkinFormRow("初始投入金額") { ToolField("金額", principal, { principal = it }, unit = "元", keyboard = KeyboardType.Number, identifier = "plan-principal") }
            SkinDivider(seed = 1uL)
            SkinFormRow("每月定期投入") { ToolField("金額", monthly, { monthly = it }, unit = "元", keyboard = KeyboardType.Number, identifier = "plan-monthly") }
            SkinDivider(seed = 2uL)
            SkinFormRow("投資年期") { ToolField("年", years, { years = it }, unit = "年", keyboard = KeyboardType.Number) }
            SkinDivider(seed = 3uL)
            // A minus sign is allowed: a negative return is a scenario too.
            SkinFormRow("預估年化報酬率") { ToolField("%", returnPercent, { returnPercent = it }, unit = "%", keyboard = KeyboardType.Text) }
            SkinDivider(seed = 4uL)
            ToolToggle("股息再投入", reinvest, { reinvest = it })
        }
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            ToolDisclosure("進階：配息假設", advanced, { advanced = !advanced })
            if (advanced) {
                SkinSection {
                    SkinFormRow("預估殖利率") { ToolField("%", yieldPercent, { yieldPercent = it }, unit = "%", keyboard = KeyboardType.Decimal, identifier = "plan-yield") }
                    SkinDivider(seed = 5uL)
                    Column(Modifier.padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("每年配息次數", style = skinText(SkinFont.Body(15f), p.ink))
                        SkinSegmented(PlanLogic.frequencies, frequency, { frequency = it; plan = plan.copy(frequency = it) }, title = { "$it 次" })
                    }
                    SkinDivider(seed = 6uL)
                    SkinFormRow("配息扣費比例") { ToolField("%", deductionPercent, { deductionPercent = it }, unit = "%", keyboard = KeyboardType.Decimal, identifier = "plan-deduction") }
                }
            }
        }
        SkinButton("開始試算", onClick = {
            PlanLogic.plan(plan, PlanLogic.Fields(principal, monthly, years, returnPercent, yieldPercent, deductionPercent, reinvest), frequency).fold(
                onSuccess = { next ->
                    plan = next
                    // Saving a plan finishes the newbie quest 設定第一筆定投 (once ever), in the same write.
                    message = store.savePlan(next) ?: PlanLogic.SAVED
                },
                onFailure = { message = (it as? AppDataError)?.text ?: it.message },
            )
        }, stretch = true, modifier = Modifier.testTag("plan-run"))
        val rows = PlanLogic.rows(plan)
        val last = rows?.lastOrNull()
        if (rows != null && last != null) {
            SkinCard {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("試算結果", style = skinText(SkinFont.Title(16f), p.ink), modifier = Modifier.weight(1f))
                        SkinTag("假設試算")
                    }
                    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("最終資產", style = skinText(SkinFont.Body(12f), p.sub))
                        Text("${money(last.total)} 元", style = skinText(SkinFont.Big(30f), p.ink), maxLines = 1, textAlign = TextAlign.Center)
                    }
                    ToolValueRow("總投入金額", money(last.contributed))
                    ToolValueRow("累積股息", money(last.dividends))
                    ToolValueRow("報酬率（年化）", "${decimal(plan.totalReturn * 100)}%")
                    ToolLineChart(listOf(rows.map { it.total }), description = "資產逐年變化圖")
                    PlanLogic.reinvestNote(plan, last)?.let { Text(it, style = skinText(SkinFont.Body(12f), p.sub)) }
                }
            }
        } else {
            Text(PlanLogic.OUT_OF_RANGE, style = skinText(SkinFont.Body(13f), FixedColors.red))
        }
        message?.let { Text(it, style = skinText(SkinFont.Body(12f), p.sub)) }
        Text(PlanLogic.DISCLAIMER, style = skinText(SkinFont.Body(11f), p.sub))
    }
}
