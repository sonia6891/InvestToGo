package com.sonia.etftogo.ui.ai

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sonia.etftogo.ai.AIDividendExplanation
import com.sonia.etftogo.ai.AIDividendInput
import com.sonia.etftogo.ai.AIError
import com.sonia.etftogo.ai.AIKind
import com.sonia.etftogo.ai.AIUsageCount
import com.sonia.etftogo.ui.design.LocalSkin
import com.sonia.etftogo.ui.design.SkinButton
import com.sonia.etftogo.ui.design.SkinDivider
import com.sonia.etftogo.ui.design.SkinFont
import com.sonia.etftogo.ui.design.SkinPage
import com.sonia.etftogo.ui.design.SkinSection
import com.sonia.etftogo.ui.design.ToolPageHeader
import com.sonia.etftogo.ui.design.palette
import com.sonia.etftogo.ui.design.skinText
import com.sonia.etftogo.ui.member.AILock
import com.sonia.etftogo.ui.member.AITools
import com.sonia.etftogo.ui.shell.LocalAppStore
import kotlinx.coroutines.launch

/**
 * 配息公告白話解讀 (會員＋AI, iPhone `DividendExplainView`), opened from 「白話解讀」 on a fund's 配息 page: the exchanges'
 * notices for that fund go to the model, which explains them in plain words. Nothing of the person's own pocket is sent.
 */
@Composable
fun DividendExplainScreen(code: String) {
    SkinPage(testTag = "dividend-explain") {
        ToolPageHeader("AI×DIV", "配息白話解讀")
        AILock("配息公告白話解讀", AITools.pitch("explainDividend"), "explainDividend") { DividendExplainContent(code) }
        AIDisclaimer()
    }
}

@Composable
private fun DividendExplainContent(code: String) {
    val store = LocalAppStore.current
    val official by store.market.official.collectAsStateWithLifecycle()
    val p = LocalSkin.current.palette
    val client = rememberAIClient()
    val scope = rememberCoroutineScope()
    var result by remember { mutableStateOf<AIDividendExplanation?>(null) }
    var working by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf<AIError?>(null) }
    var usage by remember { mutableStateOf<AIUsageCount?>(null) }

    val input = AIDividendInput.make(code, store.market.dexFund(code).name, official.frequency(code), official.list(code))

    fun run(sent: AIDividendInput) {
        if (working) return
        working = true
        failure = null
        scope.launch {
            try {
                val answer = client.explainDividend(sent)
                result = answer.output
                answer.usage?.let { usage = it }
            } catch (e: AIError) {
                failure = e
            } catch (_: Exception) {
                failure = AIError.Failed
            }
            working = false
        }
    }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        if (input == null) {
            Text("這檔還沒有配息公告。", style = skinText(SkinFont.Body(13f), p.sub))
        } else {
            result?.let { ExplanationView(it) }
            if (working) AIWorking()
            failure?.let { AIErrorCard(it) { run(input) } }
            if (result == null) {
                SkinButton("解讀這份公告", onClick = { run(input) }, stretch = true, enabled = !working,
                    modifier = Modifier.fillMaxWidth().testTag("explain-run"))
            }
            AISendPreview(input.lines)
            AIUsageLine(usage, AIKind.EXPLAIN_DIVIDEND, client)
        }
    }
}

@Composable
private fun ExplanationView(result: AIDividendExplanation) {
    val p = LocalSkin.current.palette
    Column(Modifier.fillMaxWidth().testTag("explain-result"), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        AIAnswerCard(result.headline) {
            result.points.forEach { Text("・$it", style = skinText(SkinFont.Body(13f), p.ink)) }
        }
        if (result.terms.isNotEmpty()) {
            SkinSection("用語說明") {
                result.terms.forEachIndexed { index, term ->
                    if (index > 0) SkinDivider(seed = index.toULong())
                    Column(Modifier.padding(vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(term.term, style = skinText(SkinFont.Title(15f), p.ink))
                        Text(term.meaning, style = skinText(SkinFont.Body(12f), p.sub))
                    }
                }
            }
        }
    }
}
