package com.sonia.etftogo.ui.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sonia.etftogo.core.game.WidgetHero
import com.sonia.etftogo.core.game.WidgetSnapshot
import com.sonia.etftogo.ui.design.AppSkin
import com.sonia.etftogo.ui.design.LocalSkin
import com.sonia.etftogo.ui.design.SkinFont
import com.sonia.etftogo.ui.design.SkinPage
import com.sonia.etftogo.ui.design.SkinPageTitle
import com.sonia.etftogo.ui.design.palette
import com.sonia.etftogo.ui.design.skinText
import java.time.Instant

// DEBUG only (iPhone App/Design/SkinKitPreview.swift `WidgetPreview`, WidgetShared/StreakWidgetViews.swift): the
// 「連續定投」 widget's small and medium tiles in the worn 外觀主題, at the home screen's sizes, for three states. Android has
// no home-screen widget yet (Glance is not built); this shows what it is to look like. `--open widgetPreview`.

@Composable
fun WidgetPreview() {
    val skin = LocalSkin.current
    val p = skin.palette
    val now = remember { Instant.now() }
    val running = remember(skin.id) { WidgetSnapshot.sample(streak = 12, done = 2, skinID = skin.id, now = now) }
    val broken = remember(skin.id) { WidgetSnapshot.sample(streak = 0, longest = 5, done = 0, skinID = skin.id, now = now) }
    val newbie = remember { WidgetSnapshot.newbie(now) }
    SkinPage(testTag = "widget-preview-root") {
        SkinPageTitle("連續定投小工具")
        Text("${skin.code} · ${skin.name}", style = skinText(SkinFont.Mono(11f), p.sub).copy(letterSpacing = 1.5.sp))
        // Two small tiles side by side, so all five fit one screenshot.
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Tile("widget-preview-small-running", running, medium = false, skin)
            Tile("widget-preview-small-broken", broken, medium = false, skin)
        }
        Tile("widget-preview-medium-running", running, medium = true, skin)
        Tile("widget-preview-medium-broken", broken, medium = true, skin)
        Tile("widget-preview-small-newbie", newbie, medium = false, skin)
    }
}

/** One tile: the page colour with a 6dp band of the accent along the top (iPhone `StreakWidgetBackground`). */
@Composable
private fun Tile(tag: String, snapshot: WidgetSnapshot, medium: Boolean, skin: AppSkin) {
    val p = skin.palette
    val shape = RoundedCornerShape(22.dp)
    Box(Modifier.size(if (medium) 338.dp else 158.dp, 158.dp).clip(shape).background(p.page).border(1.dp, p.line, shape).testTag(tag)) {
        Box(Modifier.fillMaxWidth().height(6.dp).background(p.accent))
        Box(Modifier.fillMaxSize().padding(16.dp)) {
            if (medium) Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                StreakSmall(snapshot, skin, Modifier.width(116.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(snapshot.questLine, style = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = p.sub), maxLines = 1)
                    snapshot.quests.take(3).forEach { quest ->
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(if (quest.done) "●" else "○", style = TextStyle(fontSize = 14.sp, color = if (quest.done) p.ink else p.sub))
                            Text(quest.title, style = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.Medium, color = p.ink), maxLines = 1,
                                overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            } else StreakSmall(snapshot, skin, Modifier.fillMaxSize())
        }
    }
}

/** The big number and the words around it, and after a break the best run (iPhone `StreakSmallView`). System fonts only. */
@Composable
private fun StreakSmall(snapshot: WidgetSnapshot, skin: AppSkin, modifier: Modifier) {
    val p = skin.palette
    val hero = WidgetHero.of(snapshot)
    Column(modifier) {
        Text(hero.top, style = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = p.sub), maxLines = 1)
        Text("${hero.value}", style = TextStyle(fontSize = 56.sp, fontWeight = FontWeight.Bold, color = p.ink, lineHeight = 60.sp), maxLines = 1)
        Text(hero.bottom, style = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.Medium, color = p.sub), maxLines = 1)
        hero.record?.let {
            Spacer(Modifier.height(2.dp))
            Text(it, style = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Medium, color = p.sub), maxLines = 1)
        }
    }
}
