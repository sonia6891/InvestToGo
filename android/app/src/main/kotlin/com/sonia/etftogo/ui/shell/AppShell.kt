package com.sonia.etftogo.ui.shell

import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.launch
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.sonia.etftogo.AppStore
import com.sonia.etftogo.nav.AppNavigator
import com.sonia.etftogo.nav.AppRoute
import com.sonia.etftogo.nav.AppSheet
import com.sonia.etftogo.nav.Lobby
import com.sonia.etftogo.nav.LocalNavigator
import com.sonia.etftogo.nav.RouteRegistry
import com.sonia.etftogo.nav.ShellHooks
import com.sonia.etftogo.nav.appRoutes
import com.sonia.etftogo.nav.barTitle
import com.sonia.etftogo.nav.hidesGameBar
import com.sonia.etftogo.ui.design.LocalGameBarSpace
import com.sonia.etftogo.ui.design.LocalSkin
import com.sonia.etftogo.ui.design.Spacing
import com.sonia.etftogo.ui.design.palette

/** The app's ViewModel for any screen: `val store = LocalAppStore.current` (read `store.data.portfolio` etc.). */
val LocalAppStore = staticCompositionLocalOf<AppStore> { error("No AppStore: screens run inside the app's shell") }

/**
 * The lobby and everything above it (iPhone `RootView`): a NavHost whose start is [Lobby], every [AppRoute] registered,
 * the game bar under feature screens, the quick pick, and the shell's sheets. The system back (button and gesture)
 * pops one screen, as iPhone's swipe from the left edge does; at the lobby it leaves the app.
 */
/** To 會員 the way `--open member` stacks it: above 工具, so the bar's 「大廳」 leads back (iPhone `MemberOpenRoute`). */
private val memberStack = listOf(AppRoute.Feature(com.sonia.etftogo.nav.Feature.TOOLS), AppRoute.Member)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppShell(store: AppStore) {
    val nav = rememberNavController()
    val registry = remember { RouteRegistry() }
    var sheet by rememberSaveable { mutableStateOf<AppSheet?>(null) }
    val navigator = remember(nav) { AppNavigator(nav, sheets = { sheet = it }) }
    val backStack by nav.currentBackStack.collectAsStateWithLifecycle()
    // The screens above the lobby, bottom first (the graph's own entry and the lobby left out).
    val stack = backStack.mapNotNull(registry::decode)
    val top = stack.lastOrNull()
    val barShown = top != null && !top.hidesGameBar
    val title = stack.firstOrNull()?.barTitle
    val hooks = remember(nav) {
        ShellHooks(
            isFirstLayer = { entry ->
                val list = nav.currentBackStack.value
                val i = list.indexOfFirst { it.id == entry.id }
                i > 0 && list[i - 1].destination.hasRoute(Lobby::class)
            },
            toLobby = navigator::toLobby,
        )
    }
    val portfolio by store.data.portfolio.collectAsStateWithLifecycle()
    // App 上鎖: nothing new opens over the lock screen or the cover (iPhone: the lock's window is above every sheet).
    // A sheet asked for meanwhile waits, and a tapped notification or link is handled once the app is unlocked.
    val locked by store.lock.locked.collectAsStateWithLifecycle()
    val covered by store.lock.covered.collectAsStateWithLifecycle()
    val lockUp = locked || covered

    CompositionLocalProvider(LocalNavigator provides navigator, LocalAppStore provides store) {
        Box(Modifier.fillMaxSize().background(LocalSkin.current.palette.page).safeDrawingPadding()) {
            CompositionLocalProvider(LocalGameBarSpace provides if (barShown) Spacing.gameBar + Spacing.gameBarFade else 0.dp) {
                NavHost(nav, startDestination = Lobby, modifier = Modifier.fillMaxSize()) {
                    composable<Lobby> {
                        com.sonia.etftogo.ui.lobby.LobbyScreen(
                            sheetUp = sheet != null,
                            banner = { com.sonia.etftogo.ui.member.MemberOpenBanner(onOpen = { navigator.openStack(memberStack) }) },
                        )
                        com.sonia.etftogo.ui.member.MemberOpenNotes(ready = sheet == null && !lockUp, hidden = lockUp) { navigator.openStack(memberStack) }
                    }
                    appRoutes(registry, hooks)
                }
            }
            if (barShown && title != null) {
                GameBottomBar(title = title, onLobby = navigator::toLobby, onPick = navigator::open,
                    onBack = if (stack.size > 1) navigator::back else null)
            }
        }
        // A sheet opened while locked or covered waits for the unlock. One already open stays open under the lock
        // screen and the cover (dialog windows of their own, added above it), so what was typed in it is kept.
        val held = remember { arrayOfNulls<AppSheet>(1) }
        if (sheet == null) held[0] = null else if (!lockUp) held[0] = sheet
        held[0]?.let { shown ->
            ModalBottomSheet(onDismissRequest = { sheet = null }, containerColor = LocalSkin.current.palette.page,
                sheetState = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = shown != AppSheet.LEVEL_INFO)) {
                com.sonia.etftogo.ui.lobby.AppSheetContent(shown) { sheet = null }
            }
        }
    }
    // `--open <page>`: the stack the iPhone's launchStack would build, once.
    LaunchedEffect(Unit) { navigator.openStack(store.args.openStack()) }
    // A tapped 年繳續訂提醒: 會員, where 管理訂閱 is.
    val openMember by store.openMember.collectAsStateWithLifecycle()
    LaunchedEffect(openMember, lockUp) { if (openMember && !lockUp) { navigator.openStack(memberStack); store.memberOpened() } }
    // A challenge link (iPhone `router.challengeCode`): the accept screen, from the lobby.
    val challenge by com.sonia.etftogo.battle.BattleLinks.requested.collectAsStateWithLifecycle()
    LaunchedEffect(challenge, lockUp) {
        if (lockUp) return@LaunchedEffect
        val code = challenge ?: return@LaunchedEffect
        com.sonia.etftogo.battle.BattleLinks.handled()
        navigator.openFromLobby(AppRoute.Challenge(code))
    }
    // A tapped reminder (iPhone `NotificationRouter`): 記一筆 over the lobby, 配息行事曆 under 配息, 到價提醒 under 工具.
    val tapped by com.sonia.etftogo.reminders.NotificationRoutes.requested.collectAsStateWithLifecycle()
    LaunchedEffect(tapped, lockUp) {
        if (lockUp) return@LaunchedEffect
        when (tapped) {
            "quickDCA" -> { navigator.toLobby(); navigator.showSheet(AppSheet.QUICK_DCA) }
            // A tap on the 連續定投 widget: back to the lobby (iPhone `onOpenURL` with `etftogo://lobby`).
            com.sonia.etftogo.widget.StreakWidgetRoute.lobby -> navigator.toLobby()
            "dividendCalendar" -> navigator.openIn(com.sonia.etftogo.nav.Feature.DIVIDENDS, AppRoute.DividendCalendar)
            "priceAlerts" -> navigator.openIn(com.sonia.etftogo.nav.Feature.TOOLS, AppRoute.PriceAlerts)
        }
        if (tapped != null) com.sonia.etftogo.reminders.NotificationRoutes.handled()
    }
    // 到價提醒's check each time the app comes to the front, at most once in five minutes (iPhone `checkOnReturn`);
    // never in UI tests.
    val alertContext = androidx.compose.ui.platform.LocalContext.current.applicationContext
    if (!com.sonia.etftogo.ui.design.LocalUiTesting.current) {
        androidx.lifecycle.compose.LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_START) {
            store.viewModelScope.launch { com.sonia.etftogo.reminders.PriceAlertMonitor.checkOnReturn(alertContext, store.data, store.market, store.membership) }
        }
    }
}

/**
 * 第一層往下滑回大廳 (spec 6.1): on a screen right above the lobby, pulling down past 120dp at the top of its content
 * goes back to the lobby. Works over scrolling content (what the list does not use at its top) and plain content.
 */
fun Modifier.pullDownToLobby(onLobby: () -> Unit): Modifier = composed {
    val limit = with(LocalDensity.current) { 120.dp.toPx() }
    var pulled by remember { mutableStateOf(0f) }
    val connection = remember {
        object : NestedScrollConnection {
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput && available.y > 0) {
                    pulled += available.y
                    if (pulled > limit) { pulled = 0f; onLobby() }
                } else if (consumed.y != 0f) pulled = 0f
                return Offset.Zero
            }
            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity { pulled = 0f; return Velocity.Zero }
        }
    }
    nestedScroll(connection).draggable(
        rememberDraggableState { delta -> pulled = (pulled + delta).coerceAtLeast(0f); if (pulled > limit) { pulled = 0f; onLobby() } },
        Orientation.Vertical,
        onDragStopped = { pulled = 0f },
    )
}
