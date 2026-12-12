package com.sonia.etftogo.ui.backup

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sonia.etftogo.account.AccountStore
import com.sonia.etftogo.core.design.SkinArtName
import com.sonia.etftogo.core.models.Portfolio
import com.sonia.etftogo.data.Backups
import com.sonia.etftogo.data.RecoveryCopies
import com.sonia.etftogo.data.RecoveryCopy
import com.sonia.etftogo.data.decodeBackupFile
import com.sonia.etftogo.data.exportBackup
import com.sonia.etftogo.data.importBackup
import com.sonia.etftogo.data.recoveryCopies
import com.sonia.etftogo.data.restoreRecovery
import com.sonia.etftogo.nav.AppRoute
import com.sonia.etftogo.nav.LocalNavigator
import com.sonia.etftogo.ui.design.LocalSkin
import com.sonia.etftogo.ui.design.SkinButton
import com.sonia.etftogo.ui.design.SkinDivider
import com.sonia.etftogo.ui.design.SkinFont
import com.sonia.etftogo.ui.design.SkinImage
import com.sonia.etftogo.ui.design.SkinPage
import com.sonia.etftogo.ui.design.SkinSection
import com.sonia.etftogo.ui.design.SkinTag
import com.sonia.etftogo.ui.design.ToolPageHeader
import com.sonia.etftogo.ui.design.skinCardSurface
import com.sonia.etftogo.ui.design.palette
import com.sonia.etftogo.ui.design.skinText
import com.sonia.etftogo.ui.shell.LocalAppStore

/**
 * 備份與雲端 (iPhone `BackupView`, ToolsView.swift): where the records are kept, backup files out and in, and the 復原副本.
 *
 * iPhone writes the backup to a temporary file and offers the share sheet. Android saves it where the person picks with
 * the Storage Access Framework (`ActivityResultContracts.CreateDocument`, which opens the system picker, Google Drive
 * included) and reads one with `OpenDocument`
 * (https://developer.android.com/training/data-storage/shared/documents-files). No storage permission is needed.
 */
@Composable
fun BackupScreen() {
    val store = LocalAppStore.current
    val data = store.data
    val nav = LocalNavigator.current
    val context = LocalContext.current
    val p = LocalSkin.current.palette
    val paywalled by store.paywalled.collectAsStateWithLifecycle()
    val session by store.account.session.collectAsStateWithLifecycle()
    val phase by store.account.phase.collectAsStateWithLifecycle()

    var exported by remember { mutableStateOf<ByteArray?>(null) }
    var pending by remember { mutableStateOf<ByteArray?>(null) }
    var preview by remember { mutableStateOf<Portfolio?>(null) }
    var confirmation by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    var copies by remember { mutableStateOf(emptyList<RecoveryCopy>()) }
    var restoring by remember { mutableStateOf<RecoveryCopy?>(null) }
    var restoreMessage by remember { mutableStateOf("") }
    var saving by remember { mutableStateOf<ByteArray?>(null) }

    fun reload() { copies = data.recoveryCopies(RecoveryCopies.cap) }
    LaunchedEffect(Unit) { reload() }

    // https://developer.android.com/reference/androidx/activity/result/contract/ActivityResultContracts.CreateDocument
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        val bytes = saving ?: return@rememberLauncherForActivityResult
        saving = null
        if (uri == null) return@rememberLauncherForActivityResult
        runCatching { context.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(bytes) } }
            .onFailure { message = it.message ?: "無法儲存備份檔。" }
    }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        pending = null; preview = null; message = ""
        try {
            val bytes = context.contentResolver.openInputStream(uri)!!.use { it.readBytes() }
            preview = decodeBackupFile(bytes); pending = bytes
        } catch (e: Exception) { message = e.message ?: "無法讀取這份備份。" }
    }

    SkinPage(testTag = "backup") {
        ToolPageHeader("BACKUP", "備份與雲端", "雲端同步、備份檔與復原副本")
        // Account card: signed in syncs on its own; signed out keeps the records on this phone.
        LinkCard(
            art = SkinArtName.POCKET_ICON,
            title = session?.let { if (phase == AccountStore.Phase.READY) "已用 ${it.providerName} 登入・自動同步" else "已用 ${it.providerName} 登入・等第一次同步" }
                ?: "登入後備份到雲端",
            subtitle = if (session == null) "未登入時只存在這支手機" else "持有、配息與交易紀錄會備份到你的帳號",
            tag = "backup-account",
        ) { nav.push(AppRoute.Account) }

        SkinSection("備份檔", subtitle = Backups.subtitle,
            footer = if (paywalled) null else "匯入會合併紀錄；相同識別碼更新，其他現有紀錄保留。支援目前原生版、舊原生版與 PWA 備份，匯入前保留復原副本。") {
            Column(Modifier.padding(vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    SkinButton("匯出備份", onClick = {
                        try { exported = data.exportBackup(); message = "已建立備份檔，可用下方按鈕儲存或分享。" } catch (e: Exception) { message = e.message ?: "" }
                    }, stretch = true, modifier = Modifier.weight(1f).testTag("backup-export"))
                    if (!paywalled) {
                        SkinButton("匯入備份", onClick = { open.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) },
                            primary = false, stretch = true, modifier = Modifier.weight(1f).testTag("backup-import"))
                    }
                }
                exported?.let { bytes ->
                    SkinButton("儲存或分享備份", onClick = { saving = bytes; save.launch(Backups.name(data.now())) },
                        primary = false, stretch = true, modifier = Modifier.testTag("backup-save"))
                }
                preview?.let {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("預覽", style = skinText(SkinFont.Title(15f), p.ink))
                        Text(Backups.preview(it), style = skinText(SkinFont.Body(12f), p.sub))
                        SkinButton("確認合併匯入", onClick = { confirmation = true }, modifier = Modifier.testTag("backup-confirm-import"))
                    }
                }
                if (message.isNotEmpty()) Text(message, style = skinText(SkinFont.Body(12f), p.sub), modifier = Modifier.testTag("backup-message"))
            }
        }

        if (!paywalled) {
            LinkCard(SkinArtName.TOOLS, "集保 PDF 匯入", "從集保對帳單讀出 ETF 股數，逐筆確認後匯入持有", "backup-holdings-pdf") { nav.push(AppRoute.HoldingsPDF) }
            SkinSection("復原副本", subtitle = "匯入或第一次雲端同步前自動留下的資料，最新的在前（最多 ${RecoveryCopies.cap} 份）",
                footer = restoreMessage.ifEmpty { null }) {
                if (copies.isEmpty()) {
                    Text("目前沒有復原副本", style = skinText(SkinFont.Body(14f), p.sub),
                        modifier = Modifier.padding(vertical = 12.dp).testTag("backup-recovery-empty"))
                } else {
                    copies.forEachIndexed { i, copy ->
                        if (i > 0) SkinDivider(seed = i.toULong())
                        Column(Modifier.fillMaxWidth().padding(vertical = 10.dp).testTag("backup-recovery-row"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                SkinTag(copy.label)
                                Text(RecoveryCopies.dateText(copy.date), style = skinText(SkinFont.Mono(12f), p.sub))
                            }
                            Text(RecoveryCopies.summary(copy.counts), style = skinText(SkinFont.Body(13f), p.ink))
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                SkinButton("合併還原", onClick = { restoring = copy }, primary = false, horizontal = 16.dp)
                                // iPhone 「分享」 opens the share sheet; Android saves the copy where the person picks.
                                SkinButton("儲存", onClick = {
                                    saving = runCatching { copy.file.readBytes() }.getOrNull(); if (saving != null) save.launch(copy.file.name)
                                }, primary = false, horizontal = 16.dp)
                            }
                        }
                    }
                }
            }
        }
    }

    if (confirmation) {
        AlertDialog(onDismissRequest = { confirmation = false }, title = { Text("合併這份備份？") },
            confirmButton = {
                TextButton(onClick = {
                    confirmation = false
                    val bytes = pending ?: return@TextButton
                    try { message = data.importBackup(bytes); preview = null; pending = null; reload() } catch (e: Exception) { message = e.message ?: "" }
                }, modifier = Modifier.testTag("backup-merge")) { Text("合併匯入") }
            },
            dismissButton = { TextButton(onClick = { confirmation = false }) { Text("取消") } })
    }
    restoring?.let { copy ->
        AlertDialog(onDismissRequest = { restoring = null }, title = { Text("合併還原這份復原副本？") },
            text = { Text(RecoveryCopies.confirmMessage(copy)) },
            confirmButton = {
                TextButton(onClick = {
                    restoreMessage = try { data.restoreRecovery(copy) } catch (e: Exception) { e.message ?: "" }
                    restoring = null; reload()
                }) { Text("合併還原") }
            },
            dismissButton = { TextButton(onClick = { restoring = null }) { Text("取消") } })
    }
}

/** A card that opens another page: the art, a title, a line under it and a chevron. */
@Composable
internal fun LinkCard(art: SkinArtName, title: String, subtitle: String, tag: String, onClick: () -> Unit) {
    val p = LocalSkin.current.palette
    Row(Modifier.fillMaxWidth().skinCardSurface().clickable(onClick = onClick).padding(14.dp).testTag(tag),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        SkinImage(art, Modifier.size(52.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title, style = skinText(SkinFont.Title(15f), p.ink))
            Text(subtitle, style = skinText(SkinFont.Body(12f), p.sub))
        }
        Text("›", style = skinText(SkinFont.Title(18f), p.sub))
    }
}
