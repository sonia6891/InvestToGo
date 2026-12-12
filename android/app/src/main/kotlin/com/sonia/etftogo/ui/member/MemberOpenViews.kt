package com.sonia.etftogo.ui.member

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sonia.etftogo.core.design.SkinArtName
import com.sonia.etftogo.core.models.MemberOpenCopy
import com.sonia.etftogo.core.models.MemberOpenNote
import com.sonia.etftogo.nav.AppRoute
import com.sonia.etftogo.ui.design.LocalSkin
import com.sonia.etftogo.ui.design.SkinButton
import com.sonia.etftogo.ui.design.SkinCard
import com.sonia.etftogo.ui.design.SkinFont
import com.sonia.etftogo.ui.design.SkinImage
import com.sonia.etftogo.ui.design.palette
import com.sonia.etftogo.ui.design.skinText
import com.sonia.etftogo.ui.shell.LocalAppStore
import com.sonia.etftogo.ui.shell.Placeholder
import kotlinx.coroutines.delay

// 前 3 天全開 as the lobby shows it (iPhone `MemberOpenViews.swift`, feature guide 3.2 and 7.1): the banner on every day
// of the 3, and the two notes (day 1, the last day), each once, over the lobby.

/** The lobby's line on every day of the 3 (`member-open-banner`): opens 會員. */
@Composable
fun MemberOpenBanner(onOpen: () -> Unit, modifier: Modifier = Modifier) {
    val access by LocalAppStore.current.membership.access.collectAsStateWithLifecycle()
    val p = LocalSkin.current.palette
    if (!access.opensBanner) return
    val text = MemberOpenCopy.banner(access.open) ?: return
    SkinCard(modifier.clickable(role = Role.Button, onClick = onOpen).testTag("member-open-banner")
        .semantics(mergeDescendants = true) { contentDescription = text }) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            SkinImage(SkinArtName.CROWN, Modifier.size(22.dp))
            Text(text, style = skinText(SkinFont.Title(13f), p.ink), modifier = Modifier.weight(1f))
            Text("›", style = skinText(SkinFont.Title(18f), p.sub))
        }
    }
}

/**
 * The two notes over the lobby (iPhone `MemberOpenNotes`): after a short wait once the lobby is up and [ready] (nothing
 * else over it), the due note slides up; it is marked seen once on screen. Its button may go to 會員 ([onMember]).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MemberOpenNotes(ready: Boolean, onMember: () -> Unit) {
    val membership = LocalAppStore.current.membership
    val due by membership.dueNote.collectAsStateWithLifecycle()
    val access by membership.access.collectAsStateWithLifecycle()
    var shown by rememberSaveable { mutableStateOf<MemberOpenNote?>(null) }
    LaunchedEffect(due, ready) {
        if (!ready || due == null || shown != null) return@LaunchedEffect
        delay(1_200)
        shown = due
    }
    val note = shown ?: return
    LaunchedEffect(note) { membership.markSeen(note) }
    val p = LocalSkin.current.palette
    fun close(goes: Boolean) { shown = null; if (goes) onMember() }
    ModalBottomSheet(onDismissRequest = { close(false) }, containerColor = p.page) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 16.dp).testTag("member-open-note"),
            verticalArrangement = Arrangement.spacedBy(14.dp)) {
            SkinImage(SkinArtName.CROWN, Modifier.size(44.dp).align(Alignment.CenterHorizontally))
            val title = if (note == MemberOpenNote.DAY1) MemberOpenCopy.day1Title else MemberOpenCopy.lastDayTitle
            Text(title, style = skinText(SkinFont.Title(22f), p.ink), textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().semantics { heading() })
            val end = access.open.end?.let { MemberOpenCopy.endText(it) }
            val lead = skinText(SkinFont.Body(14f), p.sub)
            val heading = skinText(SkinFont.Title(16f), p.ink)
            if (note == MemberOpenNote.DAY1) {
                end?.let { Text(MemberOpenCopy.day1Ends(it), style = heading) }
                Text(MemberOpenCopy.noPayment, style = lead)
                Text(MemberOpenCopy.day1Lead, style = lead)
                Text(MemberOpenCopy.day1After, style = lead)
                SkinButton(MemberOpenCopy.start, onClick = { close(false) }, stretch = true)
                SkinButton(MemberOpenCopy.look, onClick = { close(true) }, primary = false, stretch = true)
            } else {
                end?.let { Text(MemberOpenCopy.lastDayEnds(it), style = heading) }
                Text(MemberOpenCopy.lastDayKept, style = lead)
                SkinButton(MemberOpenCopy.plans, onClick = { close(true) }, stretch = true)
                SkinButton(MemberOpenCopy.gotIt, onClick = { close(false) }, primary = false, stretch = true)
            }
        }
    }
}

/**
 * 第 4 天起的方案頁 (iPhone `PaywallView`, `member-paywall`, feature guide 7.2): in place of the lobby, the 會員 page
 * locked out, with 帳號 and 匯出備份 reachable in a small stack of its own (system back returns to the plans). No other
 * screen of the app is reachable and no record is touched; a purchase turns `paywalled` off and the lobby comes back.
 */
@Composable
fun PaywallScreen() {
    val p = LocalSkin.current.palette
    var inner by rememberSaveable { mutableStateOf<String?>(null) }
    BackHandler(enabled = inner != null) { inner = null }
    Box(Modifier.fillMaxSize().background(p.page).safeDrawingPadding().testTag("member-paywall")) {
        when (inner) {
            // 帳號 (Google sign-in is another port: its placeholder for now) and the backup (export only, when ported).
            "account" -> Placeholder(AppRoute.Account)
            "backup" -> Placeholder(AppRoute.Backup)
            else -> MemberScreen(lockedOut = true, onAccount = { inner = "account" }, onBackup = { inner = "backup" })
        }
        if (inner != null) {
            SkinButton("‹ 方案", onClick = { inner = null }, primary = false,
                modifier = Modifier.align(Alignment.BottomStart).padding(12.dp).testTag("member-paywall-back"))
        }
    }
}

/** 會員 and 會員＋AI as routes (`member`, `memberAI`) inside the shell. */
@Composable
fun MemberRoute(ai: Boolean) {
    val nav = com.sonia.etftogo.nav.LocalNavigator.current
    MemberScreen(initialPlan = if (ai) MemberPage.Plan.AI else MemberPage.Plan.POCKET, onOpen = nav::push,
        onAccount = { nav.push(AppRoute.Account) }, onBackup = { nav.push(AppRoute.Backup) })
}
