package com.sonia.etftogo.ui.shell

import android.app.Activity
import androidx.compose.animation.Crossfade
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sonia.etftogo.AppStore
import com.sonia.etftogo.account.AccountStore
import com.sonia.etftogo.ui.account.AccountGate
import com.sonia.etftogo.core.design.SkinArtName
import com.sonia.etftogo.data.AppSettings
import com.sonia.etftogo.ui.design.LocalSkin
import com.sonia.etftogo.ui.design.SkinButton
import com.sonia.etftogo.ui.design.SkinFont
import com.sonia.etftogo.ui.design.SkinImage
import com.sonia.etftogo.ui.design.SkinTag
import com.sonia.etftogo.ui.design.SkinTheme
import com.sonia.etftogo.ui.design.palette
import com.sonia.etftogo.ui.design.skinText
import java.time.LocalDate
import java.time.ZoneId

/** Where the launch flow is (iPhone `LaunchGate`). */
enum class LaunchStage { OPENING, ACCOUNT, ONBOARDING, PAYWALL, APP }

/**
 * Which stage shows: the first launch goes opening → onboarding → lobby; a later launch plays the opening once a day,
 * then the lobby. After the 3 days without a plan, the paywall stands in place of the lobby (iPhone LaunchGate).
 * Until the account is ready (signed in and its first sync done) the sign-in gate stands after the opening: on the
 * first launch before onboarding, later in place of the lobby (iPhone `AccountGate`, `FirstLaunchView`).
 * TODO(ports): App 上鎖 goes after the opening.
 */
object LaunchFlow {
    fun stage(openingDone: Boolean, onboarded: Boolean, paywalled: Boolean, accountReady: Boolean = true): LaunchStage = when {
        !openingDone -> LaunchStage.OPENING
        !accountReady -> LaunchStage.ACCOUNT
        !onboarded -> LaunchStage.ONBOARDING
        paywalled -> LaunchStage.PAYWALL
        else -> LaunchStage.APP
    }

    /** The opening plays on the first launch, and on later ones once a Taipei day (`opening.lastDay`); never in UI tests unless `--opening`. */
    fun playsOpening(firstLaunch: Boolean, lastDay: String?, today: String, testing: Boolean, forced: Boolean): Boolean = when {
        forced -> true
        testing -> false
        firstLaunch -> true
        else -> lastDay != today
    }
}

/** The whole app under the worn 外觀主題: the launch flow, then [AppShell]. */
@Composable
fun LaunchGate(store: AppStore) {
    val skin by store.data.skin.collectAsStateWithLifecycle()
    val onboarded by store.onboarded.collectAsStateWithLifecycle()
    val paywalled by store.paywalled.collectAsStateWithLifecycle()
    val accountPhase by store.account.phase.collectAsStateWithLifecycle()
    var openingDone by rememberSaveable {
        val today = LocalDate.now(ZoneId.of("Asia/Taipei")).toString()
        val plays = LaunchFlow.playsOpening(!onboarded, store.data.settings.getString(AppSettings.Keys.openingLastDay), today,
            store.args.testing, store.args.has("--opening"))
        if (plays) store.data.settings.putString(AppSettings.Keys.openingLastDay, today)
        mutableStateOf(!plays)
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
        Crossfade(LaunchFlow.stage(openingDone, onboarded, paywalled, accountPhase == AccountStore.Phase.READY), label = "launch") { stage ->
            when (stage) {
                LaunchStage.OPENING -> Opening { openingDone = true }
                LaunchStage.ACCOUNT -> AccountGate(store)
                LaunchStage.ONBOARDING -> Onboarding { store.finishOnboarding() }
                LaunchStage.PAYWALL -> Paywall()
                LaunchStage.APP -> CompositionLocalProvider(LocalAppStore provides store) { AppShell(store) }
            }
        }
    }
}

/** The opening (spec 7.10, iPhone `SplashView`): placeholder until the 存股獸 film is ported. `splash`, `opening-skip`. */
@Composable
private fun Opening(onDone: () -> Unit) {
    val p = LocalSkin.current.palette
    LaunchedEffect(Unit) { kotlinx.coroutines.delay(1800); onDone() }
    Box(Modifier.fillMaxSize().background(p.page).safeDrawingPadding().testTag("splash")) {
        Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SkinImage(SkinArtName.POCKET, Modifier.size(140.dp))
            Text("存股獸", style = skinText(SkinFont.Title(28f), p.ink))
            SkinTag("開場動畫 Android 還在做")
        }
        SkinButton("略過", onClick = onDone, primary = false, modifier = Modifier.align(Alignment.TopEnd).padding(12.dp).testTag("opening-skip"))
    }
}

/** 新手引導 4 頁 (iPhone `OnboardingFlow`): placeholder with 「開始」 (`onboarding-start`). */
@Composable
private fun Onboarding(onDone: () -> Unit) {
    val p = LocalSkin.current.palette
    Column(Modifier.fillMaxSize().background(p.page).safeDrawingPadding().padding(24.dp).testTag("placeholder-onboarding"),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically)) {
        Text("新手引導", style = skinText(SkinFont.Title(24f), p.ink))
        SkinTag("Android 還在做")
        Text("習慣、每月金額與 ETF、提醒、開始，四頁還沒移植。", style = skinText(SkinFont.Body(15f), p.sub))
        SkinButton("開始", onClick = onDone, stretch = true, modifier = Modifier.testTag("onboarding-start"))
    }
}

/** 第 4 天起的方案頁 (iPhone `PaywallView`, `member-paywall`): placeholder. */
@Composable
private fun Paywall() {
    val p = LocalSkin.current.palette
    Column(Modifier.fillMaxSize().background(p.page).safeDrawingPadding().padding(24.dp).testTag("member-paywall"),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically)) {
        Text("怪獸會員", style = skinText(SkinFont.Title(24f), p.ink))
        SkinTag("Android 還在做")
    }
}
