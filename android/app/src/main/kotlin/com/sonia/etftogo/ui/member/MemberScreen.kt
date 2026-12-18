package com.sonia.etftogo.ui.member

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sonia.etftogo.billing.MembershipProducts
import com.sonia.etftogo.billing.PlanChange
import com.sonia.etftogo.billing.PlanQuote
import com.sonia.etftogo.core.design.SkinArtName
import com.sonia.etftogo.core.models.MemberOpenCopy
import com.sonia.etftogo.nav.AppRoute
import com.sonia.etftogo.ui.design.AppSkins
import com.sonia.etftogo.ui.design.LocalGameBarSpace
import com.sonia.etftogo.ui.design.LocalSkin
import com.sonia.etftogo.ui.design.SkinButton
import com.sonia.etftogo.ui.design.SkinCard
import com.sonia.etftogo.ui.design.SkinChip
import com.sonia.etftogo.ui.design.SkinDivider
import com.sonia.etftogo.ui.design.SkinFont
import com.sonia.etftogo.ui.design.SkinImage
import com.sonia.etftogo.ui.design.SkinLinkRow
import com.sonia.etftogo.ui.design.SkinPage
import com.sonia.etftogo.ui.design.SkinSectionHeading
import com.sonia.etftogo.ui.design.SkinTag
import com.sonia.etftogo.ui.design.Spacing
import com.sonia.etftogo.ui.design.cardShape
import com.sonia.etftogo.ui.design.onFill
import com.sonia.etftogo.ui.design.palette
import com.sonia.etftogo.ui.design.skinCardSurface
import com.sonia.etftogo.ui.design.skinShape
import com.sonia.etftogo.ui.design.skinText
import com.sonia.etftogo.ui.shell.LocalAppStore
import kotlinx.coroutines.launch

/** The activity behind a composable (Play's purchase sheet needs one). */
private tailrec fun Context.activity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.activity()
    else -> null
}

/**
 * 訂閱方案 (iPhone `MemberView`, feature guide 7.2–7.6): the mascot and 怪獸會員, 前 7 天全開 while it runs, 怪獸會員，我能幫你做這些,
 * 月繳／年繳, the plan cards with Google Play's prices, the table of what each plan has, the tools, and the main button
 * with the renewal line, 恢復購買, 管理訂閱, 條款 and 隱私權 fixed at the bottom.
 *
 * [lockedOut] is the paywall (iPhone `MemberView(lockedOut: true)`): the paywall card on top (「嗚…免費 7 天結束了」, or
 * 「嗚…會員到期了」 for a lapsed member: 挽回), no banner, no tools, no way into 外觀主題, and 「帳號與資料」 with [onAccount] and
 * [onBackup]. [onOpen] opens a route from the page (外觀主題, a tool); ignored when locked out.
 */
@Composable
fun MemberScreen(
    initialPlan: MemberPage.Plan = MemberPage.Plan.POCKET,
    lockedOut: Boolean = false,
    onOpen: (AppRoute) -> Unit = {},
    onAccount: () -> Unit = {},
    onBackup: () -> Unit = {},
) {
    val store = LocalAppStore.current
    val membership = store.membership
    val billing = membership.billing
    val access by membership.access.collectAsStateWithLifecycle()
    val playQuotes by billing.quotes.collectAsStateWithLifecycle()
    val loading by billing.loading.collectAsStateWithLifecycle()
    val failed by billing.failed.collectAsStateWithLifecycle()
    val message by billing.message.collectAsStateWithLifecycle()
    val skin = LocalSkin.current
    val p = skin.palette
    val uri = LocalUriHandler.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val demoStore = store.args.has("--demo-store")

    var plan by rememberSaveable { mutableStateOf(initialPlan) }
    var period by rememberSaveable { mutableStateOf(if (store.args.has("--demo-monthly")) MemberPage.Period.MONTHLY else MemberPage.Period.YEARLY) }
    var picked by rememberSaveable { mutableStateOf(false) }
    val owned = access.entitlement.owned

    // Prices from Play; the store pictures use the list prices. While Play has not answered the list price is a label only.
    val quotes = if (demoStore) (if (store.args.demoIntro) MemberPage.introDemo else MemberPage.listPrice) else playQuotes
    fun quote(id: String): PlanQuote? = quotes[id]
    fun labelQuote(id: String): PlanQuote? = quotes[id] ?: if (loading || (!failed && playQuotes.isEmpty())) MemberPage.listPrice[id] else null

    // A member opens on the plan they hold (iPhone `selectHeld`), until they pick one themselves.
    LaunchedEffect(owned) {
        if (picked) return@LaunchedEffect
        val held = PlanChange.heldProduct(owned) ?: return@LaunchedEffect
        val tier = if (held in MembershipProducts.ai) MemberPage.Plan.AI else MemberPage.Plan.POCKET
        if (plan != MemberPage.Plan.AI || tier == MemberPage.Plan.AI) plan = tier
        if (plan == tier) period = if (held in MembershipProducts.yearly) MemberPage.Period.YEARLY else MemberPage.Period.MONTHLY
    }
    LaunchedEffect(Unit) { if (playQuotes.isEmpty() && !loading) billing.loadProducts() }

    val showsAI = access.showsAIPlan || demoStore
    val chosen = if (plan == MemberPage.Plan.AI && !showsAI) MemberPage.Plan.POCKET else plan
    val yearlyHeld = owned.any { it in MembershipProducts.yearly }
    val showsPeriods = MemberPage.showsPeriods(MembershipProducts.yearly.any { it in playQuotes } || yearlyHeld, demoStore)
    val shownPeriod = if (showsPeriods) period else MemberPage.Period.MONTHLY
    fun offer(item: MemberPage.Plan): String {
        val yearly = item.product(MemberPage.Period.YEARLY)
        val available = yearly in playQuotes || yearly in owned || demoStore
        return MemberPage.offer(item.product(MemberPage.Period.MONTHLY), yearly, shownPeriod, available)
    }
    val save = run {
        val m = quote(chosen.product(MemberPage.Period.MONTHLY)); val y = quote(chosen.product(MemberPage.Period.YEARLY))
        if (m != null && y != null) MemberPage.savePercent(m.price, y.price) else null
    }
    val buying = offer(chosen)
    val ownsOffer = buying in owned
    val buyDisabled = ownsOffer || (buying !in playQuotes && !demoStore)

    Column(Modifier.fillMaxSize()) {
        val barSpace = LocalGameBarSpace.current
        CompositionLocalProvider(LocalGameBarSpace provides 0.dp) {
            SkinPage(Modifier.weight(1f), testTag = if (lockedOut) "member-page-locked" else "member-page") {
                Header(access.isMember, access.entitlement.isAIMember)
                if (lockedOut) { PaywallCard(membership.wasMember, showsAI); BasicEntry() } else OpenBanner()
                Perks(lockedOut, onOpen)
                if (showsAI) AIPerks()
                // 月繳／年繳 and the plans.
                if (showsPeriods) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
                        MemberPage.Period.entries.forEach { each ->
                            SkinChip(MemberPage.periodTitle(each, save), selected = period == each,
                                onClick = { period = each; picked = true }, modifier = Modifier.testTag("member-period-${each.rawValue}"))
                        }
                    }
                }
                val items = MemberPage.Plan.entries.filter { it == MemberPage.Plan.POCKET || showsAI }
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    items.forEach { item ->
                        PlanCard(item, selected = chosen == item, held = item.products.any { it in owned }, paired = items.size > 1,
                            quote = labelQuote(offer(item)), live = quote(offer(item)) != null, loading = loading,
                            modifier = Modifier.weight(1f).fillMaxHeight()) { plan = item; picked = true }
                    }
                }
                if (MemberPage.showsRetry(failed, loading, demoStore)) {
                    SkinButton("再試一次", onClick = { scope.launch { billing.loadProducts() } }, primary = false,
                        modifier = Modifier.align(Alignment.CenterHorizontally).testTag("member-retry"))
                }
                Text(MemberPage.iPhoneNote, style = skinText(SkinFont.Body(12f), p.sub), modifier = Modifier.testTag("member-iphone-note"))
                CompareTable(showsAI)
                if (lockedOut) {
                    AccountSection(onAccount, onBackup)
                } else {
                    if (access.seesAsMember || access.openNow) ToolList(onOpen)
                    if (access.showsAIPlan || access.hasAI) AIToolList(access.hasAI, onOpen)
                }
            }
        }
        // The main button, its price and renewal line and the links stay on screen above the bottom bar.
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(top = 10.dp, bottom = 6.dp + barSpace),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            SkinButton(MemberPage.buyTitle(chosen.title, buying in MembershipProducts.yearly, ownsOffer),
                onClick = { if (!demoStore) context.activity()?.let { store.lock.expectSystemPrompt(within = java.time.Duration.ofSeconds(30)); billing.purchase(it, buying) } },
                enabled = !buyDisabled, stretch = true, modifier = Modifier.testTag("member-buy"))
            Text(MemberPage.finePrint(chosen.title, quote(buying)), style = skinText(SkinFont.Body(11f), p.sub), textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().testTag("member-renews"))
            if (access.isMember) {
                SkinButton("管理訂閱", onClick = { uri.openUri(MemberPage.manageUrl(PlanChange.heldProduct(owned))) }, primary = false,
                    modifier = Modifier.testTag("member-manage"))
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                val link = skinText(SkinFont.Mono(12f), p.sub)
                FooterLink("恢復購買", "member-restore") { scope.launch { billing.restore() } }
                Text("·", style = link)
                FooterLink("條款", "member-terms") { uri.openUri(MemberPage.terms) }
                Text("·", style = link)
                FooterLink("隱私權", "member-privacy") { uri.openUri(MemberPage.privacy) }
                Text("·", style = link)
                Text("隨時可取消", style = link)
            }
        }
    }

    message?.let { text ->
        AlertDialog(
            onDismissRequest = billing::clearMessage,
            confirmButton = { TextButton(onClick = billing::clearMessage) { Text("知道了") } },
            title = { Text("怪獸會員") },
            text = { Text(text) },
        )
    }
}

@Composable
private fun FooterLink(title: String, tag: String, onClick: () -> Unit) {
    Box(Modifier.defaultMinSize(minWidth = Spacing.touch, minHeight = Spacing.touch).clickable(role = Role.Button, onClick = onClick).testTag(tag),
        contentAlignment = Alignment.Center) {
        Text(title, style = skinText(SkinFont.Mono(12f), LocalSkin.current.palette.sub))
    }
}

@Composable
private fun Header(member: Boolean, ai: Boolean) {
    val p = LocalSkin.current.palette
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        SkinImage(SkinArtName.POCKET, Modifier.size(90.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("怪獸會員", style = skinText(SkinFont.Title(30f), p.ink), modifier = Modifier.semantics { heading() })
            Text(MemberPage.subtitle, style = skinText(SkinFont.Body(13f), p.sub))
            if (member) SkinTag(MemberPage.tag(member = true, ai = ai))
        }
    }
}

/** 前 7 天全開 while it runs for someone who is not a member (iPhone `openBanner`, `member-open-days`). */
@Composable
private fun OpenBanner() {
    val membership = LocalAppStore.current.membership
    val access by membership.access.collectAsStateWithLifecycle()
    val p = LocalSkin.current.palette
    val line = MemberPage.openBanner(access.open, access.openNow, access.isMember, access.demoMember || access.developer,
        access.entitlement.answered || access.skipsAnswer) ?: return
    SkinCard(Modifier.testTag("member-open-days").semantics(mergeDescendants = true) {}) {
        Text(line, style = skinText(SkinFont.Title(14f), p.ink))
        access.open.end?.let { Text(MemberPage.openEnds(MemberOpenCopy.endText(it)), style = skinText(SkinFont.Body(11f), p.sub)) }
    }
}

/** The paywall's card: the 7 days are over (or, 挽回, the membership lapsed), a plan brings the app back. */
@Composable
private fun PaywallCard(wasMember: Boolean, ai: Boolean) {
    val p = LocalSkin.current.palette
    SkinCard(Modifier.testTag("member-paywall-card").semantics(mergeDescendants = true) { heading() }) {
        Text(MemberPage.paywallTitle(wasMember), style = skinText(SkinFont.Title(18f), p.ink))
        Text(MemberOpenCopy.paywallLead(ai), style = skinText(SkinFont.Body(13f), p.sub), modifier = Modifier.padding(top = 6.dp))
    }
}

/**
 * 「先用基本版」 under the paywall's card (使用者 2026-12-19: 7 天到了不鎖整個 App): the records, the holdings, the dividends
 * and the reminders stay free; the member tools and themes wait for a plan. iPhone `basicEntry`.
 */
@Composable
private fun BasicEntry() {
    val p = LocalSkin.current.palette
    val membership = LocalAppStore.current.membership
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        SkinButton(MemberOpenCopy.basic, onClick = { membership.chooseBasic() }, primary = false, modifier = Modifier.testTag("member-basic"))
        Text(MemberOpenCopy.basicNote, style = skinText(SkinFont.Body(11f), p.sub))
    }
}

@Composable
private fun Perks(lockedOut: Boolean, onOpen: (AppRoute) -> Unit) {
    val skin = LocalSkin.current
    SkinSectionHeading(MemberPage.perksTitle)
    MemberPage.perks(AppSkins.all.size).forEach { perk ->
        val opens = perk.id == MemberPage.skinsPerk && !lockedOut
        val tag = if (opens) "member-skins" else "member-perk-${perk.id}"
        PerkCard(perk, tag, onClick = if (opens) { { onOpen(AppRoute.Skins) } } else null, trailing = if (opens) "目前：${skin.name}" else null)
    }
}

/** 會員＋AI：怪獸會員全部，再加這 7 個 AI 幫手 (iPhone `aiPerks`): every AI tool, in the same cards as 怪獸會員's perks ([MemberPage.aiPerks]). */
@Composable
private fun AIPerks() {
    SkinSectionHeading(MemberPage.aiPerksTitle)
    MemberPage.aiPerks().forEach { perk -> PerkCard(perk, "member-ai-perk-${perk.id}") }
}

/** One perk: its title and line, and for 外觀 the skin worn now and a way to 外觀主題 ([onClick], [trailing]). */
@Composable
private fun PerkCard(perk: MemberPage.Perk, tag: String, onClick: (() -> Unit)? = null, trailing: String? = null) {
    val p = LocalSkin.current.palette
    SkinCard(Modifier.testTag(tag).then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
        .semantics(mergeDescendants = true) {}) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(perk.title, style = skinText(SkinFont.Title(15f), p.ink))
                Text(perk.line, style = skinText(SkinFont.Body(12f), p.sub))
            }
            if (trailing != null) {
                Text(trailing, style = skinText(SkinFont.Body(11f), p.sub))
                Text(" ›", style = skinText(SkinFont.Title(18f), p.sub))
            }
        }
    }
}

@Composable
private fun PlanCard(
    item: MemberPage.Plan,
    selected: Boolean,
    held: Boolean,
    paired: Boolean,
    quote: PlanQuote?,
    live: Boolean,
    loading: Boolean,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    val skin = LocalSkin.current
    val p = skin.palette
    val text = if (selected) skin.onFill(skin.colors.accent) else p.ink
    val detail = if (selected) skin.onFill(skin.colors.accent) else p.sub
    val shape = skin.cardShape(16f, 11uL)
    val surface = if (selected) Modifier.skinShape(shape, fill = p.accent, stroke = p.ink) else Modifier.skinCardSurface()
    Column(
        modifier.then(surface).clickable(role = Role.RadioButton, onClick = onClick).semantics { this.selected = selected; contentDescription = item.detail }
            .padding(14.dp).testTag("member-plan-${item.rawValue}"),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (held) SkinTag("目前方案") else if (item == MemberPage.Plan.POCKET && paired) SkinTag("推薦")
        Text(item.title, style = skinText(SkinFont.Title(15f), text))
        if (paired) Text(MemberPage.planNote(item), style = skinText(SkinFont.Body(11f), detail), modifier = Modifier.testTag("member-plan-note-${item.rawValue}"))
        if (quote != null) {
            // The list price is a label while Play is asked; Play's own text replaces it.
            val intro = quote.intro.takeIf { live }
            if (intro != null) {
                // Play's new-subscriber offer: its price for the first period, and the full price after it, both plain.
                Column(Modifier.semantics(mergeDescendants = true) { contentDescription = quote.introLine.orEmpty() }.testTag("member-intro-${item.rawValue}"),
                    verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("新訂戶${intro.length}", style = skinText(SkinFont.Body(12f), text))
                    Text(intro.display, style = skinText(SkinFont.Big(24f), text), maxLines = 1)
                    Text(quote.afterIntro.orEmpty(), style = skinText(SkinFont.Title(13f), text))
                }
            } else Row(verticalAlignment = Alignment.Bottom, modifier = Modifier.semantics(mergeDescendants = true) {
                if (!live) contentDescription = "價格讀取中"
            }) {
                Text(quote.display, style = skinText(SkinFont.Big(24f), if (live) text else text.copy(alpha = 0.5f)), maxLines = 1)
                Text(" / ${quote.period}", style = skinText(SkinFont.Body(12f), text))
            }
            if (live && quote.period == "年") MemberPage.perMonth(quote)?.let { Text(it, style = skinText(SkinFont.Body(11f), detail)) }
        } else {
            Text(if (loading) "…" else "—", style = skinText(SkinFont.Big(24f), text),
                modifier = Modifier.clearAndSetSemantics { contentDescription = if (loading) "價格讀取中" else "價格暫時讀不到" })
        }
    }
}

@Composable
private fun CompareTable(showsAI: Boolean) {
    val p = LocalSkin.current.palette
    val rows = MemberPage.rows(showsAI)
    SkinSectionHeading(MemberPage.compareTitle(showsAI))
    SkinCard(Modifier.testTag("member-compare")) {
        Row(Modifier.fillMaxWidth().clearAndSetSemantics {}) {
            Spacer(Modifier.weight(1f))
            MemberPage.columns(showsAI).forEach { Text(it, style = skinText(SkinFont.Body(11f), p.sub), textAlign = TextAlign.Center, modifier = Modifier.width(46.dp)) }
        }
        rows.forEachIndexed { index, row ->
            if (index > 0) SkinDivider(seed = (index + 40).toULong())
            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp).clearAndSetSemantics { contentDescription = MemberPage.speech(row, showsAI) }
                .testTag("member-compare-$index"), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(row.title, style = skinText(SkinFont.Body(13f), p.ink))
                    row.detail?.let { Text(it, style = skinText(SkinFont.Body(11f), p.sub)) }
                }
                Mark(row.pocket)
                if (showsAI) Mark(row.ai)
            }
        }
    }
}

@Composable
private fun Mark(on: Boolean) {
    val skin = LocalSkin.current
    val p = skin.palette
    Box(Modifier.width(46.dp), contentAlignment = Alignment.Center) {
        if (on) Text("✓", style = skinText(SkinFont.Title(14f), skin.onFill(skin.colors.accent)),
            textAlign = TextAlign.Center, modifier = Modifier.size(22.dp).skinShape(skin.cardShape(11f, 5uL), fill = p.accent))
        else Text("—", style = skinText(SkinFont.Title(14f), p.dim))
    }
}

/** 帳號與資料 on the paywall: the account (登出, 刪除帳號, 管理訂閱) and the backup, so nothing is held hostage. */
@Composable
private fun AccountSection(onAccount: () -> Unit, onBackup: () -> Unit) {
    SkinSectionHeading(MemberPage.dataTitle)
    SkinCard {
        SkinLinkRow(MemberPage.accountRow, MemberPage.accountLine, onAccount, Modifier.testTag("member-paywall-account"))
        SkinDivider(seed = 51uL)
        SkinLinkRow(MemberPage.backupRow, MemberPage.backupLine, onBackup, Modifier.testTag("member-paywall-backup"))
    }
}

/** 怪獸會員工具: during the 7 days and for members, every tool with its pitch, each opening it. */
@Composable
private fun ToolList(onOpen: (AppRoute) -> Unit) {
    SkinSectionHeading("怪獸會員工具")
    SkinCard(Modifier.testTag("member-tools")) {
        MemberTools.listed.forEachIndexed { index, feature ->
            if (index > 0) SkinDivider(seed = index.toULong())
            SkinLinkRow(feature.title, feature.pitch, { onOpen(MemberTools.route(feature)) }, Modifier.testTag("member-tool-${feature.rawValue}"))
        }
    }
}

/** 會員＋AI 工具 (iPhone `aiToolList`). */
@Composable
private fun AIToolList(hasAI: Boolean, onOpen: (AppRoute) -> Unit) {
    val p = LocalSkin.current.palette
    SkinSectionHeading("會員＋AI 工具")
    SkinCard(Modifier.testTag("member-ai-tools")) {
        Text(if (hasAI) "點一下就打開" else "訂閱會員＋AI 就能用", style = skinText(SkinFont.Body(12f), p.sub))
        AITools.all.forEachIndexed { index, tool ->
            SkinDivider(seed = (index + 20).toULong())
            val route = tool.route
            if (route != null) SkinLinkRow(tool.title, tool.pitch, { onOpen(route) }, Modifier.testTag("member-ai-tool-${tool.id}"))
            else Column(Modifier.padding(vertical = 8.dp).testTag("member-ai-tool-${tool.id}").semantics(mergeDescendants = true) {}) {
                Text(tool.title, style = skinText(SkinFont.Title(15f), p.ink))
                Text("${tool.pitch}；在 ETF 的「配息」頁按「白話解讀」", style = skinText(SkinFont.Body(11f), p.sub))
            }
        }
    }
}

/**
 * The AI tools as the 會員 page lists them (iPhone `AITool` then `AIDocTool`). Each [Tool.pitch] is the tool's one line
 * everywhere: its lock card, the lists and 會員＋AI：怪獸會員全部，再加這 7 個 AI 幫手 ([pitch]).
 */
object AITools {
    data class Tool(val id: String, val title: String, val pitch: String, val route: AppRoute?)

    /** The line of the tool with this [Tool.id]. */
    fun pitch(id: String): String = all.single { it.id == id }.pitch

    val all: List<Tool> get() {
        val month = java.time.YearMonth.now(java.time.ZoneId.of("Asia/Taipei")).minusMonths(1)
        return listOf(
            Tool("ask", "問怪獸", "持股、配息有什麼不懂，直接問我", AppRoute.AskPocket),
            Tool("checkup", "組合體檢", "幫你看買得會不會太集中、有沒有重複", AppRoute.Checkup),
            Tool("explainDividend", "配息公告白話解讀", "配息公告講成你聽得懂的話", null),
            Tool("narrative", "怪獸戰報", "每個月幫你寫一篇存股小故事", AppRoute.PocketNarrative("%04d-%02d".format(month.year, month.monthValue))),
            Tool("prospectus", "說明書重點", "公開說明書太長，我幫你挑重點", AppRoute.Prospectus),
            Tool("voice", "語音記帳", "用講的記帳，不用一格一格填", AppRoute.VoiceEntry),
        )
    }
}
