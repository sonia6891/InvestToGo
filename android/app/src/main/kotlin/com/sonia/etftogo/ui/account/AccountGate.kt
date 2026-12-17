package com.sonia.etftogo.ui.account

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sonia.etftogo.AppStore
import com.sonia.etftogo.BuildConfig
import com.sonia.etftogo.account.AccountStore
import com.sonia.etftogo.account.AuthError
import com.sonia.etftogo.account.FirstSyncQuestion
import com.sonia.etftogo.account.FirstSyncStart
import com.sonia.etftogo.account.SyncTransportError
import com.sonia.etftogo.core.design.SkinArtName
import com.sonia.etftogo.core.game.GameRules
import com.sonia.etftogo.core.sync.FirstSyncChoice
import com.sonia.etftogo.core.sync.SyncPayload
import com.sonia.etftogo.ui.design.LocalSkin
import com.sonia.etftogo.ui.design.SkinButton
import com.sonia.etftogo.ui.design.SkinCard
import com.sonia.etftogo.ui.design.SkinFont
import com.sonia.etftogo.ui.design.SkinImage
import com.sonia.etftogo.ui.design.palette
import com.sonia.etftogo.ui.design.skinText
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * What stands before the app until the account is ready (iPhone `AccountGate`, §3): the sign-in screen, then the first
 * sync. Shown after the opening, and on the first launch before the onboarding pages.
 */
@Composable
fun AccountGate(store: AppStore) {
    val phase by store.account.phase.collectAsStateWithLifecycle()
    val p = LocalSkin.current.palette
    Box(Modifier.fillMaxSize().background(p.page).safeDrawingPadding()) {
        when (phase) {
            AccountStore.Phase.SIGNED_OUT -> SignInScreen(store)
            AccountStore.Phase.FIRST_SYNC -> FirstSyncScreen(store)
            AccountStore.Phase.READY -> Unit
        }
    }
}

/** 重試 only after a failure for want of the network (iPhone `SignInScreen.retryWay`). */
fun retriesSignIn(failure: Throwable): Boolean = failure == AuthError.Offline

/**
 * 登入 (iPhone `SignInScreen`; feature guide §2.2): Google only on Android (§10), no 「先不登入」 (使用者 2026-12-04:
 * 必須登入才能用). A sign-in that failed for want of the network offers 重試.
 */
@Composable
private fun SignInScreen(store: AppStore) {
    val p = LocalSkin.current.palette
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 28.dp).testTag("login"),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(22.dp),
    ) {
        Spacer(Modifier.height(40.dp))
        SkinImage(SkinArtName.POCKET, Modifier.size(150.dp))
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("存股獸", style = skinText(SkinFont.Title(30f), p.ink))
            Text("登入後，持股與紀錄會備份到雲端，換手機也不會不見。", style = skinText(SkinFont.Body(15f), p.sub), textAlign = TextAlign.Center)
        }
        SignInPanel(store)
        Spacer(Modifier.height(20.dp))
    }
}

/**
 * The sign-in buttons and the privacy note (iPhone `SignInPanel`), shared by 登入 and the opening film's last frame
 * (使用者 2026-12-13: the film ends on the sign-in for anyone signed out). [onFilm]: light text over the dark film.
 */
@Composable
fun SignInPanel(store: AppStore, onFilm: Boolean = false, modifier: Modifier = Modifier) {
    val p = LocalSkin.current.palette
    val context = LocalContext.current
    val uri = LocalUriHandler.current
    val scope = rememberCoroutineScope()
    val notice by store.account.notice.collectAsStateWithLifecycle()
    var working by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var failed by remember { mutableStateOf(false) }
    val sub = if (onFilm) Color.White.copy(alpha = 0.85f) else p.sub
    val errorColor = if (onFilm) Color(0xFFFFB4A8) else p.down

    fun google() {
        error = null
        failed = false
        working = true
        scope.launch {
            try {
                store.account.signInWithGoogle { hashed -> store.lock.expectSystemPrompt(); store.google.idToken(context, hashed) }
            } catch (failure: Exception) {
                failed = retriesSignIn(failure)
                if (failure != AuthError.Cancelled) error = failure.message ?: "登入沒有成功"
            } finally {
                working = false
            }
        }
    }

    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(if (onFilm) 14.dp else 22.dp)) {
        (error ?: notice)?.let {
            Text(it, style = skinText(SkinFont.Body(13f), errorColor), textAlign = TextAlign.Center, modifier = Modifier.testTag("login-error"))
        }
        if (failed) SkinButton("重試", onClick = ::google, enabled = !working, modifier = Modifier.testTag("login-retry"))
        SkinButton("G  使用 Google 帳號登入", onClick = ::google, primary = false, stretch = true, enabled = !working,
            modifier = Modifier.testTag("login-google"))
        if (working) CircularProgressIndicator(color = if (onFilm) Color.White else p.ink)
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("我們只用登入取得一組帳號代號與信箱，用來把你的資料備份到存股獸的雲端、跟你的帳號綁在一起；不會取得你的密碼，也不會發文或寄信。",
                style = skinText(SkinFont.Body(12f), sub), textAlign = TextAlign.Center)
            Text("隱私權政策", style = skinText(SkinFont.Title(12f), sub).copy(textDecoration = TextDecoration.Underline),
                modifier = Modifier.clickable(role = Role.Button) { uri.openUri(BuildConfig.PRIVACY_URL) }.padding(8.dp))
        }
    }
}

/**
 * The first sync after signing in (iPhone `FirstSyncScreen`; feature guide §2.3): done without asking when one side is
 * empty; otherwise the three answers, 合併 first. Records another account left on this phone are always asked about:
 * 放進這個帳號 or 從空白開始 when this account's cloud is empty, else the three answers with none suggested (replacing
 * this phone with the cloud's then leaves nothing of the other account's). Offline or failed: 重試, or 換一個帳號.
 */
@Composable
private fun FirstSyncScreen(store: AppStore) {
    val p = LocalSkin.current.palette
    val scope = rememberCoroutineScope()
    var question by remember { mutableStateOf<FirstSyncQuestion?>(null) }
    var working by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var confirming by remember { mutableStateOf<FirstSyncChoice?>(null) }
    var attempt by remember { mutableStateOf(0) }

    LaunchedEffect(attempt) {
        error = null
        working = true
        try {
            when (val start = store.cloudSync.beginFirstSync()) {
                FirstSyncStart.Done -> Unit
                is FirstSyncStart.Ask -> question = start.question
                FirstSyncStart.Skipped -> store.account.openWithoutSync()
            }
        } catch (failure: Exception) {
            error = failure.message ?: "同步失敗"
        } finally {
            working = false
        }
    }

    fun finish(choice: FirstSyncChoice) {
        confirming = null
        error = null
        working = true
        scope.launch {
            try {
                store.cloudSync.finishFirstSync(choice, question?.cloud)
            } catch (failure: Exception) {
                error = failure.message
                // Another phone synced (or the cloud failed) meanwhile: the comparison is made again.
                if (failure is SyncTransportError) { question = null; attempt += 1 }
            } finally {
                working = false
            }
        }
    }

    val switchAccount: @Composable () -> Unit = {
        Text("取消，換一個帳號登入", style = skinText(SkinFont.Title(14f), p.sub), textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 44.dp).clickable(role = Role.Button) { store.account.signOut(clear = false) }
                .padding(top = 12.dp).testTag("first-sync-switch"))
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).testTag("first-sync"),
        verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Spacer(Modifier.height(30.dp))
        val q = question
        if (q != null) {
            // A way out (owner 2026-12-17: 「沒有辦法關掉它」): back to the sign-in screen, nothing changed (iPhone).
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopEnd) {
                val ink = p.sub
                androidx.compose.foundation.Canvas(Modifier.size(44.dp).clickable(role = Role.Button) { store.account.signOut(clear = false) }
                    .semantics { contentDescription = "取消登入，回到登入畫面" }.testTag("first-sync-close")) {
                    val c = size.minDimension / 2; val r = 7.dp.toPx(); val w = 2.dp.toPx()
                    drawLine(ink, androidx.compose.ui.geometry.Offset(c - r, c - r), androidx.compose.ui.geometry.Offset(c + r, c + r), w, androidx.compose.ui.graphics.StrokeCap.Round)
                    drawLine(ink, androidx.compose.ui.geometry.Offset(c + r, c - r), androidx.compose.ui.geometry.Offset(c - r, c + r), w, androidx.compose.ui.graphics.StrokeCap.Round)
                }
            }
            val cloudCopy = q.cloud?.takeIf { it.payload.hasContent }
            Text(FirstSyncWords.title(q.otherAccount), style = skinText(SkinFont.Title(24f), p.ink))
            Text(FirstSyncWords.body(q.otherAccount, cloudCopy != null), style = skinText(SkinFont.Body(14f), p.sub))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Summary("這支手機", q.phone, null, Modifier.weight(1f))
                if (cloudCopy != null) Summary("雲端", cloudCopy.payload, cloudCopy.updatedAt, Modifier.weight(1f))
            }
            error?.let { Text(it, style = skinText(SkinFont.Body(13f), p.down)) }
            if (cloudCopy == null) {
                // Another account's records and nothing in this account's cloud: take them in, or start empty.
                SkinButton("放進這個帳號", onClick = { finish(FirstSyncChoice.KEEP_PHONE) }, primary = false, stretch = true,
                    enabled = !working, modifier = Modifier.testTag("first-sync-adopt"))
                Text("這些紀錄會上傳到這個帳號的雲端備份", style = skinText(SkinFont.Body(11f), p.sub), textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth())
                SkinButton("不要，從空白開始", onClick = { confirming = FirstSyncChoice.FRESH }, primary = false, stretch = true,
                    enabled = !working, modifier = Modifier.testTag("first-sync-fresh"))
                Text("手機上的紀錄會先存成復原副本，再清空", style = skinText(SkinFont.Body(11f), p.sub), textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth())
            } else {
                SkinButton(if (q.otherAccount) "合併兩邊" else "合併兩邊（建議）", onClick = { finish(FirstSyncChoice.MERGE) },
                    primary = !q.otherAccount, stretch = true, enabled = !working, modifier = Modifier.testTag("first-sync-merge"))
                Text("兩邊的紀錄都保留，同一筆以手機上的為準", style = skinText(SkinFont.Body(11f), p.sub), textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth())
                // Another account's records: the cloud's copy comes in on an emptied phone (no settings of the other's stay).
                SkinButton("用雲端的取代這支手機", onClick = { confirming = if (q.otherAccount) FirstSyncChoice.FRESH else FirstSyncChoice.KEEP_CLOUD },
                    primary = false, stretch = true, enabled = !working, modifier = Modifier.testTag("first-sync-cloud"))
                SkinButton("用這支手機的取代雲端", onClick = { confirming = FirstSyncChoice.KEEP_PHONE }, primary = false, stretch = true,
                    enabled = !working, modifier = Modifier.testTag("first-sync-phone"))
            }
            if (working) CircularProgressIndicator(color = p.ink, modifier = Modifier.align(Alignment.CenterHorizontally))
            switchAccount()
        } else {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Text("正在連線雲端備份", style = skinText(SkinFont.Title(24f), p.ink))
                val failure = error
                if (failure != null && !working) {
                    Text(failure, style = skinText(SkinFont.Body(14f), p.down), textAlign = TextAlign.Center, modifier = Modifier.testTag("first-sync-error"))
                    SkinButton("重試", onClick = { attempt += 1 }, modifier = Modifier.testTag("first-sync-retry"))
                    switchAccount()
                } else {
                    CircularProgressIndicator(color = p.ink)
                    Text("第一次登入會比對手機和雲端上的資料，請稍候。", style = skinText(SkinFont.Body(14f), p.sub), textAlign = TextAlign.Center)
                }
            }
        }
        Spacer(Modifier.height(20.dp))
    }

    confirming?.let { choice ->
        val words = FirstSyncWords.confirm(choice, question?.cloud?.payload?.hasContent == true)
        AlertDialog(
            onDismissRequest = { confirming = null },
            title = { Text(words.title) },
            text = { Text(words.message) },
            confirmButton = {
                TextButton(onClick = { finish(choice) }, modifier = Modifier.testTag("first-sync-confirm")) {
                    Text(words.button, color = p.up)
                }
            },
            dismissButton = { TextButton(onClick = { confirming = null }) { Text("取消") } },
        )
    }
}

/** The first-sync question's words (iPhone `FirstSyncScreen`). */
object FirstSyncWords {
    fun title(otherAccount: Boolean) = if (otherAccount) "這支手機上有另一個帳號留下的紀錄" else "手機和雲端都有資料"

    fun body(otherAccount: Boolean, cloudHasRecords: Boolean) = when {
        !otherAccount -> "這個帳號在雲端已經有備份，這支手機上也有紀錄。要怎麼處理？"
        cloudHasRecords -> "這支手機上的紀錄屬於之前登入的另一個帳號，這個帳號在雲端也已經有備份。要怎麼處理？"
        else -> "這支手機上的紀錄屬於之前登入的另一個帳號，這個帳號的雲端還沒有資料。要把它們放進這個帳號嗎？"
    }

    class Confirm(val title: String, val message: String, val button: String)

    /** Before replacing a side: what goes, and that a recovery copy is kept first. */
    fun confirm(choice: FirstSyncChoice, cloudHasRecords: Boolean): Confirm = when {
        choice == FirstSyncChoice.FRESH && !cloudHasRecords -> Confirm("從空白開始？",
            "這支手機上另一個帳號的紀錄會先存成復原副本，之後仍可從「備份與雲端」找回，然後清空。", "從空白開始")
        choice == FirstSyncChoice.KEEP_CLOUD || choice == FirstSyncChoice.FRESH -> Confirm("用雲端的資料取代這支手機？",
            "被取代的那一份會先存成復原副本，之後仍可從「備份與雲端」找回。", "用雲端的取代")
        else -> Confirm("用這支手機的資料取代雲端？", "被取代的那一份會先存成復原副本，之後仍可從「備份與雲端」找回。", "用這支手機的取代")
    }
}

@Composable
private fun Summary(title: String, payload: SyncPayload, updated: Long?, modifier: Modifier) {
    val p = LocalSkin.current.palette
    SkinCard(modifier) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = skinText(SkinFont.Title(15f), p.ink))
            val r = payload.records
            Text("持股 ${r.holdings.size} 筆", style = skinText(SkinFont.Body(13f), p.ink))
            Text("交易 ${r.trades.orEmpty().size} 筆", style = skinText(SkinFont.Body(13f), p.ink))
            Text("配息 ${r.dividends.size} 筆", style = skinText(SkinFont.Body(13f), p.ink))
            Text("等級 ${GameRules.level(r.game?.xp ?: 0)}", style = skinText(SkinFont.Body(13f), p.ink))
            if (updated != null) Text("更新於 ${shortTime(updated)}", style = skinText(SkinFont.Body(11f), p.sub))
        }
    }
}

/** "2026/12/12 14:05" in Taipei time (iPhone `.formatted(date: .numeric, time: .shortened)` on a zh-TW phone). */
fun shortTime(millis: Long): String =
    DateTimeFormatter.ofPattern("yyyy/M/d HH:mm").withZone(ZoneId.of("Asia/Taipei")).format(Instant.ofEpochMilli(millis))
