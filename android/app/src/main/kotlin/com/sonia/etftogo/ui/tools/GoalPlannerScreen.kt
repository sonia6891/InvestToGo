package com.sonia.etftogo.ui.tools

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.sonia.etftogo.core.models.GoalPlanner
import com.sonia.etftogo.core.models.MemberFeature
import com.sonia.etftogo.core.support.KeyValueStore
import com.sonia.etftogo.core.support.decimal
import com.sonia.etftogo.core.support.money
import com.sonia.etftogo.core.support.typedInt
import com.sonia.etftogo.core.support.typedNumber
import com.sonia.etftogo.ui.design.LocalSkin
import com.sonia.etftogo.ui.design.SkinCard
import com.sonia.etftogo.ui.design.SkinDivider
import com.sonia.etftogo.ui.design.SkinFont
import com.sonia.etftogo.ui.design.SkinFormRow
import com.sonia.etftogo.ui.design.SkinPage
import com.sonia.etftogo.ui.design.SkinSection
import com.sonia.etftogo.ui.design.ToolPageHeader
import com.sonia.etftogo.ui.design.palette
import com.sonia.etftogo.ui.design.skinText
import com.sonia.etftogo.ui.member.MemberLock
import com.sonia.etftogo.ui.shell.LocalAppStore
import kotlin.math.abs

/**
 * The 存錢目標反推 form (iPhone `GoalPlannerSettings`), kept as typed between visits under the iPhone's keys, which
 * cloud sync carries as strings (core `SyncSettings`).
 */
object GoalPlannerSettings {
    const val TARGET_KEY = "goalPlanner.target"
    const val YEARS_KEY = "goalPlanner.years"
    const val CURRENT_KEY = "goalPlanner.current"
    const val RETURN_KEY = "goalPlanner.return"
    val keys = listOf(TARGET_KEY, YEARS_KEY, CURRENT_KEY, RETURN_KEY)
    val defaults = mapOf(TARGET_KEY to "3000000", YEARS_KEY to "10", CURRENT_KEY to "0", RETURN_KEY to "6")

    fun read(settings: KeyValueStore, key: String): String = settings.getString(key) ?: defaults.getValue(key)
}

object GoalPlannerLogic {
    const val INVALID = "請輸入目標金額、1–60 年、目前已有金額與 −30 到 30 之間的年報酬。"
    const val DISCLAIMER = "情境試算，不是預測或保證。"
    /** The locked preview's fixed sample (iPhone `GoalPlannerView.preview`). */
    val PREVIEW = listOf(Triple("樂觀", "9", "15,813"), Triple("基準", "6", "18,465"), Triple("保守", "-1", "26,266"))

    /** The three scenarios for what is typed, or null while something is out of range. */
    fun scenarios(target: String, years: String, current: String, annual: String): List<GoalPlanner.Scenario>? {
        // Read with the phone region's decimal separator: "4,5" is 4.5 in de-DE.
        fun number(text: String) = typedNumber(text)
        val t = number(target) ?: return null
        val y = typedInt(years) ?: return null
        val c = number(current) ?: 0.0
        val a = number(annual) ?: return null
        if (!(t > 0 && y in 1..60 && c >= 0 && abs(a) <= 30)) return null
        return GoalPlanner.scenarios(t, y, c, a)
    }

    fun rowText(rate: String, monthly: String): Pair<String, String> = "年報酬 $rate%" to "$monthly 元／月"
}

/** 存錢目標反推 (iPhone `GoalPlannerView`, 怪獸會員): from a target amount back to the monthly amount, in three scenarios. */
@Composable
fun GoalPlannerScreen() {
    val store = LocalAppStore.current
    val p = LocalSkin.current.palette
    val settings = store.data.settings
    SkinPage(testTag = "goal-planner") {
        ToolPageHeader("TARGET", "存錢目標反推", "設定目標，算出每月要投多少")
        MemberLock(MemberFeature.GOAL_PLANNER, preview = { Preview() }) {
            var target by remember { mutableStateOf(GoalPlannerSettings.read(settings, GoalPlannerSettings.TARGET_KEY)) }
            var years by remember { mutableStateOf(GoalPlannerSettings.read(settings, GoalPlannerSettings.YEARS_KEY)) }
            var current by remember { mutableStateOf(GoalPlannerSettings.read(settings, GoalPlannerSettings.CURRENT_KEY)) }
            var annual by remember { mutableStateOf(GoalPlannerSettings.read(settings, GoalPlannerSettings.RETURN_KEY)) }
            SkinSection("你的目標") {
                SkinFormRow("目標金額") { ToolField("目標", target, { target = it; settings.putString(GoalPlannerSettings.TARGET_KEY, it) }, FieldWidth,
                    unit = "元", keyboard = KeyboardType.Decimal) }
                SkinDivider(seed = 1uL)
                SkinFormRow("年數") { ToolField("年", years, { years = it; settings.putString(GoalPlannerSettings.YEARS_KEY, it) }, FieldWidth,
                    unit = "年", keyboard = KeyboardType.Decimal) }
                SkinDivider(seed = 2uL)
                SkinFormRow("目前已有") { ToolField("已有", current, { current = it; settings.putString(GoalPlannerSettings.CURRENT_KEY, it) }, FieldWidth,
                    unit = "元", keyboard = KeyboardType.Decimal) }
                SkinDivider(seed = 3uL)
                // A loss-making assumption needs the minus sign, which the number pad lacks.
                SkinFormRow("假設年報酬") { ToolField("%", annual, { annual = it; settings.putString(GoalPlannerSettings.RETURN_KEY, it) }, FieldWidth,
                    unit = "%", keyboard = KeyboardType.Text) }
            }
            val rows = GoalPlannerLogic.scenarios(target, years, current, annual)
            if (rows != null) {
                SkinCard {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("每月需投入", style = skinText(SkinFont.Body(12f), p.sub))
                        rows.getOrNull(1)?.let { base ->
                            Text("${money(base.monthly)} 元", style = skinText(SkinFont.Big(32f), p.ink), maxLines = 1, modifier = Modifier.testTag("goal-planner-monthly"))
                            Text("基準情境，年報酬 ${decimal(base.annualReturn)}%", style = skinText(SkinFont.Body(12f), p.sub))
                        }
                        rows.forEachIndexed { i, row ->
                            SkinDivider(Modifier.padding(top = 6.dp), seed = (i + 4).toULong())
                            ScenarioRow(row.scenario.rawValue, decimal(row.annualReturn), money(row.monthly))
                        }
                    }
                }
            } else {
                SkinCard { Text(GoalPlannerLogic.INVALID, style = skinText(SkinFont.Body(14f), p.sub)) }
            }
        }
        Text(GoalPlannerLogic.DISCLAIMER, style = skinText(SkinFont.Body(11f), p.sub))
    }
}

@Composable
private fun ScenarioRow(name: String, rate: String, monthly: String) {
    val p = LocalSkin.current.palette
    val (rateText, monthlyText) = GoalPlannerLogic.rowText(rate, monthly)
    Row(Modifier.defaultMinSize(minHeight = 32.dp).semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(name, style = skinText(SkinFont.Title(14f), p.ink))
        Text(rateText, style = skinText(SkinFont.Body(12f), p.sub), modifier = Modifier.weight(1f))
        Text(monthlyText, style = skinText(SkinFont.Mono(13f), p.ink))
    }
}

@Composable
private fun Preview() {
    val p = LocalSkin.current.palette
    SkinCard {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("每月需投入", style = skinText(SkinFont.Body(12f), p.sub))
            Text("18,465 元", style = skinText(SkinFont.Big(32f), p.ink))
            GoalPlannerLogic.PREVIEW.forEach { (name, rate, monthly) -> Row(Modifier.padding(top = 6.dp)) { ScenarioRow(name, rate, monthly) } }
        }
    }
}
