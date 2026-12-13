package com.sonia.etftogo.ui.battle

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sonia.etftogo.core.game.BattleMoves
import com.sonia.etftogo.core.game.BattleStat
import com.sonia.etftogo.core.game.DeckCard
import com.sonia.etftogo.core.game.DexCharacters
import com.sonia.etftogo.core.game.GameState
import com.sonia.etftogo.core.game.Lv10Choice
import com.sonia.etftogo.core.game.Training
import com.sonia.etftogo.core.game.TrainingError
import com.sonia.etftogo.core.game.allocate
import com.sonia.etftogo.core.game.canRespec
import com.sonia.etftogo.core.game.chooseLv10
import com.sonia.etftogo.core.game.deckCard
import com.sonia.etftogo.core.game.freePoints
import com.sonia.etftogo.core.game.levelUp
import com.sonia.etftogo.core.game.respec
import com.sonia.etftogo.core.game.trainingBalance
import com.sonia.etftogo.nav.AppRoute
import com.sonia.etftogo.nav.LocalNavigator
import com.sonia.etftogo.ui.design.LocalSkin
import com.sonia.etftogo.ui.design.palette
import com.sonia.etftogo.ui.design.SkinBar
import com.sonia.etftogo.ui.design.SkinButton
import com.sonia.etftogo.ui.design.SkinCard
import com.sonia.etftogo.ui.design.SkinDivider
import com.sonia.etftogo.ui.design.SkinFont
import com.sonia.etftogo.ui.design.SkinPage
import com.sonia.etftogo.ui.design.SkinPageTitle
import com.sonia.etftogo.ui.design.SkinSection
import com.sonia.etftogo.ui.design.skinText
import com.sonia.etftogo.ui.shell.LocalAppStore
import java.time.Instant

/**
 * 訓練 (contract 2026-12-06 §C.5, iPhone CardTrainingView): one card's level, its 攻守體速 and its moves. Training
 * points come from habits (簽到, 每日一題, 定期定額 …), never from an amount of money, and a collected card trains the
 * same whether it is held or not. Every change goes through `GameState`'s training rules, which say why when one can
 * not happen.
 */
@Composable
fun CardTrainingScreen(code: String) {
    val store = LocalAppStore.current
    val nav = LocalNavigator.current
    val p = LocalSkin.current.palette
    val portfolio by store.data.portfolio.collectAsStateWithLifecycle()
    val game = portfolio.game ?: GameState()
    val collected = game.collected[code] != null
    val current = game.deckCard(code, 1, store.battleSeries(code))
    var problem by remember { mutableStateOf<String?>(null) }
    var askRespec by remember { mutableStateOf(false) }

    /** Runs one training rule and saves it; the rule's reason (or the save's error) shows when nothing happened. */
    fun apply(change: (GameState) -> Pair<GameState, TrainingError?>) {
        var failure: TrainingError? = null
        val error = store.data.updateGame { state -> change(state).let { failure = it.second; it.first } }
        problem = error ?: failure?.message
    }

    SkinPage(testTag = "card-training") {
        SkinPageTitle("訓練")
        BattleCardTile(code, current.series, card = current, name = DexCharacters.name(code) ?: store.data.name(code))
        if (!collected) SkinCard {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(TrainingError.NotCollected.message, style = skinText(SkinFont.Body(14f), p.ink), modifier = Modifier.testTag("training-not-collected"))
                SkinButton("去圖鑑看看", onClick = { nav.push(AppRoute.DexBook) }, primary = false, horizontal = 18.dp)
            }
        }
        LevelCard(current, collected, game.trainingBalance) { apply { it.levelUp(code) } }
        problem?.let { Text(it, style = skinText(SkinFont.Body(13f), p.accent), modifier = Modifier.fillMaxWidth().testTag("training-error")) }

        val free = if (collected) game.freePoints(code) else 0
        SkinSection("素質", subtitle = "可以分配 $free 點，升一級多 1 點") {
            Column {
                for (stat in BattleStat.entries) {
                    Row(Modifier.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("${stat.label} ${current.alloc.value(stat)}（${current.alloc[stat]} 點）", style = skinText(SkinFont.Mono(15f), p.ink),
                            modifier = Modifier.weight(1f).testTag("training-value-${stat.rawValue}"))
                        SkinButton("＋1", onClick = { apply { it.allocate(code, stat) } }, primary = false, horizontal = 16.dp, enabled = free > 0,
                            modifier = Modifier.semantics { contentDescription = "${stat.label}加 1 點" }.testTag("training-stat-${stat.rawValue}"))
                    }
                }
                SkinDivider(seed = 7uL)
                val monthFree = game.canRespec(code, Instant.now())
                // Nothing handed out and nothing chosen: a respec would only use up the month.
                val enabled = collected && monthFree && (current.alloc.total > 0 || current.lv10 != null)
                Column(Modifier.padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    SkinButton("重新分配", onClick = { askRespec = true }, primary = false, horizontal = 18.dp, enabled = enabled,
                        modifier = Modifier.testTag("training-respec"))
                    Text(if (monthFree) "每張卡每個月可以重新分配一次，等級不變。" else "這個月用過了，下個月可以再用。", style = skinText(SkinFont.Body(12f), p.sub))
                }
            }
        }
        MovesSection(code, current, collected) { choice -> apply { it.chooseLv10(code, choice) } }
        SkinSection("訓練點怎麼來", footer = "訓練點只看習慣，跟投入多少錢沒有關係。") {
            Column {
                for (source in Training.Source.entries) {
                    Row(Modifier.padding(vertical = 6.dp).semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically) {
                        Text(source.label, style = skinText(SkinFont.Body(14f), p.ink), modifier = Modifier.weight(1f))
                        Spacer(Modifier.widthIn(min = 8.dp))
                        Text("${source.cadence} +${source.points}", style = skinText(SkinFont.Mono(13f), p.accent))
                    }
                }
            }
        }
        BattleDisclaimer()
    }

    if (askRespec) AlertDialog(
        onDismissRequest = { askRespec = false },
        title = { Text("重新分配素質？") },
        text = { Text("素質點全部拿回來重新分配，Lv10 的選擇也可以重選。等級不變，訓練點不會退回；每張卡每個月可以用一次。") },
        confirmButton = { TextButton(onClick = { askRespec = false; apply { it.respec(code, Instant.now()) } }) { Text("重新分配") } },
        dismissButton = { TextButton(onClick = { askRespec = false }) { Text("取消") } },
    )
}


@Composable
private fun LevelCard(current: DeckCard, collected: Boolean, balance: Int, levelUp: () -> Unit) {
    val p = LocalSkin.current.palette
    val level = current.level
    val atMax = level >= Training.maxLevel
    SkinCard {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Lv$level", style = skinText(SkinFont.Big(40f), p.ink), modifier = Modifier.testTag("training-level"))
                Spacer(Modifier.weight(1f))
                Text("訓練點 $balance", style = skinText(SkinFont.Title(15f), p.ink), modifier = Modifier.padding(bottom = 8.dp).testTag("training-balance"))
            }
            SkinBar(level.toDouble() / Training.maxLevel, height = 10.dp, label = "等級")
            Text(if (atMax) TrainingError.MaxLevel.message else "升到 Lv${level + 1} 要 ${Training.cost(level)} 點", style = skinText(SkinFont.Body(13f), p.sub))
            if (!atMax) SkinButton("升級", onClick = levelUp, stretch = true, enabled = collected, modifier = Modifier.testTag("training-levelup"))
        }
    }
}

@Composable
private fun MovesSection(code: String, current: DeckCard, collected: Boolean, choose: (Lv10Choice) -> Unit) {
    val p = LocalSkin.current.palette
    val enhanced = current.level >= Training.enhanceLevel
    SkinSection(if (enhanced) "招式強化" else "招式",
        subtitle = if (enhanced) "Lv${Training.enhanceLevel} 起，招式變強" else "練到 Lv${Training.enhanceLevel}，招式會變強") {
        Column(Modifier.padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            for (move in BattleMoves.moves(current)) {
                Column(Modifier.semantics(mergeDescendants = true) {}, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(move.label, style = skinText(SkinFont.Title(15f), p.ink))
                    Text(if (enhanced) move.enhancedSummary else move.summary, style = skinText(SkinFont.Body(12f), p.sub))
                }
            }
            SkinDivider(seed = 8uL)
            // Level 10's milestone: a second move or the stronger type bonus, picked once (a respec clears it).
            val choice = current.lv10
            when {
                current.level < Training.maxLevel ->
                    Text("練到 Lv10 可以選一個：學第二招，或讓相剋的加成從 ×1.5 變成 ×1.7。", style = skinText(SkinFont.Body(12f), p.sub))
                choice != null -> Text(if (choice == Lv10Choice.MOVE) "Lv10：學會了第二招" else "Lv10：相剋加成 ×1.7",
                    style = skinText(SkinFont.Body(13f), p.ink), modifier = Modifier.testTag("training-lv10-chosen"))
                else -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    val second = BattleMoves.second(code)
                    Text("Lv10 選一個（重新分配素質時可以重選）", style = skinText(SkinFont.Title(14f), p.ink))
                    SkinButton("學第二招：${second.label}", onClick = { choose(Lv10Choice.MOVE) }, stretch = true, enabled = collected,
                        modifier = Modifier.testTag("training-lv10-move"))
                    Text(second.enhancedSummary, style = skinText(SkinFont.Body(12f), p.sub))
                    SkinButton("相剋 ×1.7", onClick = { choose(Lv10Choice.BOOST) }, primary = false, stretch = true, enabled = collected,
                        modifier = Modifier.testTag("training-lv10-boost"))
                    Text("剋到對方時，傷害從 ×1.5 變成 ×1.7。", style = skinText(SkinFont.Body(12f), p.sub))
                }
            }
        }
    }
}
