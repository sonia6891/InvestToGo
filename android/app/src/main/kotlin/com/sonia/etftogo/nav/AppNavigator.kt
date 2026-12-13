package com.sonia.etftogo.nav

import androidx.compose.runtime.staticCompositionLocalOf
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavHostController
import androidx.navigation.toRoute
import kotlin.reflect.KClass

/** Sheets over the shell (iPhone `.sheet`s the root presents): 記一筆, 等級說明, 金幣說明. */
enum class AppSheet(val title: String, val iosName: String) {
    QUICK_DCA("記一筆本月定投", "QuickDCASheet"),
    LEVEL_INFO("等級說明", "LevelInfoSheet"),
    COIN_INFO("金幣說明", "CoinInfoSheet"),
}

/** Decodes back-stack entries into [AppRoute]s; `AppNavHost` fills it as it registers each route type. */
class RouteRegistry {
    private val decoders = LinkedHashMap<KClass<out AppRoute>, (NavBackStackEntry) -> AppRoute>()

    fun <T : AppRoute> add(type: KClass<T>, decode: (NavBackStackEntry) -> AppRoute) { decoders[type] = decode }

    fun decode(entry: NavBackStackEntry): AppRoute? =
        decoders.entries.firstOrNull { entry.destination.hasRoute(it.key) }?.value?.invoke(entry)

    val registered: Set<KClass<out AppRoute>> get() = decoders.keys
}

/**
 * How screens move around the lobby (iPhone `LobbyNavigation`). Read it with `LocalNavigator.current` in any screen.
 * - [push]: a screen on top of the current one (the usual tap on a row).
 * - [open]: straight to a feature's first screen, replacing whatever was open (lobby objects, quick pick).
 * - [openIn]: a screen inside a feature, with the feature's first screen under it (a tapped notification, a link).
 * - [openFromLobby]: a screen standing on the lobby itself; the bar names it and one step back is the lobby.
 * - [toLobby]: back to the lobby from any depth. [back]: one screen back (the system back does the same).
 * - [showSheet]: one of the shell's sheets.
 */
class AppNavigator(
    private val nav: NavHostController,
    private val sheets: (AppSheet?) -> Unit,
    /** Runs before every move to a screen: [closingSheet] closes the sheet the move starts from. */
    private val beforeMove: () -> Unit = {},
) {
    fun push(route: AppRoute) { beforeMove(); nav.navigate(route) }

    fun open(feature: Feature) { beforeMove(); nav.navigate(AppRoute.Feature(feature)) { popUpTo<Lobby> { inclusive = false } } }

    fun openIn(feature: Feature, route: AppRoute) {
        open(feature)
        nav.navigate(route)
    }

    fun openFromLobby(route: AppRoute) { beforeMove(); nav.navigate(route) { popUpTo<Lobby> { inclusive = false } } }

    /**
     * The navigator for a screen shown inside one of the shell's sheets: a move to another screen closes the sheet
     * first ([close]), so the screen opens on top instead of under the sheet. iPhone pushes such screens inside the
     * sheet's own stack (`VoiceEntrySheet`'s `sheetNavigation`); the shell's sheets here have no stack of their own.
     */
    fun closingSheet(close: () -> Unit) = AppNavigator(nav, sheets) { beforeMove(); close() }

    /** Several screens at once above the lobby, bottom first (`--open` stacks). */
    fun openStack(stack: List<AppRoute>) {
        if (stack.isEmpty()) return
        openFromLobby(stack.first())
        stack.drop(1).forEach(::push)
    }

    fun toLobby() { nav.popBackStack<Lobby>(inclusive = false) }

    fun back() { nav.popBackStack() }

    fun showSheet(sheet: AppSheet) = sheets(sheet)
}

val LocalNavigator = staticCompositionLocalOf<AppNavigator> { error("No AppNavigator: screens run inside AppShell") }

/** The typed route of a back-stack entry: `entry.route<AppRoute.FundDetail>().symbol`. */
internal inline fun <reified T : AppRoute> NavBackStackEntry.route(): T = toRoute<T>()
