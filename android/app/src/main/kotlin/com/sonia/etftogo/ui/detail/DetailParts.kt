package com.sonia.etftogo.ui.detail

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.sonia.etftogo.AppStore
import com.sonia.etftogo.core.sources.IssuerDirectory
import com.sonia.etftogo.core.support.AppDataError
import com.sonia.etftogo.data.market.HoldingsClient
import com.sonia.etftogo.ui.design.FixedColors
import com.sonia.etftogo.ui.design.LocalSkin
import com.sonia.etftogo.ui.design.SkinDivider
import com.sonia.etftogo.ui.design.SkinFont
import com.sonia.etftogo.ui.design.SkinFormRow
import com.sonia.etftogo.ui.design.SkinSeed
import com.sonia.etftogo.ui.design.Spacing
import com.sonia.etftogo.ui.design.palette
import com.sonia.etftogo.ui.design.skinText

/** `DetailRow`s with the skin's divider between them (iPhone `DetailRows`). */
@Composable
fun ColumnScope.DetailRows(rows: List<DetailRow>) {
    val p = LocalSkin.current.palette
    rows.forEachIndexed { index, row ->
        if (index > 0) SkinDivider(seed = index.toULong())
        SkinFormRow(row.title, subtitle = row.note) {
            Text(row.value, style = skinText(SkinFont.Body(14f), p.ink), textAlign = TextAlign.End)
        }
    }
}

/** A quiet text link at least 48dp tall (the iPhone's plain `NavigationLink` with a mono label and 「›」). */
@Composable
internal fun MonoLink(text: String, modifier: Modifier = Modifier, size: Float = 12f, onClick: () -> Unit) {
    val p = LocalSkin.current.palette
    Row(modifier.defaultMinSize(minHeight = Spacing.touch).clickable(role = Role.Button, onClick = onClick), verticalAlignment = Alignment.CenterVertically) {
        Text(text, style = skinText(SkinFont.Mono(size), p.ink))
    }
}

/** A failure line in the fixed red (iPhone `Palette.red`). */
@Composable
internal fun ErrorText(text: String, modifier: Modifier = Modifier) {
    Text(text, style = skinText(SkinFont.Body(12f), FixedColors.red), modifier = modifier)
}

@Composable
internal fun SubText(text: String, size: Float = 12f, modifier: Modifier = Modifier) {
    Text(text, style = skinText(SkinFont.Body(size), LocalSkin.current.palette.sub), modifier = modifier)
}

@Composable
internal fun Lines(content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
}

/** Seeds for dividers keyed by text, as iPhone `SkinSeed.of`. */
internal fun seed(text: String): ULong = SkinSeed.of(text)

// MARK: - Store helpers (iPhone App/Member/HoldingsClient.swift `PortfolioStore` extension)

/** Downloads happen by themselves only outside UI tests (iPhone `OfficialPriceHistory.automatic`). */
internal val AppStore.automatic: Boolean get() = !args.testing

internal fun AppStore.isBondFund(symbol: String): Boolean = IssuerDirectory.isBondFund(symbol, market.fund(symbol)?.fundType)

internal fun AppStore.holdingsSupported(symbol: String): Boolean =
    HoldingsClient.isSupported(symbol, market.name(symbol), market.fund(symbol)?.fundType)

/** 更新成分股 (iPhone `refreshComponents`): throws with the words to show. */
internal suspend fun AppStore.refreshComponents(symbol: String) {
    if (isBondFund(symbol)) throw AppDataError(IssuerDirectory.bondFund)
    if (market.forcedOffline) throw AppDataError("目前沒有網路，先顯示上次的成分股。")
    val snapshot = holdings.components(symbol, market.name(symbol), market.fund(symbol)?.fundType)
    data.saveComponents(snapshot)?.let { throw AppDataError(it) }
}

// MARK: - Outside pages

/**
 * 看即時價 (iPhone `SafariSheet`, an in-app Safari): a Custom Tab, the in-app browser Android offers. A Custom Tab is an
 * ACTION_VIEW intent with extras, so a browser without Custom Tabs support simply opens the page itself; only a phone
 * with no browser at all gets nothing (then a plain ACTION_VIEW is tried once more and the failure ignored).
 */
fun openInAppBrowser(context: Context, url: String) {
    val uri = Uri.parse(url)
    try {
        CustomTabsIntent.Builder().setShowTitle(true).build().launchUrl(context, uri)
    } catch (_: ActivityNotFoundException) {
        try { context.startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: ActivityNotFoundException) {}
    }
}

/** An outside link the iPhone opens with `Link` (the system browser). */
fun openExternal(context: Context, url: String) {
    try { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) } catch (_: ActivityNotFoundException) {}
}

/** The system share sheet with plain text (iPhone `ShareLink(item:)`). */
fun shareText(context: Context, text: String) {
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
    try { context.startActivity(Intent.createChooser(send, null)) } catch (_: ActivityNotFoundException) {}
}
