package com.sonia.etftogo.ui.lobby

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sonia.etftogo.core.analytics.SellCosts
import com.sonia.etftogo.core.game.DailyQuiz
import com.sonia.etftogo.core.game.GameState
import com.sonia.etftogo.core.game.QuickDCA
import com.sonia.etftogo.core.game.QuizResult
import com.sonia.etftogo.core.game.answerQuiz
import com.sonia.etftogo.core.game.quizAnswer
import com.sonia.etftogo.core.support.swiftTrimAll
import com.sonia.etftogo.core.support.typedWhole
import com.sonia.etftogo.data.QuickDCADraft
import com.sonia.etftogo.data.logQuickDCA
import com.sonia.etftogo.data.quickDCADraft
import com.sonia.etftogo.data.quickDCAKnows
import com.sonia.etftogo.data.quote
import com.sonia.etftogo.nav.AppRoute
import com.sonia.etftogo.nav.AppSheet
import com.sonia.etftogo.nav.LocalNavigator
import com.sonia.etftogo.ui.design.FixedColors
import com.sonia.etftogo.ui.design.LocalSkin
import com.sonia.etftogo.ui.design.SkinButton
import com.sonia.etftogo.ui.design.SkinCard
import com.sonia.etftogo.ui.design.SkinDivider
import com.sonia.etftogo.ui.design.SkinFont
import com.sonia.etftogo.ui.design.SkinSectionHeading
import com.sonia.etftogo.ui.design.SkinTag
import com.sonia.etftogo.ui.design.palette
import com.sonia.etftogo.ui.design.skinShape
import com.sonia.etftogo.ui.design.skinText
import com.sonia.etftogo.ui.shell.LocalAppStore
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

/** The shell's sheets (AppShell's ModalBottomSheet): 記一筆, 等級說明, 金幣說明. [onClose] closes the sheet. */
@Composable
fun AppSheetContent(sheet: AppSheet, onClose: () -> Unit) {
    when (sheet) {
        AppSheet.QUICK_DCA -> QuickDCASheet(onClose)
        AppSheet.LEVEL_INFO -> LevelInfoSheet(onClose)
        AppSheet.COIN_INFO -> CoinInfoSheet(onClose)
    }
}

/** A sheet's top: its title in the middle and 「完成」 or 「取消」 on the right (iPhone's inline navigation bar). */
@Composable
fun SheetBar(title: String, action: String? = "完成", actionTag: String = "lobby-info-done", onAction: () -> Unit = {}) {
    val p = LocalSkin.current.palette
    Box(Modifier.fillMaxWidth().padding(horizontal = 12.dp).defaultMinSize(minHeight = 48.dp)) {
        Text(title, style = skinText(SkinFont.Title(17f), p.ink), modifier = Modifier.align(Alignment.Center))
        if (action != null) Text(action, style = skinText(SkinFont.Title(16f), p.accent), modifier = Modifier.align(Alignment.CenterEnd)
            .clickable(role = Role.Button, onClick = onAction).padding(12.dp).testTag(actionTag))
    }
}

/** A section card with a heading and a footer under it (iPhone `SkinSection`). */
@Composable
fun SheetSection(title: String?, footer: String? = null, content: @Composable ColumnScope.() -> Unit) {
    val p = LocalSkin.current.palette
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        title?.let { SkinSectionHeading(it) }
        SkinCard { content() }
        footer?.let { Text(it, style = skinText(SkinFont.Body(12f), p.sub), modifier = Modifier.padding(horizontal = 4.dp)) }
    }
}

/** 等級說明 (iPhone `LevelInfoSheet`, `lobby-level-sheet`). */
@Composable
fun LevelInfoSheet(onClose: () -> Unit) {
    val store = LocalAppStore.current
    val portfolio by store.data.portfolio.collectAsStateWithLifecycle()
    val p = LocalSkin.current.palette
    val progress = LevelInfo.progress((portfolio.game ?: GameState()).xp)
    Column(Modifier.testTag("lobby-level-sheet")) {
        SheetBar("等級", onAction = onClose)
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            SkinCard(Modifier.semantics(mergeDescendants = true) { }) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    LobbyMedal(52.dp) { MedalLevel(progress.level, 20f) }
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text("等級 ${progress.level}・${progress.title}", style = skinText(SkinFont.Title(17f), p.ink))
                        Text("${progress.into} / ${progress.needed} XP", style = skinText(SkinFont.Mono(12f), p.sub))
                    }
                }
                Spacer(Modifier.height(10.dp))
                Box(Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(50)).background(p.sub.copy(alpha = 0.3f))) {
                    Box(Modifier.fillMaxWidth(progress.fraction.toFloat()).height(8.dp).clip(RoundedCornerShape(50)).background(p.accent))
                }
                Spacer(Modifier.height(10.dp))
                Text(LevelInfo.nextLine(progress), style = skinText(SkinFont.Body(13f), p.sub))
            }
            SheetSection("怎麼得到經驗", LevelInfo.footer) {
                LevelInfo.ways.forEachIndexed { i, way ->
                    if (i > 0) SkinDivider(seed = (51 + i).toULong())
                    Row(Modifier.fillMaxWidth().defaultMinSize(minHeight = 44.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(way.title, style = skinText(SkinFont.Body(15f), p.ink), modifier = Modifier.weight(1f))
                        Text("+${way.points} XP", style = skinText(SkinFont.Mono(13f), p.ink))
                    }
                }
            }
        }
    }
}

/** 金幣說明 (iPhone `CoinInfoSheet`, `lobby-coins-sheet`), leading on to 金幣商店. */
@Composable
fun CoinInfoSheet(onClose: () -> Unit) {
    val store = LocalAppStore.current
    val navigator = LocalNavigator.current
    val portfolio by store.data.portfolio.collectAsStateWithLifecycle()
    val p = LocalSkin.current.palette
    val coins = maxOf(0, (portfolio.game ?: GameState()).coins)
    Column(Modifier.testTag("lobby-coins-sheet")) {
        SheetBar("金幣", onAction = onClose)
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            SkinCard(Modifier.semantics(mergeDescendants = true) { }) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    LobbyCoin(Modifier.padding(4.dp).size(44.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text("金幣", style = skinText(SkinFont.Title(15f), p.sub))
                        Text(grouped(coins), style = skinText(SkinFont.Big(28f), p.ink), maxLines = 1)
                    }
                }
            }
            SkinButton("逛逛金幣商店", onClick = { onClose(); navigator.openFromLobby(AppRoute.CoinShop) }, stretch = true,
                modifier = Modifier.testTag("lobby-coin-shop").semantics { contentDescription = "逛逛金幣商店，用金幣換卡框、卡背和大廳裝飾" })
            SheetSection("怎麼得到金幣", CoinInfo.spending) {
                CoinInfo.ways.forEachIndexed { i, way ->
                    if (i > 0) SkinDivider(seed = (61 + i).toULong())
                    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(way.title, style = skinText(SkinFont.Body(15f), p.ink))
                        Text(way.note, style = skinText(SkinFont.Body(12f), p.sub))
                    }
                }
            }
        }
    }
}

private val slashDate = DateTimeFormatter.ofPattern("yyyy/M/d", Locale.TAIWAN)

/**
 * 記一筆定投 (iPhone `QuickDCASheet`): the code, the monthly budget, date, shares (estimated from the last close with the
 * broker's fee paid out of the budget, until edited), 實際扣款 (those shares' price plus the fee, following the share count
 * until edited; the buy's cost) and the broker (following the code until edited), then 「記好了」, saved through
 * [logQuickDCA]. Where 會員＋AI's tools are listed, 「用說的」 at the top opens 語音記帳 in this sheet
 * ([com.sonia.etftogo.ui.ai.VoiceEntrySheet]); a save there closes the sheet too.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QuickDCASheet(onDone: () -> Unit) {
    val store = LocalAppStore.current
    val data = store.data
    val portfolio by data.portfolio.collectAsStateWithLifecycle()
    val skin = LocalSkin.current
    val p = skin.palette
    val confirm = rememberConfirm()
    val start = remember { data.quickDCADraft() }
    var symbol by remember { mutableStateOf(start.symbol) }
    var amountText by remember { mutableStateOf(start.amount?.toString() ?: "") }
    var sharesText by remember { mutableStateOf(start.shares?.toString() ?: "") }
    var debitText by remember { mutableStateOf(start.debit?.toString() ?: "") }
    var broker by remember { mutableStateOf(start.broker) }
    var date by remember { mutableStateOf(start.date) }
    var note by remember { mutableStateOf(start.closeNote) }
    var sharesEdited by remember { mutableStateOf(false) }
    var debitEdited by remember { mutableStateOf(false) }
    var brokerEdited by remember { mutableStateOf(false) }
    var brokerCode by remember { mutableStateOf(start.symbol.trim().uppercase(Locale.ROOT)) }
    var saving by remember { mutableStateOf(false) }
    var saveError by remember { mutableStateOf<String?>(null) }
    var picking by remember { mutableStateOf(false) }
    // 「用說的」 (語音記帳, 會員＋AI) is open in this sheet (iPhone `voice`, a sheet over this one).
    var voice by remember { mutableStateOf(false) }
    val access by store.membership.access.collectAsStateWithLifecycle()

    val code = symbol.trim().uppercase(Locale.ROOT)
    // Grouping is fine, read the way the phone's region writes it: "3.000" is 3,000 in de-DE (iPhone `amount`, `shares`, `debit`).
    val amount = typedWhole(amountText)
    val shares = typedWhole(sharesText)
    val debit = typedWhole(debitText)
    val known = code.isNotEmpty() && data.quickDCAKnows(code)
    val problem = QuickDCA.problem(known, shares, amount, debit)
    // Why 「記好了」 is off when a field has something typed that is not a whole number (iPhone `typedProblem`).
    fun typed(text: String) = text.swiftTrimAll().isNotEmpty()
    val typedProblem = when {
        typed(amountText) && (amount ?: 0L) <= 0L -> "每月投入請輸入大於 0 的整數（元）"
        typed(sharesText) && (shares ?: 0L) <= 0L -> "股數請輸入大於 0 的整數"
        typed(debitText) && (debit ?: 0L) <= 0L -> "實際扣款請輸入大於 0 的整數（元）"
        else -> null
    }

    // These read the fields' state when called, so a change handler sees the value it has just set.
    fun codeNow() = symbol.trim().uppercase(Locale.ROOT)
    /** The person's fee rate for the broker the buy goes to (設定 or a common online rate). */
    fun rateNow() = SellCosts.rate(broker, data.settings)
    /** The debit is the share count's price at the latest close plus the broker's fee, until the person types it. */
    fun followDebit() {
        if (debitEdited) return
        debitText = QuickDCA.debit(typedWhole(sharesText), data.quote(codeNow())?.price, rateNow())?.toString() ?: ""
    }
    /** The code, the budget or the broker changed: shares follow the latest close and the fee, until set by hand. */
    fun estimate() {
        if (sharesEdited) { followDebit(); return }
        val latest = data.quote(codeNow())
        val e = QuickDCA.estimatedShares(typedWhole(amountText), latest?.price, rateNow())
        sharesText = e?.toString() ?: ""
        note = if (e == null) null else latest?.let { QuickDCA.closeNote(it.date) }
        followDebit()
    }
    fun followBroker() {
        val now = codeNow()
        if (brokerEdited || now == brokerCode) return
        brokerCode = now
        broker = QuickDCA.broker(now, portfolio) ?: ""
    }
    fun save() {
        if (saving || problem != null || amount == null || shares == null || debit == null) return
        saving = true; saveError = null
        val result = data.logQuickDCA(QuickDCADraft(code, amount, shares, debit, date, broker, note))
        if (result == null) {
            confirm(null)
            onDone()
        } else {
            saving = false
            saveError = "沒有記到：$result"
        }
    }

    if (voice) {
        // Saved by voice: this sheet closes with it, as after its own 「記好了」.
        com.sonia.etftogo.ui.ai.VoiceEntrySheet(onClose = { voice = false }, onSaved = onDone, closeSheet = onDone)
        return
    }

    Column(Modifier.testTag("quick-dca-sheet").imePadding()) {
        SheetBar("記一筆定投", action = null)
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            // iPhone `MembershipStore.showsAITools`: the plan is on sale here, or the tools are open.
            if (access.aiOnSale || access.hasAI) VoiceRow { voice = true }
            SheetSection(null, "記好後會出現在交易紀錄，之後可以編輯，或刪除並還原持有。") {
                FormRow("ETF 代號") {
                    OutlinedTextField(symbol, { symbol = it; saveError = null; followBroker(); estimate() }, Modifier.fillMaxWidth().testTag("quick-dca-symbol"),
                        placeholder = { Text("例如 0050") }, singleLine = true,
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, autoCorrectEnabled = false))
                }
                if (code.isNotEmpty() && !known) ErrorLine("找不到這檔 ETF", "quick-dca-error")
                SkinDivider(seed = 71uL)
                FormRow("每月投入") {
                    OutlinedTextField(amountText, { amountText = it; saveError = null; estimate() },
                        Modifier.fillMaxWidth().testTag("quick-dca-amount"), placeholder = { Text("例如 3000") }, suffix = { Text("元") },
                        singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                }
                SkinDivider(seed = 72uL)
                Row(Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp).clickable { picking = true }.testTag("quick-dca-date"),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text("日期", style = skinText(SkinFont.Body(15f), p.ink), modifier = Modifier.weight(1f))
                    Text(date.atZone(ZoneId.systemDefault()).format(slashDate), style = skinText(SkinFont.Mono(14f), p.accent))
                }
                SkinDivider(seed = 73uL)
                FormRow("股數") {
                    OutlinedTextField(sharesText, { v -> if (v != sharesText) { sharesText = v; sharesEdited = true; saveError = null; followDebit() } },
                        Modifier.fillMaxWidth().testTag("quick-dca-shares"), placeholder = { Text("成交股數") }, suffix = { Text("股") },
                        singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                }
                if (note != null && !sharesEdited) Text(note!!, style = skinText(SkinFont.Body(11f), p.sub), modifier = Modifier.padding(bottom = 6.dp))
                SkinDivider(seed = 75uL)
                FormRow("實際扣款（含手續費）") {
                    OutlinedTextField(debitText, { v -> if (v != debitText) { debitText = v; debitEdited = true; saveError = null } },
                        Modifier.fillMaxWidth().testTag("quick-dca-debit"), placeholder = { Text("扣款金額") }, suffix = { Text("元") },
                        singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                }
                if (!debitEdited) Text("請改成券商對帳單上的實際扣款", style = skinText(SkinFont.Body(11f), p.sub),
                    modifier = Modifier.padding(bottom = 6.dp).testTag("quick-dca-debit-hint"))
                SkinDivider(seed = 74uL)
                FormRow("券商（選填）") {
                    OutlinedTextField(broker, { v -> if (v != broker) { broker = v; brokerEdited = true; saveError = null; estimate() } },
                        Modifier.fillMaxWidth().testTag("quick-dca-broker"), placeholder = { Text("例如 國泰證券") }, singleLine = true)
                }
            }
        }
        Column(Modifier.fillMaxWidth().background(p.page).padding(horizontal = 16.dp).padding(top = 10.dp, bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            saveError?.let { ErrorLine(it, "quick-dca-save-error") } ?: typedProblem?.let { ErrorLine(it, "quick-dca-typed-error") }
            SkinButton("記好了", onClick = ::save, stretch = true, enabled = problem == null && !saving, modifier = Modifier.testTag("quick-dca-save"))
        }
    }
    if (picking) {
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        val state = rememberDatePickerState(
            initialSelectedDateMillis = date.atZone(zone).toLocalDate().atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
            selectableDates = object : SelectableDates {
                override fun isSelectableDate(utcTimeMillis: Long): Boolean =
                    !Instant.ofEpochMilli(utcTimeMillis).atZone(ZoneOffset.UTC).toLocalDate().isAfter(today)
            })
        DatePickerDialog(onDismissRequest = { picking = false },
            confirmButton = { TextButton({
                state.selectedDateMillis?.let { ms ->
                    val day = Instant.ofEpochMilli(ms).atZone(ZoneOffset.UTC).toLocalDate()
                    // Keeps the time of day, so today stays today.
                    date = day.atTime(date.atZone(zone).toLocalTime()).atZone(zone).toInstant().let { if (it.isAfter(Instant.now())) Instant.now() else it }
                }
                picking = false
            }) { Text("好") } },
            dismissButton = { TextButton({ picking = false }) { Text("取消") } }) { DatePicker(state) }
    }
}

/** 「用說的」: the same entry by voice (語音記帳), shown only where 會員＋AI's tools are listed (iPhone `voiceRow`). */
@Composable
private fun VoiceRow(onVoice: () -> Unit) {
    val p = LocalSkin.current.palette
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("不想打字？說出來就好", style = skinText(SkinFont.Body(12f), p.sub), modifier = Modifier.weight(1f))
        SkinButton("用說的", onClick = onVoice, primary = false, modifier = Modifier.testTag("quick-dca-voice"))
    }
}

@Composable
private fun FormRow(title: String, field: @Composable () -> Unit) {
    val p = LocalSkin.current.palette
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, style = skinText(SkinFont.Body(14f), p.ink))
        field()
    }
}

@Composable
private fun ErrorLine(text: String, tag: String) {
    Text(text, style = skinText(SkinFont.Body(13f), FixedColors.red), modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp).testTag(tag))
}

/** 「你用哪一家券商？」 (iPhone `BrokerPickerSheet`): every broker in the fixed order, none set apart, and 「其他（不記住）」. */
@Composable
fun BrokerPickerSheet(onPick: (BrokerApp?) -> Unit, onCancel: () -> Unit) {
    val store = LocalAppStore.current
    val p = LocalSkin.current.palette
    val chosen = remember { BrokerApps.chosen(store.data.settings)?.key }
    Column(Modifier.testTag("broker-picker")) {
        SheetBar(BrokerApps.pickerTitle, "取消", "broker-pick-cancel", onCancel)
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(BrokerApps.pickerNote, style = skinText(SkinFont.Body(13f), p.sub))
            SkinCard {
                BrokerApps.all.forEachIndexed { i, broker ->
                    if (i > 0) SkinDivider(seed = com.sonia.etftogo.ui.design.SkinSeed.of(broker.key))
                    val current = broker.key == chosen
                    Row(Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp).clickable(role = Role.Button) { BrokerApps.picked(broker, store.data.settings); onPick(broker) }
                        .semantics { contentDescription = "${broker.name}，${broker.app}" + if (current) "，目前的券商" else "" }
                        .testTag("broker-pick-${broker.key}").padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(broker.name, style = skinText(SkinFont.Body(15f), p.ink))
                            Text(broker.app, style = skinText(SkinFont.Body(12f), p.sub))
                        }
                        if (current) Text("✓", style = skinText(SkinFont.Title(16f), p.ink))
                    }
                }
                SkinDivider(seed = com.sonia.etftogo.ui.design.SkinSeed.of("other"))
                Text(BrokerApps.otherTitle, style = skinText(SkinFont.Body(15f), p.ink), modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp)
                    .clickable(role = Role.Button) { onPick(null) }.padding(vertical = 12.dp).testTag("broker-pick-other"))
            }
        }
    }
}

/** Opens [broker]'s app page (only opens: THE RULE in LobbyLogic.kt). */
fun openBroker(context: android.content.Context, broker: BrokerApp) {
    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(broker.url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}

/** 每日一題 (iPhone `DailyQuizSheet`): today's question, four choices, then the answer and its explanation. */
@Composable
fun DailyQuizSheet(onClose: () -> Unit) {
    val store = LocalAppStore.current
    val portfolio by store.data.portfolio.collectAsStateWithLifecycle()
    val p = LocalSkin.current.palette
    var opened by remember { mutableStateOf(store.data.now()) }
    var result by remember { mutableStateOf<QuizResult?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    val question = DailyQuiz.question(opened)
    val saved = (portfolio.game ?: GameState()).quizAnswer(opened)
    val letters = listOf("A", "B", "C", "D")
    Column(Modifier.testTag("daily-quiz")) {
        SheetBar("每日一題", action = null)
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            if (question != null) {
                val answer = saved?.takeIf { it.id == question.id }
                SkinCard {
                    SkinTag(DailyQuiz.topicLabel(question.topic))
                    Spacer(Modifier.height(8.dp))
                    Text(question.question, style = skinText(SkinFont.Title(16f), p.ink), modifier = Modifier.testTag("quiz-question"))
                }
                question.choices.forEachIndexed { index, choice ->
                    val picked = answer?.choice == index
                    val right = answer != null && index == question.answer
                    val rim = if (right) p.accent else if (picked) p.dim else p.line
                    Row(Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp)
                        .skinShape(RoundedCornerShape(12.dp), fill = if (picked || right) p.accent.copy(alpha = 0.12f) else p.card, stroke = rim, strokeWidth = 1.5.dp)
                        .clickable(enabled = answer == null, role = Role.Button) {
                            val now = store.data.now()
                            var outcome: QuizResult? = null
                            val error = store.data.updateGame { g -> g.answerQuiz(question.id, index, now).also { outcome = it.second }.first }
                            when {
                                error != null -> problem = error
                                outcome != null -> { result = outcome; problem = null }
                                else -> { opened = store.data.now(); problem = "題目已經換成新的一題了，請再選一次。" }
                            }
                        }
                        .padding(horizontal = 12.dp, vertical = 10.dp).testTag("quiz-choice-$index"),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(letters[index.coerceIn(0, 3)], style = skinText(SkinFont.Mono(15f), p.accent))
                        Text(choice, style = skinText(SkinFont.Body(15f), p.ink), modifier = Modifier.weight(1f))
                        if (right) SkinTag("答案") else if (picked) SkinTag("你選的")
                    }
                }
                if (answer != null) SkinCard(Modifier.testTag("quiz-result").semantics(mergeDescendants = true) { }) {
                    Text(if (answer.correct) "答對了！" else "答錯了，正確答案是 ${letters[question.answer.coerceIn(0, 3)]}", style = skinText(SkinFont.Title(18f), p.ink))
                    Spacer(Modifier.height(8.dp))
                    Text(question.explain, style = skinText(SkinFont.Body(14f), p.ink))
                    result?.points?.takeIf { it > 0 }?.let {
                        Spacer(Modifier.height(8.dp))
                        Text("+$it 訓練點", style = skinText(SkinFont.Title(15f), p.accent))
                    }
                }
            } else {
                Text("今天的題目讀不到，請更新 App 後再試。", style = skinText(SkinFont.Body(14f), FixedColors.red))
            }
            problem?.let { Text(it, style = skinText(SkinFont.Body(14f), FixedColors.red)) }
            SkinButton("關閉", onClick = onClose, primary = false, stretch = true, modifier = Modifier.testTag("quiz-close"))
        }
    }
}

