package com.sonia.etftogo.ui.member

import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.background
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sonia.etftogo.core.analytics.FeeSavings
import com.sonia.etftogo.core.analytics.PocketReport
import com.sonia.etftogo.core.analytics.ReportCard
import com.sonia.etftogo.core.analytics.ReportPeriod
import com.sonia.etftogo.core.game.YearMonth
import com.sonia.etftogo.core.game.recordYearReport
import com.sonia.etftogo.core.models.MemberFeature
import com.sonia.etftogo.core.support.money
import com.sonia.etftogo.nav.AppRoute
import com.sonia.etftogo.nav.LocalNavigator
import com.sonia.etftogo.ui.design.LocalSkin
import com.sonia.etftogo.ui.design.SkinButton
import com.sonia.etftogo.ui.design.SkinCard
import com.sonia.etftogo.ui.design.SkinFont
import com.sonia.etftogo.ui.design.SkinPage
import com.sonia.etftogo.ui.design.SkinSection
import com.sonia.etftogo.ui.design.SkinSegmented
import com.sonia.etftogo.ui.design.ToolPageHeader
import com.sonia.etftogo.ui.design.palette
import com.sonia.etftogo.ui.design.skinText
import com.sonia.etftogo.ui.records.RecordToggleRow
import com.sonia.etftogo.ui.shell.LocalAppStore
import kotlinx.coroutines.launch
import java.time.Instant

/** Which report the screen shows (iPhone `ReportTab`). */
enum class ReportTab(val title: String, val heading: String) {
    MONTH("月報", "怪獸月報"), YEAR("年報", "怪獸年報"), YEAR_TO_DATE("今年到目前", "今年到目前");
}

/** 怪獸月報's rules and words (iPhone `PocketReportView`, `ReportSettings`, `ReportCardView` statics). */
object ReportRules {
    const val showDividendsKey = "reportShowDividends"
    const val levelLabel = "目前等級"
    const val feeLabel = "費用比較（估算）"
    const val brand = "存股獸"

    fun lastMonth(now: Instant): YearMonth = YearMonth.of(now).previous()
    fun lastYear(now: Instant): Int = YearMonth.of(now).year - 1

    fun period(tab: ReportTab, month: YearMonth, year: Int, now: Instant): ReportPeriod = when (tab) {
        ReportTab.MONTH -> ReportPeriod.Month(month)
        ReportTab.YEAR -> ReportPeriod.Year(year)
        ReportTab.YEAR_TO_DATE -> ReportPeriod.YearToDate(YearMonth.of(now).year)
    }

    /** The card's 定期定額 line: a month says whether there was one; a longer card counts the months. */
    fun dcaText(card: ReportCard, isMonth: Boolean) = if (isMonth) (if (card.dcaMonths > 0) "有做到" else "沒有紀錄") else "${card.dcaMonths} 個月"

    /** 顯示領息金額: on until it is switched off. */
    fun showDividends(raw: String?) = raw != "false"
}

/**
 * 怪獸月報／年報 (iPhone `PocketReportView`, 怪獸會員): one card of what the person did and received in a period, never what
 * the holdings are worth, cost or gained. iPhone's 「分享」 hands the share sheet a picture of the card; Android saves
 * the picture (PNG, drawn on the phone) where the person picks, through the Storage Access Framework's CreateDocument
 * (https://developer.android.com/training/data-storage/shared/documents-files).
 */
@Composable
fun ReportScreen() {
    val store = LocalAppStore.current
    val data = store.data
    val nav = LocalNavigator.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val p = LocalSkin.current.palette
    val portfolio by data.portfolio.collectAsStateWithLifecycle()
    val access by store.membership.access.collectAsStateWithLifecycle()
    val now = remember { data.now() }
    var tab by remember { mutableStateOf(ReportTab.MONTH) }
    var month by remember { mutableStateOf(ReportRules.lastMonth(now)) }
    var year by remember { mutableIntStateOf(ReportRules.lastYear(now)) }
    var showDividends by remember { mutableStateOf(ReportRules.showDividends(data.settings.getString(ReportRules.showDividendsKey))) }
    var picture by remember { mutableStateOf<Bitmap?>(null) }
    val layer = rememberGraphicsLayer()
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/png")) { uri ->
        val bitmap = picture ?: return@rememberLauncherForActivityResult
        if (uri != null) runCatching { context.contentResolver.openOutputStream(uri, "wt")!!.use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) } }
    }

    SkinPage(testTag = "report") {
        ToolPageHeader("REPORT", "怪獸月報／年報", "這段時間領了多少息、做到哪些習慣")
        MemberLock(MemberFeature.REPORT, preview = {
            ReportCardView(ReportCard("2026 年 10 月", 3_200.0, 1, 1, 2, 5, 180, listOf("領息 2 筆，來自 2 檔。")), ReportTab.MONTH.heading, true, true)
        }) {
            val feeSavings = FeeSavings.decode(data.settings.getString(FeeSavings.key)?.toByteArray())
            val period = ReportRules.period(tab, month, year, now)
            val card = PocketReport.make(period, portfolio, now, showDividends, feeSavings)
            SkinSegmented(ReportTab.entries, tab, { tab = it }, title = { it.title }, tag = { "report-tab-${it.name.lowercase()}" })
            if (tab != ReportTab.YEAR_TO_DATE) {
                val earliest = PocketReport.earliestMonth(portfolio, now)
                val canGoBack = earliest?.let { if (tab == ReportTab.MONTH) it < month else it.year < year } ?: false
                val canGoForward = if (tab == ReportTab.MONTH) month < ReportRules.lastMonth(now) else year < ReportRules.lastYear(now)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Arrow("‹", if (tab == ReportTab.MONTH) "上一個月" else "上一年", canGoBack, "report-previous") {
                        if (tab == ReportTab.MONTH) month = month.previous() else year -= 1
                    }
                    Text(period.title(now), style = skinText(SkinFont.Title(17f), p.ink), textAlign = TextAlign.Center,
                        modifier = Modifier.weight(1f).testTag("report-period"))
                    Arrow("›", if (tab == ReportTab.MONTH) "下一個月" else "下一年", canGoForward, "report-next") {
                        if (tab == ReportTab.MONTH) month = month.next() else year += 1
                    }
                }
            }
            // The card, recorded into a layer as it is drawn, so 儲存圖片 saves exactly what is on screen.
            Box(Modifier.fillMaxWidth().drawWithContent { layer.record { this@drawWithContent.drawContent() }; drawLayer(layer) }
                .background(p.page).testTag("report-card")) {
                ReportCardView(card, tab.heading, tab == ReportTab.MONTH, showDividends)
            }
            // A member opening a past year's 年報 counts toward 怪獸年報 (once per year).
            LaunchedEffect(tab, year) {
                if (tab == ReportTab.YEAR && year < YearMonth.of(now).year) data.updateGame { it.recordYearReport(year).first }
            }
            SkinSection {
                RecordToggleRow("顯示領息金額", showDividends, {
                    showDividends = it; data.settings.putString(ReportRules.showDividendsKey, if (it) "true" else "false")
                }, tag = "report-show-dividends")
                Text("關掉後，畫面上的卡片和分享的圖片都不會出現領息金額與筆數。", style = skinText(SkinFont.Body(11f), p.sub), modifier = Modifier.padding(top = 2.dp))
                SkinButton("儲存圖片", onClick = {
                    scope.launch {
                        picture = layer.toImageBitmap().asAndroidBitmap()
                        save.launch("存股獸${tab.heading}-${card.title.replace(" ", "")}.png")
                    }
                }, stretch = true, modifier = Modifier.padding(vertical = 12.dp).testTag("report-share"))
            }
            if (tab == ReportTab.MONTH && (access.aiOnSale || access.hasAI)) {
                SkinButton("怪獸戰報", onClick = { nav.push(AppRoute.PocketNarrative(month.key)) }, primary = false, stretch = true,
                    modifier = Modifier.testTag("report-narrative"))
            }
        }
        Text("只整理你記下的領息與習慣，不含市值與損益。圖片在手機上產生，不會上傳。", style = skinText(SkinFont.Body(11f), p.sub),
            modifier = Modifier.testTag("report-note"))
    }
}

@Composable
private fun Arrow(text: String, label: String, enabled: Boolean, tag: String, onClick: () -> Unit) {
    val p = LocalSkin.current.palette
    Box(Modifier.size(44.dp).alpha(if (enabled) 1f else 0.3f).clickable(enabled = enabled, onClick = onClick)
        .semantics { contentDescription = label }.testTag(tag), contentAlignment = Alignment.Center) {
        Text(text, style = skinText(SkinFont.Title(22f), p.accent))
    }
}

/** The report card (iPhone `ReportCardView`): dividends received, habits kept, cards collected and the level. */
@Composable
fun ReportCardView(card: ReportCard, heading: String, isMonth: Boolean, showDividends: Boolean) {
    val p = LocalSkin.current.palette
    SkinCard {
        Column(Modifier.padding(vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(heading, style = skinText(SkinFont.Mono(11f), p.sub), modifier = Modifier.testTag("report-heading"))
                Text(card.title, style = skinText(SkinFont.Title(24f), p.ink), modifier = Modifier.testTag("report-title"))
            }
            if (showDividends) {
                Column(Modifier.testTag("report-dividends"), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("領息", style = skinText(SkinFont.Mono(11f), p.sub))
                    Text("${money(card.dividends)} 元", style = skinText(SkinFont.Big(40f), p.ink), maxLines = 1)
                }
            }
            Spacer(Modifier.fillMaxWidth().height(1.dp).background(p.line))
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                @Composable fun row(title: String, value: String, tag: String) = Row(Modifier.fillMaxWidth().testTag(tag)) {
                    Text(title, style = skinText(SkinFont.Body(14f), p.sub), modifier = Modifier.weight(1f))
                    Text(value, style = skinText(SkinFont.Title(16f), p.ink))
                }
                row("定期定額", ReportRules.dcaText(card, isMonth), "report-dca")
                row("對帳", "${card.reconciles} 次", "report-reconciles")
                row("新收集的圖鑑卡", "${card.newDexCards} 張", "report-dex")
                row(ReportRules.levelLabel, "LV.${card.level}", "report-level")
                card.xpEarned?.let { row("獲得經驗", "+$it", "report-xp") }
                if (showDividends) card.feeSavings?.let { row(ReportRules.feeLabel, "一年少付約 ${money(it.toDouble())} 元", "report-fee-savings") }
            }
            card.notes.forEach { Text(it, style = skinText(SkinFont.Body(13f), p.sub)) }
            Text(ReportRules.brand, style = skinText(SkinFont.Mono(11f), p.dim), textAlign = TextAlign.End,
                modifier = Modifier.fillMaxWidth().testTag("report-brand"))
        }
    }
}

