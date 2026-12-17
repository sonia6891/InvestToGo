package com.sonia.etftogo.ui.records

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TimePickerDialog
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.sonia.etftogo.core.analytics.FeeRate
import com.sonia.etftogo.core.analytics.SellCosts
import com.sonia.etftogo.core.support.KeyValueStore
import com.sonia.etftogo.core.support.plainNumber
import com.sonia.etftogo.core.support.typedNumber
import com.sonia.etftogo.core.support.ymdText
import com.sonia.etftogo.ui.design.FixedColors
import com.sonia.etftogo.ui.design.LocalSkin
import com.sonia.etftogo.ui.design.SkinDivider
import com.sonia.etftogo.ui.design.SkinFont
import com.sonia.etftogo.ui.design.SkinFormRow
import com.sonia.etftogo.ui.design.palette
import com.sonia.etftogo.ui.design.skinCardSurface
import com.sonia.etftogo.ui.design.skinText
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

/**
 * Form pieces the record screens share (iPhone `SkinField`, `SkinDateRow`, `SkinToggleStyle`, filter `Menu`s,
 * `BrokerFeeRows`), drawn in the worn 外觀主題's colours and faces.
 */

/** A one-line field (iPhone `SkinField`): the placeholder inside, an optional unit after it. */
@Composable
fun RecordField(
    text: String,
    onChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    unit: String? = null,
    number: Boolean = false,
    tag: String? = null,
) {
    val p = LocalSkin.current.palette
    OutlinedTextField(
        text, onChange,
        (if (tag != null) modifier.testTag(tag) else modifier).widthIn(min = 120.dp),
        placeholder = { Text(placeholder, style = skinText(SkinFont.Body(14f), p.dim)) },
        suffix = unit?.let { { Text(it, style = skinText(SkinFont.Body(14f), p.sub)) } },
        singleLine = true,
        textStyle = skinText(SkinFont.Mono(15f), p.ink),
        keyboardOptions = KeyboardOptions(keyboardType = if (number) KeyboardType.Decimal else KeyboardType.Text),
        colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = p.accent, unfocusedBorderColor = p.line, cursorColor = p.accent),
    )
}

/** A switch row (iPhone `Toggle` with `SkinToggleStyle`): the title (and note) left, the switch right. */
@Composable
fun RecordToggleRow(title: String, on: Boolean, onChange: (Boolean) -> Unit, modifier: Modifier = Modifier, subtitle: String? = null,
                    enabled: Boolean = true, tag: String? = null) {
    val p = LocalSkin.current.palette
    SkinFormRow(title, modifier.alpha(if (enabled) 1f else 0.5f), subtitle) {
        Switch(on, onChange, enabled = enabled, modifier = if (tag != null) Modifier.testTag(tag) else Modifier,
            colors = SwitchDefaults.colors(checkedTrackColor = p.accent, checkedThumbColor = p.page))
    }
}

/** A row that opens a date picker (iPhone `SkinDateRow`): no day after [latest] when given. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RecordDateRow(title: String, date: Instant, onChange: (Instant) -> Unit, tag: String, latest: LocalDate? = null) {
    val p = LocalSkin.current.palette
    val zone = ZoneId.systemDefault()
    var picking by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp).clickable(role = Role.Button) { picking = true }.testTag(tag),
        verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = skinText(SkinFont.Body(15f), p.ink), modifier = Modifier.weight(1f))
        Text(ymdText(date), style = skinText(SkinFont.Mono(14f), p.accent))
    }
    if (picking) {
        val state = rememberDatePickerState(
            initialSelectedDateMillis = date.atZone(zone).toLocalDate().atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
            selectableDates = object : SelectableDates {
                override fun isSelectableDate(utcTimeMillis: Long): Boolean =
                    latest == null || !Instant.ofEpochMilli(utcTimeMillis).atZone(ZoneOffset.UTC).toLocalDate().isAfter(latest)
            })
        DatePickerDialog(onDismissRequest = { picking = false },
            confirmButton = { TextButton({
                state.selectedDateMillis?.let { ms ->
                    val day = Instant.ofEpochMilli(ms).atZone(ZoneOffset.UTC).toLocalDate()
                    // Keeps the time of day, so today stays today (and never later than now).
                    val picked = day.atTime(date.atZone(zone).toLocalTime()).atZone(zone).toInstant()
                    onChange(if (latest != null && picked.isAfter(Instant.now())) Instant.now() else picked)
                }
                picking = false
            }) { Text("好") } },
            dismissButton = { TextButton({ picking = false }) { Text("取消") } }) { DatePicker(state) }
    }
}

/** A row that opens a time picker (iPhone `SkinDateRow(time: true)`); [minutes] after midnight. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RecordTimeRow(title: String, minutes: Int, onChange: (Int) -> Unit, tag: String, enabled: Boolean = true) {
    val p = LocalSkin.current.palette
    var picking by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp).alpha(if (enabled) 1f else 0.5f)
        .clickable(enabled = enabled, role = Role.Button) { picking = true }.testTag(tag),
        verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = skinText(SkinFont.Body(15f), p.ink), modifier = Modifier.weight(1f))
        Text("%02d:%02d".format(minutes / 60, minutes % 60), style = skinText(SkinFont.Mono(15f), p.accent))
    }
    if (picking) {
        val state = rememberTimePickerState(minutes / 60, minutes % 60, is24Hour = true)
        TimePickerDialog(onDismissRequest = { picking = false },
            confirmButton = { TextButton({ onChange(state.hour * 60 + state.minute); picking = false }) { Text("好") } },
            dismissButton = { TextButton({ picking = false }) { Text("取消") } },
            title = { Text(title) }) { TimePicker(state) }
    }
}

/**
 * A filter menu (iPhone `Menu` on `skinCardSurface`): shows the choice, or [title] for 「全部…」; the first item clears it.
 */
@Composable
fun RecordFilterMenu(title: String, selection: String, options: List<String>, onSelect: (String) -> Unit, modifier: Modifier = Modifier, tag: String? = null) {
    val p = LocalSkin.current.palette
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        Row(Modifier.fillMaxWidth().defaultMinSize(minHeight = 44.dp).skinCardSurface().clickable(role = Role.Button) { open = true }
            .let { if (tag != null) it.testTag(tag) else it }.padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
            Text(selection.ifEmpty { title }, style = skinText(SkinFont.Title(12f), p.ink), maxLines = 1)
            Text(" ▾", style = skinText(SkinFont.Title(12f), p.ink), modifier = Modifier.semantics { contentDescription = "" })
        }
        DropdownMenu(open, { open = false }) {
            DropdownMenuItem({ Text(title) }, { onSelect(""); open = false })
            options.forEach { option -> DropdownMenuItem({ Text(option) }, { onSelect(option); open = false }) }
        }
    }
}

/** An error line in the iPhone's fixed red (`Palette.red`). */
@Composable
fun RecordError(text: String, tag: String? = null) {
    Text(text, style = skinText(SkinFont.Body(12f), FixedColors.red), modifier = if (tag != null) Modifier.testTag(tag) else Modifier)
}

/** A quiet note under a form. */
@Composable
fun RecordNote(text: String, modifier: Modifier = Modifier) {
    Text(text, style = skinText(SkinFont.Body(11f), LocalSkin.current.palette.sub), modifier = modifier)
}

/** The broker's name read by [BrokerFeeRows]: the viewer's brokers first, then the common ones (iPhone's menu order). */
object BrokerFeeChoices {
    fun of(ownBrokers: List<String>): List<String> {
        val own = ownBrokers.map(SellCosts::brokerKey).filter { it.isNotEmpty() }.toSortedSet().toList()
        val seen = LinkedHashSet<String>()
        (own + SellCosts.presets.map { it.name } + SellCosts.otherBrokers).forEach { seen.add(it) }
        return seen.toList()
    }

    /** 10 → "10", 2.8 → "2.8" ("2,8" in de-DE): no grouping, no trailing zeros, read back by [number] (iPhone `BrokerFeeRows.plain`). */
    fun plain(value: Double): String = plainNumber(value)

    /** A typed fee, read with the phone region's decimal separator ("2,8" is 2.8 in de-DE) (iPhone `BrokerFeeRows.number`). */
    fun number(text: String): Double? = typedNumber(text)
}

/**
 * 券商 with its selling fee (iPhone `BrokerFeeRows`): picking or typing a broker brings in its fee (the viewer's own rate,
 * else the common online rate, else the list price), editable here. The form keeps it with `SellCosts.remember` on save.
 */
@Composable
fun BrokerFeeRows(broker: String, onBroker: (String) -> Unit, rate: FeeRate, onRate: (FeeRate) -> Unit, settings: KeyValueStore,
                  ownBrokers: List<String>, tag: String, placeholder: String = "例如 元大證券", inForm: Boolean = false) {
    val p = LocalSkin.current.palette
    var discountText by remember { mutableStateOf(BrokerFeeChoices.plain(rate.discount)) }
    var minimumText by remember { mutableStateOf(BrokerFeeChoices.plain(rate.minimum)) }
    var menu by remember { mutableStateOf(false) }
    LaunchedEffect(rate) {
        if (BrokerFeeChoices.number(discountText) != rate.discount) discountText = BrokerFeeChoices.plain(rate.discount)
        if (BrokerFeeChoices.number(minimumText) != rate.minimum) minimumText = BrokerFeeChoices.plain(rate.minimum)
    }
    fun pick(value: String) {
        // Typing on (國泰證 → 國泰證券) keeps the typed fee; a different broker's rate replaces it.
        if (SellCosts.rate(broker, settings) != SellCosts.rate(value, settings)) onRate(SellCosts.rate(value, settings))
        onBroker(value)
    }
    Column {
        SkinFormRow(if (inForm) "券商" else "券商（選填）") {
            RecordField(broker, ::pick, placeholder, Modifier.weight(1f), tag = tag)
            Box {
                Text("▾", style = skinText(SkinFont.Title(15f), p.ink), modifier = Modifier.defaultMinSize(36.dp, 44.dp)
                    .clickable(role = Role.Button) { menu = true }.semantics { contentDescription = "選擇券商" }.padding(top = 12.dp, start = 12.dp))
                DropdownMenu(menu, { menu = false }) {
                    BrokerFeeChoices.of(ownBrokers).forEach { name -> DropdownMenuItem({ Text(name) }, { pick(name); menu = false }) }
                }
            }
        }
        if (SellCosts.brokerKey(broker).isNotEmpty()) {
            SkinDivider(seed = 41uL)
            SkinFormRow("賣出手續費折扣") {
                RecordField(discountText, { v -> discountText = v; BrokerFeeChoices.number(v)?.let { if (it != rate.discount) onRate(rate.copy(discount = it)) } },
                    "10", unit = "折", number = true, tag = "$tag-fee-discount")
            }
            SkinFormRow("最低手續費") {
                RecordField(minimumText, { v -> minimumText = v; BrokerFeeChoices.number(v)?.let { if (it != rate.minimum) onRate(rate.copy(minimum = it)) } },
                    "20", unit = "元", number = true, tag = "$tag-fee-minimum")
            }
            Text(SellCosts.rateNote(broker, settings), style = skinText(SkinFont.Body(10f), p.sub), modifier = Modifier.padding(bottom = 6.dp))
        }
    }
}
