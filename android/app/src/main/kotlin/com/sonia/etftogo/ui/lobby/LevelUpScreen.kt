package com.sonia.etftogo.ui.lobby

import android.view.accessibility.AccessibilityManager
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.sonia.etftogo.core.design.SkinArtName
import com.sonia.etftogo.ui.design.AppSkins
import com.sonia.etftogo.ui.design.DecorPage
import com.sonia.etftogo.ui.design.LocalSkin
import com.sonia.etftogo.ui.design.LocalUiTesting
import com.sonia.etftogo.ui.design.SkinButton
import com.sonia.etftogo.ui.design.SkinCard
import com.sonia.etftogo.ui.design.SkinCheck
import com.sonia.etftogo.ui.design.SkinDecor
import com.sonia.etftogo.ui.design.SkinFont
import com.sonia.etftogo.ui.design.SkinImage
import com.sonia.etftogo.ui.design.SkinMotion
import com.sonia.etftogo.ui.design.SkinStage
import com.sonia.etftogo.ui.design.SkinTag
import com.sonia.etftogo.ui.design.palette
import com.sonia.etftogo.ui.design.rememberClock
import com.sonia.etftogo.ui.design.rememberReduceMotion
import com.sonia.etftogo.ui.design.skinText
import kotlinx.coroutines.delay
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * LEVEL×UP (iPhone `LevelUpView`, spec 5.4): the level rolls up from [LevelUpMoment.from], then the rewards one by one.
 * 「收下」 records it ([onAccept]); 「去換上」 (a skin this level opened, not worn, not a member) goes to 外觀主題
 * ([onWear]). The iPhone's 「分享這一刻」 picture is not on Android yet (open question in PARITY).
 */
@Composable
fun LevelUpScreen(moment: LevelUpMoment, wearsMemberSkins: Boolean, onAccept: () -> Unit, onWear: (String) -> Unit) {
    val skin = LocalSkin.current
    val p = skin.palette
    val testing = LocalUiTesting.current
    val reduce = rememberReduceMotion()
    val view = LocalView.current
    val context = LocalContext.current
    val confirm = rememberConfirm()
    var appeared by remember { mutableStateOf(testing) }
    var shown by remember { mutableIntStateOf(if (testing) moment.level else moment.from) }
    val rewards = moment.shown(wearsMemberSkins)
    var revealed by remember { mutableIntStateOf(if (testing) rewards.size else 0) }
    var swell by remember { mutableStateOf(false) }
    val appear by animateFloatAsState(if (appeared || reduce) 1f else 0.6f, tween(if (reduce) 250 else 450), label = "appear")
    val fade by animateFloatAsState(if (appeared) 1f else 0f, tween(300), label = "fade")
    val swellScale by animateFloatAsState(if (swell && !reduce) 1.18f else 1f, tween(200), label = "swell")

    LaunchedEffect(moment) {
        appeared = true
        val am = context.getSystemService(AccessibilityManager::class.java)
        @Suppress("DEPRECATION") if (am?.isEnabled == true) view.announceForAccessibility("升到等級 ${moment.level}，${moment.reason}")
        if (testing) return@LaunchedEffect
        if (reduce) {
            shown = moment.level; delay(250); confirm(null); revealed = rewards.size; return@LaunchedEffect
        }
        delay(450)
        val steps = max(moment.level - moment.from, 0)
        val gap = if (steps > 0) min(0.32, 1.4 / steps) else 0.0
        for (level in moment.from + 1..moment.level) { shown = level; delay((gap * 1000).toLong()) }
        shown = moment.level
        confirm(null)
        swell = true; delay(220); swell = false
        for (i in rewards.indices) { delay(380); revealed = i + 1 }
    }

    val wear = moment.unlockedSkin?.takeIf { !wearsMemberSkins && it != skin.id }
    Column(Modifier.fillMaxSize().background(p.page).safeDrawingPadding().testTag("levelup")) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(top = 36.dp, bottom = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(18.dp)) {
            Box(contentAlignment = Alignment.TopCenter) {
                LevelUpRays(spinning = !reduce && !testing, Modifier.size(380.dp).offset(y = (-80).dp).alpha(fade))
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(Modifier.padding(bottom = 18.dp).scale(appear).alpha(fade).clearAndSetSemantics { }, contentAlignment = Alignment.Center) {
                        SkinDecor(DecorPage.SPLASH, Modifier.size(390.dp, 280.dp))
                        SkinStage(200.dp) { SkinImage(SkinArtName.DIVIDENDS, Modifier.padding(36.dp)) }
                    }
                    Text("LEVEL×UP", style = skinText(SkinFont.Mono(13f), p.sub))
                    Text("LV.$shown", style = skinText(SkinFont.Big(72f), p.ink), maxLines = 1,
                        modifier = Modifier.scale(swellScale).semantics { contentDescription = "LV.${moment.level}" }.testTag("levelup-level"))
                    SkinTag(moment.reason)
                }
            }
            SkinCard(Modifier.fillMaxWidth()) {
                Text("獎勵", style = skinText(SkinFont.Mono(11f), p.sub))
                rewards.forEachIndexed { index, reward ->
                    val on = index < revealed
                    Row(Modifier.padding(top = 10.dp).alpha(if (on) 1f else 0f).offset(y = if (on || reduce) 0.dp else 10.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SkinCheck(done = true, size = 18.dp)
                        Text(reward, style = skinText(SkinFont.Body(14f), p.ink))
                    }
                }
            }
        }
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp),
            horizontalAlignment = Alignment.CenterHorizontally) {
            SkinButton("收下", onClick = onAccept, stretch = true, modifier = Modifier.testTag("levelup-accept"))
            if (wear != null) SkinButton("去換上", onClick = { confirm(AppSkins.named(wear)); onWear(wear) }, primary = false, stretch = true,
                modifier = Modifier.testTag("levelup-wear").semantics { contentDescription = "去換上「${AppSkins.named(wear).name}」外觀主題" })
        }
    }
}

/** Sixteen rays turning slowly behind the numeral (iPhone `LevelUpRays`), faded toward the edge. */
@Composable
private fun LevelUpRays(spinning: Boolean, modifier: Modifier) {
    val skin = LocalSkin.current
    val motion = SkinMotion.of(skin)
    val tint = skin.palette.accent
    val clock by rememberClock(spinning)
    Canvas(modifier.clearAndSetSemantics { }) {
        val t = if (spinning) clock.toDouble() else 0.0
        val turn = (if (motion.stepped) kotlin.math.floor(t * 8) / 8 else t) * 0.15
        val c = Offset(size.width / 2, size.height / 2)
        val r = max(size.width, size.height)
        val rays = 16
        val w = Math.PI / rays * 0.6
        val fadeOut = Brush.radialGradient(listOf(tint.copy(alpha = 0.2f), Color.Transparent), c, 190.dp.toPx())
        for (i in 0 until rays) {
            val a = turn + i.toDouble() / rays * 2 * Math.PI
            val path = Path().apply {
                moveTo(c.x, c.y)
                lineTo(c.x + (cos(a - w) * r).toFloat(), c.y + (sin(a - w) * r).toFloat())
                lineTo(c.x + (cos(a + w) * r).toFloat(), c.y + (sin(a + w) * r).toFloat())
                close()
            }
            drawPath(path, fadeOut)
        }
    }
}
