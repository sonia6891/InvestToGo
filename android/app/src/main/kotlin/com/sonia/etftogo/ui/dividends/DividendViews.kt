package com.sonia.etftogo.ui.dividends

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.sonia.etftogo.core.game.DividendHarvest
import com.sonia.etftogo.core.game.DividendReceipt
import com.sonia.etftogo.core.models.Dividend
import com.sonia.etftogo.core.models.DividendStatus
import com.sonia.etftogo.core.support.money
import com.sonia.etftogo.core.support.shown
import com.sonia.etftogo.core.support.ymdText
import com.sonia.etftogo.data.AppSettings
import com.sonia.etftogo.ui.design.LocalSkin
import com.sonia.etftogo.ui.design.SkinCard
import com.sonia.etftogo.ui.design.SkinFont
import com.sonia.etftogo.ui.design.SkinHeadingMark
import com.sonia.etftogo.ui.design.SkinPalette
import com.sonia.etftogo.ui.design.SkinTag
import com.sonia.etftogo.ui.design.palette
import com.sonia.etftogo.ui.design.skinCardSurface
import com.sonia.etftogo.ui.design.skinText
import com.sonia.etftogo.AppStore
import com.sonia.etftogo.ui.shell.LocalAppStore
import java.time.Instant
import kotlin.math.roundToInt

/** 隱藏金額 (iPhone `@AppStorage("hideAmounts")`). */
internal fun AppStore.amountsHidden(): Boolean = data.settings.getBool(AppSettings.Keys.hideAmounts)

/** The skin colour a dividend status is tagged in: received in the accent, announced in ink, estimated quieter (iPhone `dividendStatusTone`). */
internal fun SkinPalette.status(status: DividendStatus): Color = when (status) {
    DividendStatus.PAID -> accent
    DividendStatus.ANNOUNCED -> ink
    DividendStatus.ESTIMATED -> sub
}

/** A section title with the skin's mark and an optional line under it (iPhone `SectionHeading`). */
@Composable
internal fun SectionHeading(title: String, modifier: Modifier = Modifier, subtitle: String? = null) {
    val p = LocalSkin.current.palette
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SkinHeadingMark()
            Text(title, style = skinText(SkinFont.Title(16f), p.ink))
        }
        if (subtitle != null) Text(subtitle, style = skinText(SkinFont.Body(12f), p.sub))
    }
}

/** A small text link at least 44dp tall (iPhone's 「查看全部 ›」, 「全部 ›」). */
@Composable
internal fun SmallLink(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, color: Color? = null, description: String? = null) {
    val p = LocalSkin.current.palette
    Box(modifier.defaultMinSize(minWidth = 44.dp, minHeight = 44.dp).clickable(role = Role.Button, onClick = onClick)
        .then(if (description != null) Modifier.semantics { contentDescription = description } else Modifier),
        contentAlignment = Alignment.CenterEnd) {
        Text(text, style = skinText(SkinFont.Title(12f), color ?: p.ink))
    }
}

/**
 * A dividend record as a row of the lists (配息紀錄, 近期配息, 年度配息統計; iPhone `DividendAccentRow`): code and name,
 * the day and what happened, its status as the skin's tag and the amount, on the skin's card.
 */
@Composable
internal fun DividendAccentRow(item: Dividend, hidden: Boolean, onClick: () -> Unit) {
    val store = LocalAppStore.current
    val p = LocalSkin.current.palette
    Row(Modifier.fillMaxWidth().skinCardSurface().clickable(role = Role.Button, onClick = onClick).defaultMinSize(minHeight = 44.dp)
        .padding(horizontal = 14.dp, vertical = 10.dp).testTag("dividend-row-${item.id.routeID()}"),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(item.symbol, style = skinText(SkinFont.Title(14f), p.ink))
                Text(store.data.name(item.symbol), style = skinText(SkinFont.Body(13f), p.ink), maxLines = 1)
            }
            Text("${ymdText(item.date)} ${dividendVerb(item)}", style = skinText(SkinFont.Body(11f), p.sub))
        }
        SkinTag(item.status.rawValue, tint = p.status(item.status))
        Text("${shown(money(item.amount), hidden)} 元", style = skinText(SkinFont.Mono(13f), p.ink), maxLines = 1)
        Text("›", style = skinText(SkinFont.Mono(14f), p.sub), modifier = Modifier.clearAndSetSemantics {})
    }
}

/** 股息收成 (iPhone `PortfolioStore.dividendHarvest`): only received records count. */
internal fun harvestReport(dividends: List<Dividend>, now: Instant): DividendHarvest.Report =
    DividendHarvest.report(dividends.filter { it.status == DividendStatus.PAID }.map { DividendReceipt(it.symbol, it.date, it.amount) }, now)

/**
 * 配息頁的「股息收成」區塊 (iPhone `HarvestSection`): the harvest so far, the way to the next milestone and each code's part.
 * Before anything is received, one sentence and no NT$ 0.
 */
@Composable
internal fun HarvestSection(dividends: List<Dividend>, hidden: Boolean) {
    val store = LocalAppStore.current
    val p = LocalSkin.current.palette
    val report = harvestReport(dividends, store.data.now())
    SkinCard(Modifier.testTag("dividend-harvest")) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("股息收成", style = skinText(SkinFont.Title(14f), p.ink))
            if (report.hasHarvest) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("累積收成", style = skinText(SkinFont.Mono(11f), p.sub))
                    Text("NT$ ${shown(money(report.totalReceived), hidden)}", style = skinText(SkinFont.Big(28f), p.ink), maxLines = 1)
                }
                HarvestBar(report.milestoneFraction, p)
                Text("再領約 NT$ ${shown(money(report.milestoneShortfall), hidden)} 元配息，收成就到 NT$ ${money(report.nextMilestone)} 元。",
                    style = skinText(SkinFont.Body(12f), p.sub))
                if (report.contributions.isNotEmpty()) {
                    Box(Modifier.fillMaxWidth().height(1.dp).background(p.line).clearAndSetSemantics {})
                    report.contributions.forEach { item ->
                        val percent = (item.fraction * 100).roundToInt()
                        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp).clearAndSetSemantics {
                            contentDescription = "${item.symbol}，累積收成 NT$ ${money(item.amount)} 元，比例 $percent%"
                        }, verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(item.symbol, style = skinText(SkinFont.Big(15f), p.ink), maxLines = 1)
                                Text(store.data.name(item.symbol), style = skinText(SkinFont.Body(11f), p.sub), maxLines = 1)
                            }
                            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text("NT$ ${shown(money(item.amount), hidden)}", style = skinText(SkinFont.Mono(13f), p.ink))
                                Text("$percent%", style = skinText(SkinFont.Mono(11f), p.sub))
                            }
                        }
                    }
                }
            } else {
                Text("還沒有入帳的配息。配息入帳後，這裡會一點一點累積你的收成。", style = skinText(SkinFont.Body(13f), p.sub))
            }
        }
    }
}

/** 里程碑進度條: a line-coloured capsule filled in the accent, at least 6dp once there is anything. */
@Composable
private fun HarvestBar(fraction: Double, p: SkinPalette) {
    Layout(content = {
        Box(Modifier.background(p.line, CircleShape))
        Box(Modifier.background(p.accent, CircleShape))
    }, modifier = Modifier.fillMaxWidth().height(6.dp).clearAndSetSemantics {}) { measurables, constraints ->
        val width = constraints.maxWidth
        val height = constraints.maxHeight
        val fill = if (fraction > 0) maxOf(6.dp.roundToPx(), (width * minOf(1.0, fraction)).roundToInt()) else 0
        val back = measurables[0].measure(androidx.compose.ui.unit.Constraints.fixed(width, height))
        val front = measurables[1].measure(androidx.compose.ui.unit.Constraints.fixed(minOf(fill, width), height))
        layout(width, height) { back.place(0, 0); front.place(0, 0) }
    }
}

/** A gap of [width] in a row, for the iPhone's `Spacer(minLength:)`. */
@Composable
internal fun Gap(width: Int) = Box(Modifier.width(width.dp))
