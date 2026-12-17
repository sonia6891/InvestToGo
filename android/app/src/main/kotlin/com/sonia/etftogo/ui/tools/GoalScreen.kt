package com.sonia.etftogo.ui.tools

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sonia.etftogo.core.design.SkinArtName
import com.sonia.etftogo.core.models.Dividend
import com.sonia.etftogo.core.models.DividendStatus
import com.sonia.etftogo.core.support.KeyValueStore
import com.sonia.etftogo.core.support.decimal
import com.sonia.etftogo.core.support.money
import com.sonia.etftogo.core.support.plainNumber
import com.sonia.etftogo.core.support.typedNumber
import com.sonia.etftogo.ui.design.LocalSkin
import com.sonia.etftogo.ui.design.SkinBar
import com.sonia.etftogo.ui.design.SkinButton
import com.sonia.etftogo.ui.design.SkinCard
import com.sonia.etftogo.ui.design.SkinDivider
import com.sonia.etftogo.ui.design.SkinFont
import com.sonia.etftogo.ui.design.SkinFormRow
import com.sonia.etftogo.ui.design.SkinImage
import com.sonia.etftogo.ui.design.SkinPage
import com.sonia.etftogo.ui.design.SkinSection
import com.sonia.etftogo.ui.design.ToolPageHeader
import com.sonia.etftogo.ui.design.ToolValueRow
import com.sonia.etftogo.ui.design.palette
import com.sonia.etftogo.ui.design.skinText
import com.sonia.etftogo.ui.lobby.rememberConfirm
import com.sonia.etftogo.ui.shell.LocalAppStore
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.math.roundToLong

/** 領息目標試算 (iPhone `GoalView`, App/ToolsView.swift): the saved goal under the iPhone's @AppStorage keys. */
object GoalLogic {
    const val TARGET_KEY = "goalMonthlyIncome"
    const val YIELD_KEY = "goalAssumedYield"
    const val CAPITAL_KEY = "goalCapital"
    const val DISCLAIMER = "所需本金以固定殖利率估算；配息率不等於報酬率，配息也可能來自本金。這是假設試算，不代表未來報酬。"
    const val BAD_YIELD = "請輸入 0–30% 之間的殖利率。"

    data class Saved(val target: Double, val assumedYield: Double, val capital: Double)

    fun read(settings: KeyValueStore): Saved =
        Saved(settings.getDouble(TARGET_KEY) ?: 10000.0, settings.getDouble(YIELD_KEY) ?: 5.0, settings.getDouble(CAPITAL_KEY) ?: -1.0)

    data class Figures(val monthly: Double, val yearly: Double, val rate: Double, val gap: Double)

    fun figures(s: Saved): Figures {
        val money0 = maxOf(s.capital, 0.0)
        val yearly = money0 * s.assumedYield / 100
        val monthly = yearly / 12
        val rate = if (s.target > 0) monthly / s.target else 0.0
        val need = if (s.assumedYield > 0) s.target * 12 / (s.assumedYield / 100) else 0.0
        return Figures(monthly, yearly, rate, need - money0)
    }

    fun rateText(rate: Double): String = "${decimal(minOf(rate, 9.99) * 100)}%"

    fun gapText(gap: Double, target: Double): String =
        if (gap > 0) "再投入 ${money(gap)} 元，預期每月領息可達 ${money(target)} 元" else "目前資金已可達成每月 ${money(target)} 元的目標"

    /** Paid dividends of the past 12 months (device calendar, as iPhone `Calendar.current`). */
    fun lastYearPaid(dividends: List<Dividend>, now: ZonedDateTime = ZonedDateTime.now(ZoneId.systemDefault())): Double {
        val start = now.minusMonths(12).toInstant()
        val end = now.toInstant()
        return dividends.filter { it.status == DividendStatus.PAID && it.date >= start && it.date <= end }.sumOf { it.amount }
    }

    fun progressText(paid: Double, target: Double): String = if (target > 0) "${decimal(minOf(paid / 12 / target, 9.99) * 100)}%" else "—"

    /**
     * 開始試算 (iPhone `GoalView.apply`): each value kept when it is in range; the yield decides the reply. Returns the
     * new saved values and whether the yield was taken (false: show [BAD_YIELD]).
     */
    fun apply(s: Saved, targetText: String, capitalText: String, yieldText: String): Pair<Saved, Boolean> {
        var next = s
        // Read with the phone region's decimal separator: "4,5" is 4.5 in de-DE.
        typedNumber(targetText)?.takeIf { it >= 0 && it <= 1e9 }?.let { next = next.copy(target = it) }
        typedNumber(capitalText)?.takeIf { it >= 0 && it <= 1e12 }?.let { next = next.copy(capital = it) }
        val y = typedNumber(yieldText)?.takeIf { it > 0 && it <= 30 }
        return (if (y != null) next.copy(assumedYield = y) else next) to (y != null)
    }

    fun write(settings: KeyValueStore, s: Saved) {
        settings.putDouble(TARGET_KEY, s.target); settings.putDouble(YIELD_KEY, s.assumedYield); settings.putDouble(CAPITAL_KEY, s.capital)
    }
}

@Composable
fun GoalScreen() {
    val store = LocalAppStore.current
    val p = LocalSkin.current.palette
    val portfolio by store.data.portfolio.collectAsStateWithLifecycle()
    val confirm = rememberConfirm()
    val message = rememberToolMessage()
    var saved by remember { mutableStateOf(GoalLogic.read(store.data.settings)) }
    var targetText by rememberSaveable { mutableStateOf("") }
    var capitalText by rememberSaveable { mutableStateOf("") }
    var yieldText by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(Unit) {
        if (saved.capital < 0) {
            saved = saved.copy(capital = portfolio.cost.roundToLong().toDouble())
            GoalLogic.write(store.data.settings, saved)
        }
        // Plain numbers in the region's decimal mark: decimal(4.5) is display text, "4,5" in de-DE, which read back as 45.
        targetText = ToolNumbers.wholeText(saved.target); capitalText = ToolNumbers.wholeText(maxOf(saved.capital, 0.0)); yieldText = plainNumber(saved.assumedYield, 2)
    }
    val f = GoalLogic.figures(saved)
    val paid = GoalLogic.lastYearPaid(portfolio.dividends)
    SkinPage(testTag = "goal") {
        ToolPageHeader("GOAL", "領息目標試算", "設定每月領息目標，試算所需資金")
        SkinSection {
            SkinFormRow("每月期望領息") { ToolField("目標", targetText, { targetText = it }, unit = "元", keyboard = KeyboardType.Number) }
            SkinDivider(seed = 1uL)
            SkinFormRow("預計投入資金") { ToolField("資金", capitalText, { capitalText = it }, unit = "元", keyboard = KeyboardType.Number) }
            SkinDivider(seed = 2uL)
            SkinFormRow("預估殖利率") { ToolField("%", yieldText, { yieldText = it }, unit = "%", keyboard = KeyboardType.Decimal) }
        }
        SkinButton("開始試算", onClick = {
            val (next, ok) = GoalLogic.apply(saved, targetText, capitalText, yieldText)
            saved = next
            GoalLogic.write(store.data.settings, next)
            if (ok) confirm(null) else message(GoalLogic.BAD_YIELD)
        }, stretch = true, modifier = Modifier.testTag("goal-run"))
        SkinCard {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("假設試算結果", style = skinText(SkinFont.Title(16f), p.ink), modifier = Modifier.weight(1f))
                    Text("不代表未來報酬", style = skinText(SkinFont.Body(11f), p.sub))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("預期每月領息" to "${money(f.monthly)} 元", "預期每年領息" to "${money(f.yearly)} 元", "達成率" to GoalLogic.rateText(f.rate))
                        .forEach { (title, value) ->
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(title, style = skinText(SkinFont.Body(11f), p.sub))
                                Text(value, style = skinText(SkinFont.Title(15f), p.ink), maxLines = 1)
                            }
                        }
                }
                SkinBar(minOf(maxOf(f.rate, 0.0), 1.0), label = "達成率")
                Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SkinImage(SkinArtName.GOAL, Modifier.size(28.dp))
                    Text(GoalLogic.gapText(f.gap, saved.target), style = skinText(SkinFont.Body(13f), p.ink))
                }
            }
        }
        SkinSection("目前進度", subtitle = "近 12 個月已入帳") {
            ToolValueRow("平均每月已領", money(paid / 12))
            SkinDivider(seed = 7uL)
            ToolValueRow("與目標的比例", GoalLogic.progressText(paid, saved.target))
        }
        Text(GoalLogic.DISCLAIMER, style = skinText(SkinFont.Body(11f), p.sub))
    }
}

