package com.sonia.etftogo.ui.settings

import com.sonia.etftogo.account.CloudSync
import com.sonia.etftogo.core.analytics.FeeRate
import com.sonia.etftogo.core.analytics.SellCosts
import com.sonia.etftogo.core.support.MemoryKeyValueStore
import com.sonia.etftogo.data.AppSettings
import com.sonia.etftogo.ui.lobby.BrokerApps
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 設定, 隱私與安全 and 關於存股獸 as on the iPhone (`SettingsView`, `SyncRow`, `PrivacyView`, `AboutView`). */
class SettingsPagesTest {
    @Test fun syncRowSaysWhoIsSignedInAndWhetherTheCloudHasEverything() {
        assertEquals(SyncRow("未登入", SyncRow.Tone.NORMAL), SyncRow.of(null, CloudSync.Status.Synced, true, true))
        assertEquals(SyncRow("已用 Google 登入・同步中…", SyncRow.Tone.NORMAL), SyncRow.of("Google", CloudSync.Status.Syncing, false, false))
        assertEquals(SyncRow("已用 Google 登入・同步失敗", SyncRow.Tone.FAILED), SyncRow.of("Google", CloudSync.Status.Failed("x"), false, true))
        assertEquals(SyncRow("已用 Google 登入・有變更尚未同步", SyncRow.Tone.WAITING), SyncRow.of("Google", CloudSync.Status.Waiting("x"), false, true))
        assertEquals(SyncRow("已用 Google 登入・有變更尚未同步", SyncRow.Tone.WAITING), SyncRow.of("Google", CloudSync.Status.Idle, true, true))
        assertEquals(SyncRow("已用 Google 登入・已同步", SyncRow.Tone.NORMAL), SyncRow.of("Google", CloudSync.Status.Idle, false, true))
        assertEquals(SyncRow("已用 Google 登入・已同步", SyncRow.Tone.NORMAL), SyncRow.of("Google", CloudSync.Status.Synced, false, false))
        assertEquals(SyncRow("已用 Google 登入・自動同步", SyncRow.Tone.NORMAL), SyncRow.of("Google", CloudSync.Status.Idle, false, false))
    }

    @Test fun feeRowsAreTheHoldingsBrokersThenTheDefault() {
        assertEquals(listOf("元大證券", "國泰證券", ""), SettingsPage.feeBrokers(listOf("國泰證券", "元大證券（融資）", "元大證券", " ")))
        assertEquals(listOf(""), SettingsPage.feeBrokers(emptyList()))
    }

    @Test fun feeRowTagsAndRates() {
        val none = emptyMap<String, FeeRate>()
        assertEquals("未設定・原價", SettingsPage.tag("", none))
        assertEquals("未設定・原價", SettingsPage.tag("小券商", none))
        assertEquals(SellCosts.standard, SettingsPage.current("小券商", none))
        val withDefault = mapOf("" to FeeRate(6.0, 1.0))
        assertNull(SettingsPage.tag("", withDefault))
        assertEquals("未設定・用預設", SettingsPage.tag("小券商", withDefault))
        assertEquals(FeeRate(6.0, 1.0), SettingsPage.current("小券商", withDefault))
        SellCosts.presets.first().name.let { preset ->
            assertEquals("常見優惠", SettingsPage.tag(preset, none))
            assertEquals(SellCosts.preset(preset), SettingsPage.current(preset, withDefault))
        }
        assertEquals("其他券商（預設）", SettingsPage.name(""))
        assertEquals("default", SettingsPage.key(""))
        assertEquals("元大證券", SettingsPage.key("元大證券"))
    }

    @Test fun brokerRowNamesTheChosenBrokerOrSaysItAsksLater() {
        val settings = MemoryKeyValueStore()
        assertEquals("還沒選，第一次按「打開我的券商」時會問你", SettingsPage.brokerLine(settings))
        val broker = BrokerApps.all.first()
        settings.putString(AppSettings.Keys.brokerApp, broker.key)
        assertEquals("${broker.name}・${broker.app}", SettingsPage.brokerLine(settings))
        assertEquals("我的券商 App", BrokerApps.settingsTitle)
        assertTrue(BrokerApps.shownWords.none { "推薦" in it })
    }

    @Test fun privacyAndAboutWordsAreAndroidsAndTraditionalChineseOnly() {
        val words = listOf(PrivacyPage.storage, PrivacyPage.battle, PrivacyPage.fugle, PrivacyPage.aiTitle, PrivacyPage.metaTitle) + PrivacyPage.ai + PrivacyPage.meta +
            AboutPage.guide + listOf(AboutPage.sources, AboutPage.more, AboutPage.disclaimer, SettingsPage.netOnFooter, SettingsPage.netOffFooter)
        words.forEach { w ->
            assertFalse("iPhone" in w || "iOS" in w || "App Store" in w || "Keychain" in w || "Apple" in w, w)
            assertFalse("皮膚" in w || "口袋會員" in w, w)
        }
        assertTrue("Android Keystore" in PrivacyPage.fugle)
        // 語音記帳's paragraph (iPhone's third AI paragraph) says what ui/ai/VoiceRecognizer.kt does.
        assertEquals(PrivacyPage.voice, PrivacyPage.ai.last())
        listOf("手機上辨識", "Android 12 以上", "系統語音辨識服務", "不會錄下來存檔", "不會傳到我們的伺服器", "整理成一筆", "不會在背景聆聽")
            .forEach { assertTrue(it in PrivacyPage.voice, it) }
        assertTrue("這支手機" in PrivacyPage.storage)
        assertFalse("當機回報" in PrivacyPage.storage, "Android sends no crash reports, so the page does not mention them")
        // The Meta card shows only in a build that reports to Meta: release builds, never this debug build.
        assertFalse(PrivacyPage.showsMeta())
        assertTrue(PrivacyPage.showsMeta("3562977643885655", "token"))
        assertTrue("不含內容" in PrivacyPage.meta.first() && "廣告 ID" in PrivacyPage.meta.last())
        assertEquals("版本 1.0", AboutPage.version("1.0"))
        assertEquals("https://data.gov.tw/license", AboutPage.licenseUrl)
    }
}
