package com.sonia.etftogo.update

import com.sonia.etftogo.account.CloudConfig
import com.sonia.etftogo.account.FakeTransport
import com.sonia.etftogo.core.support.MemoryKeyValueStore
import kotlinx.coroutines.test.runTest
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 新版本提醒: version order, what to show, 「稍後」, the 6-hour wait and the server's answer. */
class AppVersionRulesTest {
    private fun answer(latest: String = "0", minimum: String = "0", note: String? = null) = AppVersionAnswer(latest, minimum, note)

    @Test
    fun versionsCompareByNumberWithMissingPartsAsZero() {
        assertTrue(AppVersionRules.compare("2.0", "2.0.1")!! < 0)
        assertEquals(0, AppVersionRules.compare("2.0", "2.0.0"))
        assertEquals(0, AppVersionRules.compare("2", "2.0.0.0"))
        assertTrue(AppVersionRules.compare("10.0", "9.9")!! > 0)
        assertTrue(AppVersionRules.compare("2.0.10", "2.0.9")!! > 0)
        assertTrue(AppVersionRules.compare("1.0", "0")!! > 0)
        assertEquals(0, AppVersionRules.compare(" 2.0 ", "2.0"))
    }

    @Test
    fun anythingButDottedNumbersIsUnknown() {
        for (bad in listOf("", "v2", "2.0-beta", "2..0", "2.", ".2", "2.0 (3)", "２.0", "12345678901")) {
            assertNull(AppVersionRules.parse(bad), bad)
            assertNull(AppVersionRules.compare(bad, "1.0"), bad)
            assertNull(AppVersionRules.compare("1.0", bad), bad)
        }
    }

    @Test
    fun belowMinimumIsRequiredAndWinsOverEverything() {
        assertEquals(UpdatePrompt.Required(null), AppVersionRules.decide("2.0", answer(latest = "2.1", minimum = "2.0.1"), dismissed = "2.1"))
        assertEquals(UpdatePrompt.Required("舊版無法同步雲端，請更新。"),
            AppVersionRules.decide("1.0", answer(latest = "2.0", minimum = "2.0", note = " 舊版無法同步雲端，請更新。 "), dismissed = null))
    }

    @Test
    fun belowLatestIsOptionalUntilThatVersionIsClosed() {
        assertEquals(UpdatePrompt.Optional("2.0.1", null), AppVersionRules.decide("2.0", answer(latest = "2.0.1"), dismissed = null))
        assertEquals(UpdatePrompt.None, AppVersionRules.decide("2.0", answer(latest = "2.0.1"), dismissed = "2.0.1"))
        // A newer `latest` than the one closed asks again.
        assertEquals(UpdatePrompt.Optional("2.0.2", null), AppVersionRules.decide("2.0", answer(latest = "2.0.2"), dismissed = "2.0.1"))
        // A blank note means the app's own words.
        assertEquals(UpdatePrompt.Optional("2.1", null), AppVersionRules.decide("2.0", answer(latest = "2.1", note = "  "), dismissed = null))
    }

    @Test
    fun upToDateOrUnknownShowsNothing() {
        assertEquals(UpdatePrompt.None, AppVersionRules.decide("2.0.1", answer(latest = "2.0.1"), null))
        assertEquals(UpdatePrompt.None, AppVersionRules.decide("2.1", answer(latest = "2.0.1", minimum = "2.0"), null))
        // Both rows start at '0' on the server: nothing is ever asked until a version is set.
        assertEquals(UpdatePrompt.None, AppVersionRules.decide("1.0", answer(), null))
        assertEquals(UpdatePrompt.None, AppVersionRules.decide("2.0", null, null))
        assertEquals(UpdatePrompt.None, AppVersionRules.decide("2.0-debug", answer(latest = "3.0", minimum = "3.0"), null))
        assertEquals(UpdatePrompt.None, AppVersionRules.decide("2.0", answer(latest = "3.0", minimum = "beta"), null))
        assertEquals(UpdatePrompt.None, AppVersionRules.decide("2.0", answer(latest = "next", minimum = "3.0"), null))
    }

    @Test
    fun theServerIsAskedAtMostEverySixHoursUnlessTheAppIsCovered() {
        val six = AppVersionRules.checkEveryMs
        assertEquals(6 * 3_600_000L, six)
        assertTrue(AppVersionRules.shouldAsk(now = 1_000, lastAsked = null, covered = false))
        assertEquals(false, AppVersionRules.shouldAsk(now = 1_000 + six - 1, lastAsked = 1_000, covered = false))
        assertTrue(AppVersionRules.shouldAsk(now = 1_000 + six, lastAsked = 1_000, covered = false))
        assertTrue(AppVersionRules.shouldAsk(now = 500, lastAsked = 1_000, covered = false))
        assertTrue(AppVersionRules.shouldAsk(now = 1_001, lastAsked = 1_000, covered = true))
    }

    @Test
    fun onlyAKeptMinimumCountsWithoutAFreshAnswer() {
        assertEquals(UpdatePrompt.Required(null), AppVersionRules.fromCache(UpdatePrompt.Required(null)))
        assertEquals(UpdatePrompt.None, AppVersionRules.fromCache(UpdatePrompt.Optional("2.1", null)))
    }

    @Test
    fun theLaunchStageDecidesWhatMayShow() {
        val required = UpdatePrompt.Required(null)
        val optional = UpdatePrompt.Optional("2.1", null)
        assertEquals(UpdatePrompt.None, AppVersionRules.visible(required, openingOver = false, inApp = false))
        // The sign-in screen (opening over, not in the app yet) is covered too.
        assertEquals(required, AppVersionRules.visible(required, openingOver = true, inApp = false))
        assertEquals(UpdatePrompt.None, AppVersionRules.visible(optional, openingOver = true, inApp = false))
        assertEquals(optional, AppVersionRules.visible(optional, openingOver = true, inApp = true))
    }

    @Test
    fun theStoreLinkIsTheStoreAppsListing() {
        val links = listOf("market://details?id=com.sonia.etftogo", "https://play.google.com/store/apps/details?id=com.sonia.etftogo")
        assertEquals(links, AppVersionRules.storeLinks("com.sonia.etftogo"))
        assertEquals(links, AppVersionRules.storeLinks("com.sonia.etftogo.debug"))
    }

    @Test
    fun theServersBodyIsTheObjectOrNull() {
        assertEquals(AppVersionAnswer("2.0.1", "0", null),
            AppVersionRules.answer("""{"latest":"2.0.1","minimum":"0","note":null}""".toByteArray()))
        assertEquals(AppVersionAnswer("2.1", "2.0", "請更新"),
            AppVersionRules.answer("""{"latest":"2.1","minimum":"2.0","note":"請更新","extra":1}""".toByteArray()))
        assertNull(AppVersionRules.answer("null".toByteArray()))
        for (bad in listOf("", "<html>", "[]", "\"2.0\"", """{"latest":"2.0"}""", """{"latest":2,"minimum":"0"}""")) {
            assertFailsWith<IOException>(bad) { AppVersionRules.answer(bad.toByteArray()) }
        }
    }

    @Test
    fun theTextsAreTheOnesAgreedForBothPhones() {
        assertEquals("請更新存股獸", AppVersionRules.requiredTitle)
        assertEquals("這個版本已經停止支援，請到 Google Play 更新到最新版本，你的資料都會保留。", AppVersionRules.requiredDefault)
        assertEquals("有新版本", AppVersionRules.optionalTitle)
        assertEquals("新版本 2.0.1 已經上架，更新後可以使用最新功能與修正。", AppVersionRules.optionalDefault("2.0.1"))
        assertEquals("前往更新", AppVersionRules.update)
        assertEquals("稍後", AppVersionRules.later)
    }
}

/** The check as the app runs it: the request, what is kept, and what happens without an answer. */
class AppVersionCheckTest {
    private val settings = MemoryKeyValueStore()
    private var clock = 1_000_000L
    private val hours6 = AppVersionRules.checkEveryMs

    /** A server that answers from [reply] (an [AppVersionAnswer], null, or an exception to throw) and counts the asks. */
    private class Server(var reply: Any?) : AppVersionApi {
        var asks = 0
        override suspend fun fetch(platform: String): AppVersionAnswer? {
            asks += 1
            assertEquals("android", platform)
            (reply as? Exception)?.let { throw it }
            return reply as AppVersionAnswer?
        }
    }

    private fun check(server: AppVersionApi, running: String = "2.0", enabled: Boolean = true) =
        AppVersionCheck(settings, server, running, enabled) { clock }

    @Test
    fun theRequestIsTheAnonRpcForAndroid() = runTest {
        val http = FakeTransport { FakeTransport.json(200, """{"latest":"2.0.1","minimum":"0","note":null}""") }
        assertEquals(AppVersionAnswer("2.0.1", "0", null), SupabaseAppVersionApi(http).fetch("android"))
        val sent = http.sent.single()
        assertEquals("POST", sent.method)
        assertEquals("https://bpovoxjdqdwhhlfwgpep.supabase.co/rest/v1/rpc/etftogo_app_version", sent.url)
        assertEquals("""{"p_platform":"android"}""", sent.body)
        assertEquals(CloudConfig.anonKey, sent.headers["apikey"])
        assertEquals("Bearer ${CloudConfig.anonKey}", sent.headers["Authorization"])
        assertEquals("application/json", sent.headers["Content-Type"])
        // Not applied on the server yet: PostgREST's 404 is an error, not an answer.
        val missing = FakeTransport { FakeTransport.json(404, """{"code":"PGRST202"}""") }
        assertEquals(404, assertFailsWith<ServerRefused> { SupabaseAppVersionApi(missing).fetch("android") }.status)
    }

    @Test
    fun aNewerVersionAsksOnceAndLaterRemembersIt() = runTest {
        val server = Server(AppVersionAnswer("2.0.1", "0", null))
        val first = check(server)
        first.load()
        assertEquals(UpdatePrompt.None, first.prompt.value)
        first.check()
        assertEquals(UpdatePrompt.Optional("2.0.1", null), first.prompt.value)
        first.later()
        assertEquals(UpdatePrompt.None, first.prompt.value)
        assertEquals("2.0.1", settings.getString(AppVersionCheck.dismissedKey))

        // Six hours later, the same `latest`: nothing. A newer one: asked again.
        clock += hours6
        val next = check(server)
        next.check()
        assertEquals(UpdatePrompt.None, next.prompt.value)
        clock += hours6
        server.reply = AppVersionAnswer("2.0.2", "0", null)
        next.check()
        assertEquals(UpdatePrompt.Optional("2.0.2", null), next.prompt.value)
        assertEquals(2 + 1, server.asks)
    }

    @Test
    fun withinSixHoursTheServerIsNotAskedAndTheNoteDoesNotComeBack() = runTest {
        val server = Server(AppVersionAnswer("2.1", "0", null))
        val app = check(server)
        app.check()
        assertEquals(UpdatePrompt.Optional("2.1", null), app.prompt.value)
        // Returning to the front while the note is open keeps it open.
        clock += 60_000
        app.check()
        assertEquals(UpdatePrompt.Optional("2.1", null), app.prompt.value)
        // 前往更新 closes it; a return within 6 hours does not bring it back, and nothing is remembered.
        app.wentToStore()
        clock += 60_000
        app.check()
        assertEquals(UpdatePrompt.None, app.prompt.value)
        assertEquals(1, server.asks)
        assertNull(settings.getString(AppVersionCheck.dismissedKey))
        // After 6 hours, still not updated: asked again.
        clock += hours6
        app.check()
        assertEquals(UpdatePrompt.Optional("2.1", null), app.prompt.value)
        assertEquals(2, server.asks)
    }

    @Test
    fun noNetworkShowsNothingAndAsksAgainAtTheNextReturn() = runTest {
        val server = Server(IOException("offline"))
        val app = check(server)
        app.check()
        assertEquals(UpdatePrompt.None, app.prompt.value)
        assertNull(settings.getString(AppVersionCheck.askedKey))
        server.reply = AppVersionAnswer("2.1", "0", null)
        app.check()
        assertEquals(UpdatePrompt.Optional("2.1", null), app.prompt.value)
        assertEquals(2, server.asks)
    }

    @Test
    fun aServerWithoutTheFunctionIsAskedAgainOnlyAfterSixHours() = runTest {
        val server = Server(ServerRefused(404))
        val app = check(server)
        app.check()
        app.check()
        assertEquals(UpdatePrompt.None, app.prompt.value)
        assertEquals(1, server.asks)
        clock += hours6
        app.check()
        assertEquals(2, server.asks)
    }

    @Test
    fun aKeptMinimumCoversTheAppOfflineAndAtLaunch() = runTest {
        val server = Server(AppVersionAnswer("2.1", "2.1", "舊版無法同步雲端，請更新。"))
        check(server).check()
        // The next launch, offline: covered before any answer, and still after the failed ask.
        server.reply = IOException("offline")
        val launch = check(server)
        launch.load()
        assertEquals(UpdatePrompt.Required("舊版無法同步雲端，請更新。"), launch.prompt.value)
        launch.check()
        assertEquals(UpdatePrompt.Required("舊版無法同步雲端，請更新。"), launch.prompt.value)
        // Covered: asked on every return (no 6-hour wait), so a lowered minimum frees the app at once.
        server.reply = AppVersionAnswer("2.1", "0", null)
        clock += 1_000
        launch.check()
        assertEquals(UpdatePrompt.Optional("2.1", null), launch.prompt.value)
        // 「請更新」 cannot be closed with 稍後.
        val covered = check(Server(AppVersionAnswer("2.1", "2.1", null)))
        clock += hours6
        covered.check()
        covered.later()
        covered.wentToStore()
        assertEquals(UpdatePrompt.Required(null), covered.prompt.value)
    }

    @Test
    fun theUpdatedAppIsNoLongerCovered() = runTest {
        check(Server(AppVersionAnswer("2.1", "2.1", null))).check()
        val updated = check(Server(IOException("offline")), running = "2.1")
        updated.load()
        assertEquals(UpdatePrompt.None, updated.prompt.value)
    }

    @Test
    fun aNullAnswerForgetsTheKeptOne() = runTest {
        check(Server(AppVersionAnswer("2.1", "2.1", null))).check()
        clock += 1_000
        val app = check(Server(null))
        app.load()
        assertEquals(UpdatePrompt.Required(null), app.prompt.value)
        app.check()
        assertEquals(UpdatePrompt.None, app.prompt.value)
        assertNull(settings.getString(AppVersionCheck.answerKey))
        app.load()
        assertEquals(UpdatePrompt.None, app.prompt.value)
    }

    @Test
    fun neverInUiTests() = runTest {
        check(Server(AppVersionAnswer("2.1", "2.1", null))).check()
        val server = Server(AppVersionAnswer("3.0", "3.0", null))
        val testing = check(server, enabled = false)
        clock += hours6
        testing.load()
        testing.check()
        assertEquals(UpdatePrompt.None, testing.prompt.value)
        assertEquals(0, server.asks)
    }
}
