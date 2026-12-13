package com.sonia.etftogo.ui.battle

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sonia.etftogo.battle.BattleService
import com.sonia.etftogo.core.game.BattleDeck
import com.sonia.etftogo.core.game.BattleRecord
import com.sonia.etftogo.core.game.BattleReplayScript
import com.sonia.etftogo.core.game.BattleSide
import com.sonia.etftogo.core.game.BattleText
import com.sonia.etftogo.core.game.DexCharacters
import com.sonia.etftogo.core.game.DexSeries
import com.sonia.etftogo.core.game.GameState
import com.sonia.etftogo.core.game.ReplayFrame
import com.sonia.etftogo.core.game.markBattleSeen
import com.sonia.etftogo.ui.design.LocalSkin
import com.sonia.etftogo.ui.design.palette
import com.sonia.etftogo.ui.design.LocalUiTesting
import com.sonia.etftogo.ui.design.SkinBar
import com.sonia.etftogo.ui.design.SkinButton
import com.sonia.etftogo.ui.design.SkinCard
import com.sonia.etftogo.ui.design.SkinFont
import com.sonia.etftogo.ui.design.SkinPage
import com.sonia.etftogo.ui.design.SkinPageTitle
import com.sonia.etftogo.ui.design.SkinSection
import com.sonia.etftogo.ui.design.SkinTag
import com.sonia.etftogo.ui.design.sharedImage
import com.sonia.etftogo.ui.design.skinCardSurface
import com.sonia.etftogo.ui.design.skinText
import com.sonia.etftogo.ui.dex.rememberReduceMotion
import com.sonia.etftogo.ui.dex.seriesColor
import com.sonia.etftogo.ui.shell.LocalAppStore
import kotlinx.coroutines.delay

/** How a replay ends: the cloud battle as always, or a face-to-face or practice battle with its own buttons. */
sealed class ReplayEnding {
    data object Cloud : ReplayEnding()
    class FaceToFace(val again: () -> Unit, val leave: () -> Unit) : ReplayEnding()
    class Practice(val again: () -> Unit, val leave: () -> Unit) : ReplayEnding()
}

/** 對戰回放 for a battle in this phone's history (it clears the battle's red dot). */
@Composable
fun BattleReplayScreen(id: String) {
    val store = LocalAppStore.current
    val portfolio by store.data.portfolio.collectAsStateWithLifecycle()
    val record = (portfolio.game ?: GameState()).battleHistory.firstOrNull { it.id == id }
    var marked by remember { mutableStateOf(false) }
    LaunchedEffect(record?.id) {
        // Opening a stored replay is what clears its red dot.
        if (!marked && record != null && !record.seen) {
            marked = true
            store.data.updateGame { it.markBattleSeen(record.id) }
        }
    }
    SkinPage(testTag = "battle-replay") {
        SkinPageTitle("對戰回放")
        if (record != null) BattleReplayBody(record, ReplayEnding.Cloud)
        else {
            SkinCard { Text("找不到這場對戰", style = skinText(SkinFont.Title(17f), LocalSkin.current.palette.ink), modifier = Modifier.testTag("replay-missing")) }
            HomeButton()
        }
        BattleDisclaimer()
    }
}

/**
 * 對戰回放 (contract 2026-12-06 §C.5, iPhone BattleReplayView): the battle played again from its decks and seed, the
 * two cards face to face with the mascot refereeing between them. Each hit steps the attacker forward, pops the damage
 * over the card it hit and names the type bonus (「剋！」/「被剋」) and the moves that worked; the 體力 bars follow.
 * With 移除動畫 (and in UI tests) nothing moves: frames fade, and with 移除動畫 a text log follows the battle.
 */
@Composable
fun ColumnScope.BattleReplayBody(record: BattleRecord, ending: ReplayEnding) {
    val store = LocalAppStore.current
    val service = remember(store) { BattleService.of(store) }
    val rewards by service.rewards.collectAsStateWithLifecycle()
    val reduceMotion = rememberReduceMotion()
    // No steps or pops: 移除動畫, and UI tests (a screenshot must not catch a card mid-step).
    val still = reduceMotion || LocalUiTesting.current
    val script = remember(record.id, record.seed) { BattleReplayScript.of(record) }
    var step by remember(record.id) { mutableIntStateOf(0) }
    var finished by remember(record.id) { mutableStateOf(false) }
    var run by remember(record.id) { mutableIntStateOf(0) }
    var skipping by remember(record.id) { mutableStateOf(false) }

    if (script == null) {
        BattleErrorCard("這場對戰的資料讀不出來，請更新 App 後再試。")
        return
    }
    LaunchedEffect(record.id, run) {
        val last = script.frames.size - 1
        if (skipping) {
            step = last
            finished = true
            return@LaunchedEffect
        }
        finished = false
        step = 0
        for (index in script.frames.indices) {
            step = index
            val pause = script.frames[index].duration
            if (pause > 0) delay((pause * 1000).toLong())
        }
        finished = true
    }

    val shown = script.frames[step.coerceIn(0, script.frames.size - 1)]
    val mine = script.mySide
    Column(Modifier.fillMaxWidth().skinCardSurface().padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        val p = LocalSkin.current.palette
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(if (shown.round > 0) "第 ${shown.round} 回合" else "準備", style = skinText(SkinFont.Title(15f), p.ink))
            Spacer(Modifier.weight(1f))
            Text("你 ${shown.wins(mine)} : ${shown.wins(mine.other)} 對手", style = skinText(SkinFont.Mono(14f), p.ink),
                modifier = Modifier.testTag("replay-score"))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.Top) {
            Fighter(shown, mine, mirrored = false, still = still, modifier = Modifier.weight(1f))
            Referee(shown, still)
            Fighter(shown, mine.other, mirrored = true, still = still, modifier = Modifier.weight(1f))
        }
        AnimatedContent(shown.index, transitionSpec = { fadeIn(tween(200)) togetherWith fadeOut(tween(200)) }, label = "caption",
            modifier = Modifier.fillMaxWidth().heightIn(min = 36.dp).testTag("replay-caption")) { index ->
            Text(script.frames[index].caption, style = skinText(SkinFont.Body(13f), p.ink), modifier = Modifier.fillMaxWidth())
        }
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally)) {
        SkinButton("略過", onClick = { skipping = true; run += 1 }, primary = false, horizontal = 20.dp, enabled = !finished,
            modifier = Modifier.testTag("replay-skip"))
        SkinButton("重播", onClick = { skipping = false; finished = false; run += 1 }, primary = false, horizontal = 20.dp,
            modifier = Modifier.testTag("replay-again"))
    }
    if (finished) {
        ReplayResult(record, rewards[record.id])
        EndingButtons(ending)
    }
    if (reduceMotion) {
        val last = step.coerceIn(0, script.frames.size - 1)
        SkinSection("文字紀錄") {
            Column(Modifier.padding(vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                for (index in 0..last) Text(script.frames[index].caption, style = skinText(SkinFont.Body(12f), LocalSkin.current.palette.ink))
            }
        }
    }
}

/** One side of the stage: the card (the opponent's faces left), its name, 體力 and moves. */
@Composable
private fun Fighter(shown: ReplayFrame, side: BattleSide, mirrored: Boolean, still: Boolean, modifier: Modifier) {
    val p = LocalSkin.current.palette
    val who = shown.fighter(side)
    val hp = shown.hp(side)
    val maxHP = maxOf(1, who?.maxHP ?: 1)
    val lunge by animateDpAsState(if (!still && shown.attacker == side) (if (mirrored) (-16).dp else 16.dp) else 0.dp, tween(280), label = "lunge")
    val down = shown.knockedOut == side
    val fade by animateFloatAsState(if (down) 0.35f else 1f, tween(if (still) 200 else 280), label = "down")
    Column(modifier.semantics(mergeDescendants = true) {}, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Box(Modifier.size(96.dp), contentAlignment = Alignment.TopCenter) {
            if (who != null) {
                AnimatedContent(who.card.code, transitionSpec = { fadeIn(tween(200)) togetherWith fadeOut(tween(200)) }, label = "card") { code ->
                    BattleCharacterArt(code, who.card.series, Modifier.fillMaxSize().offset(x = lunge).alpha(fade)
                        .graphicsLayer { scaleX = if (mirrored) -1f else 1f })
                }
            }
            val pop = shown.popup
            AnimatedContent(if (pop != null && pop.side == side) shown.index to pop.text else null,
                transitionSpec = { (if (still) fadeIn(tween(200)) else fadeIn(tween(280)) + scaleIn(tween(280), initialScale = 0.6f)) togetherWith fadeOut(tween(200)) },
                label = "popup") { value ->
                if (value != null) Text(value.second, style = TextStyle(fontSize = 22.sp, fontWeight = FontWeight.Black, color = Color.White),
                    modifier = Modifier.offset(y = if (still) 0.dp else (-6).dp).background(Color.Black.copy(alpha = 0.6f), CircleShape)
                        .padding(horizontal = 8.dp, vertical = 2.dp).clearAndSetSemantics {})
            }
        }
        Text(who?.let { DexCharacters.name(it.card.code) ?: it.card.code } ?: " ",
            style = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Bold, color = p.ink), maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(who?.card?.code ?: " ", style = skinText(SkinFont.Mono(11f), p.sub))
        SkinBar(hp.toDouble() / maxHP, tint = seriesColor(who?.card?.series ?: DexSeries.MARKET_CAP), height = 9.dp, label = "體力")
        Text("體 $hp/${who?.maxHP ?: 0}", style = skinText(SkinFont.Mono(11f), p.ink))
        Text(who?.moves?.joinToString("・") { it.label } ?: " ", style = skinText(SkinFont.Body(11f), p.sub), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** The mascot between the cards, with the hit's type bonus and the moves that worked. */
@Composable
private fun Referee(shown: ReplayFrame, still: Boolean) {
    val p = LocalSkin.current.palette
    val tilt by animateFloatAsState(if (!still && shown.hint != null) -8f else 0f, tween(280), label = "tilt")
    Column(Modifier.width(66.dp).padding(top = 18.dp).clearAndSetSemantics {}, horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp)) {
        sharedImage("Mascot")?.let { Image(painterResource(it), null, Modifier.size(46.dp).rotate(tilt), contentScale = ContentScale.Fit) }
        Text("VS", style = skinText(SkinFont.Title(13f), p.sub))
        shown.hint?.let { SkinTag(it) }
        for (name in shown.moves) Text(name, style = skinText(SkinFont.Body(11f), p.accent))
    }
}

@Composable
private fun ReplayResult(record: BattleRecord, reward: com.sonia.etftogo.core.game.BattleReward?) {
    val p = LocalSkin.current.palette
    SkinCard(Modifier.testTag("replay-result").semantics(mergeDescendants = true) {}) {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(if (record.won) "你贏了！" else "這次輸了，再接再厲", style = skinText(SkinFont.Title(22f), p.ink))
            Text(BattleDeck.score(record), style = skinText(SkinFont.Big(40f), p.ink))
            if (reward != null && reward.coins > 0) Text("+${reward.coins} 金幣", style = skinText(SkinFont.Title(15f), p.accent))
            if (reward != null && reward.training > 0) Text("+${reward.training} 訓練點", style = skinText(SkinFont.Title(15f), p.accent))
            Text("對手：${record.opponent}", style = skinText(SkinFont.Body(13f), p.sub))
        }
    }
}

/** The buttons after a face-to-face or practice battle; a cloud replay has none. */
@Composable
private fun EndingButtons(ending: ReplayEnding) {
    val p = LocalSkin.current.palette
    @Composable
    fun row(again: () -> Unit, leave: () -> Unit, title: String) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SkinButton(title, onClick = again, stretch = true, modifier = Modifier.testTag("f2f-again"))
            SkinButton(BattleText.f2fLeave, onClick = leave, primary = false, stretch = true, modifier = Modifier.testTag("f2f-leave"))
        }
    }
    when (ending) {
        ReplayEnding.Cloud -> {}
        is ReplayEnding.FaceToFace -> row(ending.again, ending.leave, BattleText.f2fAgain)
        is ReplayEnding.Practice -> {
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                Text(BattleText.f2fPracticeNote, style = skinText(SkinFont.Body(13f), p.sub), modifier = Modifier.testTag("f2f-practice-note"))
            }
            row(ending.again, ending.leave, BattleText.f2fPracticeAgain)
        }
    }
}
