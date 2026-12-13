package com.sonia.etftogo.ui.lobby

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import com.sonia.etftogo.data.AppSettings
import com.sonia.etftogo.ui.design.AppSkin
import com.sonia.etftogo.ui.design.LocalSkin
import com.sonia.etftogo.ui.design.LocalUiTesting
import com.sonia.etftogo.ui.design.SkinFeedbackPlayer
import com.sonia.etftogo.ui.shell.LocalAppStore

/**
 * The skin's confirm (its sound and touch, iPhone `ConfirmFeedback.confirm`) for a tap that does something: a lobby
 * object, 記好了, LEVEL×UP landing. Sound follows 設定's switch (`pocket.sound`, on unless turned off); silent in UI tests.
 */
@Composable
fun rememberConfirm(): (AppSkin?) -> Unit {
    val context = LocalContext.current
    val view = LocalView.current
    val skin = LocalSkin.current
    val testing = LocalUiTesting.current
    val settings = LocalAppStore.current.data.settings
    val player = remember { SkinFeedbackPlayer(context.applicationContext) }
    DisposableEffect(player) { onDispose { player.release() } }
    return { worn -> player.play(worn ?: skin, view, soundOn = !testing && settings.getString(AppSettings.Keys.sound) != "false") }
}
