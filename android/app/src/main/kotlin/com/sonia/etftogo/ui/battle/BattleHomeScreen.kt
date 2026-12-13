package com.sonia.etftogo.ui.battle

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sonia.etftogo.battle.BattleService
import com.sonia.etftogo.core.game.Battle
import com.sonia.etftogo.core.game.BattleDeck
import com.sonia.etftogo.core.game.BattleKind
import com.sonia.etftogo.core.game.BattleRecord
import com.sonia.etftogo.core.game.BattleText
import com.sonia.etftogo.core.game.GameState
import com.sonia.etftogo.core.game.ServerBattle
import com.sonia.etftogo.core.game.trainingBalance
import com.sonia.etftogo.nav.AppRoute
import com.sonia.etftogo.ui.design.LocalSkin
import com.sonia.etftogo.ui.design.palette
import com.sonia.etftogo.ui.design.SkinButton
import com.sonia.etftogo.ui.design.SkinCard
import com.sonia.etftogo.ui.design.SkinDivider
import com.sonia.etftogo.ui.design.SkinFont
import com.sonia.etftogo.ui.design.SkinPage
import com.sonia.etftogo.ui.design.SkinPageTitle
import com.sonia.etftogo.ui.design.SkinSection
import com.sonia.etftogo.ui.design.SkinTag
import com.sonia.etftogo.ui.design.skinText
import com.sonia.etftogo.ui.detail.shareText
import com.sonia.etftogo.ui.dividends.SectionHeading
import com.sonia.etftogo.ui.lobby.DailyCard
import com.sonia.etftogo.ui.shell.LocalAppStore
import com.sonia.etftogo.nav.LocalNavigator
import java.time.Instant

/**
 * 對戰首頁 (contract 2026-12-06 §C.5, iPhone BattleHomeView): on top the 每日 card (每日簽到 and 每日一題, moved here from
 * the lobby by the 2026-12-13 nav redesign), then the nickname and training points with 「訓練卡片」 (the same 訓練 a card's
 * 圖鑑卡 opens, after picking the card), 「怎麼玩」 (open by itself the first time) and 相剋輪, 「發出挑戰」 and a challenge
 * code to accept, the challenges waiting for a friend, and the battles played. Read from the server each time it appears.
 */
@Composable
fun BattleHomeScreen() {
    val store = LocalAppStore.current
    val nav = LocalNavigator.current
    val context = LocalContext.current
    val focus = LocalFocusManager.current
    val p = LocalSkin.current.palette
    val service = remember(store) { BattleService.of(store) }
    val portfolio by store.data.portfolio.collectAsStateWithLifecycle()
    val session by store.account.session.collectAsStateWithLifecycle()
    val nickname by service.nickname.collectAsStateWithLifecycle()
    val waiting by service.waiting.collectAsStateWithLifecycle()
    val game = portfolio.game ?: GameState()
    val signedIn = session != null
    val count = remember(game.collected) { BattleDeck.candidates(game.collected, store.market.dexFunds).size }
    val canPlay = signedIn && count >= Battle.deckSize
    var code by rememberSaveable { mutableStateOf("") }
    var naming by remember { mutableStateOf(false) }
    var issueAfterNaming by remember { mutableStateOf(false) }
    var wheel by remember { mutableStateOf(false) }
    var howTo by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(signedIn) {
        if (!signedIn) return@LaunchedEffect
        if (!service.nicknameLoaded.value) runCatching { service.loadNickname() }
        note = try { service.refresh(); null } catch (e: Exception) { BattleService.message(e) }
    }
    LaunchedEffect(Unit) {
        // Not under UI tests: their flows start on this page and expect it bare.
        val prefs = context.getSharedPreferences("battle", Context.MODE_PRIVATE)
        if (!prefs.getBoolean(howToSeenKey, false) && !store.args.testing) {
            prefs.edit().putBoolean(howToSeenKey, true).apply()
            howTo = true
        }
    }

    fun openDeck() = nav.push(AppRoute.DeckBuilder())

    SkinPage(testTag = "battle-home") {
        SkinPageTitle("對戰")
        // 每日簽到和每日一題不用帳號：放最上面，在登入卡之前。
        DailyCard()
        if (!signedIn) SkinCard {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(BattleText.signedOut, style = skinText(SkinFont.Body(15f), p.ink))
                SkinButton("登入帳號", onClick = { nav.push(AppRoute.Account) }, horizontal = 20.dp, modifier = Modifier.testTag("battle-sign-in"))
            }
        }
        SkinCard {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp)
                        .clickable(enabled = signedIn, role = Role.Button) { naming = true }.testTag("battle-nickname"),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(nickname?.let { "暱稱：$it" } ?: "還沒有暱稱", style = skinText(SkinFont.Body(15f), p.ink), modifier = Modifier.weight(1f))
                    Spacer(Modifier.widthIn(min = 8.dp))
                    Text(if (nickname == null) "取暱稱" else "修改", style = skinText(SkinFont.Body(13f), p.accent.copy(alpha = if (signedIn) 1f else 0.45f)))
                }
                SkinDivider(seed = 2uL)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("訓練點 ${game.trainingBalance}", style = skinText(SkinFont.Title(15f), p.ink), modifier = Modifier.weight(1f).testTag("battle-training"))
                    SkinButton("怎麼玩", onClick = { howTo = true }, primary = false, horizontal = 14.dp, modifier = Modifier.testTag("battle-how-to-open"))
                    SkinButton("相剋輪", onClick = { wheel = true }, primary = false, horizontal = 14.dp, modifier = Modifier.testTag("battle-wheel"))
                }
                // 訓練（使用者 2026-12-13 導覽改版）：之前只能從圖鑑 › 一張卡 › 訓練進去；這裡先挑卡。
                SkinButton("訓練卡片", onClick = { nav.push(AppRoute.TrainingPicker) }, primary = false, stretch = true,
                    modifier = Modifier.testTag("battle-train"))
            }
        }
        SkinSection("挑戰", subtitle = "發出挑戰碼給朋友，或輸入朋友給你的挑戰碼") {
            Column(Modifier.padding(vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                SkinButton("發出挑戰", onClick = {
                    focus.clearFocus()
                    if (nickname == null) { issueAfterNaming = true; naming = true } else openDeck()
                }, stretch = true, enabled = canPlay, modifier = Modifier.testTag("battle-issue"))
                // 面對面對戰 (design 2026-12-08 §5.1): no sign-in, no network; its page checks the cards itself.
                SkinButton(BattleText.f2fTitle, onClick = { nav.push(AppRoute.FaceToFace) }, primary = false, stretch = true,
                    modifier = Modifier.testTag("battle-f2f"))
                SkinDivider(seed = 3uL)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        code, { code = BattleDeck.codeDigits(it) },
                        Modifier.weight(1f).testTag("battle-code-field"),
                        placeholder = { Text("6 位數挑戰碼", style = skinText(SkinFont.Body(15f), p.sub)) },
                        textStyle = skinText(SkinFont.Mono(17f), p.ink),
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = p.accent, unfocusedBorderColor = p.line, cursorColor = p.accent),
                    )
                    SkinButton("應戰", onClick = {
                        if (BattleDeck.isCode(code)) { focus.clearFocus(); nav.push(AppRoute.Challenge(code)) }
                    }, primary = false, horizontal = 18.dp, enabled = canPlay && BattleDeck.isCode(code), modifier = Modifier.testTag("battle-code-go"))
                }
            }
        }
        if (count < Battle.deckSize) SkinCard {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(BattleText.collectMore(count), style = skinText(SkinFont.Body(14f), p.ink), modifier = Modifier.testTag("battle-collect"))
                SkinButton("去圖鑑看看", onClick = { nav.push(AppRoute.DexBook) }, primary = false, horizontal = 18.dp)
            }
        }
        if (signedIn) Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SectionHeading("等待應戰", subtitle = "挑戰碼 7 天內有效")
            note?.let { Text(it, style = skinText(SkinFont.Body(12f), p.sub), modifier = Modifier.testTag("battle-note")) }
            if (waiting.isEmpty()) Text("目前沒有等待中的挑戰。", style = skinText(SkinFont.Body(13f), p.sub))
            else waiting.forEach { WaitingRow(it) { shareText(context, BattleDeck.shareText(it.code)) } }
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SectionHeading("對戰紀錄")
            if (game.battleHistory.isEmpty()) {
                Text("還沒有對戰紀錄。發出挑戰或應戰之後，每一場都會留在這裡，可以再看回放。", style = skinText(SkinFont.Body(13f), p.sub))
            } else game.battleHistory.forEach { record -> HistoryRow(record) { nav.push(AppRoute.BattleReplay(record.id)) } }
        }
        BattleDisclaimer()
    }

    if (naming) NicknameSheet(nickname ?: "", onDismiss = {
        naming = false
        if (issueAfterNaming) {
            issueAfterNaming = false
            if (service.nickname.value != null) openDeck()
        }
    })
    if (wheel) TypeWheelSheet { wheel = false }
    if (howTo) BattleHowToSheet { howTo = false }
}

private const val howToSeenKey = "battle.howToSeen"

@Composable
private fun WaitingRow(battle: ServerBattle, share: () -> Unit) {
    val p = LocalSkin.current.palette
    SkinCard {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(battle.code, style = skinText(SkinFont.Mono(20f), p.ink), modifier = Modifier.semantics { contentDescription = "挑戰碼 ${battle.code}" })
                Text(BattleText.daysLeft(BattleDeck.daysLeft(battle.expiresAt, Instant.now())), style = skinText(SkinFont.Body(12f), p.sub))
            }
            SkinButton("分享", onClick = share, primary = false, horizontal = 16.dp, modifier = Modifier.testTag("battle-waiting-share-${battle.code}"))
        }
    }
}

/** A battle played: opens its replay. A face-to-face one carries the 「面對面」 tag. */
@Composable
private fun HistoryRow(record: BattleRecord, open: () -> Unit) {
    val p = LocalSkin.current.palette
    SkinCard(Modifier.clickable(role = Role.Button, onClick = open)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(Modifier.weight(1f).testTag("battle-row-${record.id}").semantics(mergeDescendants = true) {},
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (!record.seen) Box(Modifier.size(9.dp).background(p.up, CircleShape).semantics { contentDescription = "新" })
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text("${record.opponent}　${BattleDeck.outcome(record)}", style = skinText(SkinFont.Body(15f), p.ink), maxLines = 1,
                        overflow = TextOverflow.Ellipsis)
                    Text(BattleDeck.dateText(record.playedAt), style = skinText(SkinFont.Mono(11f), p.sub))
                }
            }
            if (record.kind == BattleKind.FACE_TO_FACE) SkinTag("面對面", Modifier.testTag("battle-row-tag-f2f"))
            Text("›", style = skinText(SkinFont.Title(18f), p.sub), modifier = Modifier.clearAndSetSemantics {})
        }
    }
}
