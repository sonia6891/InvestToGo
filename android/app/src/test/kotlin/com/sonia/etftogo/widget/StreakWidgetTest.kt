package com.sonia.etftogo.widget

import com.sonia.etftogo.core.game.GameRules
import com.sonia.etftogo.core.game.WidgetSnapshot
import com.sonia.etftogo.core.models.Holding
import com.sonia.etftogo.core.models.Portfolio
import com.sonia.etftogo.core.models.Strategy
import com.sonia.etftogo.core.support.CoreJson
import com.sonia.etftogo.core.support.MemoryKeyValueStore
import com.sonia.etftogo.data.AppData
import java.io.File
import java.nio.file.Files
import java.time.Instant
import java.time.LocalDateTime
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * The 連續定投 widget's file and what a tile shows (iPhone Tests/WidgetSyncTests.swift, StreakWidgetLoadTests.swift and
 * the views' `spoken`): when the app writes and asks the widget to draw again, and what the widget reads back.
 */
class StreakWidgetTest {
    private val dir: File = Files.createTempDirectory("widget").toFile()
    @AfterTest fun cleanUp() { dir.deleteRecursively() }

    private fun taipei(y: Int, m: Int, d: Int, h: Int = 12): Instant = LocalDateTime.of(y, m, d, h, 0).atZone(GameRules.taipei).toInstant()
    private val now = taipei(2026, 11, 21)
    private val holding = Holding(symbol = "0050", name = "測試", shares = 100.0, unitCost = 80.0, broker = "", strategy = Strategy.SAVING)

    private var reloads = 0
    private var skin = "blackgold"
    private var locked = false
    private fun sync(directory: File? = dir) =
        WidgetSync(directory, reload = { reloads += 1 }, skinID = { skin }, locked = { locked }, now = { now })
    private fun onFile(): WidgetSnapshot? = WidgetSnapshot.decode(File(dir, WidgetFile.name).readBytes())

    // MARK: When the app writes (iPhone WidgetSyncTests)

    @Test fun writesTheSnapshotAndAsksTheWidgetToDraw() {
        val s = sync()
        s.sync(Portfolio())
        assertEquals(1, s.writes)
        assertEquals(1, reloads)
        assertEquals(WidgetSnapshot.of(Portfolio(), "blackgold", now), onFile())
    }

    @Test fun writesOnlyWhenWhatTheWidgetShowsChanges() {
        val s = sync()
        s.sync(Portfolio())
        // A new holding changes nothing the widget shows: no write, no draw.
        s.sync(Portfolio(holdings = listOf(holding)))
        assertEquals(1, s.writes)
        assertEquals(1, reloads)
    }

    @Test fun aSecondAppRunReadsTheFileAndDoesNotWriteItAgain() {
        sync().sync(Portfolio())
        val later = sync()
        later.sync(Portfolio())
        assertEquals(0, later.writes)
    }

    @Test fun aSkinChangeWrites() {
        val s = sync()
        s.sync(Portfolio())
        skin = "voxel"
        s.sync(Portfolio())
        assertEquals(2, s.writes)
        assertEquals("voxel", onFile()?.skinID)
    }

    @Test fun lockedRecordsNeverWrite() {
        locked = true
        val s = sync()
        s.sync(Portfolio())
        assertEquals(0, s.writes)
        assertEquals(0, reloads)
        assertFalse(File(dir, WidgetFile.name).exists())
    }

    @Test fun recordsThatFailedToReadNeverWrite() {
        val root = Files.createTempDirectory("records").toFile()
        try {
            File(root, "ETFToGo").mkdirs()
            File(root, "ETFToGo/portfolio.json").writeText("not json")
            val data = AppData(root, MemoryKeyValueStore(), clock = { now })
            assertTrue(data.readFailure)
            val s = WidgetSync(dir, reload = { reloads += 1 }, skinID = { skin }, locked = { data.readFailure }, now = { now })
            s.sync(data.portfolio.value)
            assertEquals(0, s.writes)
        } finally { root.deleteRecursively() }
    }

    @Test fun noFolderDoesNothing() {
        val s = sync(directory = null)
        s.sync(Portfolio())
        assertEquals(0, s.writes)
        assertEquals(0, reloads)
    }

    @Test fun returningToTheFrontAsksTheWidgetToDrawEvenWhenUnchanged() {
        val s = sync()
        s.sync(Portfolio())
        s.returned(Portfolio())
        assertEquals(1, s.writes)
        assertEquals(2, reloads)
        // Locked: nothing written, and still asked to draw again.
        locked = true
        s.returned(Portfolio())
        assertEquals(3, reloads)
    }

    @Test fun clearingThePhoneWritesANewcomersFileWhateverTheLock() {
        val s = sync()
        skin = "voxel"
        locked = true
        s.clear()
        assertEquals(1, s.writes)
        assertEquals(1, reloads)
        val file = onFile()!!
        assertEquals(0, file.streak)
        assertTrue(file.isNewbie)
        assertEquals("voxel", file.skinID)
        // Without a folder it only asks the widget to draw.
        sync(directory = null).clear()
        assertEquals(2, reloads)
    }

    // MARK: What the widget reads (iPhone StreakWidgetLoadTests)

    @Test fun noFileIsANewcomerUntilTheMonthTurns() {
        val load = StreakWidgetLoad.load(dir, now)
        assertEquals(StreakWidgetLoad.Missing, load)
        assertFalse(load.redacted)
        assertEquals(WidgetSnapshot.newbie(now), load.snapshot(now))
        assertEquals(taipei(2026, 12, 1, 0), load.reloadDate(now))
        assertEquals(StreakWidgetLoad.Missing, StreakWidgetLoad.load(null, now))
    }

    @Test fun aDamagedFileIsRedactedAndTriedAgainIn15Minutes() {
        File(dir, WidgetFile.name).writeText("{oops")
        val load = StreakWidgetLoad.load(dir, now)
        assertEquals(StreakWidgetLoad.Unreadable, load)
        assertTrue(load.redacted)
        assertEquals(now.plusSeconds(15 * 60), load.reloadDate(now))
    }

    @Test fun aFileFromANewerAppIsUnreadable() {
        val newer = WidgetSnapshot.of(Portfolio(), "blackgold", now).copy(version = WidgetSnapshot.version + 1)
        File(dir, WidgetFile.name).writeText(CoreJson.json.encodeToString(WidgetSnapshot.serializer(), newer))
        assertEquals(StreakWidgetLoad.Unreadable, StreakWidgetLoad.load(dir, now))
    }

    @Test fun theWriterAndTheReaderShareTheFile() {
        sync().sync(Portfolio())
        val load = StreakWidgetLoad.load(dir, now)
        assertIs<StreakWidgetLoad.Found>(load)
        assertEquals(WidgetSnapshot.of(Portfolio(), "blackgold", now), load.snapshot(now))
        assertEquals(taipei(2026, 12, 1, 0), load.reloadDate(now))
    }

    // MARK: What a tile shows and says (iPhone StreakWidgetViews)

    @Test fun aRunningStreakShowsTheMonthsAndOnTheWideTileTheQuests() {
        val s = WidgetSnapshot.sample(streak = 12, done = 2, now = now)
        val small = StreakWidgetContent.of(s, wide = false, redacted = false)
        assertEquals("連續定投", small.hero.top)
        assertEquals(12, small.hero.value)
        assertEquals("個月", small.hero.bottom)
        assertEquals("連續定投 12 個月", small.spoken)
        val wide = StreakWidgetContent.of(s, wide = true, redacted = false)
        assertEquals("本月任務 2/3", wide.questLine)
        assertEquals(listOf(true, true, false), wide.quests.map { it.second })
        assertEquals("本月定投一次", wide.quests.first().first)
        assertEquals("連續定投 12 個月，本月任務 2/3", wide.spoken)
    }

    @Test fun aBrokenRunSaysTodayStartsAndTheBestRunOnBothTiles() {
        val s = WidgetSnapshot.sample(streak = 0, longest = 5, done = 0, now = now)
        assertEquals("第 1 個月，今天開始，最長紀錄 5 個月", StreakWidgetContent.of(s, wide = false, redacted = false).spoken)
        assertEquals("第 1 個月，今天開始，最長紀錄 5 個月，本月任務 0/3", StreakWidgetContent.of(s, wide = true, redacted = false).spoken)
        // A newcomer has no best run to show.
        assertEquals("第 1 個月，今天開始", StreakWidgetContent.of(WidgetSnapshot.newbie(now), wide = false, redacted = false).spoken)
    }

    @Test fun theRedactedPlaceholderSaysOnlyTheWidgetsName() {
        val s = StreakWidgetLoad.Unreadable.snapshot(now)
        val tile = StreakWidgetContent.of(s, wide = true, redacted = true)
        assertTrue(tile.redacted)
        assertEquals("連續定投", tile.spoken)
    }

    @Test fun aNewMonthResetsTheQuestsWithoutTheApp() {
        val s = WidgetSnapshot.sample(streak = 12, done = 3, now = now)
        val december = taipei(2026, 12, 1, 0)
        val shown = StreakWidgetContent.of(s.display(december), wide = true, redacted = false)
        assertEquals("本月任務 0/3", shown.questLine)
    }
}
