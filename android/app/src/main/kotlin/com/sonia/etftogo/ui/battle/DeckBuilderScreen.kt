package com.sonia.etftogo.ui.battle

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sonia.etftogo.AppStore
import com.sonia.etftogo.battle.BattleService
import com.sonia.etftogo.core.game.Battle
import com.sonia.etftogo.core.game.BattleDeck
import com.sonia.etftogo.core.game.BattleMoves
import com.sonia.etftogo.core.game.BattleText
import com.sonia.etftogo.core.game.ChallengePreview
import com.sonia.etftogo.core.game.DexCharacters
import com.sonia.etftogo.core.game.DexSeries
import com.sonia.etftogo.core.game.GameState
import com.sonia.etftogo.core.game.PreviewCard
import com.sonia.etftogo.core.game.ServerBattle
import com.sonia.etftogo.core.game.deckCard
import com.sonia.etftogo.core.models.Fund
import com.sonia.etftogo.nav.AppRoute
import com.sonia.etftogo.nav.Feature
import com.sonia.etftogo.nav.LocalNavigator
import com.sonia.etftogo.ui.design.LocalSkin
import com.sonia.etftogo.ui.design.palette
import com.sonia.etftogo.ui.design.SkinButton
import com.sonia.etftogo.ui.design.SkinCard
import com.sonia.etftogo.ui.design.SkinFont
import com.sonia.etftogo.ui.design.SkinPage
import com.sonia.etftogo.ui.design.SkinPageTitle
import com.sonia.etftogo.ui.design.SkinSeed
import com.sonia.etftogo.ui.design.onFill
import com.sonia.etftogo.ui.design.skinText
import com.sonia.etftogo.ui.detail.shareText
import com.sonia.etftogo.ui.dividends.SectionHeading
import com.sonia.etftogo.ui.dex.dexSlotFrame
import com.sonia.etftogo.ui.shell.LocalAppStore
import kotlinx.coroutines.launch
import java.time.Instant

/** A card's series, from the catalogue (iPhone `DexSeries.of(store.dexFund(code))`). */
internal fun AppStore.battleSeries(code: String): DexSeries = DexSeries.of(market.dexFund(code))

/**
 * 挑牌組 (contract 2026-12-06 §C.5, iPhone DeckBuilderView): five collected cards in the order they fight, then
 * 「發出挑戰」 (the code to send a friend appears on the same screen) or, with `challenge`, 「應戰」 (the replay opens).
 * Each card goes in with its own training; its series comes from the catalogue. Nothing about the funds' figures is
 * shown or sent.
 */
@Composable
fun DeckBuilderScreen(route: AppRoute.DeckBuilder) {
    val store = LocalAppStore.current
    val nav = LocalNavigator.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val p = LocalSkin.current.palette
    val service = remember(store) { BattleService.of(store) }
    val portfolio by store.data.portfolio.collectAsStateWithLifecycle()
    val game = portfolio.game ?: GameState()
    val candidates = remember(game.collected) { BattleDeck.candidates(game.collected, store.market.dexFunds) }
    var slots by rememberSaveable { mutableStateOf<List<String>?>(null) }
    var sending by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf<String?>(null) }
    var issued by remember { mutableStateOf<ServerBattle?>(null) }
    var accepted by rememberSaveable { mutableStateOf<String?>(null) }
    var naming by remember { mutableStateOf(false) }
    var submitAfterNaming by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        if (slots != null) return@LaunchedEffect
        BattleLastDeck.resetForUITests(context, store.args.has("--reset"))
        slots = BattleDeck.prefill(route.preselect, BattleLastDeck.last(context), candidates.map { it.id })
    }
    val current = slots ?: emptyList()

    fun submit() {
        if (sending) return
        val deck = BattleDeck.deck(current, game) { store.battleSeries(it) }
        if (deck == null) { failure = BattleText.deckShape; return }
        failure = null
        sending = true
        scope.launch {
            try {
                // A nickname first: the server refuses a battle without one.
                if (service.nickname.value == null) runCatching { service.loadNickname() }
                if (service.nickname.value == null) {
                    submitAfterNaming = true
                    naming = true
                    return@launch
                }
                val code = route.challenge
                if (code != null) {
                    val id = service.accept(code, deck)
                    BattleLastDeck.save(context, current)
                    accepted = id
                    nav.push(AppRoute.BattleReplay(id))
                } else {
                    issued = service.issue(deck)
                    BattleLastDeck.save(context, current)
                }
            } catch (e: Exception) {
                failure = BattleService.message(e)
            } finally {
                sending = false
            }
        }
    }

    SkinPage(testTag = "deck-builder") {
        SkinPageTitle(if (route.challenge == null) "挑牌組" else "挑牌組應戰")
        val done = issued
        val acceptedID = accepted
        when {
            done != null -> SkinCard {
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("挑戰碼", style = skinText(SkinFont.Title(14f), p.sub))
                    Text(done.code, style = skinText(SkinFont.Big(46f), p.ink), modifier = Modifier.testTag("battle-code-label"))
                    Text("7 天內有效", style = skinText(SkinFont.Body(13f), p.sub))
                    SkinButton("傳給朋友", onClick = { shareText(context, BattleDeck.shareText(done.code)) }, stretch = true,
                        modifier = Modifier.testTag("battle-share"))
                    HomeButton()
                }
            }
            acceptedID != null -> SkinCard {
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("這場已經應戰了", style = skinText(SkinFont.Title(17f), p.ink))
                    SkinButton("看回放", onClick = { nav.push(AppRoute.BattleReplay(acceptedID)) }, stretch = true, modifier = Modifier.testTag("deck-replay"))
                    HomeButton()
                }
            }
            else -> {
                if (candidates.size < Battle.deckSize) SkinCard {
                    Text(BattleText.collectMore(candidates.size), style = skinText(SkinFont.Body(14f), p.ink))
                }
                DeckSlotsEditor(current, { slots = it; failure = null }, candidates, game) { store.battleSeries(it) }
                failure?.let { BattleErrorCard(it) }
                val title = if (route.challenge == null) "發出挑戰" else "應戰"
                SkinButton(if (sending) "送出中…" else title, onClick = ::submit, stretch = true,
                    enabled = current.size == Battle.deckSize && !sending, modifier = Modifier.testTag("deck-submit"))
            }
        }
        BattleDisclaimer()
    }

    if (naming) NicknameSheet("", onDismiss = {
        naming = false
        if (submitAfterNaming) {
            submitAfterNaming = false
            if (service.nickname.value != null) submit()
        }
    })
}

/** 「回對戰首頁」: back to 對戰 under 找 ETF, wherever this screen was opened from. */
@Composable
internal fun HomeButton() {
    val nav = LocalNavigator.current
    SkinButton("回對戰首頁", onClick = { nav.openIn(Feature.FIND, AppRoute.BattleHome) }, primary = false, stretch = true,
        modifier = Modifier.testTag("battle-back-home"))
}

/**
 * The deck's five slots and 「我的卡」 grid (iPhone DeckSlotsEditor): tap a card in or out, the arrows reorder. Shared by
 * the cloud challenge and the face-to-face room. It edits the codes only; sending them is the caller's job.
 */
@Composable
fun DeckSlotsEditor(slots: List<String>, onChange: (List<String>) -> Unit, candidates: List<Fund>, game: GameState, series: (String) -> DexSeries) {
    val p = LocalSkin.current.palette
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionHeading("出戰順序", subtitle = "第 1 張打第 1 回合，先贏 3 回合的一方獲勝")
        for (index in 0 until Battle.deckSize) {
            val code = slots.getOrNull(index)
            Row(
                Modifier.fillMaxWidth().heightIn(min = 60.dp)
                    .dexSlotFrame(filled = code != null, seed = SkinSeed.of("deck-slot-$index"))
                    .padding(horizontal = 10.dp, vertical = 6.dp)
                    .testTag("deck-slot-${index + 1}"),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("${index + 1}", style = skinText(SkinFont.Mono(16f), p.sub), modifier = Modifier.width(20.dp))
                if (code == null) {
                    Text("空位：從下面點一張卡", style = skinText(SkinFont.Body(13f), p.dim), modifier = Modifier.weight(1f))
                } else {
                    val card = game.deckCard(code, index + 1, series(code))
                    BattleCharacterArt(code, card.series, Modifier.size(44.dp))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.Bottom) {
                            Text(code, style = skinText(SkinFont.Mono(14f), p.ink))
                            Text("Lv${card.level}", style = skinText(SkinFont.Mono(11f), p.accent))
                        }
                        Text(BattleMoves.moves(card).joinToString("・") { it.label }, style = skinText(SkinFont.Body(11f), p.sub), maxLines = 1,
                            overflow = TextOverflow.Ellipsis)
                    }
                    SlotArrow("▲", "往前移", "deck-up-$code", index > 0) { onChange(BattleDeck.move(slots, code, -1)) }
                    SlotArrow("▼", "往後移", "deck-down-$code", index < slots.size - 1) { onChange(BattleDeck.move(slots, code, 1)) }
                }
            }
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionHeading("我的卡", subtitle = "點一下放進牌組，再點一下拿出來")
        for (row in candidates.chunked(3)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (fund in row) CardChoice(fund, slots, game, Modifier.weight(1f)) { onChange(BattleDeck.toggle(slots, fund.id)) }
                repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun SlotArrow(glyph: String, label: String, tag: String, enabled: Boolean, action: () -> Unit) {
    val p = LocalSkin.current.palette
    Box(Modifier.size(width = 36.dp, height = 48.dp).clickable(enabled = enabled, role = Role.Button, onClick = action)
        .semantics { contentDescription = label }.testTag(tag), contentAlignment = Alignment.Center) {
        Text(glyph, style = skinText(SkinFont.Body(14f), if (enabled) p.ink else p.dim), modifier = Modifier.clearAndSetSemantics {})
    }
}

@Composable
private fun CardChoice(fund: Fund, slots: List<String>, game: GameState, modifier: Modifier, toggle: () -> Unit) {
    val skin = LocalSkin.current
    val p = skin.palette
    val place = slots.indexOf(fund.id).takeIf { it >= 0 }
    val card = game.deckCard(fund.id, (place ?: 0) + 1, DexSeries.of(fund))
    val full = place == null && slots.size >= Battle.deckSize
    Box(modifier.clickable(role = Role.Button, onClick = toggle).testTag("deck-card-${fund.id}")
        .semantics(mergeDescendants = true) { stateDescription = place?.let { "第 ${it + 1} 張" } ?: "沒有選" }) {
        BattleCardTile(fund.id, card.series, Modifier.alpha(if (full) 0.45f else 1f), card = card,
            name = DexCharacters.name(fund.id) ?: fund.name, compact = true)
        if (place != null) Box(Modifier.align(Alignment.TopEnd).padding(4.dp).size(24.dp).background(p.accent, CircleShape)
            .clearAndSetSemantics {}, contentAlignment = Alignment.Center) {
            Text("${place + 1}", style = skinText(SkinFont.Mono(13f), skin.onFill(skin.colors.accent)))
        }
    }
}

/**
 * 應戰 (contract 2026-12-06 §C.5, iPhone ChallengeAcceptView): who sent the challenge and the five cards it brings
 * (their order and training stay hidden until the battle), then 「挑牌組應戰」. Opened from 對戰首頁's code field and
 * from a challenge link.
 */
@Composable
fun ChallengeScreen(code: String) {
    val store = LocalAppStore.current
    val nav = LocalNavigator.current
    val p = LocalSkin.current.palette
    val service = remember(store) { BattleService.of(store) }
    val session by store.account.session.collectAsStateWithLifecycle()
    var preview by remember { mutableStateOf<ChallengePreview?>(null) }
    var failure by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(session != null) {
        if (preview != null) return@LaunchedEffect
        if (session == null) { failure = BattleText.signedOut; return@LaunchedEffect }
        failure = null
        try { preview = service.peek(code) } catch (e: Exception) { failure = BattleService.message(e) }
    }

    SkinPage(testTag = "challenge") {
        SkinPageTitle("應戰")
        val shown = preview
        val error = failure
        when {
            shown != null -> {
                SkinCard {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("${shown.challenger} 向你挑戰", style = skinText(SkinFont.Title(20f), p.ink), modifier = Modifier.testTag("challenge-title"))
                        Text("挑戰碼 ${shown.code}　${BattleText.daysLeft(BattleDeck.daysLeft(shown.expiresAt, Instant.now()))}",
                            style = skinText(SkinFont.Body(13f), p.sub))
                    }
                }
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SectionHeading("對手的 5 張卡", subtitle = "出戰順序和等級，開打才知道")
                    for (row in shown.cards.chunked(3)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            for (card in row) BattleCardTile(card.code, previewSeries(card), Modifier.weight(1f),
                                name = DexCharacters.name(card.code) ?: store.data.name(card.code), compact = true)
                            repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
                SkinButton("挑牌組應戰", onClick = { nav.push(AppRoute.DeckBuilder(challenge = code)) }, stretch = true,
                    modifier = Modifier.testTag("challenge-pick"))
            }
            error != null -> {
                BattleErrorCard(error)
                if (session == null) SkinButton("登入帳號", onClick = { nav.push(AppRoute.Account) }, stretch = true,
                    modifier = Modifier.testTag("battle-sign-in"))
                HomeButton()
            }
            else -> Column(Modifier.fillMaxWidth().padding(vertical = 40.dp), horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                CircularProgressIndicator(color = p.accent, modifier = Modifier.size(28.dp))
                Text("正在讀取挑戰碼 $code…", style = skinText(SkinFont.Body(13f), p.sub))
            }
        }
        BattleDisclaimer()
    }
}

/** The series the server sent; a key this build does not know falls back to the catalogue's, then to 主題. */
private fun previewSeries(card: PreviewCard): DexSeries = card.dexSeries ?: DexSeries.bundledSeries[card.code] ?: DexSeries.THEME
