package com.sonia.etftogo.share

import com.sonia.etftogo.data.Backups
import com.sonia.etftogo.ui.lobby.LevelUpShare
import java.io.File
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 分享 (iPhone `ShareLink`): the file's name and type, and the provider that hands it out. */
class ShareFilesTest {
    private val now = Instant.parse("2026-12-11T04:00:00Z")

    @Test fun eachSharedFileHasItsOwnType() {
        assertEquals("application/json", ShareFiles.mime(Backups.name(now)))
        assertEquals("application/json", ShareFiles.mime("before-import-0A1B.json"))
        assertEquals("image/png", ShareFiles.mime(ShareFiles.reportName("怪獸月報", "2026 年 10 月")))
        assertEquals("image/png", ShareFiles.mime(ShareFiles.levelUpName(5)))
        assertEquals("text/csv", ShareFiles.mime("配息.CSV"))
        assertEquals("application/octet-stream", ShareFiles.mime("沒有副檔名"))
    }

    @Test fun namesSayWhatIsInside() {
        assertEquals("存股獸備份-2026-12-11.json", Backups.name(now))
        assertEquals("存股獸怪獸月報-2026年10月.png", ShareFiles.reportName("怪獸月報", "2026 年 10 月"))
        assertEquals("存股獸怪獸年報-2025年.png", ShareFiles.reportName("怪獸年報", "2025 年"))
        assertEquals("存股獸-LV.5.png", ShareFiles.levelUpName(5))
    }

    @Test fun aNameNeverLeavesTheSharedFolder() {
        assertEquals("x.json", ShareFiles.safeName("../../files/ETFToGo/x.json"))
        assertEquals("x.json", ShareFiles.safeName("..\\x.json"))
        assertEquals("存股獸", ShareFiles.safeName(".."))
        assertEquals("存股獸", ShareFiles.safeName(""))
    }

    @Test fun levelUpWordsAreTheIPhones() {
        val swift = File("../../App/Game/LevelUpView.swift").readText()
        assertTrue(swift.contains("Text(\"${LevelUpShare.button}\")"))
        assertTrue(swift.contains("Text(\"${LevelUpShare.line}\")"))
    }

    @Test fun theIPhoneSharesWhereAndroidShares() {
        val tools = File("../../App/ToolsView.swift").readText()
        assertTrue(tools.contains("ShareLink(item: copy.url) { Text(\"分享\") }"))
        assertTrue(tools.contains("ShareLink(item: exportURL) { Text(\"儲存或分享備份\") }"))
        val report = File("../../App/Member/PocketReportView.swift").readText()
        assertTrue(report.contains("PrimaryButtonLabel(title: \"分享\""))
        val backup = File("src/main/kotlin/com/sonia/etftogo/ui/backup/BackupScreen.kt").readText()
        assertTrue(backup.contains("SkinButton(\"分享\""))
        assertFalse(backup.contains("CreateDocument"))
        assertTrue(File("src/main/kotlin/com/sonia/etftogo/ui/member/ReportScreen.kt").readText().contains("SkinButton(\"分享\""))
    }

    @Test fun theProviderOpensOnlyTheSharedCacheFolder() {
        assertEquals("com.sonia.etftogo.debug.share", ShareFiles.authority("com.sonia.etftogo.debug"))
        val paths = File("src/main/res/xml/share_paths.xml").readText()
        val entries = Regex("<(\\w+-path|root-path|external[\\w-]*)\\s[^>]*>").findAll(paths).map { it.value }.toList()
        assertEquals(listOf("<cache-path name=\"shared\" path=\"${ShareFiles.folder}/\" />"), entries)
        val manifest = File("src/main/AndroidManifest.xml").readText()
        val provider = Regex("<provider[\\s\\S]*?</provider>").find(manifest)!!.value
        assertTrue(provider.contains("androidx.core.content.FileProvider"))
        assertTrue(provider.contains("android:authorities=\"\${applicationId}.share\""))
        assertTrue(provider.contains("android:exported=\"false\""))
        assertTrue(provider.contains("android:grantUriPermissions=\"true\""))
        assertTrue(provider.contains("@xml/share_paths"))
    }
}
