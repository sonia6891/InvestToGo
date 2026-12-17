package com.sonia.etftogo.ui.account

import androidx.lifecycle.viewModelScope
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sonia.etftogo.account.AccountStore
import com.sonia.etftogo.account.AuthSession
import com.sonia.etftogo.account.CloudSync
import com.sonia.etftogo.ui.design.LocalSkin
import com.sonia.etftogo.ui.design.SkinButton
import com.sonia.etftogo.ui.design.SkinCard
import com.sonia.etftogo.ui.design.SkinDivider
import com.sonia.etftogo.ui.design.SkinFont
import com.sonia.etftogo.ui.design.SkinPage
import com.sonia.etftogo.ui.design.SkinPageTitle
import com.sonia.etftogo.ui.design.SkinSectionHeading
import com.sonia.etftogo.ui.design.palette
import com.sonia.etftogo.ui.design.skinText
import com.sonia.etftogo.ui.shell.LocalAppStore
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** The account page's sync line (iPhone `AccountView.statusText`). */
fun syncStatusText(status: CloudSync.Status, pending: Boolean): String = when (status) {
    CloudSync.Status.Syncing -> "同步中…"
    is CloudSync.Status.Waiting -> status.text
    is CloudSync.Status.Failed -> status.text
    CloudSync.Status.Synced, CloudSync.Status.Idle -> if (pending) "有變更尚未同步" else "已同步"
}

/**
 * 帳號與雲端備份 (iPhone `AccountView`; feature guide §8.2–§8.4): how this phone is signed in, the cloud backup's state
 * and 立即同步, what is synced, 開發者 for an account on the developer list, 登出 and 刪除帳號與雲端資料.
 * 會員訂閱's 管理訂閱 belongs to the membership port (Google Play's own subscription page).
 */
@Composable
fun AccountScreen() {
    val store = LocalAppStore.current
    val p = LocalSkin.current.palette
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val session by store.account.session.collectAsStateWithLifecycle()
    val phase by store.account.phase.collectAsStateWithLifecycle()
    val status by store.cloudSync.status.collectAsStateWithLifecycle()
    val pending by store.cloudSync.pending.collectAsStateWithLifecycle()
    val lastSynced by store.cloudSync.lastSynced.collectAsStateWithLifecycle()
    val listed by store.developerAccess.listed.collectAsStateWithLifecycle()
    val developerOn by store.developerAccess.on.collectAsStateWithLifecycle()
    var signingOut by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    var working by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }

    fun signOut(clear: Boolean) {
        signingOut = false
        if (!clear) {
            store.account.signOut(false)
            scope.launch { store.google.forget(context) }
            return
        }
        // 「清除這支手機的資料並登出」 promises that signing in again brings everything back: what this phone changed is
        // sent first, and nothing is cleared when it cannot be (health check 2026-12-17, as on the iPhone).
        message = null
        working = true
        scope.launch {
            try {
                val sync = store.cloudSync
                suspend fun settle() {
                    var waited = 0
                    while (sync.status.value is CloudSync.Status.Syncing && waited < 200) { delay(100); waited++ }
                }
                val ready = store.account.phase.value == AccountStore.Phase.READY
                if (ready) { settle(); sync.sync(); settle() }
                // Only a change still not in the cloud stops it; an old Waiting/Failed with nothing pending does not.
                val sent = ready && !sync.pending.value && sync.status.value !is CloudSync.Status.Syncing
                if (sent) {
                    store.account.signOut(true)
                    store.google.forget(context)
                } else {
                    message = "還有變更沒備份到雲端，所以沒有清除也沒有登出。請連上網路後再試一次，或選「保留資料並登出」。"
                }
            } finally {
                working = false
            }
        }
    }

    fun delete(clear: Boolean) {
        deleting = false
        message = null
        working = true
        // In the store's scope: leaving this page mid-way must not stop it between deleting the cloud copy and signing out.
        store.viewModelScope.launch {
            try {
                store.account.deleteAccount(clear)
                store.google.forget(context)
            } catch (failure: Exception) {
                message = "帳號沒有刪除：${failure.message ?: ""}"
            } finally {
                working = false
            }
        }
    }

    SkinPage(testTag = "account") {
        SkinPageTitle("帳號與雲端備份")
        session?.let { AccountSection(it) }
        if (session != null) {
            SkinSectionHeading("雲端備份")
            SkinCard {
                Text(syncStatusText(status, pending), style = skinText(SkinFont.Body(15f), p.ink),
                    modifier = Modifier.defaultMinSize(minHeight = 44.dp).padding(top = 10.dp).testTag("account-sync-status"))
                lastSynced?.let { Text("上次同步：${shortTime(it)}", style = skinText(SkinFont.Body(12f), p.sub)) }
                SkinButton(if (status == CloudSync.Status.Syncing) "同步中…" else "立即同步",
                    onClick = { scope.launch { store.cloudSync.sync(check = true) } }, primary = false,
                    enabled = status != CloudSync.Status.Syncing && phase == AccountStore.Phase.READY,
                    modifier = Modifier.padding(vertical = 8.dp).testTag("account-sync-now"))
            }
        }
        SkinSectionHeading("同步的範圍")
        SkinCard {
            Note("會同步的資料", "持股、交易與配息紀錄、收藏與比較清單、到價提醒、記一筆預設、遊戲進度與圖鑑、試算與目標設定、外觀主題、提醒設定、我的券商 App（只記是哪一家）。每次修改後幾秒內自動上傳；換手機登入同一個帳號就會回來。")
            SkinDivider()
            Note("不會同步的資料", "富果金鑰、App 上鎖密碼與指紋只存在這支手機；會員資格由 Google Play 管理；報價與走勢會自動重新下載。")
        }
        if (listed) {
            SkinSectionHeading("開發者")
            SkinCard {
                Row(Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("全部功能打開", style = skinText(SkinFont.Title(15f), p.ink), modifier = Modifier.weight(1f))
                    Switch(developerOn, onCheckedChange = store.developerAccess::setOn, modifier = Modifier.testTag("account-developer"),
                        colors = SwitchDefaults.colors(checkedTrackColor = p.accent))
                }
                Text("關掉就跟一般使用者一樣，7 天後會看到付費牆，方便測試。", style = skinText(SkinFont.Body(12f), p.sub))
            }
        }
        if (session != null) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                message?.let { Text(it, style = skinText(SkinFont.Body(13f), p.up)) }
                SkinButton("登出", onClick = { signingOut = true }, primary = false, stretch = true, enabled = !working,
                    modifier = Modifier.testTag("account-sign-out"))
                Text("刪除帳號與雲端資料", style = skinText(SkinFont.Title(14f), p.up),
                    modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 44.dp).clickable(enabled = !working, role = Role.Button) { deleting = true }
                        .padding(top = 12.dp).testTag("account-delete"))
                if (working) CircularProgressIndicator(color = p.ink, modifier = Modifier.align(Alignment.CenterHorizontally))
                Text("刪除後，雲端上這個帳號的存股獸資料會全部刪除且無法復原。", style = skinText(SkinFont.Body(11f), p.sub))
            }
        }
    }

    if (signingOut) {
        AlertDialog(
            onDismissRequest = { signingOut = false },
            title = { Text("登出後，這支手機上的資料要保留還是清除？") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("雲端備份不受影響，之後登入同一個帳號就會回來。")
                    TextButton(onClick = { signOut(false) }, modifier = Modifier.testTag("sign-out-keep")) { Text("保留資料並登出") }
                    TextButton(onClick = { signOut(true) }, modifier = Modifier.testTag("sign-out-clear")) { Text("清除這支手機的資料並登出", color = p.up) }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { signingOut = false }) { Text("取消") } },
        )
    }
    if (deleting) {
        AlertDialog(
            onDismissRequest = { deleting = false },
            title = { Text("刪除帳號與雲端資料？") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("雲端上的資料會全部刪除且無法復原。")
                    TextButton(onClick = { delete(true) }, modifier = Modifier.testTag("delete-clear")) { Text("刪除，並清除這支手機的資料", color = p.up) }
                    TextButton(onClick = { delete(false) }, modifier = Modifier.testTag("delete-keep")) { Text("刪除，但保留這支手機的資料") }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { deleting = false }) { Text("取消") } },
        )
    }
}

@Composable
private fun AccountSection(session: AuthSession) {
    val p = LocalSkin.current.palette
    SkinSectionHeading("帳號")
    SkinCard(Modifier.testTag("account-card")) {
        Row(Modifier.fillMaxWidth().defaultMinSize(minHeight = 44.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("登入方式", style = skinText(SkinFont.Title(15f), p.ink), modifier = Modifier.weight(1f))
            Text(session.providerName, style = skinText(SkinFont.Body(14f), p.sub))
        }
        SkinDivider()
        Row(Modifier.fillMaxWidth().defaultMinSize(minHeight = 44.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("信箱", style = skinText(SkinFont.Title(15f), p.ink), modifier = Modifier.weight(1f))
            Text(session.email ?: "（未提供）", style = skinText(SkinFont.Body(14f), p.sub), maxLines = 2)
        }
    }
}

@Composable
private fun Note(title: String, text: String) {
    val p = LocalSkin.current.palette
    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, style = skinText(SkinFont.Title(15f), p.ink))
        Text(text, style = skinText(SkinFont.Body(13f), p.sub))
    }
}
