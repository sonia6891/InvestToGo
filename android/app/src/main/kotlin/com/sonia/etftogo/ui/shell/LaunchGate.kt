package com.sonia.etftogo.ui.shell

import android.app.Activity
import androidx.compose.animation.Crossfade
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sonia.etftogo.AppStore
import com.sonia.etftogo.LaunchArgs
import com.sonia.etftogo.account.AccountStore
import com.sonia.etftogo.ui.account.AccountGate
import com.sonia.etftogo.data.AppSettings
import com.sonia.etftogo.ui.design.LocalUiTesting
import com.sonia.etftogo.ui.design.SkinTheme
import com.sonia.etftogo.ui.opening.Onboarding
import com.sonia.etftogo.ui.opening.OnboardingFlow
import com.sonia.etftogo.ui.opening.Opening
import com.sonia.etftogo.ui.opening.OpeningLaunch
import com.sonia.etftogo.ui.opening.OpeningPlay
import com.sonia.etftogo.ui.opening.SplashEnding
import com.sonia.etftogo.ui.opening.SplashScreen
import java.time.LocalDate
import java.time.ZoneId

/**
 * Where the launch flow is (iPhone `LaunchGate`): the first-launch flow (opening, sign-in, then onboarding), a later
 * launch's opening, the sign-in gate, the paywall or the app.
 */
enum class LaunchStage { FIRST_LAUNCH, OPENING, ACCOUNT, PAYWALL, APP }

/** The first launch's pages (iPhone `FirstLaunchView`): the opening, then 帳號登入 (`AccountGate`), then the onboarding. */
enum class FirstLaunchPage { SPLASH, ACCOUNT, ONBOARDING }

/**
 * Which stage shows (iPhone `LaunchGate` / `FirstLaunchView`): the first launch goes opening → 「→ 輕點開始 ←」 → the four
 * onboarding pages → lobby; a later launch plays the opening once a Taipei day, then the lobby. After the 7 days without a
 * plan, the paywall stands in place of the lobby. Until the account is ready (signed in and its first sync done) the
 * sign-in gate stands after the opening: on the first launch before the onboarding pages, later in place of the lobby
 * (iPhone `AccountGate`, `FirstLaunchView`).
 * TODO(ports): App 上鎖 goes after the opening.
 */
object LaunchFlow {
    fun stage(firstLaunch: Boolean, openingDone: Boolean, paywalled: Boolean, accountReady: Boolean = true): LaunchStage = when {
        firstLaunch -> LaunchStage.FIRST_LAUNCH
        !openingDone -> LaunchStage.OPENING
        !accountReady -> LaunchStage.ACCOUNT
        paywalled -> LaunchStage.PAYWALL
        else -> LaunchStage.APP
    }

    fun firstLaunchPage(pastSplash: Boolean, accountReady: Boolean): FirstLaunchPage = when {
        !pastSplash -> FirstLaunchPage.SPLASH
        !accountReady -> FirstLaunchPage.ACCOUNT
        else -> FirstLaunchPage.ONBOARDING
    }

    /** `--ui-testing --open splash` / `--open onboarding [--page n]` open the first-launch flow even when onboarded (screenshots). */
    fun forcedStart(args: LaunchArgs): String? = args.value("--open")?.takeIf { args.testing && it in setOf("splash", "onboarding") }
}

/** The whole app under the worn 外觀主題: the launch flow, then [AppShell]. */
@Composable
fun LaunchGate(store: AppStore) {
    val skin by store.data.skin.collectAsStateWithLifecycle()
    val onboarded by store.onboarded.collectAsStateWithLifecycle()
    val paywalled by store.paywalled.collectAsStateWithLifecycle()
    val accountPhase by store.account.phase.collectAsStateWithLifecycle()
    val accountReady = accountPhase == AccountStore.Phase.READY
    val forced = remember { LaunchFlow.forcedStart(store.args) }
    var firstLaunch by rememberSaveable { mutableStateOf(!onboarded || forced != null) }
    // The first launch's opening (page 0), then the onboarding pages.
    var pastSplash by rememberSaveable { mutableStateOf(forced == "onboarding") }
    val today = remember { LocalDate.now(ZoneId.systemDefault()).toString() }
    val firstPlay = remember {
        Opening.play(firstLaunch = true, testing = store.args.testing, forced = store.args.has("--opening"), playedToday = false,
            fromNotification = OpeningLaunch.fromNotification.value)
    }
    val laterPlay = remember {
        Opening.play(firstLaunch = false, testing = store.args.testing, forced = store.args.has("--opening"),
            playedToday = store.data.settings.getString(AppSettings.Keys.openingLastDay) == today,
            fromNotification = OpeningLaunch.fromNotification.value)
    }
    var openingDone by rememberSaveable { mutableStateOf(laterPlay == OpeningPlay.OFF) }
    LaunchedEffect(Unit) {
        // Once a day is enough (UX review #10): the day an animated opening played on a cold launch.
        if (!store.args.testing && (if (firstLaunch) firstPlay else laterPlay) == OpeningPlay.ANIMATED) {
            store.data.settings.putString(AppSettings.Keys.openingLastDay, today)
        }
    }
    // Signed in on the first launch with another phone's records (their onboarding came with them): straight to the
    // lobby, as on the iPhone (feature guide §2.3).
    LaunchedEffect(onboarded, accountReady, pastSplash) {
        if (firstLaunch && forced == null && pastSplash && accountReady && onboarded) { openingDone = true; firstLaunch = false }
    }
    // Status and navigation bar icons readable on the skin's page (light icons on 黑金, dark on paper).
    val view = LocalView.current
    SideEffect {
        (view.context as? Activity)?.window?.let { window ->
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !skin.lightText
                isAppearanceLightNavigationBars = !skin.lightText
            }
        }
    }
    SkinTheme(skin) {
        CompositionLocalProvider(LocalUiTesting provides store.args.testing, LocalAppStore provides store,
            com.sonia.etftogo.ui.mascot.LocalLiveMascotInTests provides store.args.liveMascot) {
            val launchStage = LaunchFlow.stage(firstLaunch, openingDone, paywalled, accountReady)
            // App 上鎖 (iPhone `AppLock.openingEnded`): a cold launch locks once the opening has gone; onboarding never.
            LaunchedEffect(launchStage) {
                when (launchStage) {
                    LaunchStage.FIRST_LAUNCH -> store.lock.openingEnded(onboarding = true)
                    LaunchStage.OPENING -> Unit
                    else -> store.lock.openingEnded(onboarding = false)
                }
            }
            Crossfade(launchStage, label = "launch") { stage ->
                when (stage) {
                    LaunchStage.FIRST_LAUNCH -> Crossfade(LaunchFlow.firstLaunchPage(pastSplash, accountReady), label = "first-launch") { page ->
                        when (page) {
                            FirstLaunchPage.SPLASH -> SplashScreen(firstPlay, SplashEnding.TAP_TO_START, holds = false) { pastSplash = true }
                            FirstLaunchPage.ACCOUNT -> AccountGate(store)
                            FirstLaunchPage.ONBOARDING ->
                                OnboardingFlow(store.data, Onboarding.startPage(store.args.value("--page")?.toIntOrNull())) {
                                    store.finishOnboarding()
                                    openingDone = true
                                    firstLaunch = false
                                }
                        }
                    }
                    LaunchStage.OPENING -> SplashScreen(laterPlay, SplashEnding.CONTINUES,
                        holds = Opening.holds(store.args.testing, store.args.has("--opening"))) { openingDone = true }
                    LaunchStage.ACCOUNT -> AccountGate(store)
                    LaunchStage.PAYWALL -> com.sonia.etftogo.ui.member.PaywallScreen()
                    LaunchStage.APP -> AppShell(store)
                }
            }
            // 新版本提醒: 「請更新存股獸」 once the opening has gone (the sign-in screen too), 「有新版本」 only in the app.
            com.sonia.etftogo.ui.update.AppUpdateOverlay(store.appVersion,
                openingOver = launchStage != LaunchStage.OPENING && !(launchStage == LaunchStage.FIRST_LAUNCH && !pastSplash),
                inApp = launchStage == LaunchStage.APP)
            com.sonia.etftogo.lock.LockOverlay(store.lock)
        }
    }
}
