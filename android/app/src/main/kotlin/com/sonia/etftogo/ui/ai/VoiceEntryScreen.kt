package com.sonia.etftogo.ui.ai

import com.sonia.etftogo.lock.launchExpecting
import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sonia.etftogo.ai.AIError
import com.sonia.etftogo.ai.AIKind
import com.sonia.etftogo.ai.AIUsageCount
import com.sonia.etftogo.ai.VoiceDraft
import com.sonia.etftogo.ai.VoiceEntry
import com.sonia.etftogo.core.game.QuickDCA
import com.sonia.etftogo.core.support.money
import com.sonia.etftogo.data.logQuickDCA
import com.sonia.etftogo.data.quickDCAKnows
import com.sonia.etftogo.data.saveDividend
import com.sonia.etftogo.nav.AppRoute
import com.sonia.etftogo.nav.LocalNavigator
import com.sonia.etftogo.ui.design.FixedColors
import com.sonia.etftogo.ui.design.LocalSkin
import com.sonia.etftogo.ui.design.SkinButton
import com.sonia.etftogo.ui.design.SkinCard
import com.sonia.etftogo.ui.design.SkinChip
import com.sonia.etftogo.ui.design.SkinDivider
import com.sonia.etftogo.ui.design.SkinFont
import com.sonia.etftogo.ui.design.SkinFormRow
import com.sonia.etftogo.ui.design.SkinPage
import com.sonia.etftogo.ui.design.SkinSection
import com.sonia.etftogo.ui.design.ToolPageHeader
import com.sonia.etftogo.ui.design.palette
import com.sonia.etftogo.ui.design.skinText
import com.sonia.etftogo.ui.lobby.SheetBar
import com.sonia.etftogo.ui.lobby.rememberConfirm
import com.sonia.etftogo.ui.member.AILock
import com.sonia.etftogo.ui.member.AILockCopy
import com.sonia.etftogo.ui.records.RecordDateRow
import com.sonia.etftogo.ui.records.RecordField
import com.sonia.etftogo.ui.shell.LocalAppStore
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId

/** 語音記帳's line under its title and on its lock card (iPhone `AIDocTool.voice.pitch`). */
private const val PITCH = "用說的記一筆買進或配息，你確認後才記下"

/**
 * 語音記帳 (會員＋AI, iPhone `VoiceEntryView`): the person says (or types) one buy or one dividend; the words, today's date
 * and the held funds' codes and names go to the model, which fills a draft. Every field of the draft can be changed, and
 * nothing is saved before 「記好了」. The audio is never kept or sent to our server.
 */
@Composable
fun VoiceEntryScreen() {
    SkinPage(testTag = "voice-entry") {
        ToolPageHeader("AI×VOICE", "語音記帳", PITCH)
        AILock("語音記帳", PITCH, "voice", AILockCopy.documents) { VoiceEntryContent() }
        AIDisclaimer()
    }
}

/**
 * 「用說的」 from 記一筆定投 (iPhone `VoiceEntrySheet`): the same tool in the 記一筆定投 sheet, titled 「用說的記一筆」, with
 * 「關閉」 back to the form. A save calls [onSaved] (the sheet closes, as after its own 「記好了」). A screen it opens (the
 * plan, 新增交易紀錄) closes the sheet first and opens on top ([com.sonia.etftogo.nav.AppNavigator.closingSheet]).
 */
@Composable
fun VoiceEntrySheet(onClose: () -> Unit, onSaved: () -> Unit, closeSheet: () -> Unit) {
    val nav = LocalNavigator.current
    val inSheet = remember(nav) { nav.closingSheet(closeSheet) }
    CompositionLocalProvider(LocalNavigator provides inSheet) {
        Column(Modifier.testTag("voice-sheet").imePadding()) {
            SheetBar("用說的記一筆", action = "關閉", actionTag = "voice-close", onAction = onClose)
            Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)) {
                AILock("語音記帳", PITCH, "voice", AILockCopy.documents) { VoiceEntryContent(onSaved) }
                AIDisclaimer()
            }
        }
    }
}

@Composable
private fun VoiceEntryContent(onSaved: () -> Unit = {}) {
    val store = LocalAppStore.current
    val context = LocalContext.current
    val portfolio by store.data.portfolio.collectAsStateWithLifecycle()
    val p = LocalSkin.current.palette
    val client = rememberAIClient()
    val scope = rememberCoroutineScope()
    val confirm = rememberConfirm()
    val ears = remember { VoiceRecognizer(context) }
    val listening by ears.state.collectAsStateWithLifecycle()
    var transcript by remember { mutableStateOf("") }
    var draft by remember { mutableStateOf<VoiceDraft?>(null) }
    var broker by remember { mutableStateOf("") }
    var working by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf<AIError?>(null) }
    var usage by remember { mutableStateOf<AIUsageCount?>(null) }
    var saving by remember { mutableStateOf(false) }
    var saveError by remember { mutableStateOf<String?>(null) }
    var saved by remember { mutableStateOf<String?>(null) }

    // Leaving the screen stops listening at once (iPhone `onDisappear { ears.cancel() }`).
    DisposableEffect(ears) {
        ears.onHeard = { transcript = it }
        onDispose { ears.cancel() }
    }

    val held = portfolio.holdings.map { it.symbol to it.name }
    val input = VoiceEntry.input(transcript, held, Instant.now())

    fun makeDraft() {
        val request = VoiceEntry.input(transcript, held, Instant.now())
        if (working || request.transcript.isEmpty()) return
        ears.stop()
        working = true
        failure = null; saved = null; saveError = null
        scope.launch {
            try {
                val answer = client.voiceEntry(request)
                answer.usage?.let { usage = it }
                val made = VoiceDraft.make(answer.output, Instant.now())
                draft = made
                broker = QuickDCA.broker(made.code, store.data.portfolio.value) ?: ""
            } catch (e: AIError) {
                failure = e
            } catch (_: Exception) {
                failure = AIError.Failed
            }
            working = false
        }
    }

    // 「記好了」: through the same store calls as 記一筆 and the 配息 form, after the person has checked every field.
    fun save() {
        val current = draft ?: return
        val kind = current.kind ?: return
        if (saving || current.problem({ store.data.quickDCAKnows(it) }, Instant.now()) != null) return
        saving = true
        saveError = null
        val error = when (kind) {
            VoiceDraft.Kind.BUY -> store.data.logQuickDCA(current.quickDCA(broker)).also { if (it == null) confirm(null) }
            VoiceDraft.Kind.DIVIDEND -> {
                val item = current.dividend(Instant.now())
                if (item == null) { saving = false; return }
                val rewarded = store.data.pendingReward.value
                store.data.saveDividend(item, rewardNew = true).also {
                    // A rewarded log confirms through the root toast's coin drop; anything else confirms here.
                    if (it == null && store.data.pendingReward.value == rewarded) confirm(null)
                }
            }
        }
        saving = false
        if (error != null) {
            saveError = "沒有記到：$error"
        } else {
            draft = null
            transcript = ""
            saved = if (kind == VoiceDraft.Kind.BUY) "記好了！這筆買進已在交易紀錄。" else "記好了！這筆配息已在配息紀錄。"
            onSaved()
        }
    }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        VoiceMicCard(ears, listening, VoiceEntry.hints(held))
        SkinSection("你說的內容", footer = "可以直接修改，也可以不用語音、直接打字。") {
            AIField(transcript, { transcript = it }, "例如 昨天買 0050 一張，成交金額 15 萬", "voice-transcript",
                Modifier.padding(vertical = 6.dp), singleLine = false)
        }
        saved?.let { Text(it, style = skinText(SkinFont.Body(13f), p.accent), modifier = Modifier.testTag("voice-saved")) }
        draft?.let { current ->
            VoiceDraftForm(current, { draft = it; saveError = null }, broker, { broker = it }, saving, saveError, ::save)
        }
        if (working) AIWorking()
        failure?.let { AIErrorCard(it, retry = ::makeDraft) }
        SkinButton(if (draft == null) "整理成一筆" else "重新整理一次", onClick = ::makeDraft, primary = draft == null, stretch = true,
            // Not while listening, nor while the last words are still on their way (「說完了」 was just pressed).
            enabled = !working && input.transcript.isNotEmpty() && listening != VoiceRecognizer.State.Listening &&
                listening != VoiceRecognizer.State.Finishing,
            modifier = Modifier.fillMaxWidth().testTag("voice-make"))
        AISendPreview(VoiceEntry.lines(input))
        AIUsageLine(usage, AIKind.VOICE_ENTRY, client)
    }
}

/** The microphone button and what it is doing, or why speech can't be used (typing still works). */
@Composable
private fun VoiceMicCard(ears: VoiceRecognizer, state: VoiceRecognizer.State, hints: List<String>) {
    val context = LocalContext.current
    val p = LocalSkin.current.palette
    // Asked only when the person first taps to speak, never on opening the screen.
    val askMicrophoneLock = com.sonia.etftogo.ui.shell.LocalAppStore.current.lock
    val askMicrophone = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) ears.start(hints) else ears.denied()
    }
    val listening = state == VoiceRecognizer.State.Listening
    SkinCard {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            val finishing = state == VoiceRecognizer.State.Finishing
            Text(if (listening) "正在收音，說完按「說完了」（最多 30 秒）" else if (finishing) "正在整理最後幾個字…" else "例如「昨天買 0050 一張，成交金額 15 萬」或「今天 00878 配息入帳 1,200 元」",
                style = skinText(SkinFont.Body(13f), p.ink))
            SkinButton(if (listening) "說完了" else "按一下開始說", stretch = true, enabled = !finishing, modifier = Modifier.fillMaxWidth().testTag("voice-mic"), onClick = {
                when {
                    listening -> ears.stop()
                    ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED -> ears.start(hints)
                    else -> askMicrophone.launchExpecting(askMicrophoneLock, Manifest.permission.RECORD_AUDIO)
                }
            })
            (state as? VoiceRecognizer.State.Blocked)?.let { blocked ->
                Text(blocked.reason, style = skinText(SkinFont.Body(12f), FixedColors.red), modifier = Modifier.testTag("voice-blocked"))
                // iPhone 「前往設定」 opens the app's own settings page; Android's counterpart is its 應用程式資訊.
                SkinButton("前往設定", primary = false, onClick = {
                    runCatching {
                        context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    }
                })
            }
        }
    }
}

/** The draft as a form in the skin: what kind of record, the code, the figures, the date, then 「記好了」. */
@Composable
private fun VoiceDraftForm(draft: VoiceDraft, onChange: (VoiceDraft) -> Unit, broker: String, onBroker: (String) -> Unit,
                           saving: Boolean, saveError: String?, save: () -> Unit) {
    val store = LocalAppStore.current
    val portfolio by store.data.portfolio.collectAsStateWithLifecycle()
    val nav = LocalNavigator.current
    val p = LocalSkin.current.palette
    val now = Instant.now()
    val problem = draft.problem({ store.data.quickDCAKnows(it) }, now)
    val blocked = problem != null || saving
    val code = draft.code
    val fundName = if (code.isEmpty()) null
        else store.market.funds.firstOrNull { it.id == code }?.name ?: portfolio.holdings.firstOrNull { it.symbol == code }?.name

    Column(Modifier.fillMaxWidth().testTag("voice-draft"), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SkinSection("存股獸整理的這一筆", subtitle = "每一格都可以改，按「記好了」才會記下") {
            SkinFormRow("這一筆是") {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    VoiceDraft.Kind.entries.forEach { kind ->
                        SkinChip(kind.label, selected = draft.kind == kind, onClick = { onChange(draft.copy(kind = kind, sold = false)) })
                    }
                }
            }
            SkinDivider(seed = 91uL)
            SkinFormRow("ETF 代號", subtitle = fundName) {
                AIField(draft.symbol, { onChange(draft.copy(symbol = it)) }, "例如 0050", "voice-draft-symbol", Modifier.weight(1f), characters = true)
            }
            SkinDivider(seed = 92uL)
            if (draft.kind == VoiceDraft.Kind.DIVIDEND) {
                SkinFormRow("領到的金額", subtitle = "扣稅、手續費後入帳的金額") {
                    RecordField(draft.amount, { onChange(draft.copy(amount = it)) }, "例如 1200", unit = "元", number = true, tag = "voice-draft-amount")
                }
                SkinDivider(seed = 93uL)
                SkinFormRow("股數（選填）") {
                    RecordField(draft.shares, { onChange(draft.copy(shares = it)) }, "配息的股數", unit = "股", number = true, tag = "voice-draft-shares")
                }
                SkinDivider(seed = 94uL)
                SkinFormRow("每股配息（選填）") {
                    RecordField(draft.price, { onChange(draft.copy(price = it)) }, "例如 0.5", unit = "元", number = true, tag = "voice-draft-price")
                }
                Text("未來的發放日會記成「已公告」，今天以前的記成「已入帳」。", style = skinText(SkinFont.Body(11f), p.sub),
                    modifier = Modifier.padding(vertical = 6.dp))
            } else {
                SkinFormRow("股數") {
                    RecordField(draft.shares, { onChange(draft.copy(shares = it)) }, "成交股數", unit = "股", number = true, tag = "voice-draft-shares")
                }
                SkinDivider(seed = 93uL)
                SkinFormRow("成交金額") {
                    RecordField(draft.amount, { onChange(draft.copy(amount = it)) }, "總共多少錢", unit = "元", number = true, tag = "voice-draft-amount")
                }
                SkinDivider(seed = 94uL)
                SkinFormRow("每股價格（選填）", subtitle = "沒有成交金額時用來算") {
                    RecordField(draft.price, { onChange(draft.copy(price = it)) }, "例如 150.5", unit = "元", number = true, tag = "voice-draft-price")
                }
                val total = draft.buyAmount
                if (VoiceDraft.number(draft.amount) == null && total != null) {
                    Text("成交金額以 股數 × 每股價格 算：${money(total.toDouble())} 元", style = skinText(SkinFont.Body(11f), p.sub),
                        modifier = Modifier.padding(bottom = 6.dp))
                }
                SkinDivider(seed = 95uL)
                SkinFormRow("券商（選填）") {
                    RecordField(broker, onBroker, "例如 國泰證券", tag = "voice-draft-broker")
                }
            }
            SkinDivider(seed = 97uL)
            RecordDateRow(if (draft.kind == VoiceDraft.Kind.DIVIDEND) "發放日" else "日期", draft.date, { onChange(draft.copy(date = it)) },
                tag = "voice-draft-date", latest = if (draft.kind == VoiceDraft.Kind.DIVIDEND) null else now.atZone(ZoneId.systemDefault()).toLocalDate())
            if (draft.note.isNotEmpty()) {
                Text("存股獸提醒：" + draft.note, style = skinText(SkinFont.Body(11f), p.sub), modifier = Modifier.padding(vertical = 6.dp))
            }
        }
        (saveError ?: problem)?.let { Text(it, style = skinText(SkinFont.Body(13f), FixedColors.red), modifier = Modifier.testTag("voice-problem")) }
        if (draft.sold && draft.kind == null) {
            SkinButton("到「新增交易紀錄」記賣出", onClick = { nav.push(AppRoute.TradeForm) }, primary = false, stretch = true, modifier = Modifier.fillMaxWidth())
        }
        SkinButton("記好了", onClick = save, stretch = true, enabled = !blocked,
            modifier = Modifier.fillMaxWidth().alpha(if (blocked) 0.4f else 1f).testTag("voice-save"))
    }
}

