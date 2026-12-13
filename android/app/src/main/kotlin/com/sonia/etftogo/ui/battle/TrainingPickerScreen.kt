package com.sonia.etftogo.ui.battle

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sonia.etftogo.core.game.BattleDeck
import com.sonia.etftogo.core.game.DexCharacters
import com.sonia.etftogo.core.game.DexSeries
import com.sonia.etftogo.core.game.GameState
import com.sonia.etftogo.core.game.deckCard
import com.sonia.etftogo.core.game.trainingBalance
import com.sonia.etftogo.core.models.Fund
import com.sonia.etftogo.nav.AppRoute
import com.sonia.etftogo.nav.LocalNavigator
import com.sonia.etftogo.ui.design.LocalSkin
import com.sonia.etftogo.ui.design.SkinButton
import com.sonia.etftogo.ui.design.SkinCard
import com.sonia.etftogo.ui.design.SkinFont
import com.sonia.etftogo.ui.design.SkinPage
import com.sonia.etftogo.ui.design.SkinPageTitle
import com.sonia.etftogo.ui.design.palette
import com.sonia.etftogo.ui.design.skinText
import com.sonia.etftogo.ui.dividends.SectionHeading
import com.sonia.etftogo.ui.shell.LocalAppStore

/** 訓練卡片頁的純規則（iPhone `TrainingPickerView.columns`），在 TrainingPickerTest 測。 */
object TrainingPicker {
    /** 系統字級放大到這個倍數以上算「大字級」（iPhone 的 accessibility 字級）。 */
    const val LARGE_TEXT_SCALE = 1.5f

    /** 一排三張；大字級時一排兩張，名字和數字才看得清楚。 */
    fun columns(fontScale: Float): Int = if (fontScale >= LARGE_TEXT_SCALE) 2 else 3
}

/**
 * 對戰首頁「訓練卡片」打開的頁面（iPhone `TrainingPickerView`，使用者 2026-12-13 導覽改版；在那之前訓練只在圖鑑卡上）：
 * 上面是訓練點，下面是每一張收集到、能上場的卡（`BattleDeck.candidates`，和挑牌組列的一樣），各自顯示等級和攻守體速，
 * 點了打開和圖鑑卡同一個訓練畫面（[CardTrainingScreen]）。
 */
@Composable
fun TrainingPickerScreen() {
    val store = LocalAppStore.current
    val nav = LocalNavigator.current
    val p = LocalSkin.current.palette
    val portfolio by store.data.portfolio.collectAsStateWithLifecycle()
    val game = portfolio.game ?: GameState()
    val funds = remember(game.collected) { BattleDeck.candidates(game.collected, store.market.dexFunds) }
    val perRow = TrainingPicker.columns(LocalDensity.current.fontScale)

    SkinPage(testTag = "training-picker") {
        SkinPageTitle("訓練")
        SkinCard {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("訓練點 ${game.trainingBalance}", style = skinText(SkinFont.Title(17f), p.ink), modifier = Modifier.testTag("train-pick-balance"))
                Text("選一張卡，用訓練點升級、分配素質。", style = skinText(SkinFont.Body(13f), p.sub))
            }
        }
        if (funds.isEmpty()) {
            SkinCard {
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("還沒有收集到圖鑑卡。在圖鑑收集卡之後，就能在這裡訓練。", style = skinText(SkinFont.Body(14f), p.ink),
                        modifier = Modifier.testTag("train-pick-empty"))
                    SkinButton("去圖鑑看看", onClick = { nav.push(AppRoute.DexBook) }, primary = false, horizontal = 18.dp)
                }
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionHeading("我的卡")
                for (row in funds.chunked(perRow)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (fund in row) PickTile(fund, game, Modifier.weight(1f)) { nav.push(AppRoute.CardTraining(fund.id)) }
                        repeat(perRow - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
        BattleDisclaimer()
    }
}

/** 一張可以訓練的卡：和挑牌組一樣的小卡，點了進它的訓練。 */
@Composable
private fun PickTile(fund: Fund, game: GameState, modifier: Modifier, open: () -> Unit) {
    val card = game.deckCard(fund.id, 1, DexSeries.of(fund))
    Box(modifier.clickable(role = Role.Button, onClick = open).testTag("train-pick-${fund.id}")) {
        BattleCardTile(fund.id, card.series, card = card, name = DexCharacters.name(fund.id) ?: fund.name, compact = true)
    }
}
