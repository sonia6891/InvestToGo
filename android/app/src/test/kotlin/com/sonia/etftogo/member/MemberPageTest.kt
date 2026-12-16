package com.sonia.etftogo.member

import com.sonia.etftogo.billing.MembershipProducts
import com.sonia.etftogo.billing.PlanQuote
import com.sonia.etftogo.core.models.MemberFeature
import com.sonia.etftogo.core.models.MemberOpenCopy
import com.sonia.etftogo.ui.member.MemberPage
import com.sonia.etftogo.ui.member.MemberTools
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MemberPageTest {
    @Test
    fun theYearlySavingsAndMonthlyEquivalentsMatchTheFeatureGuide() {
        assertEquals(28, MemberPage.savePercent(150.0, 1290.0))
        assertEquals(36, MemberPage.savePercent(390.0, 2990.0))
        assertEquals("一年，約每月 108 元", MemberPage.perMonth(MemberPage.listPrice.getValue(MembershipProducts.pocketYearly)))
        assertEquals("一年，約每月 249 元", MemberPage.perMonth(MemberPage.listPrice.getValue(MembershipProducts.aiYearly)))
        assertNull(MemberPage.savePercent(150.0, 1800.0))
        assertEquals("年繳 省 28%", MemberPage.periodTitle(MemberPage.Period.YEARLY, 28))
        assertEquals("月繳", MemberPage.periodTitle(MemberPage.Period.MONTHLY, 28))
    }

    @Test
    fun playsBillingPeriodsAreSaidInChinese() {
        assertEquals("月", PlanQuote.periodText("P1M"))
        assertEquals("年", PlanQuote.periodText("P1Y"))
        assertEquals("3 個月", PlanQuote.periodText("P3M"))
        assertEquals("週", PlanQuote.periodText("P1W"))
    }

    @Test
    fun theButtonAndTheNotices() {
        assertEquals("訂閱怪獸會員・年繳", MemberPage.buyTitle("怪獸會員", yearly = true, owned = false))
        assertEquals("目前方案", MemberPage.buyTitle("怪獸會員", yearly = true, owned = true))
        assertEquals("下期起改為會員＋AI・月繳", MemberPage.buyTitle("會員＋AI", yearly = false, owned = false, pending = true))
        assertEquals("已改成怪獸會員・年繳，下一期開始生效；這一期照舊。",
            MemberPage.changeNotice(MembershipProducts.pocketYearly, setOf(MembershipProducts.pocketMonthly)))
        assertNull(MemberPage.changeNotice(MembershipProducts.aiMonthly, setOf(MembershipProducts.aiMonthly)))
        assertNull(MemberPage.changeNotice(MembershipProducts.aiMonthly, emptySet()))
    }

    @Test
    fun androidNamesGooglePlayWhereTheIPhoneNamesTheAppStore() {
        assertEquals(MemberOpenCopy.renews.replace("App Store", "Google Play"), MemberPage.renews)
        assertFalse("App Store" in MemberPage.renews)
        assertEquals("怪獸會員 NT$150 / 月。${MemberPage.renews}", MemberPage.finePrint("怪獸會員", "NT$150 / 月"))
        assertTrue("Google" in MemberPage.nothingToRestore)
    }

    @Test
    fun theManageLinkIsPlaysDocumentedDeepLink() {
        assertEquals("https://play.google.com/store/account/subscriptions?sku=tw.sonia.etftogo.member.pocket.yearly&package=com.sonia.etftogo",
            MemberPage.manageUrl(MembershipProducts.pocketYearly))
        assertEquals("https://play.google.com/store/account/subscriptions", MemberPage.manageUrl(null))
    }

    @Test
    fun everyMemberFeatureIsInExactlyOneRow() {
        val listed = MemberPage.compareRows.flatMap { it.features }
        assertEquals(MemberFeature.entries.toSet(), listed.toSet())
        assertEquals(listed.size, listed.toSet().size)
        assertEquals(MemberPage.compareRows.filter { it.pocket }, MemberPage.rows(showsAI = false))
    }

    @Test
    fun theWordsAreTheIPhonesOwn() {
        val swift = File("../../App/Membership/MemberPage.swift").readText() + File("../../App/Membership/MemberView.swift").readText()
        listOf(MemberPage.subtitle, MemberPage.perksTitle, MemberPage.dataTitle, MemberPage.accountLine, MemberPage.backupLine,
            "兩種方案比一比", "怪獸會員有什麼", "記帳・配息・圖鑑・對戰", "主動式追蹤・多情境試算・價值分析・成分股反查",
            "AI 問怪獸・白話解讀・語音記帳", "你是會員＋AI・全部外觀主題已解鎖", "這一期照舊", "隨時可取消", MemberPage.privacy)
            .forEach { assertTrue(it in swift, it) }
        MemberPage.perks(5).forEach { assertTrue(it.line in swift || it.id == MemberPage.skinsPerk, it.line) }
        assertTrue(MemberTools.planLine.startsWith("成分重疊・主動式追蹤"))
    }

    @Test
    fun thePaywallTitleIsTheLapsedOneForAFormerMember() {
        assertEquals("會員已到期", MemberPage.paywallTitle(wasMember = true))
        assertEquals("7 天全開結束了", MemberPage.paywallTitle(wasMember = false))
    }

    @Test
    fun noForbiddenWords() {
        val all = File("src/main/kotlin/com/sonia/etftogo/ui/member").listFiles()!!.joinToString { it.readText() }
        assertFalse("皮膚" in all); assertFalse("口袋會員" in all)
    }
}
