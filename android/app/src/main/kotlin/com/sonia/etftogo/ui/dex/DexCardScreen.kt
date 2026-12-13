package com.sonia.etftogo.ui.dex

import android.widget.Toast
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sonia.etftogo.core.design.SkinStyle.ButtonKind
import com.sonia.etftogo.core.game.Battle
import com.sonia.etftogo.core.game.BattleStat
import com.sonia.etftogo.core.game.DexCharacters
import com.sonia.etftogo.core.game.DexSeries
import com.sonia.etftogo.core.game.DexSnapshot
import com.sonia.etftogo.core.game.FundVisit
import com.sonia.etftogo.core.game.GameState
import com.sonia.etftogo.core.game.Lv10Choice
import com.sonia.etftogo.core.game.MonsterGrowth
import com.sonia.etftogo.core.game.Training
import com.sonia.etftogo.core.game.seriesProgress
import com.sonia.etftogo.core.models.Fund
import com.sonia.etftogo.core.sources.AnnualFeeCatalog
import com.sonia.etftogo.data.DexRevealItem
import com.sonia.etftogo.nav.AppRoute
import com.sonia.etftogo.nav.LocalNavigator
import com.sonia.etftogo.ui.design.LocalSkin
import com.sonia.etftogo.ui.design.SkinBar
import com.sonia.etftogo.ui.design.SkinButton
import com.sonia.etftogo.ui.design.SkinCard
import com.sonia.etftogo.ui.design.SkinDivider
import com.sonia.etftogo.ui.design.SkinFont
import com.sonia.etftogo.ui.design.SkinPage
import com.sonia.etftogo.ui.design.SkinSeed
import com.sonia.etftogo.ui.design.SkinSegmented
import com.sonia.etftogo.ui.design.SkinTag
import com.sonia.etftogo.ui.design.palette
import com.sonia.etftogo.ui.design.skinText
import com.sonia.etftogo.ui.shell.LocalAppStore
import kotlin.math.roundToInt

/**
 * ETF 圖鑑卡 (iPhone `DexCardView`, spec 5.6): the series and how many of it are collected (opens the 收藏冊); the card
 * with ‹ › over its edges at the picture's middle; a held fund's growth; three tabs (特質, 特技, 對戰數值); 「加入怪獸」 and
 * 「PK 比一比 ›」; the footnote. Swiping or ‹ › moves through the collected cards and stops at the first and the last.
 * A card that has been lit or turned foil since its last reveal plays it on screen.
 */
@Composable
fun DexCardScreen(symbol: String) {
    val store = LocalAppStore.current
    val navigator = LocalNavigator.current
    val context = LocalContext.current
    val skin = LocalSkin.current
    val p = skin.palette
    val reduce = rememberReduceMotion()
    val portfolio by store.data.portfolio.collectAsStateWithLifecycle()
    val catalog by store.market.catalog.collectAsStateWithLifecycle()
    var swiped by rememberSaveable(symbol) { mutableStateOf<String?>(null) }
    var forward by remember { mutableStateOf(true) }
    var panel by rememberSaveable { mutableStateOf(DexCardPanel.STORY) }
    var reveal by remember { mutableStateOf<DexRevealItem?>(null) }
    // The catalogue's facts rank every fund, so they are built once per catalogue, not on every swipe.
    val ranking = remember(catalog) { store.dexFacts() to store.market.dexFunds }
    val current = swiped ?: symbol
    val game = portfolio.game ?: GameState()
    val deck = DexPager.deck(game.collected.keys, symbol, current)
    val fund = store.market.dexFund(current)
    val series = DexSeries.of(fund)
    val (got, total) = game.seriesProgress(series, ranking.second)
    val held = portfolio.holdings.any { it.symbol == current }
    val growth = remember(portfolio, current, catalog) { if (held) store.dexGrowth(current) else null }

    fun move(step: Int) {
        val next = DexPager.step(deck, current, step) ?: return
        forward = step > 0
        swiped = next
    }

    // A card on screen that has grown since its last reveal plays it; only the ETF page collects a card.
    LaunchedEffect(current) {
        if (reveal != null || store.args.has("--quiet-toasts")) return@LaunchedEffect
        val grown = store.pendingDexReveal(current) ?: return@LaunchedEffect
        store.data.markDexShown(current, grown)
        reveal = DexRevealItem(current, FundVisit(), grown, upgrade = true)
    }

    SkinPage(testTag = "dex-card") {
        SeriesHeader(series, got, total) { navigator.push(AppRoute.DexBook) }
        CardStack(fund, current, deck, ranking, held, growth, forward, reduce, ::move)
        if (growth != null) GrowthSection(growth)
        SkinSegmented(DexCardPanel.entries, panel, { panel = it }, { it.title }, tag = { "dex-tab-${it.rawValue}" })
        when (panel) {
            DexCardPanel.STORY -> StoryPanel(current, fund)
            DexCardPanel.SKILL -> SkillPanel(fund, ranking.first.holders[fund.id])
            DexCardPanel.BATTLE -> BattlePanel(current, series,
                DexBattleInfo.make(current, game, store.market.dexFunds.any { it.id == current }, series))
        }
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
            // The pixel skin's primary button already leads with its own 「▶」.
            SkinButton(if (skin.style.button == ButtonKind.PIXEL_BLOCK) "加入怪獸" else "＋ 加入怪獸", {
                navigator.push(AppRoute.HoldingForm(symbol = current))
            }, Modifier.semantics { contentDescription = "加入怪獸" }.testTag("dex-add-pocket"), stretch = true, accent = true)
            Row(
                Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp).clickable(role = Role.Button) {
                    val error = store.data.addToComparison(current)
                    if (error == null) navigator.push(AppRoute.Comparison) else Toast.makeText(context, error, Toast.LENGTH_LONG).show()
                }.clearAndSetSemantics { contentDescription = "PK 比一比" }.testTag("dex-compare"),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text("PK 比一比", style = skinText(SkinFont.Title(14f), skin.linkColor()))
                Text("›", style = skinText(SkinFont.Title(14f), skin.linkColor()))
            }
        }
        Text(DexCardText.footnote(DexSnapshot.bundled), style = skinText(SkinFont.Body(11f), p.sub), modifier = Modifier.testTag("dex-footnote"))
    }

    reveal?.let { item -> DexRevealDialog(item, onDone = { reveal = null }, onOpenCard = { reveal = null }) }
}

/** 「市值型系列　已收集 3 / 50」 and a thin bar of it; the whole line opens the 收藏冊. */
@Composable
private fun SeriesHeader(series: DexSeries, got: Int, total: Int, open: () -> Unit) {
    val skin = LocalSkin.current
    val p = skin.palette
    Row(
        Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp).clickable(role = Role.Button, onClick = open)
            .clearAndSetSemantics { contentDescription = "${series.rawValue}系列，已收集 $got / $total，打開圖鑑收藏冊" }
            .testTag("dex-open-book"),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(DexCardText.seriesHeader(series), style = skinText(SkinFont.Title(15f), p.ink), maxLines = 1)
        Text(DexBook.countText(got, total), style = skinText(SkinFont.Mono(12f), p.sub), maxLines = 1)
        Spacer(Modifier.weight(1f).widthIn(min = 12.dp))
        SkinBar(DexPager.collected(got, total), Modifier.width(110.dp), height = if (skin.style.button == ButtonKind.PIXEL_BLOCK) 10.dp else 5.dp,
            label = "收集進度")
    }
}

/** The card, swiped or stepped with the round buttons over its edges at the middle of its picture. */
@Composable
private fun CardStack(
    fund: Fund, current: String, deck: List<String>, ranking: Pair<com.sonia.etftogo.core.game.DexFacts, List<Fund>>, held: Boolean,
    growth: MonsterGrowth.Progress?, forward: Boolean, reduce: Boolean, move: (Int) -> Unit,
) {
    val store = LocalAppStore.current
    val density = LocalDensity.current
    var top by remember { mutableFloatStateOf(0f) }
    var width by remember { mutableIntStateOf(0) }
    var artMiddle by remember { mutableStateOf<Float?>(null) }
    val index = deck.indexOf(current).coerceAtLeast(0)
    val (previous, next) = DexPager.arrows(index, deck.size)
    val page = DexPager.pageText(index, deck.size)
    Box(
        Modifier.fillMaxWidth().defaultMinSize(minHeight = 200.dp)
            .onGloballyPositioned { top = it.positionInRoot().y; width = it.size.width }
            .pointerInput(deck, current) {
                var dx = 0f
                detectHorizontalDragGestures(onDragStart = { dx = 0f }, onDragEnd = {
                    val step = DexPager.swipe(dx / density.density, 0f)
                    if (step != 0) move(step)
                }) { change, amount -> dx += amount; change.consume() }
            }
            .semantics {
                customActions = listOf(
                    CustomAccessibilityAction("下一張") { move(1); true },
                    CustomAccessibilityAction("上一張") { move(-1); true },
                )
            },
    ) {
        AnimatedContent(
            targetState = current,
            transitionSpec = {
                val swap = if (reduce) fadeIn(tween(250)) togetherWith fadeOut(tween(250))
                else (slideInHorizontally(tween(300)) { if (forward) it else -it } + fadeIn(tween(300))) togetherWith
                    (slideOutHorizontally(tween(300)) { if (forward) -it else it } + fadeOut(tween(300)))
                swap using SizeTransform(clip = false)
            },
            label = "dex-card",
        ) { code ->
            val shownFund = if (code == fund.id) fund else store.market.dexFund(code)
            DexCard(shownFund, ranking.first, ranking.second, held = held && code == current, stage = store.data.dexLook(code),
                growth = if (code == current) growth else null, onArtMiddle = { if (code == current) artMiddle = it },
                cosmeticFrame = com.sonia.etftogo.ui.shop.CardFrameLook.of(store.data.portfolio.value.game))
        }
        val middle = artMiddle
        if (middle != null && width > 0) {
            val y = with(density) { (middle - top).roundToInt() - 24.dp.roundToPx() }
            if (previous) Arrow("‹", "上一張", "dex-previous", page, Modifier.offset { IntOffset(-24.dp.roundToPx(), y) }) { move(-1) }
            if (next) Arrow("›", "下一張", "dex-next", page, Modifier.offset { IntOffset(width - 24.dp.roundToPx(), y) }) { move(1) }
        }
    }
}

@Composable
private fun Arrow(glyph: String, label: String, tag: String, page: String, modifier: Modifier, action: () -> Unit) {
    Box(
        modifier.size(48.dp).clickable(role = Role.Button, onClick = action)
            .clearAndSetSemantics { contentDescription = label; stateDescription = page }.testTag(tag),
        contentAlignment = Alignment.Center,
    ) { DexArrowFace(glyph, SkinSeed.of(tag)) }
}

/** 成長階段與往下一階的進度（企劃 1）. */
@Composable
private fun GrowthSection(growth: MonsterGrowth.Progress) {
    val p = LocalSkin.current.palette
    Column(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}.testTag("dex-growth"), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("成長階段", style = skinText(SkinFont.Title(12f), p.sub))
            Text(growth.stage.label, style = skinText(SkinFont.Title(12f), p.ink))
            growth.next?.let { Text("→ ${it.label}", style = skinText(SkinFont.Body(12f), p.sub)) }
        }
        val next = growth.next
        if (next != null) {
            Box(Modifier.fillMaxWidth().height(6.dp).clearAndSetSemantics {}.background(p.line, CircleShape)) {
                val f = growth.fraction.coerceIn(0.0, 1.0).toFloat()
                if (f > 0) Box(Modifier.fillMaxWidth(f).widthIn(min = 6.dp).height(6.dp).background(p.accent, CircleShape))
            }
            Text(DexCardText.growthHint(growth, next), style = skinText(SkinFont.Body(12f), p.sub))
        } else {
            Text(DexCardText.grownFully, style = skinText(SkinFont.Body(12f), p.sub))
        }
    }
}

/** 「特質」: why the character looks the way it does, and three tags of those facts. */
@Composable
private fun StoryPanel(code: String, fund: Fund) {
    val p = LocalSkin.current.palette
    val story = DexCharacters.story(code)
    SkinCard {
        if (story == null) {
            Text(DexCardPanel.noStory, style = skinText(SkinFont.Body(14f), p.ink), modifier = Modifier.testTag("dex-story"))
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                // The names' rare characters are not in the skin fonts: the system face, as on iPhone.
                Text(story.why, style = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, color = p.ink), modifier = Modifier.testTag("dex-story"))
                Row(Modifier.clearAndSetSemantics { contentDescription = "特質：" + story.traits.joinToString("、") },
                    horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    story.traits.forEach { trait ->
                        Text(trait, style = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = p.ink), maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false).background(p.accent.copy(alpha = 0.16f), CircleShape)
                                .border(1.dp, p.accent.copy(alpha = 0.5f), CircleShape).padding(horizontal = 9.dp, vertical = 4.dp))
                    }
                }
            }
        }
    }
}

/** 「特技」: the card's 特技 line, then what the fund is in plain facts. Never advice. */
@Composable
private fun SkillPanel(fund: Fund, holders: Int?) {
    val p = LocalSkin.current.palette
    val fee = AnnualFeeCatalog.bundled?.records?.get(fund.id)
    SkinCard {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(DexText.skill(fund, fee), style = skinText(SkinFont.Body(14f), p.ink), modifier = Modifier.testTag("dex-skill"))
            SkinDivider(seed = 5uL)
            DexText.skillFacts(fund, fee, holders, DexSnapshot.bundled?.asOf).forEach { row ->
                Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}.testTag("dex-skill-${row.id}"), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(row.title, style = skinText(SkinFont.Body(12f), p.sub), modifier = Modifier.width(64.dp))
                    Text(row.value, style = skinText(SkinFont.Body(13f), p.ink), modifier = Modifier.weight(1f))
                }
            }
        }
    }
}

/** 「對戰數值」: the card as it goes into a battle deck; game rules only, never fund data. */
@Composable
private fun BattlePanel(code: String, series: DexSeries, info: DexBattleInfo?) {
    val store = LocalAppStore.current
    val navigator = LocalNavigator.current
    val p = LocalSkin.current.palette
    val portfolio by store.data.portfolio.collectAsStateWithLifecycle()
    SkinCard {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (info == null) {
                Text(DexBattleInfo.unavailable, style = skinText(SkinFont.Body(14f), p.ink), modifier = Modifier.testTag("dex-battle-none"))
            } else {
                Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Lv${info.card.level}", style = skinText(SkinFont.Big(26f), p.ink), modifier = Modifier.testTag("dex-battle-level"))
                    Text("/ ${Training.maxLevel}", style = skinText(SkinFont.Mono(12f), p.sub), modifier = Modifier.clearAndSetSemantics {})
                    Spacer(Modifier.weight(1f))
                    SkinTag(series.rawValue)
                }
                if (!info.collected) Text(DexBattleInfo.notCollected, style = skinText(SkinFont.Body(12f), p.sub))
                BattleStat.entries.forEach { stat ->
                    val value = info.card.alloc.value(stat)
                    Row(
                        Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = "${stat.label} $value" }.testTag("dex-battle-${stat.rawValue}"),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(stat.label, style = skinText(SkinFont.Title(13f), p.ink), modifier = Modifier.widthIn(min = 22.dp))
                        SkinBar(DexBattleInfo.fraction(stat, value), Modifier.weight(1f), tint = seriesColor(series), height = 10.dp, label = stat.label)
                        Text("$value", style = skinText(SkinFont.Mono(13f), p.ink), modifier = Modifier.widthIn(min = 30.dp),
                            textAlign = androidx.compose.ui.text.style.TextAlign.End)
                    }
                }
                SkinDivider(seed = 9uL)
                Column(Modifier.semantics(mergeDescendants = true) {}, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text("相剋", style = skinText(SkinFont.Title(13f), p.ink))
                    Text(DexBattleInfo.typeLine(series), style = skinText(SkinFont.Body(12f), p.sub))
                }
                info.moves.forEach { move ->
                    Column(Modifier.semantics(mergeDescendants = true) {}, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text("招式・${move.label}", style = skinText(SkinFont.Title(13f), p.ink))
                        Text(if (info.enhanced) move.enhancedSummary else move.summary, style = skinText(SkinFont.Body(12f), p.sub))
                    }
                }
                if (info.card.lv10 == Lv10Choice.BOOST) Text("Lv10：相剋加成 ×1.7", style = skinText(SkinFont.Body(12f), p.ink))
                // 「拿去對戰」 and 「訓練」 for a collected card only.
                if (DexBattleInfo.showsButtons((portfolio.game ?: GameState()).collected, code)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally)) {
                        SkinButton("拿去對戰", { navigator.push(AppRoute.DeckBuilder(preselect = code)) }, Modifier.testTag("dex-battle"),
                            primary = false, horizontal = 20.dp)
                        SkinButton("訓練", { navigator.push(AppRoute.CardTraining(code)) }, Modifier.testTag("dex-train"),
                            primary = false, horizontal = 24.dp)
                    }
                }
            }
            // One line at the foot of every battle screen: the numbers are a game.
            Text(Battle.disclaimer, style = skinText(SkinFont.Body(11f), p.sub), modifier = Modifier.fillMaxWidth().testTag("battle-disclaimer"))
        }
    }
}
