package com.sonia.etftogo.ui.update

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sonia.etftogo.BuildConfig
import com.sonia.etftogo.lock.MascotPicture
import com.sonia.etftogo.ui.design.LocalSkin
import com.sonia.etftogo.ui.design.SkinButton
import com.sonia.etftogo.ui.design.SkinFont
import com.sonia.etftogo.ui.design.SkinStage
import com.sonia.etftogo.ui.design.palette
import com.sonia.etftogo.ui.design.skinText
import com.sonia.etftogo.update.AppVersionCheck
import com.sonia.etftogo.update.AppVersionRules
import com.sonia.etftogo.update.UpdatePrompt

/**
 * 新版本提醒 above the app (iPhone `AppVersionCheck`'s views): 「請更新存股獸」 covering everything once the opening has
 * gone (the sign-in screen too), or the 「有新版本」 note in the app itself. [openingOver] and [inApp] come from the
 * launch stage ([AppVersionRules.visible]).
 */
@Composable
fun AppUpdateOverlay(check: AppVersionCheck, openingOver: Boolean, inApp: Boolean) {
    val prompt by check.prompt.collectAsStateWithLifecycle()
    val context = LocalContext.current
    when (val shown = AppVersionRules.visible(prompt, openingOver, inApp)) {
        UpdatePrompt.None -> Unit
        is UpdatePrompt.Required -> RequiredUpdate(shown.note) { openStore(context) }
        is UpdatePrompt.Optional -> {
            val p = LocalSkin.current.palette
            AlertDialog(
                // Closing the note any other way is 「稍後」: once per version.
                onDismissRequest = check::later,
                title = { Text(AppVersionRules.optionalTitle) },
                text = { Text(shown.note ?: AppVersionRules.optionalDefault(shown.latest)) },
                confirmButton = {
                    TextButton(onClick = { check.wentToStore(); openStore(context) }, modifier = Modifier.testTag("update-go")) {
                        Text(AppVersionRules.update, color = p.up)
                    }
                },
                dismissButton = {
                    TextButton(onClick = check::later, modifier = Modifier.testTag("update-later")) { Text(AppVersionRules.later) }
                },
                modifier = Modifier.testTag("update-available"),
            )
        }
    }
}

/**
 * 「請更新存股獸」: a window of its own over the whole app that cannot be closed; back leaves the app (as the lock does).
 */
@Composable
private fun RequiredUpdate(note: String?, onUpdate: () -> Unit) {
    val skin = LocalSkin.current
    val p = skin.palette
    val activity = LocalContext.current as? Activity
    Dialog(onDismissRequest = {}, properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnBackPress = false,
        dismissOnClickOutside = false, decorFitsSystemWindows = false)) {
        BackHandler { activity?.moveTaskToBack(true) }
        Box(Modifier.fillMaxSize().background(p.page).testTag("update-required"), contentAlignment = Alignment.Center) {
            Column(Modifier.safeDrawingPadding().padding(horizontal = 28.dp).widthIn(max = 480.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
                SkinStage(110.dp) { MascotPicture(Modifier.padding(8.dp)) }
                Text(AppVersionRules.requiredTitle, style = skinText(SkinFont.Title(22f), p.ink), textAlign = TextAlign.Center,
                    modifier = Modifier.semantics { heading() })
                Text(note ?: AppVersionRules.requiredDefault, style = skinText(SkinFont.Body(15f), p.sub), textAlign = TextAlign.Center)
                Spacer(Modifier.padding(top = 4.dp))
                SkinButton(AppVersionRules.update, onUpdate, modifier = Modifier.testTag("update-required-go"))
            }
        }
    }
}

/** The store app's Play listing ([AppVersionRules.storeLinks]): the Play app, else the web page; nothing when neither opens. */
private fun openStore(context: Context) {
    for (link in AppVersionRules.storeLinks(BuildConfig.APPLICATION_ID)) {
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(link)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return
        } catch (_: ActivityNotFoundException) {
        } catch (_: SecurityException) {
        }
    }
}
