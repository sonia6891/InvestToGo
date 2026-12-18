package com.sonia.etftogo.ui.ai

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sonia.etftogo.AppStore
import com.sonia.etftogo.ai.AIClient
import com.sonia.etftogo.ai.AIDemoTransport
import com.sonia.etftogo.ai.AIError
import com.sonia.etftogo.ai.AIKind
import com.sonia.etftogo.ai.AIProof
import com.sonia.etftogo.ai.AIUsageCount
import com.sonia.etftogo.nav.AppRoute
import com.sonia.etftogo.nav.LocalNavigator
import com.sonia.etftogo.net.HttpClient
import com.sonia.etftogo.ui.design.LocalSkin
import com.sonia.etftogo.ui.design.SkinButton
import com.sonia.etftogo.ui.design.SkinCard
import com.sonia.etftogo.ui.design.SkinFont
import com.sonia.etftogo.ui.design.SkinSection
import com.sonia.etftogo.ui.design.palette
import com.sonia.etftogo.ui.design.skinText
import com.sonia.etftogo.ui.shell.LocalAppStore

/** iPhone `AICopy`: words every AI screen shares, written by the app, never by the model. */
object AICopy {
    /** Under every answer. */
    const val disclaimer = "我說的僅供參考，不是投資建議喔"
    /** What happens to what is sent, in short; who it goes to is on 隱私與安全 (SettingsScreens, the privacy policy's AI section). */
    const val privacy = "問完我就忘光光，也不會拿去訓練 AI。"
}

/**
 * The client every AI screen uses: the real `etftogo-ai` with the account's token and the 會員＋AI purchase, or under
 * `--ui-testing --demo-ai` the canned answers of [AIDemoTransport] (no network, nothing billed).
 */
fun AppStore.aiClient(): AIClient =
    if (args.demoAI) AIClient({ "demo" }, { AIProof.Developer }, AIDemoTransport)
    else AIClient({ account.accessToken() }, {
        // 會員＋AI kept from an earlier launch while Play has not answered yet (offline): no purchase token to send, so
        // it can be tried again once Play answers, rather than reading as no 會員＋AI at all.
        AIProof.of(entitlement.value, developer.value)
            ?: if (entitlement.value.owned.any { it in com.sonia.etftogo.billing.MembershipProducts.ai }) throw com.sonia.etftogo.ai.AIError.Offline
            // 前 7 天的 AI 試用: nothing to prove, the server counts the 10.
            else if (membership.access.value.aiTrial) AIProof.Trial else null
    },
        // A long prospectus can take the model a while: more room than cloud sync's timeouts (iPhone: 90 seconds).
        HttpClient(readTimeoutMs = 90_000))

@Composable
fun rememberAIClient(): AIClient {
    val store = LocalAppStore.current
    return remember(store) { store.aiClient() }
}

/** 「我說的僅供參考，不是投資建議喔」 under every AI screen (iPhone `AIDisclaimer`). */
@Composable
fun AIDisclaimer() {
    val p = LocalSkin.current.palette
    Text(AICopy.disclaimer, style = skinText(SkinFont.Mono(11f), p.sub), textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth().testTag("ai-disclaimer"))
}

/**
 * 「我只看這幾行喔」: every line the request will carry, shown before the person sends it, with what happens to it (iPhone
 * `AISendPreview`). [controls] sit under the lines (a switch that leaves amounts out, say).
 */
@Composable
fun AISendPreview(lines: List<String>, controls: @Composable ColumnScope.() -> Unit = {}) {
    val p = LocalSkin.current.palette
    SkinSection("我只看這幾行喔", subtitle = "你按送出，我才會看到", footer = AICopy.privacy, modifier = Modifier.testTag("ai-send-preview")) {
        Column(Modifier.padding(vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            lines.forEach { Text("・$it", style = skinText(SkinFont.Body(12f), p.ink)) }
            controls()
        }
    }
}

/** While the model writes (iPhone `AIWorking`). */
@Composable
fun AIWorking() {
    val p = LocalSkin.current.palette
    Row(Modifier.fillMaxWidth().testTag("ai-working"), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        CircularProgressIndicator(Modifier.size(18.dp), color = p.accent, strokeWidth = 2.dp)
        Text("讓我想一想…", style = skinText(SkinFont.Body(13f), p.sub))
    }
}

/** What went wrong, and the one thing to do about it: the plan, the account, or 「再試一次」 (iPhone `AIErrorCard`). */
@Composable
fun AIErrorCard(error: AIError, retry: () -> Unit) {
    val p = LocalSkin.current.palette
    val nav = LocalNavigator.current
    val access by LocalAppStore.current.membership.access.collectAsStateWithLifecycle()
    SkinCard(Modifier.testTag("ai-error")) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(error.message ?: "", style = skinText(SkinFont.Body(13f), p.ink))
            when {
                error == AIError.NotMember || error == AIError.TrialOver -> if (access.aiOnSale) SkinButton("看看會員＋AI", onClick = { nav.push(AppRoute.MemberAI) })
                error == AIError.NotSignedIn -> SkinButton("前往帳號", onClick = { nav.push(AppRoute.Account) })
                error.retries -> SkinButton("再試一次", onClick = retry, primary = false, modifier = Modifier.testTag("ai-retry"))
            }
        }
    }
}

/**
 * 「這個月還剩 3 次」: from the count an answer came back with, or, before any answer, this month's count of [kind] asked for
 * once when the screen opens (nothing when signed out or the service can not be reached). Only when few are left
 * ([AIUsageCopy]). iPhone `AIUsageLine`.
 */
@Composable
fun AIUsageLine(usage: AIUsageCount?, kind: AIKind, client: AIClient) {
    val p = LocalSkin.current.palette
    var opened by remember { mutableStateOf<AIUsageCount?>(null) }
    LaunchedEffect(kind) {
        if (usage == null && opened == null) opened = runCatching { client.usage(kind) }.getOrNull()
    }
    // Only when few are left (the owner, 2026-12-18: no monthly counts said for their own sake).
    (usage ?: opened)?.let { shown -> AIUsageCopy.line(shown.used, shown.cap, shown.trial) }?.let { line ->
        Text(line, style = skinText(SkinFont.Mono(11f), p.sub), modifier = Modifier.testTag("ai-usage"))
    }
}

/** The usage line's words: nothing while plenty is left, then how many are left this month (iPhone `AIUsageCopy`). */
object AIUsageCopy {
    fun line(used: Int, cap: Int, trial: Boolean = false): String? {
        val left = maxOf(cap - used, 0)
        // The 7 days' 10 answers are always said: they are few, and they are the reason to try.
        if (trial) return if (left == 0) "免費試用用完了" else "免費試用還剩 $left 次"
        if (cap <= 0 || left > maxOf(3, cap / 10)) return null
        return if (left == 0) "這個月用完了" else "這個月還剩 $left 次"
    }
}

/** One answer block: a title, then the body in the card (iPhone `AIAnswerCard`). */
@Composable
fun AIAnswerCard(title: String, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val p = LocalSkin.current.palette
    SkinCard(modifier) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = skinText(SkinFont.Title(17f), p.ink))
            content()
        }
    }
}

/** A whole-width text field in the worn 外觀主題 (iPhone `SkinField` stretched). */
@Composable
fun AIField(
    text: String,
    onChange: (String) -> Unit,
    placeholder: String,
    tag: String,
    modifier: Modifier = Modifier,
    singleLine: Boolean = true,
    keyboard: KeyboardType = KeyboardType.Text,
    characters: Boolean = false,
    unit: String? = null,
    onSend: (() -> Unit)? = null,
) {
    val p = LocalSkin.current.palette
    OutlinedTextField(
        text, onChange, modifier.fillMaxWidth().testTag(tag),
        placeholder = { Text(placeholder, style = skinText(SkinFont.Body(14f), p.dim)) },
        suffix = unit?.let { { Text(it, style = skinText(SkinFont.Body(14f), p.sub)) } },
        singleLine = singleLine,
        textStyle = skinText(SkinFont.Body(15f), p.ink),
        keyboardOptions = KeyboardOptions(
            capitalization = if (characters) KeyboardCapitalization.Characters else KeyboardCapitalization.None,
            autoCorrectEnabled = !characters, keyboardType = keyboard,
            imeAction = if (onSend != null) ImeAction.Send else ImeAction.Default),
        keyboardActions = KeyboardActions(onSend = { onSend?.invoke() }),
        colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = p.accent, unfocusedBorderColor = p.line, cursorColor = p.accent),
    )
}
