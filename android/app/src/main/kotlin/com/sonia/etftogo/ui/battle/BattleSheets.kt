package com.sonia.etftogo.ui.battle

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.sonia.etftogo.battle.BattleService
import com.sonia.etftogo.core.game.BattleText
import com.sonia.etftogo.core.game.DexSeries
import com.sonia.etftogo.core.game.NicknameRules
import com.sonia.etftogo.ui.design.LocalSkin
import com.sonia.etftogo.ui.design.palette
import com.sonia.etftogo.ui.design.RegularHexagonShape
import com.sonia.etftogo.ui.design.SkinButton
import com.sonia.etftogo.ui.design.SkinCard
import com.sonia.etftogo.ui.design.SkinFont
import com.sonia.etftogo.ui.design.SkinImage
import com.sonia.etftogo.ui.design.SkinSection
import com.sonia.etftogo.ui.design.skinText
import com.sonia.etftogo.ui.dex.dexArt
import com.sonia.etftogo.ui.dex.seriesColor
import com.sonia.etftogo.ui.shell.LocalAppStore
import kotlinx.coroutines.launch
import kotlin.math.cos
import kotlin.math.sin

// 相剋輪, 怎麼玩 and 取暱稱 (iPhone TypeWheelView.swift, NicknameSheet.swift): each on a full-height sheet with its own
// title, as on iPhone.

/**
 * 相剋輪: the four series round a circle, each arrow pointing at the series it beats (市值型 → 主題 → 高股息 → 債券 →
 * 市值型). A game rule only, and the words under it say so.
 */
@Composable
fun TypeWheel(modifier: Modifier = Modifier) {
    val p = LocalSkin.current.palette
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Box(Modifier.size(wheelSide).testTag("type-wheel").clearAndSetSemantics { contentDescription = BattleText.wheelSpoken }) {
                val sub = p.sub
                Canvas(Modifier.fillMaxSize()) {
                    val center = Offset(size.width / 2, size.height / 2)
                    val radius = (wheelSide / 2 - 40.dp).toPx()
                    val head = 9.dp.toPx()
                    val gap = 0.45f
                    val path = Path()
                    fun point(from: Offset, length: Float, angle: Float) = Offset(from.x + length * cos(angle), from.y + length * sin(angle))
                    for (index in 0 until 4) {
                        val degrees = index * 90f
                        val start = Math.toRadians((degrees - 90.0)).toFloat() + gap
                        val end = Math.toRadians(degrees.toDouble()).toFloat() - gap
                        // Increasing angles run clockwise on screen (y grows downwards).
                        path.arcToRad(androidx.compose.ui.geometry.Rect(center, radius), start, end - start, forceMoveTo = true)
                        val tip = point(center, radius, end)
                        val heading = end + (Math.PI / 2).toFloat()
                        path.moveTo(point(tip, -head, heading - 0.5f).x, point(tip, -head, heading - 0.5f).y)
                        path.lineTo(tip.x, tip.y)
                        path.lineTo(point(tip, -head, heading + 0.5f).x, point(tip, -head, heading + 0.5f).y)
                    }
                    drawPath(path, sub, style = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                }
                BattleText.wheelOrder.forEachIndexed { index, series -> WheelNode(series, index) }
            }
        }
        Text(BattleText.wheel, style = skinText(SkinFont.Body(14f), p.ink))
        BattleDisclaimer()
    }
}

private val wheelSide: Dp = 250.dp

/** Node [index]'s centre: the top first, then clockwise; the node (46 + its label) is centred on it. */
@Composable
private fun WheelNode(series: DexSeries, index: Int) {
    val p = LocalSkin.current.palette
    val angle = Math.toRadians(index * 90.0 - 90.0)
    val radius = wheelSide.value / 2 - 40
    val x = wheelSide.value / 2 + radius * cos(angle)
    val y = wheelSide.value / 2 + radius * sin(angle)
    val width = 76f
    val height = 68f
    Column(Modifier.offset((x - width / 2).toFloat().dp, (y - 23).toFloat().dp).size(width.dp, height.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Box(Modifier.size(46.dp).clip(RegularHexagonShape).background(seriesColor(series)), contentAlignment = Alignment.Center) {
            SkinImage(dexArt(series), Modifier.size(24.dp))
        }
        Text(series.rawValue, style = skinText(SkinFont.Title(12f), p.ink), textAlign = TextAlign.Center)
    }
}

/** A sheet's top line: its title in the middle, 取消 on the left when [cancel] is given (iPhone's inline title). */
@Composable
internal fun BattleSheetTitle(title: String, cancel: (() -> Unit)? = null, cancelTag: String? = null) {
    val p = LocalSkin.current.palette
    Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(top = 4.dp, bottom = 6.dp)) {
        if (cancel != null) {
            Box(Modifier.align(Alignment.CenterStart).defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                .clickable(onClick = cancel).let { if (cancelTag != null) it.testTag(cancelTag) else it }, contentAlignment = Alignment.CenterStart) {
                Text("取消", style = skinText(SkinFont.Body(15f), p.accent))
            }
        }
        Text(title, style = skinText(SkinFont.Title(17f), p.ink), modifier = Modifier.align(Alignment.Center).semantics { heading() })
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BattleSheet(onDismiss: () -> Unit, content: @Composable () -> Unit) {
    val p = LocalSkin.current.palette
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = p.page) {
        content()
    }
}

/** The wheel on its own sheet, from 對戰首頁's 「相剋輪」. */
@Composable
fun TypeWheelSheet(onDismiss: () -> Unit) {
    BattleSheet(onDismiss) {
        BattleSheetTitle("相剋輪")
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)) {
            TypeWheel()
            SkinButton("知道了", onClick = onDismiss, stretch = true, modifier = Modifier.testTag("type-wheel-close"))
        }
    }
}

/**
 * 怎麼玩: the whole game on one page, in the order a player meets it, then the 相剋輪. Opens by itself the first time
 * 對戰 is opened, and from 「怎麼玩」 on 對戰首頁 any time. The numbers are `Battle`'s own.
 */
@Composable
fun BattleHowToSheet(onDismiss: () -> Unit) {
    val p = LocalSkin.current.palette
    BattleSheet(onDismiss) {
        BattleSheetTitle("怎麼玩對戰")
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)) {
            SkinCard(Modifier.testTag("battle-how-to")) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    BattleText.howToSteps.forEachIndexed { i, step ->
                        Row(Modifier.semantics(mergeDescendants = true) {}, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text("${i + 1}", style = skinText(SkinFont.Mono(13f), p.accent), textAlign = TextAlign.End,
                                modifier = Modifier.widthIn(min = 18.dp).padding(top = 2.dp))
                            Text(step, style = skinText(SkinFont.Body(15f), p.ink))
                        }
                    }
                }
            }
            Text("相剋輪", style = skinText(SkinFont.Title(16f), p.ink), modifier = Modifier.semantics { heading() })
            TypeWheel()
            SkinButton("知道了", onClick = onDismiss, stretch = true, modifier = Modifier.testTag("battle-how-to-close"))
        }
    }
}

/**
 * 取暱稱: the name opponents see. Checked with the server's own rules as the person types (`NicknameRules`), then saved
 * to the account. With [local], for 面對面對戰 without a cloud nickname (design 2026-12-08 §5.7): the same check, then
 * kept on this phone as `GameState.faceToFaceNickname`; the server is never called.
 *
 * iPhone starts a first nickname from the name Apple gave at sign-in; Google sign-in on Android keeps no name, so the
 * field starts empty ([NicknameRules.suggestion] is there for when it does).
 */
@Composable
fun NicknameSheet(initial: String, onDismiss: () -> Unit, local: Boolean = false, onSaved: () -> Unit = {}) {
    val store = LocalAppStore.current
    val service = remember(store) { BattleService.of(store) }
    val p = LocalSkin.current.palette
    val scope = rememberCoroutineScope()
    var text by remember { mutableStateOf(initial) }
    var saving by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf<String?>(null) }
    val focus = remember { FocusRequester() }
    val problem = NicknameRules.problem(text)
    val shown = failure ?: if (text.isNotEmpty() && problem != null) NicknameRules.message(problem) else null
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }

    fun save() {
        if (problem != null || saving) return
        saving = true
        failure = null
        if (local) {
            val folded = NicknameRules.fold(text)
            val error = store.data.updateGame { it.copy(faceToFaceNickname = folded) }
            saving = false
            if (error == null) { onSaved(); onDismiss() } else failure = BattleText.unknown
            return
        }
        scope.launch {
            try {
                service.setNickname(text)
                saving = false
                onSaved()
                onDismiss()
            } catch (e: Exception) {
                saving = false
                failure = BattleService.message(e)
            }
        }
    }

    BattleSheet(onDismiss) {
        BattleSheetTitle("取暱稱", cancel = onDismiss, cancelTag = "nickname-cancel")
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)) {
            SkinSection("暱稱", footer = BattleText.privacy) {
                OutlinedTextField(
                    text, { text = it; failure = null },
                    Modifier.fillMaxWidth().padding(vertical = 8.dp).focusRequester(focus).testTag("nickname-field"),
                    placeholder = { Text("2–10 個字", style = skinText(SkinFont.Body(15f), p.sub)) },
                    textStyle = skinText(SkinFont.Body(16f), p.ink),
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = p.accent, unfocusedBorderColor = p.line, cursorColor = p.accent),
                )
            }
            if (shown != null) Text(shown, style = skinText(SkinFont.Body(13f), p.accent), modifier = Modifier.testTag("nickname-error"))
            SkinButton(if (saving) "儲存中…" else "儲存", onClick = ::save, stretch = true, enabled = problem == null && !saving,
                modifier = Modifier.testTag("nickname-save"))
            Spacer(Modifier.size(8.dp))
        }
    }
}
