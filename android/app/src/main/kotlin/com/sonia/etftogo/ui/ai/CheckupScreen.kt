package com.sonia.etftogo.ui.ai

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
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
import com.sonia.etftogo.ai.AICheckupFacts
import com.sonia.etftogo.ai.AICheckupResult
import com.sonia.etftogo.ai.AIError
import com.sonia.etftogo.ai.AIKind
import com.sonia.etftogo.ai.AIUsageCount
import com.sonia.etftogo.core.game.CounterKey
import com.sonia.etftogo.core.sources.AnnualFeeCatalog
import com.sonia.etftogo.ui.design.LocalSkin
import com.sonia.etftogo.ui.design.SkinButton
import com.sonia.etftogo.ui.design.SkinFont
import com.sonia.etftogo.ui.design.SkinPage
import com.sonia.etftogo.ui.design.SkinTag
import com.sonia.etftogo.ui.design.ToolPageHeader
import com.sonia.etftogo.ui.design.palette
import com.sonia.etftogo.ui.design.skinText
import com.sonia.etftogo.ui.member.AILock
import com.sonia.etftogo.ui.member.AITools
import com.sonia.etftogo.ui.shell.LocalAppStore
import kotlinx.coroutines.launch
import java.time.Instant

/**
 * 組合體檢 (會員＋AI, iPhone `CheckupView`): the phone works out the pocket's shares, published fees, overlaps and
 * ex-dividend months ([AICheckupFacts]), shows them under 「我只看這幾行喔」, and the model turns them into plain observations
 * by topic. No score, no ranking, no 「該調整成…」. A finished checkup counts toward 體檢完成.
 */
@Composable
fun CheckupScreen() {
    SkinPage(testTag = "checkup") {
        ToolPageHeader("AI×CHECK", "組合體檢")
        AILock("組合體檢", AITools.pitch("checkup"), "checkup") { CheckupContent() }
        AIDisclaimer()
    }
}

@Composable
private fun CheckupContent() {
    val store = LocalAppStore.current
    val portfolio by store.data.portfolio.collectAsStateWithLifecycle()
    val official by store.market.official.collectAsStateWithLifecycle()
    val p = LocalSkin.current.palette
    val client = rememberAIClient()
    val scope = rememberCoroutineScope()
    var result by remember { mutableStateOf<AICheckupResult?>(null) }
    var working by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf<AIError?>(null) }
    var usage by remember { mutableStateOf<AIUsageCount?>(null) }

    // Shares only (no dollar amount), the bundled fee table, the saved holdings lists and the exchanges' notices.
    val now = Instant.now()
    val facts = AICheckupFacts.make(store.aiPocket(portfolio, dividends = false, amounts = false, now = now),
        fee = { AnnualFeeCatalog.bundled?.records?.get(it)?.total },
        components = { portfolio.components?.get(it) },
        distributions = { official.list(it) }, now = now).fitted()

    fun run() {
        if (working) return
        working = true
        failure = null
        val sent = facts
        scope.launch {
            try {
                val answer = client.checkup(sent)
                result = answer.output
                answer.usage?.let { usage = it }
                // 體檢完成 (spec 6.5): a checkup the model answered.
                store.data.updateGame { it.count(CounterKey.CHECKUP) }
            } catch (e: AIError) {
                failure = e
            } catch (_: Exception) {
                failure = AIError.Failed
            }
            working = false
        }
    }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        if (facts.funds.isEmpty()) {
            Text("先記下持有的 ETF，才能體檢。", style = skinText(SkinFont.Body(13f), p.sub))
        } else {
            result?.let { CheckupResultView(it) }
            if (working) AIWorking()
            failure?.let { AIErrorCard(it, retry = ::run) }
            SkinButton(if (result == null) "開始體檢" else "再體檢一次", onClick = ::run, stretch = true, enabled = !working,
                modifier = Modifier.fillMaxWidth().testTag("checkup-run"))
            AISendPreview(facts.lines)
            AIUsageLine(usage, AIKind.CHECKUP, client)
        }
    }
}

/** The summary, then each observation under its topic, in a fixed order. */
@Composable
private fun CheckupResultView(result: AICheckupResult) {
    val p = LocalSkin.current.palette
    Column(Modifier.fillMaxWidth().testTag("checkup-result"), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (result.summary.isNotEmpty()) Text(result.summary, style = skinText(SkinFont.Body(14f), p.ink))
        AICheckupResult.Topic.entries.forEach { topic ->
            result.observations.filter { it.kind == topic }.forEach { observation ->
                AIAnswerCard(observation.title) {
                    SkinTag(topic.title)
                    Text(observation.body, style = skinText(SkinFont.Body(13f), p.ink))
                }
            }
        }
    }
}
