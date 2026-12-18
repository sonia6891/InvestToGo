package com.sonia.etftogo.ui.opening

import com.sonia.etftogo.lock.launchExpecting
import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TimePickerDialog
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.sonia.etftogo.core.design.SkinArtName
import com.sonia.etftogo.core.game.Habit
import com.sonia.etftogo.core.game.QuestTrigger
import com.sonia.etftogo.core.game.complete
import com.sonia.etftogo.core.game.gameDay
import com.sonia.etftogo.data.AppData
import com.sonia.etftogo.data.AppSettings
import com.sonia.etftogo.data.quickDCAKnows
import com.sonia.etftogo.ui.design.FixedColors
import com.sonia.etftogo.ui.design.LocalSkin
import com.sonia.etftogo.ui.design.SkinButton
import com.sonia.etftogo.ui.design.SkinCard
import com.sonia.etftogo.ui.design.SkinChip
import com.sonia.etftogo.ui.design.SkinFont
import com.sonia.etftogo.ui.design.SkinImage
import com.sonia.etftogo.ui.design.SkinStage
import com.sonia.etftogo.ui.design.onFill
import com.sonia.etftogo.ui.design.palette
import com.sonia.etftogo.ui.design.rememberReduceMotion
import com.sonia.etftogo.ui.design.skinText
import com.sonia.etftogo.ui.mascot.MascotMotion
import java.text.NumberFormat
import java.util.Locale

/** What the first-launch flow asks (iPhone `Onboarding`). */
object Onboarding {
    val amounts = listOf(1000, 3000, 5000, 10000)
    val starters = listOf("0050", "006208", "00878")
    val days = (3..9).toList()
    const val pageCount = 4
    /** Minutes after midnight of the reminder when none was picked: 09:00. */
    const val defaultMinutes = 9 * 60

    fun habitText(habit: Habit): Pair<String, String> = when (habit) {
        Habit.DCA -> "定期定額" to "每月固定買一點，不看盤也能存"
        Habit.DIVIDENDS -> "領息" to "記下每一筆配息，看它慢慢變多"
        Habit.SAVING_GOAL -> "存錢目標" to "朝一個目標，一個月一個月存"
    }
    fun habitArt(habit: Habit): SkinArtName = when (habit) {
        Habit.DCA -> SkinArtName.HERO_DOLLAR
        Habit.DIVIDENDS -> SkinArtName.DIVIDENDS
        Habit.SAVING_GOAL -> SkinArtName.GOAL
    }
    fun habitTag(habit: Habit): String = when (habit) {
        Habit.DCA -> "dca"
        Habit.DIVIDENDS -> "dividends"
        Habit.SAVING_GOAL -> "savingGoal"
    }

    /** The code typed into 搜尋其他, trimmed and upper-cased; null when empty. */
    fun typedCode(text: String): String? = text.trim().uppercase(Locale.ROOT).ifEmpty { null }

    /** 「STEP×02」. */
    fun stepLabel(step: Int): String = "STEP×%02d".format(Locale.ROOT, step)

    /** The first page `--open onboarding --page n` opens (1…4). */
    fun startPage(page: Int?): Int = (page ?: 1).coerceIn(1, pageCount)

    /** The answers, saved under the iPhone's keys (iPhone `OnboardingFlow.finish`). */
    fun save(data: AppData, habit: Habit?, amount: Int?, symbol: String?, day: Int?, remind: Boolean, minutes: Int, eve: Boolean) {
        val s = data.settings
        amount?.let { s.putString(AppSettings.Keys.monthly, it.toString()) }
        symbol?.let { s.putString(AppSettings.Keys.symbol, it) }
        day?.let { s.putString(AppSettings.Keys.debitDay, it.toString()) }
        s.putBool(AppSettings.Keys.remind, remind && day != null)
        s.putString(AppSettings.Keys.remindMinutes, minutes.toString())
        s.putBool(AppSettings.Keys.remindEve, eve)
        if (s.getString(AppSettings.Keys.startedDay) == null) s.putString(AppSettings.Keys.startedDay, gameDay(data.now()))
        habit?.let { h -> data.updateGame { it.copy(habit = h) } }
    }
}

/**
 * The four onboarding pages (iPhone `OnboardingFlow`, spec 5.2): habit, amount and ETF, reminders, and 開始. A four-part
 * progress bar on top; 「‹ 返回」 goes back a page and keeps every choice.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OnboardingFlow(data: AppData, startPage: Int = 1, onFinish: () -> Unit) {
    val skin = LocalSkin.current
    val p = skin.palette
    val reduce = rememberReduceMotion()
    var page by rememberSaveable { mutableIntStateOf(startPage) }
    var habit by rememberSaveable { mutableStateOf<Habit?>(null) }
    var amount by rememberSaveable { mutableStateOf<Int?>(null) }
    var symbol by rememberSaveable { mutableStateOf<String?>(null) }
    var searchingOther by rememberSaveable { mutableStateOf(false) }
    var otherSymbol by rememberSaveable { mutableStateOf("") }
    var day by rememberSaveable { mutableStateOf<Int?>(null) }
    var remind by rememberSaveable { mutableStateOf(false) }
    var minutes by rememberSaveable { mutableIntStateOf(Onboarding.defaultMinutes) }
    var eve by rememberSaveable { mutableStateOf(false) }
    var note by rememberSaveable { mutableStateOf<String?>(null) }
    var picking by rememberSaveable { mutableStateOf(false) }

    val chosen = if (searchingOther) Onboarding.typedCode(otherSymbol) else symbol
    // An unknown code typed into 搜尋其他 would become 記一筆's ETF and the reminder's subject: not past it.
    val otherUnknown = searchingOther && chosen != null && data.funds.isNotEmpty() && !data.quickDCAKnows(chosen)

    val context = LocalContext.current
    fun remindOn() {
        remind = true; note = null
        // The debit-day reminder is the first plan (G9): 本月任務 「設定第一筆定投」 is done here too.
        val now = data.now()
        data.updateGame { it.complete(QuestTrigger.FIRST_PLAN_SET, now).first }
    }
    val permissionLock = com.sonia.etftogo.ui.shell.LocalAppStore.current.lock
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) remindOn() else { remind = false; note = "通知還沒開。到手機「設定」打開存股獸的通知，我才叫得到你。" }
    }
    fun setRemind(value: Boolean) {
        if (!value || day == null) { remind = false; note = null; return }
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            permission.launchExpecting(permissionLock, Manifest.permission.POST_NOTIFICATIONS)
        } else remindOn()
    }
    fun finish() {
        Onboarding.save(data, habit, amount, chosen, day, remind, minutes, eve)
        onFinish()
    }

    // The system back gesture goes to the previous page, as 「‹ 返回」 does; on the first page it leaves as usual.
    BackHandler(enabled = page > 1) { page -= 1 }
    Column(Modifier.fillMaxSize().background(p.page).safeDrawingPadding().testTag("onboarding")) {
        // Header: 「‹ 返回」 and the progress capsules.
        Row(Modifier.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                if (page > 1) Text("‹ 返回", style = skinText(SkinFont.Title(14f), p.ink), modifier = Modifier
                    .clickable(role = Role.Button) { page -= 1 }.semantics { contentDescription = "返回" }.testTag("onboarding-back")
                    .padding(vertical = 12.dp))
            }
            Row(Modifier.weight(1f).clearAndSetSemantics { contentDescription = "第 $page 步，共 ${Onboarding.pageCount} 步" }
                .testTag("onboarding-progress"), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (i in 1..Onboarding.pageCount) Box(Modifier.weight(1f).height(5.dp).clip(RoundedCornerShape(50)).background(if (i <= page) p.accent else p.line))
            }
            Spacer(Modifier.size(48.dp))
        }
        AnimatedContent(page, Modifier.weight(1f), transitionSpec = {
            fadeIn(tween(if (reduce) 150 else 250)) togetherWith fadeOut(tween(if (reduce) 150 else 250))
        }, label = "onboarding") { shown ->
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(top = 12.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp)) {
                when (shown) {
                    1 -> {
                        Heading(1, "想養成哪個習慣？", "之後的本月任務會跟著它挑。")
                        Habit.entries.forEach { item -> HabitCard(item, habit == item) { habit = item } }
                    }
                    2 -> {
                        Heading(2, "每月投入多少？")
                        ChipRow(Onboarding.amounts.map { value ->
                            ChipSpec(NumberFormat.getIntegerInstance(Locale.TAIWAN).format(value), amount == value, "amount-$value",
                                "每月 ${NumberFormat.getIntegerInstance(Locale.TAIWAN).format(value)} 元") { amount = value }
                        })
                        Text("想買哪一檔 ETF？", style = skinText(SkinFont.Title(18f), p.ink), modifier = Modifier.padding(top = 6.dp))
                        ChipRow(Onboarding.starters.map { code ->
                            ChipSpec(code, !searchingOther && symbol == code, "etf-$code", "$code ${data.name(code)}") { searchingOther = false; symbol = code }
                        } + ChipSpec("搜尋其他", searchingOther, "etf-other", null) { searchingOther = true })
                        if (searchingOther) {
                            OutlinedTextField(otherSymbol, { otherSymbol = it }, Modifier.fillMaxWidth().testTag("etf-other-field"),
                                placeholder = { Text("輸入代號，例：00919") }, singleLine = true,
                                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters))
                            // Suggestions from the ETF list as the code is typed; a pick fills the code.
                            val typed = Onboarding.typedCode(otherSymbol)
                            if (typed != null && data.funds.none { it.id == typed }) {
                                data.funds.filter { it.id.startsWith(typed) || it.name.contains(otherSymbol.trim()) }.take(5).forEach { fund ->
                                    Text("${fund.id} ${fund.name}", style = skinText(SkinFont.Body(14f), p.ink), modifier = Modifier.fillMaxWidth()
                                        .clickable { otherSymbol = fund.id }.padding(vertical = 10.dp).testTag("etf-suggestion-${fund.id}"))
                                }
                            }
                            if (otherUnknown) Text("找不到這個代號", style = skinText(SkinFont.Body(13f), FixedColors.red), modifier = Modifier.testTag("etf-other-unknown"))
                        }
                        chosen?.let { code -> data.funds.firstOrNull { it.id == code } }?.let { fund ->
                            Text("${fund.id} ${fund.name}", style = skinText(SkinFont.Body(14f), p.sub))
                        }
                    }
                    3 -> {
                        Heading(3, "什麼時候提醒你？", "選每月扣款的日子。")
                        Text("扣款日", style = skinText(SkinFont.Title(16f), p.ink))
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally)) {
                            Onboarding.days.forEach { value -> DayButton(value, day == value, reduce) { day = value } }
                        }
                        SkinCard {
                            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                ToggleRow("扣款日提醒", remind, enabled = day != null, tag = "remind-toggle", title = true) { setRemind(it) }
                                if (day == null) Text("先選扣款日，才能開提醒。", style = skinText(SkinFont.Body(12f), p.sub))
                                Row(Modifier.fillMaxWidth().clickable(enabled = remind) { picking = true }.padding(vertical = 4.dp).testTag("remind-time"),
                                    verticalAlignment = Alignment.CenterVertically) {
                                    Text("提醒時間", style = skinText(SkinFont.Body(14f), p.ink.copy(alpha = if (remind) 1f else 0.45f)), modifier = Modifier.weight(1f))
                                    Text("%02d:%02d".format(minutes / 60, minutes % 60), style = skinText(SkinFont.Mono(15f), if (remind) p.accent else p.dim))
                                }
                                ToggleRow("前一天也提醒", eve, enabled = remind, tag = "remind-eve") { eve = it }
                                note?.let { Text(it, style = skinText(SkinFont.Body(12f), p.sub), modifier = Modifier.testTag("remind-note")) }
                            }
                        }
                    }
                    else -> {
                        Heading(4, "準備好了", "已登入，持股與紀錄會自動備份到雲端")
                        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                            SkinStage(160.dp, Modifier.clearAndSetSemantics { }) { MascotMotion(Modifier.size(160.dp).padding(12.dp)) }
                        }
                        SkinButton("開始", onClick = { finish() }, modifier = Modifier.align(Alignment.CenterHorizontally).testTag("onboarding-start"))
                    }
                }
            }
        }
        if (page < Onboarding.pageCount) {
            Box(Modifier.fillMaxWidth().background(p.page).padding(vertical = 12.dp), contentAlignment = Alignment.Center) {
                SkinButton("下一步", onClick = { page += 1 }, enabled = !(page == 2 && otherUnknown), modifier = Modifier.testTag("onboarding-next"))
            }
        }
    }
    if (picking) {
        val state = rememberTimePickerState(minutes / 60, minutes % 60, is24Hour = true)
        TimePickerDialog(onDismissRequest = { picking = false },
            confirmButton = { TextButton({ minutes = state.hour * 60 + state.minute; picking = false }) { Text("好") } },
            dismissButton = { TextButton({ picking = false }) { Text("取消") } },
            title = { Text("提醒時間") }) { TimePicker(state) }
    }
}

@Composable
private fun Heading(step: Int, title: String, subtitle: String? = null) {
    val p = LocalSkin.current.palette
    Column(Modifier.semantics(mergeDescendants = true) { heading() }, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(Onboarding.stepLabel(step), style = skinText(SkinFont.Mono(11f), p.sub).copy(letterSpacing = 1.5.sp))
        Text(title, style = skinText(SkinFont.Title(26f), p.ink))
        subtitle?.let { Text(it, style = skinText(SkinFont.Body(14f), p.sub)) }
    }
}

@Composable
private fun HabitCard(item: Habit, selected: Boolean, onClick: () -> Unit) {
    val p = LocalSkin.current.palette
    val (title, subtitle) = Onboarding.habitText(item)
    val fg = if (selected) p.page else p.ink
    val shape = RoundedCornerShape(18.dp)
    Row(Modifier.fillMaxWidth().clip(shape).background(if (selected) p.ink else p.card).border(1.5.dp, p.line, shape)
        .clickable(role = Role.Button, onClick = onClick).semantics { this.selected = selected }
        .testTag("habit-${Onboarding.habitTag(item)}").padding(14.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        SkinStage(64.dp) { SkinImage(Onboarding.habitArt(item), Modifier.size(64.dp).padding(13.dp)) }
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = skinText(SkinFont.Title(18f), fg))
            Text(subtitle, style = skinText(SkinFont.Body(13f), fg.copy(alpha = 0.75f)))
        }
    }
}

private data class ChipSpec(val text: String, val selected: Boolean, val tag: String, val label: String?, val onClick: () -> Unit)

/** Four to a row, as the iPhone's 4-column grid. */
@Composable
private fun ChipRow(chips: List<ChipSpec>) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        chips.chunked(4).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { c ->
                    SkinChip(c.text, c.selected, c.onClick, Modifier.weight(1f).testTag(c.tag)
                        .let { m -> c.label?.let { l -> m.semantics { contentDescription = l } } ?: m })
                }
                repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun DayButton(value: Int, selected: Boolean, reduce: Boolean, onClick: () -> Unit) {
    val skin = LocalSkin.current
    val p = skin.palette
    Box(Modifier.size(44.dp).scale(if (selected && !reduce) 1.12f else 1f).clip(CircleShape)
        .background(if (selected) p.accent else p.card).let { if (selected) it else it.border(1.5.dp, p.line, CircleShape) }
        .clickable(role = Role.Button, onClick = onClick)
        .semantics { contentDescription = "每月 $value 日"; this.selected = selected }.testTag("day-$value"),
        contentAlignment = Alignment.Center) {
        Text("$value", style = skinText(SkinFont.Big(if (selected) 22f else 17f), if (selected) skin.onFill(skin.colors.accent) else p.ink))
    }
}

@Composable
private fun ToggleRow(text: String, on: Boolean, enabled: Boolean, tag: String, title: Boolean = false, onChange: (Boolean) -> Unit) {
    val p = LocalSkin.current.palette
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(text, style = skinText(if (title) SkinFont.Title(15f) else SkinFont.Body(14f), p.ink.copy(alpha = if (enabled) 1f else 0.45f)),
            modifier = Modifier.weight(1f))
        Switch(on, onChange, enabled = enabled, modifier = Modifier.testTag(tag),
            colors = SwitchDefaults.colors(checkedTrackColor = p.accent, checkedThumbColor = p.page))
    }
}

