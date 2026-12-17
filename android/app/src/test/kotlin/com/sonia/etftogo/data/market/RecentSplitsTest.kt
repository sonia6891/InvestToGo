package com.sonia.etftogo.data.market

import kotlinx.coroutines.runBlocking
import java.io.File
import java.io.IOException
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class RecentSplitsTest {
    private val root: File = Files.createTempDirectory("splits").toFile()
    private val file = File(root, "ETFToGo/portfolio.json.splits")
    private val listing = Fixtures.bytes("member/official/D_twse_TWTCAU_2015_2026.json")

    @AfterTest fun cleanUp() { root.deleteRecursively() }

    /** At most once a Taipei day, about 400 days back; the list is kept in the file and read back on the next launch. */
    @Test fun downloadsOnceADayAndKeepsTheList() = runBlocking<Unit> {
        val clock = TestClock(taipei(2026, 12, 17))
        val http = FakeHttp { listing }
        val subject = RecentSplits(http, file, { clock.now })
        assertTrue(subject.events.value.isEmpty())
        subject.refresh()
        assertEquals(listOf("https://www.twse.com.tw/rwd/zh/split/TWTCAU?startDate=20251112&endDate=20261217&response=json"), http.urls())
        assertEquals(listOf(4.0), subject.of("0050").map { it.ratio })
        assertEquals(listOf("2026-04-22"), subject.of("00674R").map { it.resumeDate })
        assertEquals(0.2, subject.of("00674R").single().ratio, 1e-9)
        subject.refresh()
        clock.advance(3600)
        subject.refresh()
        assertEquals(1, http.calls.size)
        clock.advanceDays(1.0)
        subject.refresh()
        assertEquals(2, http.calls.size)

        // Next launch, in a UI test: read from the file, nothing downloaded.
        val quiet = FakeHttp { error("no download expected") }
        val again = RecentSplits(quiet, file, { clock.now }, enabled = false)
        assertEquals(subject.events.value, again.events.value)
        again.refresh()
        assertTrue(quiet.calls.isEmpty())
    }

    /** Offline, or when 證交所 fails, the list on file stays, nothing is thrown, and a retry waits a while. */
    @Test fun quietOfflineAndOnFailure() = runBlocking<Unit> {
        val clock = TestClock(taipei(2026, 12, 17))
        RecentSplits(FakeHttp { listing }, file, { clock.now }).refresh()
        clock.advanceDays(1.0)
        var offline = true
        val http = FakeHttp { throw IOException("down") }
        val subject = RecentSplits(http, file, { clock.now }, offline = { offline })
        val kept = subject.events.value
        assertTrue(kept.isNotEmpty())
        subject.refresh()
        assertTrue(http.calls.isEmpty())
        offline = false
        subject.refresh()
        assertEquals(1, http.calls.size)
        assertEquals(kept, subject.events.value)
        clock.advance(10 * 60)
        subject.refresh()
        assertEquals(1, http.calls.size)
        clock.advance(11 * 60)
        http.answer = { listing }
        subject.refresh()
        assertEquals(2, http.calls.size)
        assertEquals(kept, subject.events.value)
    }

    /** A damaged file is ignored. */
    @Test fun aDamagedFileIsIgnored() {
        file.parentFile.mkdirs()
        file.writeText("{\"fetchedDay\":\"2026-12-17\",\"events\":[{\"symbol\":\"0050\",\"resumeDate\":\"2025-06-18\",\"ratio\":0}]}")
        assertTrue(RecentSplits(FakeHttp { listing }, file).events.value.isEmpty())
        file.writeText("not json")
        assertTrue(RecentSplits(FakeHttp { listing }, file).events.value.isEmpty())
    }
}
