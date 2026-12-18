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
import com.sonia.etftogo.nav.appRoutes
import androidx.navigation.compose.composable
import kotlinx.coroutines.delay

// 前 7 天全開 as the lobby shows it (iPhone `MemberOpenViews.swift`, feature guide 3.2 and 7.1): the banner on every day
// of the 3, and the two notes (day 1, the last day), each once, over the lobby.

/** The lobby's line on every day of the 7 (`member-open-banner`): opens 會員. */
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
fun MemberOpenNotes(ready: Boolean, hidden: Boolean = false, onMember: () -> Unit) {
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
    // Under the lock screen or the cover (App 上鎖) the note waits; it comes back once the app is unlocked.
    if (hidden) return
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
                Text(MemberOpenCopy.day1Lead(access.showsAIPlan), style = lead)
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
 * 第 8 天起的方案頁 (iPhone `PaywallView`, `member-paywall`, feature guide 7.2): in place of the lobby, the 會員 page
 * locked out, in a stack of its own (iPhone `NavigationStack { MemberView(lockedOut: true).appRoutes() }`), so 帳號與資料
 * opens the real 帳號 (登出, 刪除帳號, 管理訂閱) and 備份 screens; system back or 「‹ 方案」 returns to the plans. No record is
 * touched; a purchase turns `paywalled` off and the lobby comes back.
 */
@Composable
fun PaywallScreen() {
    val p = LocalSkin.current.palette
    val nav = androidx.navigation.compose.rememberNavController()
    val registry = androidx.compose.runtime.remember { com.sonia.etftogo.nav.RouteRegistry() }
    val navigator = androidx.compose.runtime.remember(nav) { com.sonia.etftogo.nav.AppNavigator(nav, sheets = {}) }
    val hooks = androidx.compose.runtime.remember(nav) {
        com.sonia.etftogo.nav.ShellHooks(isFirstLayer = { false }, toLobby = { nav.popBackStack<PaywallHome>(inclusive = false) })
    }
    val backStack by nav.currentBackStack.collectAsStateWithLifecycle()
    val inner = backStack.lastOrNull()?.let(registry::decode) != null
    androidx.compose.runtime.CompositionLocalProvider(com.sonia.etftogo.nav.LocalNavigator provides navigator) {
        Box(Modifier.fillMaxSize().background(p.page).safeDrawingPadding().testTag("member-paywall")) {
            androidx.navigation.compose.NavHost(nav, startDestination = PaywallHome, modifier = Modifier.fillMaxSize()) {
                composable<PaywallHome> {
                    MemberScreen(lockedOut = true, onAccount = { nav.navigate(AppRoute.Account) }, onBackup = { nav.navigate(AppRoute.Backup) })
                }
                appRoutes(registry, hooks)
            }
            if (inner) {
                SkinButton("‹ 方案", onClick = { nav.popBackStack<PaywallHome>(inclusive = false) }, primary = false,
                    modifier = Modifier.align(Alignment.BottomStart).padding(12.dp).testTag("member-paywall-back"))
            }
        }
    }
}

/** The paywall stack's first screen: the 會員 page locked out. */
@kotlinx.serialization.Serializable
private data object PaywallHome

/** 會員 and 會員＋AI as routes (`member`, `memberAI`) inside the shell. */
@Composable
fun MemberRoute(ai: Boolean) {
    val nav = com.sonia.etftogo.nav.LocalNavigator.current
    MemberScreen(initialPlan = if (ai) MemberPage.Plan.AI else MemberPage.Plan.POCKET, onOpen = nav::push,
        onAccount = { nav.push(AppRoute.Account) }, onBackup = { nav.push(AppRoute.Backup) })
}
