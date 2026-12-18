package com.sonia.etftogo.ui.member

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sonia.etftogo.core.design.SkinArtName
import com.sonia.etftogo.core.models.AIConsent
import com.sonia.etftogo.core.models.MemberFeature
import com.sonia.etftogo.nav.AppRoute
import com.sonia.etftogo.nav.LocalNavigator
import com.sonia.etftogo.ui.design.LocalSkin
import com.sonia.etftogo.ui.design.SkinButton
import com.sonia.etftogo.ui.design.SkinCard
import com.sonia.etftogo.ui.design.SkinFont
import com.sonia.etftogo.ui.design.SkinImage
import com.sonia.etftogo.ui.design.palette
import com.sonia.etftogo.ui.design.skinText
import com.sonia.etftogo.ui.shell.LocalAppStore

/** Under the lock card's button, about the preview beneath it (iPhone `MemberLockCopy.sample`). */
object MemberLockCopy {
    const val sample = "這是範例畫面，不是你的資料"
    const val memberOnly = "怪獸會員專屬"
    const val lookMember = "看看怪獸會員"
    const val aiOnly = "會員＋AI 專屬"
    const val lookAI = "看看會員＋AI"
}

/**
 * The gate of every 【怪獸會員】 screen (iPhone `MemberLock`): someone who may use [feature] (a plan, the 7 days, the demo
 * member) sees [content]; anyone else sees a card naming the feature with 「看看怪獸會員」 (to 會員), and below it the whole
 * [preview], dimmed, not touchable and hidden from TalkBack. Only the one shown is composed, so a non-member's phone
 * never works out the member screen. Use it inside the screen's [com.sonia.etftogo.ui.design.SkinPage]:
 *
 * ```
 * SkinPage(testTag = "backtest") { MemberLock(MemberFeature.BACKTEST, preview = { SampleChart() }) { RealBacktest() } }
 * ```
 */
@Composable
fun ColumnScope.MemberLock(
    feature: MemberFeature,
    preview: @Composable ColumnScope.() -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    val membership = LocalAppStore.current.membership
    val access by membership.access.collectAsStateWithLifecycle()
    if (access.has(feature)) {
        // Opened during the 7 days: kept for the record (nothing for a member).
        LaunchedEffect(feature) { membership.noteUse(feature) }
        content()
    } else {
        Column(Modifier.fillMaxWidth().testTag("member-lock-${feature.rawValue}"), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            LockCard(MemberLockCopy.memberOnly, feature.title, feature.pitch, MemberLockCopy.lookMember, AppRoute.Member, sample = true)
            Column(Modifier.fillMaxWidth().alpha(0.35f).clearAndSetSemantics {}, verticalArrangement = Arrangement.spacedBy(14.dp)) {
                // Not touchable: every touch is taken before the preview sees it.
                Column(Modifier.fillMaxWidth().then(blockTouches), verticalArrangement = Arrangement.spacedBy(14.dp)) { preview() }
            }
        }
    }
}

/**
 * The gate of every 【會員＋AI】 screen (iPhone `AIGate` and `AIDocGate`): a 會員＋AI subscriber (or `--demo-ai`) sees
 * [content]; anyone else (the 7 days included: they never open the AI tools) sees 「會員＋AI 專屬」, what the tool does,
 * 「看看會員＋AI」 (to `memberAI`) when Play sells the plan here, and [note]. No sample beneath: an AI answer is never faked.
 */
@Composable
fun ColumnScope.AILock(title: String, pitch: String, tag: String, note: String = AILockCopy.explains, content: @Composable ColumnScope.() -> Unit) {
    val access by LocalAppStore.current.membership.access.collectAsStateWithLifecycle()
    if (access.hasAI || access.aiTrial) AIConsentGate(content)
    else {
        val p = LocalSkin.current.palette
        val nav = LocalNavigator.current
        SkinCard(Modifier.testTag("ai-lock-$tag")) {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SkinImage(SkinArtName.CROWN, Modifier.size(36.dp))
                Text(MemberLockCopy.aiOnly, style = skinText(SkinFont.Mono(12f), p.sub))
                Text(title, style = skinText(SkinFont.Title(20f), p.ink), textAlign = TextAlign.Center)
                Text(pitch, style = skinText(SkinFont.Body(13f), p.sub), textAlign = TextAlign.Center)
                if (access.aiOnSale) SkinButton(MemberLockCopy.lookAI, onClick = { nav.push(AppRoute.MemberAI) }, modifier = Modifier.testTag("ai-lock-open"))
                Text(note, style = skinText(SkinFont.Body(11f), p.sub), textAlign = TextAlign.Center)
            }
        }
    }
}

/**
 * 「用 AI 之前，先跟你說一聲」 ([AIConsent]): once, before the first AI tool opens; [content] only after 「我同意，開始用」.
 * iPhone `AIConsentGate`.
 */
@Composable
private fun ColumnScope.AIConsentGate(content: @Composable ColumnScope.() -> Unit) {
    val store = LocalAppStore.current
    val testing = com.sonia.etftogo.ui.design.LocalUiTesting.current
    var agreed by remember { mutableStateOf(store.data.settings.getBool(AIConsent.KEY)) }
    if (!AIConsent.needed(agreed, testing, store.args.has("--ai-consent"))) content()
    else {
        val p = LocalSkin.current.palette
        SkinCard(Modifier.testTag("ai-consent")) {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(AIConsent.title, style = skinText(SkinFont.Title(18f), p.ink))
                AIConsent.lines.forEach { Text("・$it", style = skinText(SkinFont.Body(13f), p.ink)) }
                SkinButton(AIConsent.agree, onClick = {
                    store.data.settings.putBool(AIConsent.KEY, true)
                    agreed = true
                }, modifier = Modifier.testTag("ai-consent-agree"))
                Text(AIConsent.note, style = skinText(SkinFont.Body(11f), p.sub))
            }
        }
    }
}

/** The line under the AI lock card (iPhone `AIGate` and `AIDocGate`). */
object AILockCopy {
    /** 問怪獸, 組合體檢, 白話解讀, 怪獸戰報. */
    const val explains = "我只解釋觀念和你自己的紀錄，不會叫你買或賣喔。"
    /** 說明書重點, 語音記帳. */
    const val documents = "我只整理你給我的內容，不會叫你買或賣喔。"
}

/** Whether this person may use [feature] now (for an entry that only needs to know, e.g. a crown on a tile). */
@Composable
fun memberHas(feature: MemberFeature): Boolean {
    val access by LocalAppStore.current.membership.access.collectAsStateWithLifecycle()
    return access.has(feature)
}

private val blockTouches: Modifier = Modifier.pointerInput(Unit) {
    awaitPointerEventScope {
        while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
    }
}

@Composable
private fun LockCard(kicker: String, title: String, pitch: String, button: String, route: AppRoute, sample: Boolean) {
    val p = LocalSkin.current.palette
    val nav = LocalNavigator.current
    SkinCard {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SkinImage(SkinArtName.CROWN, Modifier.size(36.dp))
            Text(kicker, style = skinText(SkinFont.Mono(12f), p.sub))
            Text(title, style = skinText(SkinFont.Title(20f), p.ink), textAlign = TextAlign.Center)
            Text(pitch, style = skinText(SkinFont.Body(13f), p.sub), textAlign = TextAlign.Center)
            SkinButton(button, onClick = { nav.push(route) }, modifier = Modifier.testTag("member-lock-open"))
            if (sample) Text(MemberLockCopy.sample, style = skinText(SkinFont.Mono(11f), p.sub), textAlign = TextAlign.Center,
                modifier = Modifier.testTag("member-lock-sample"))
        }
    }
}
