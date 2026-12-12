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
import com.sonia.etftogo.data.AppSettings
import com.sonia.etftogo.ui.design.LocalUiTesting
import com.sonia.etftogo.ui.design.SkinTheme
import com.sonia.etftogo.ui.opening.Onboarding
import com.sonia.etftogo.ui.opening.OnboardingFlow
import com.sonia.etftogo.ui.opening.Opening
import com.sonia.etftogo.ui.opening.OpeningPlay
import com.sonia.etftogo.ui.opening.SplashEnding
import com.sonia.etftogo.ui.opening.SplashScreen
import java.time.LocalDate
import java.time.ZoneId

/** Where the launch flow is (iPhone `LaunchGate`): the first-launch flow (opening, then onboarding), a later launch's opening, the paywall or the app. */
enum class LaunchStage { FIRST_LAUNCH, OPENING, PAYWALL, APP }

/**
 * Which stage shows (iPhone `LaunchGate` / `FirstLaunchView`): the first launch goes opening → 「→ 輕點開始 ←」 → the four
 * onboarding pages → lobby; a later launch plays the opening once a Taipei day, then the lobby. After the 3 days without a
 * plan, the paywall stands in place of the lobby.
 * TODO(ports): App 上鎖 (after the opening) and 帳號登入 (AccountGate, before the onboarding pages) go in here.
 */
object LaunchFlow {
    fun stage(firstLaunch: Boolean, openingDone: Boolean, paywalled: Boolean): LaunchStage = when {
        firstLaunch -> LaunchStage.FIRST_LAUNCH
        !openingDone -> LaunchStage.OPENING
        paywalled -> LaunchStage.PAYWALL
        else -> LaunchStage.APP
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
    val forced = remember { LaunchFlow.forcedStart(store.args) }
    var firstLaunch by rememberSaveable { mutableStateOf(!onboarded || forced != null) }
    // The first launch's opening (page 0), then the onboarding pages.
    var pastSplash by rememberSaveable { mutableStateOf(forced == "onboarding") }
    val today = remember { LocalDate.now(ZoneId.systemDefault()).toString() }
    val firstPlay = remember {
        Opening.play(firstLaunch = true, testing = store.args.testing, forced = store.args.has("--opening"), playedToday = false)
    }
    val laterPlay = remember {
        Opening.play(firstLaunch = false, testing = store.args.testing, forced = store.args.has("--opening"),
            playedToday = store.data.settings.getString(AppSettings.Keys.openingLastDay) == today)
    }
    var openingDone by rememberSaveable { mutableStateOf(laterPlay == OpeningPlay.OFF) }
    LaunchedEffect(Unit) {
        // Once a day is enough (UX review #10): the day an animated opening played on a cold launch.
        if (!store.args.testing && (if (firstLaunch) firstPlay else laterPlay) == OpeningPlay.ANIMATED) {
            store.data.settings.putString(AppSettings.Keys.openingLastDay, today)
        }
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
        CompositionLocalProvider(LocalUiTesting provides store.args.testing, LocalAppStore provides store) {
            Crossfade(LaunchFlow.stage(firstLaunch, openingDone, paywalled), label = "launch") { stage ->
                when (stage) {
                    LaunchStage.FIRST_LAUNCH -> Crossfade(pastSplash, label = "first-launch") { past ->
                        if (!past) SplashScreen(firstPlay, SplashEnding.TAP_TO_START, holds = false) { pastSplash = true }
                        else OnboardingFlow(store.data, Onboarding.startPage(store.args.value("--page")?.toIntOrNull())) {
                            store.finishOnboarding()
                            openingDone = true
                            firstLaunch = false
                        }
                    }
                    LaunchStage.OPENING -> SplashScreen(laterPlay, SplashEnding.CONTINUES,
                        holds = Opening.holds(store.args.testing, store.args.has("--opening"))) { openingDone = true }
                    LaunchStage.PAYWALL -> com.sonia.etftogo.ui.member.PaywallScreen()
                    LaunchStage.APP -> AppShell(store)
                }
            }
        }
    }
}
