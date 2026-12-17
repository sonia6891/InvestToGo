package com.sonia.etftogo.ui.ai

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sonia.etftogo.ai.AIChatMessage
import com.sonia.etftogo.ai.AIError
import com.sonia.etftogo.ai.AIKind
import com.sonia.etftogo.ai.AIPocketContext
import com.sonia.etftogo.ai.AIText
import com.sonia.etftogo.ai.AIUsageCount
import com.sonia.etftogo.ai.AskPocket
import com.sonia.etftogo.AppStore
import com.sonia.etftogo.core.models.Holding
import com.sonia.etftogo.core.models.Portfolio
import com.sonia.etftogo.ui.design.LocalSkin
import com.sonia.etftogo.ui.design.SkinButton
import com.sonia.etftogo.ui.design.SkinCard
import com.sonia.etftogo.ui.design.SkinChip
import com.sonia.etftogo.ui.design.SkinFont
import com.sonia.etftogo.ui.design.SkinPage
import com.sonia.etftogo.ui.design.ToolPageHeader
import com.sonia.etftogo.ui.design.palette
import com.sonia.etftogo.ui.design.skinText
import com.sonia.etftogo.ui.detail.marketValue
import com.sonia.etftogo.ui.member.AILock
import com.sonia.etftogo.ui.member.AITools
import com.sonia.etftogo.ui.pocket.Allocation
import com.sonia.etftogo.ui.records.RecordToggleRow
import com.sonia.etftogo.ui.shell.LocalAppStore
import kotlinx.coroutines.launch
import java.time.Instant

/**
 * 問怪獸 (會員＋AI, iPhone `AskPocketView`): a chat about the person's own pocket. Before anything is sent, 「我只看這幾行喔」
 * lists every line the request carries; amounts can be left out. The conversation lives only on this screen and is gone
 * when it closes.
 */
@Composable
fun AskPocketScreen() {
    SkinPage(testTag = "ask-pocket") {
        ToolPageHeader("AI×ASK", "問怪獸")
        AILock("問怪獸", AITools.pitch("ask"), "ask") { AskPocketChat() }
        AIDisclaimer()
    }
}

/** The pocket as 問怪獸 and 組合體檢 send it: ETFs only, each lot's fund from the list, its 市值 as brokers show it. */
internal fun AppStore.aiPocket(portfolio: Portfolio, dividends: Boolean, amounts: Boolean, now: Instant = Instant.now()): AIPocketContext {
    val funds = market.funds.ifEmpty { data.funds }
    return AIPocketContext.make(
        holdings = portfolio.holdings.filter { market.isETF(it.symbol) },
        dividends = if (dividends) portfolio.dividends else emptyList(),
        fund = { h: Holding -> Allocation.fund(h, funds) },
        value = { h: Holding -> marketValue(h) },
        amounts = amounts, now = now,
    ).fitted()
}

@Composable
private fun AskPocketChat() {
    val store = LocalAppStore.current
    val portfolio by store.data.portfolio.collectAsStateWithLifecycle()
    val p = LocalSkin.current.palette
    val client = rememberAIClient()
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    val messages = remember { mutableStateListOf<AIChatMessage>() }
    var draft by remember { mutableStateOf("") }
    // 包含金額: on, the cost, value and dividend sums go too; off, only codes, shares and shares of the whole.
    var amounts by remember { mutableStateOf(true) }
    var working by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf<AIError?>(null) }
    var usage by remember { mutableStateOf<AIUsageCount?>(null) }

    val pocket = store.aiPocket(portfolio, dividends = true, amounts = amounts)

    // Sends the conversation as it stands (its last turn the person's); also 「再試一次」 after a failure.
    fun ask() {
        if (working || messages.lastOrNull()?.role != AIChatMessage.Role.USER) return
        working = true
        failure = null
        val history = AskPocket.history(messages.toList())
        val context = pocket
        scope.launch {
            try {
                val answer = client.ask(history, context)
                messages.add(AIChatMessage(AIChatMessage.Role.ASSISTANT, answer.output.reply))
                answer.usage?.let { usage = it }
            } catch (e: AIError) {
                failure = e
                // A question the AI would not answer, or one too long, goes back into the field to reword (iPhone
                // `AskPocketView`): left in the conversation, it would be sent again with every later question.
                if ((e == AIError.Refused || e == AIError.TooLarge) && messages.lastOrNull()?.role == AIChatMessage.Role.USER) {
                    val taken = messages.removeAt(messages.lastIndex)
                    if (draft.isEmpty()) draft = taken.content
                }
            } catch (_: Exception) {
                failure = AIError.Failed
            }
            working = false
        }
    }

    fun send() {
        val question = AIText.prefix(draft.trim(), AskPocket.QUESTION_LIMIT).trim()
        if (question.isEmpty() || working) return
        messages.add(AIChatMessage(AIChatMessage.Role.USER, question))
        draft = ""
        focus.clearFocus()
        ask()
    }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        if (portfolio.holdings.isEmpty()) {
            Text("還沒有持股紀錄，可以先問觀念。", style = skinText(SkinFont.Body(13f), p.sub))
        }
        messages.forEach { ChatBubble(it) }
        if (working) AIWorking()
        failure?.let { AIErrorCard(it, retry = ::ask) }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            AIField(draft, { draft = it }, "問問你的怪獸…", "ask-field", singleLine = false, onSend = ::send)
            SkinButton("送出", onClick = ::send, stretch = true, enabled = !working && draft.isNotBlank(),
                modifier = Modifier.fillMaxWidth().testTag("ask-send"))
        }
        if (messages.isEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("可以這樣問", style = skinText(SkinFont.Body(12f), p.sub))
                AskPocket.suggestions.forEach { q -> SkinChip(q, selected = false, onClick = { draft = q }) }
            }
        }
        AISendPreview(pocket.lines) {
            RecordToggleRow("包含金額", amounts, { amounts = it }, Modifier.padding(top = 4.dp), tag = "ask-amounts")
        }
        AIUsageLine(usage, AIKind.ASK, client)
    }
}

/** One turn: the person's in the page colour with the skin's rim, the answer on the skin's card (iPhone `ChatBubble`). */
@Composable
private fun ChatBubble(message: AIChatMessage) {
    val p = LocalSkin.current.palette
    if (message.role == AIChatMessage.Role.USER) {
        Row(Modifier.fillMaxWidth().testTag("ask-question"), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.Top) {
            Spacer(Modifier.width(48.dp))
            Box(Modifier.widthIn(max = 600.dp).background(p.page, RoundedCornerShape(14.dp)).border(1.dp, p.line, RoundedCornerShape(14.dp))
                .padding(horizontal = 14.dp, vertical = 10.dp)) {
                Text(message.content, style = skinText(SkinFont.Body(14f), p.ink))
            }
        }
    } else {
        SkinCard(Modifier.testTag("ask-answer")) {
            SelectionContainer { Text(message.content, style = skinText(SkinFont.Body(14f), p.ink)) }
        }
    }
}
