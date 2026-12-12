package com.sonia.etftogo.ui.game

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sonia.etftogo.core.design.SkinArtName
import com.sonia.etftogo.core.game.Achievement
import com.sonia.etftogo.core.game.Achievements
import com.sonia.etftogo.core.game.GameState
import com.sonia.etftogo.core.game.refreshAchievements
import com.sonia.etftogo.ui.dex.DexBookLink
import com.sonia.etftogo.ui.design.LocalSkin
import com.sonia.etftogo.ui.design.SkinBar
import com.sonia.etftogo.ui.design.SkinCard
import com.sonia.etftogo.ui.design.SkinFont
import com.sonia.etftogo.ui.design.SkinImage
import com.sonia.etftogo.ui.design.SkinPage
import com.sonia.etftogo.ui.design.SkinSectionHeading
import com.sonia.etftogo.ui.design.SkinStage
import com.sonia.etftogo.ui.design.palette
import com.sonia.etftogo.ui.design.skinText
import com.sonia.etftogo.ui.shell.LocalAppStore
import java.time.Instant

/**
 * 成就 (iPhone `AchievementsView`, spec 5.11): the 3D target top right, 「成就」 and how many are unlocked, 「我的圖鑑」,
 * then the badges in three groups. Unlocked: the skin's stage with an object and the day. Locked: the stage's empty
 * outline with 「?」, a bar and the numbers. A tap opens the badge's sheet. Goals are counts, never money (spec 6.5).
 * On appear the wall checks what time alone reaches (a holding's first anniversary) and clears what was waiting to be
 * celebrated, as iPhone does.
 */
@Composable
fun AchievementsScreen() {
    val store = LocalAppStore.current
    val p = LocalSkin.current.palette
    val portfolio by store.data.portfolio.collectAsStateWithLifecycle()
    var detail by remember { mutableStateOf<Achievement?>(null) }
    val game = portfolio.game ?: GameState()
    val now = Instant.now()
    val wall = remember { Achievements.shown() }
    val unlocked = wall.count { it.id in game.unlocked }

    LaunchedEffect(Unit) {
        store.data.updateGame { it.refreshAchievements(store.data.portfolio.value, Instant.now()).first }
        store.data.clearPendingUnlocks()
        AchievementSeen.visited(store.data.settings)
    }
    // Unlocked while the wall was up: seen as well.
    DisposableEffect(Unit) { onDispose { AchievementSeen.visited(store.data.settings) } }

    SkinPage(testTag = "achievements") {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(AchievementText.badgeCount(unlocked), style = skinText(SkinFont.Mono(11f), p.sub))
                Text("成就", style = skinText(SkinFont.Title(34f), p.ink), modifier = Modifier.semantics { heading() })
                Text(AchievementText.count(unlocked, wall.size), style = skinText(SkinFont.Mono(12f), p.sub),
                    modifier = Modifier.testTag("achievements-count"))
            }
            SkinImage(SkinArtName.ACHIEVEMENTS, Modifier.size(96.dp))
        }
        DexBookLink()
        AchievementGroup.of(wall).forEach { group ->
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                SkinSectionHeading(group.title, Modifier.semantics { heading() })
                Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
                    group.items.chunked(3).forEach { row ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.Top) {
                            row.forEach { item ->
                                val progress = AchievementProgress.of(item, game, portfolio, now)
                                AchievementBadge(item, progress, Modifier.weight(1f)
                                    .clickable(role = Role.Button) { detail = item }
                                    .clearAndSetSemantics {
                                        contentDescription = item.title
                                        stateDescription = AchievementText.value(item, progress)
                                        onClick("看達成條件") { detail = item; true }
                                    }
                                    .testTag("achievement-${item.id}"))
                            }
                            repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
            }
        }
    }

    detail?.let { item -> AchievementDetailSheet(item, AchievementProgress.of(item, game, portfolio, Instant.now())) { detail = null } }
}

/** One badge on the wall (iPhone `AchievementBadge`). */
@Composable
private fun AchievementBadge(item: Achievement, progress: AchievementProgress, modifier: Modifier) {
    val p = LocalSkin.current.palette
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        val date = progress.unlockedAt
        if (date != null) {
            SkinStage(84.dp) { SkinImage(AchievementText.art(item.id), Modifier.fillMaxSize().padding(18.dp)) }
            Text(item.title, style = skinText(SkinFont.Title(12f), p.ink), textAlign = TextAlign.Center, maxLines = 2)
            Text(AchievementText.day(date), style = skinText(SkinFont.Mono(10f), p.sub))
        } else {
            SkinStage(84.dp, locked = true) { Text("?", style = skinText(SkinFont.Big(30f), p.dim)) }
            Text(item.title, style = skinText(SkinFont.Title(12f), p.sub), textAlign = TextAlign.Center, maxLines = 2)
            if (item.comingSoon) {
                Text(AchievementText.comingSoon, style = skinText(SkinFont.Mono(10f), p.sub))
            } else {
                SkinBar(progress.progress.toDouble() / maxOf(progress.goal, 1), Modifier.width(64.dp), height = 8.dp)
                Text(AchievementText.progressText(progress.progress, progress.goal), style = skinText(SkinFont.Mono(10f), p.sub))
            }
        }
    }
}

/**
 * One achievement up close (iPhone `AchievementDetailSheet`, ACH-DETAILS): the badge on the skin's stage, how to earn
 * it, and either how far along it is or the day it was reached.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AchievementDetailSheet(item: Achievement, progress: AchievementProgress, close: () -> Unit) {
    val p = LocalSkin.current.palette
    ModalBottomSheet(onDismissRequest = close, sheetState = rememberModalBottomSheetState(), containerColor = p.page) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 24.dp).testTag("ach-detail"),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(Modifier.fillMaxWidth()) {
                Spacer(Modifier.weight(1f))
                Box(Modifier.size(48.dp).clickable(role = Role.Button, onClick = close).semantics { contentDescription = "關閉" }
                    .testTag("ach-detail-close"), contentAlignment = Alignment.Center) {
                    Text("×", style = skinText(SkinFont.Title(22f), p.sub), modifier = Modifier.clearAndSetSemantics {})
                }
            }
            val date = progress.unlockedAt
            SkinStage(140.dp, Modifier.clearAndSetSemantics {}, locked = date == null) {
                if (date != null) SkinImage(AchievementText.art(item.id), Modifier.fillMaxSize().padding(30.dp))
                else Text("?", style = skinText(SkinFont.Big(48f), p.dim))
            }
            Text(item.title, style = skinText(SkinFont.Title(24f), p.ink), textAlign = TextAlign.Center,
                modifier = Modifier.semantics { heading() }.testTag("ach-detail-title"))
            if (item.detail.isNotEmpty()) {
                Text(item.detail, style = skinText(SkinFont.Body(15f), p.sub), textAlign = TextAlign.Center, modifier = Modifier.testTag("ach-detail-how"))
            }
            SkinCard {
                when {
                    date != null -> Column(Modifier.semantics(mergeDescendants = true) {}.testTag("ach-detail-date"), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("達成日期", style = skinText(SkinFont.Mono(11f), p.sub))
                        Text(AchievementText.day(date), style = skinText(SkinFont.Title(18f), p.ink))
                    }
                    item.comingSoon -> Text(AchievementText.comingSoon, style = skinText(SkinFont.Body(14f), p.sub))
                    else -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(Modifier.fillMaxWidth()) {
                            Text("進度", style = skinText(SkinFont.Mono(11f), p.sub))
                            Spacer(Modifier.weight(1f))
                            Text(AchievementText.progressText(progress.progress, progress.goal), style = skinText(SkinFont.Mono(14f), p.ink),
                                modifier = Modifier.testTag("ach-detail-progress"))
                        }
                        SkinBar(progress.progress.toDouble() / progress.goal, label = "${item.title}進度")
                        Text(AchievementText.remaining(progress.progress, progress.goal), style = skinText(SkinFont.Body(12f), p.sub))
                    }
                }
            }
        }
    }
}
