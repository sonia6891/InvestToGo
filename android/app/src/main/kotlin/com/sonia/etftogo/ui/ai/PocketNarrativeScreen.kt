package com.sonia.etftogo.ui.ai

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sonia.etftogo.ai.AIError
import com.sonia.etftogo.ai.AIKind
import com.sonia.etftogo.ai.AINarrative
import com.sonia.etftogo.ai.AINarrativeInput
import com.sonia.etftogo.ai.AIUsageCount
import com.sonia.etftogo.core.analytics.PocketReport
import com.sonia.etftogo.core.analytics.ReportPeriod
import com.sonia.etftogo.core.game.YearMonth
import com.sonia.etftogo.ui.design.LocalSkin
import com.sonia.etftogo.ui.design.SkinButton
import com.sonia.etftogo.ui.design.SkinFont
import com.sonia.etftogo.ui.design.SkinPage
import com.sonia.etftogo.ui.design.ToolPageHeader
import com.sonia.etftogo.ui.design.palette
import com.sonia.etftogo.ui.design.skinText
import com.sonia.etftogo.ui.member.AILock
import com.sonia.etftogo.ui.member.AITools
import com.sonia.etftogo.ui.member.ReportRules
import com.sonia.etftogo.ui.records.RecordToggleRow
import com.sonia.etftogo.ui.shell.LocalAppStore
import kotlinx.coroutines.launch
import java.time.Instant

/**
 * 怪獸戰報 (會員＋AI, iPhone `PocketNarrativeView`): a month's 怪獸月報 card, told back as a short story by 存股獸. Only the
 * card's own figures go (what the person did and received, never what the pocket is worth); the dividend sum only with
 * 包含領息金額 on. The 費用比較 estimate is left out, so the story never sets one fund against another.
 */
@Composable
fun PocketNarrativeScreen(start: YearMonth) {
    SkinPage(testTag = "pocket-narrative") {
        ToolPageHeader("AI×STORY", "怪獸戰報")
        AILock("怪獸戰報", AITools.pitch("narrative"), "narrative") { NarrativeContent(start) }
        AIDisclaimer()
    }
}

@Composable
private fun NarrativeContent(start: YearMonth) {
    val store = LocalAppStore.current
    val portfolio by store.data.portfolio.collectAsStateWithLifecycle()
    val p = LocalSkin.current.palette
    val client = rememberAIClient()
    val scope = rememberCoroutineScope()
    var month by remember { mutableStateOf(start) }
    // Starts as 怪獸月報's 顯示領息金額, so someone who hides the amount there is not asked to send it here.
    var includeDividends by remember { mutableStateOf(ReportRules.showDividends(store.data.settings.getString(ReportRules.showDividendsKey))) }
    // The stories written while the screen is open, by month; gone when it closes.
    val stories = remember { mutableStateMapOf<YearMonth, AINarrative>() }
    var working by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf<AIError?>(null) }
    var usage by remember { mutableStateOf<AIUsageCount?>(null) }
    // Read once, so the months do not move under the reader.
    val now = remember { Instant.now() }

    val card = PocketReport.make(ReportPeriod.Month(month), portfolio, now, showDividends = includeDividends)
    val input = AINarrativeInput.make(card, includeDividends)

    fun run(sent: AINarrativeInput) {
        if (working) return
        working = true
        failure = null
        val shown = month
        scope.launch {
            try {
                val answer = client.narrative(sent)
                stories[shown] = answer.output
                answer.usage?.let { usage = it }
            } catch (e: AIError) {
                failure = e
            } catch (_: Exception) {
                failure = AIError.Failed
            }
            working = false
        }
    }

    // 「‹ 2026 年 10 月 ›」, as 怪獸月報's: back to the first month with a record, forward to the last that ended.
    val earliest = PocketReport.earliestMonth(portfolio, now)
    val canGoBack = earliest?.let { it < month } ?: false
    val canGoForward = month < YearMonth.of(now).previous()

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Chevron("‹", "上一個月", "narrative-previous", canGoBack && !working) { month = month.previous(); failure = null }
            Text(ReportPeriod.Month(month).title(now), style = skinText(SkinFont.Title(17f), p.ink), textAlign = TextAlign.Center,
                modifier = Modifier.weight(1f).testTag("narrative-period"))
            Chevron("›", "下一個月", "narrative-next", canGoForward && !working) { month = month.next(); failure = null }
        }
        stories[month]?.let { story ->
            AIAnswerCard(story.title, Modifier.testTag("narrative-story")) {
                SelectionContainer { Text(story.story, style = skinText(SkinFont.Body(14f), p.ink)) }
            }
        }
        if (working) AIWorking()
        failure?.let { AIErrorCard(it) { run(input) } }
        SkinButton(if (stories[month] == null) "寫這個月的戰報" else "換一個寫法", onClick = { run(input) }, stretch = true, enabled = !working,
            modifier = Modifier.fillMaxWidth().testTag("narrative-run"))
        AISendPreview(input.lines) {
            RecordToggleRow("包含領息金額", includeDividends, { includeDividends = it }, Modifier.padding(top = 4.dp), tag = "narrative-dividends")
        }
        AIUsageLine(usage, AIKind.NARRATIVE, client)
    }
}

@Composable
private fun Chevron(glyph: String, label: String, tag: String, enabled: Boolean, onClick: () -> Unit) {
    val p = LocalSkin.current.palette
    Box(Modifier.size(48.dp).alpha(if (enabled) 1f else 0.3f).clickable(enabled = enabled, role = Role.Button, onClick = onClick)
        .semantics { contentDescription = label }.testTag(tag), contentAlignment = Alignment.Center) {
        Text(glyph, style = skinText(SkinFont.Title(24f), p.accent))
    }
}
