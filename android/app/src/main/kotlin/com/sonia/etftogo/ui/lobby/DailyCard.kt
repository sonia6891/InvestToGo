package com.sonia.etftogo.ui.lobby

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.sonia.etftogo.core.game.DailyQuiz
import com.sonia.etftogo.core.game.GameState
import com.sonia.etftogo.core.game.Training
import com.sonia.etftogo.core.game.checkInStreak
import com.sonia.etftogo.core.game.checkedIn
import com.sonia.etftogo.core.game.gameDay
import com.sonia.etftogo.core.game.quizAnswer
import com.sonia.etftogo.core.game.trainingBalance
import com.sonia.etftogo.core.game.unseenBattles
import com.sonia.etftogo.ui.design.LocalSkin
import com.sonia.etftogo.ui.design.SkinButton
import com.sonia.etftogo.ui.design.SkinCard
import com.sonia.etftogo.ui.design.SkinDivider
import com.sonia.etftogo.ui.design.SkinFont
import com.sonia.etftogo.ui.design.palette
import com.sonia.etftogo.ui.design.skinText
import java.time.Instant

/**
 * 每日 (iPhone `DailyCard`, contract §D.3): 訓練點 and 對戰 in its header, 簽到 (also done by opening the app), the seven
 * dots of the check-in streak, and 每日一題.
 */
@Composable
fun DailyCard(game: GameState, now: Instant, locked: Boolean, onCheckIn: () -> Unit, onQuiz: () -> Unit, onBattle: () -> Unit) {
    val p = LocalSkin.current.palette
    SkinCard(Modifier.testTag("daily-card")) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("每日", style = skinText(SkinFont.Title(17f), p.ink), modifier = Modifier.weight(1f))
            Text("訓練點 ${game.trainingBalance}", style = skinText(SkinFont.Mono(13f), p.accent), maxLines = 1, modifier = Modifier.testTag("daily-training"))
            val unseen = game.unseenBattles
            Box {
                SkinButton(LobbyShortcut.BATTLE.title, onClick = onBattle, primary = false, horizontal = 16.dp,
                    modifier = Modifier.testTag("lobby-battle").semantics { contentDescription = LobbyShortcut.spoken(LobbyShortcut.BATTLE, unseen) })
                LobbyShortcut.badgeText(unseen)?.let { LobbyBadge(it, Modifier.align(Alignment.TopEnd).offset(6.dp, (-2).dp)) }
            }
        }
        Spacer(Modifier.height(10.dp))
        val points = Training.Source.CHECKIN.points
        if (game.checkedIn(gameDay(now))) Text("今天已簽到 +$points", style = skinText(SkinFont.Body(14f), p.ink), modifier = Modifier.testTag("daily-checkin"))
        else SkinButton("簽到 +$points", onClick = onCheckIn, horizontal = 18.dp, enabled = !locked, modifier = Modifier.testTag("daily-checkin"))
        Spacer(Modifier.height(10.dp))
        val streak = game.checkInStreak(now)
        val filled = Training.streakDots(streak)
        Row(Modifier.clearAndSetSemantics { contentDescription = if (streak > 0) "連續簽到 $streak 天" else "還沒有連續簽到" }.testTag("daily-streak"),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            repeat(7) { i -> Box(Modifier.size(10.dp).background(if (i < filled) p.accent else p.line, CircleShape)) }
            Spacer(Modifier.weight(1f))
            Text(if (streak > 0) "連續 $streak 天" else "連續 7 天再 +${Training.Source.STREAK7.points}", style = skinText(SkinFont.Body(12f), p.sub))
        }
        Spacer(Modifier.height(10.dp))
        SkinDivider(seed = 11uL)
        Spacer(Modifier.height(10.dp))
        val answer = game.quizAnswer(now)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (answer != null) {
                Text(if (answer.correct) "每日一題：今天答對了" else "每日一題：今天答過了", style = skinText(SkinFont.Body(14f), p.ink),
                    modifier = Modifier.weight(1f).testTag("daily-quiz-done"))
                SkinButton("看解析", onClick = onQuiz, primary = false, horizontal = 14.dp, modifier = Modifier.testTag("daily-quiz-review"))
            } else {
                SkinButton("每日一題", onClick = onQuiz, primary = false, horizontal = 18.dp, enabled = DailyQuiz.bank.isNotEmpty(),
                    modifier = Modifier.testTag("daily-quiz-open"))
                Spacer(Modifier.weight(1f))
                Text("答對答錯都 +${Training.Source.QUIZ.points}", style = skinText(SkinFont.Body(12f), p.sub))
            }
        }
    }
}
