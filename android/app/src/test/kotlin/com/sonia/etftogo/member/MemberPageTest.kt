package com.sonia.etftogo.member

import com.sonia.etftogo.ai.AIKind
import com.sonia.etftogo.billing.MembershipProducts
import com.sonia.etftogo.billing.PlanQuote
import com.sonia.etftogo.core.models.MemberFeature
import com.sonia.etftogo.core.models.MemberOpenCopy
import com.sonia.etftogo.ui.ai.AICopy
import com.sonia.etftogo.ui.member.AITools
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
        assertEquals("一年付一次，平均每月 108 元", MemberPage.perMonth(MemberPage.listPrice.getValue(MembershipProducts.pocketYearly)))
        assertEquals("一年付一次，平均每月 249 元", MemberPage.perMonth(MemberPage.listPrice.getValue(MembershipProducts.aiYearly)))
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
        assertEquals("改好了！下一期開始換成怪獸會員・年繳，這一期照舊。",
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
            "7 個 AI 幫手", "問怪獸・組合體檢・配息白話解讀・怪獸戰報・說明書重點・語音記帳・PDF 幫讀", "你是會員＋AI！外觀主題隨你換", "這一期照舊", "隨時可取消", MemberPage.privacy)
            .forEach { assertTrue(it in swift, it) }
        MemberPage.perks(5).forEach { assertTrue(it.line in swift || it.id == MemberPage.skinsPerk, it.line) }
        assertTrue(MemberPage.aiPerksTitle in swift)
        assertTrue("集保 PDF 幫讀" in swift)
        assertTrue(MemberPage.pdfPerkLine in swift)
        // The AI tools' lines and the words under every AI screen, as on iPhone.
        val ai = File("../../App/AI/AIGate.swift").readText() + File("../../App/AI/AIDocTools.swift").readText()
        AITools.all.forEach { assertTrue(it.pitch in ai, it.pitch) }
        assertTrue(AICopy.privacy in ai, AICopy.privacy)
        assertTrue(AICopy.disclaimer in ai, AICopy.disclaimer)
        assertTrue(MemberTools.planLine.startsWith("成分重疊・主動式追蹤"))
    }

    /**
     * 會員＋AI：怪獸會員全部，再加這 7 個 AI 幫手 (iPhone testAIPerksListEveryTool; the owner 2026-12-18: the AI tools were listed too weakly, then
     * 「為什麼一定要說每個月有幾次」): every AI tool once, each with its own line, no counts, and nothing it does not do.
     */
    @Test
    fun theAIPerksListEveryToolOnceInItsOwnWords() {
        val perks = MemberPage.aiPerks()
        assertEquals("會員＋AI：怪獸會員全部，再加這 7 個 AI 幫手", MemberPage.aiPerksTitle)
        assertEquals(AIKind.entries.map { it.raw }.sorted(), perks.map { it.id }.sorted(), "Every AI tool, once")
        assertEquals(listOf("問怪獸", "組合體檢", "語音記帳", "配息公告白話解讀", "說明書重點", "集保 PDF 幫讀", "怪獸戰報"), perks.map { it.title })
        // The card's line is the tool's own pitch (its lock card and the lists say the same).
        val pitches = AITools.all.associate { it.title to it.pitch }
        for (perk in perks) assertEquals(pitches[perk.title] ?: MemberPage.pdfPerkLine, perk.line, perk.title)
        assertEquals("持股、配息有什麼不懂，直接問我", perks.first().line)
        assertEquals("集保對帳單匯不進來時，我幫你讀", perks.single { it.id == AIKind.PDF_HOLDINGS.raw }.line)
        for (perk in perks) {
            assertTrue(perk.line.isNotEmpty(), perk.title)
            assertFalse("推薦" in perk.line || "建議" in perk.line, "No tool picks what to buy: ${perk.line}")
            assertFalse("每月" in perk.line, "No monthly counts: ${perk.line}")
        }
    }

    @Test
    fun thePaywallTitleIsTheLapsedOneForAFormerMember() {
        assertEquals("嗚…會員到期了", MemberPage.paywallTitle(wasMember = true))
        assertEquals("嗚…免費 7 天結束了", MemberPage.paywallTitle(wasMember = false))
    }

    @Test
    fun noForbiddenWords() {
        val all = File("src/main/kotlin/com/sonia/etftogo/ui/member").listFiles()!!.joinToString { it.readText() }
        assertFalse("皮膚" in all); assertFalse("口袋會員" in all)
    }
}
