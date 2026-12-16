package com.sonia.etftogo.billing

import com.sonia.etftogo.core.models.MemberOpenDays
import com.sonia.etftogo.core.models.MemberOpenRead
import com.sonia.etftogo.core.models.MemberOpenRecord
import kotlinx.coroutines.runBlocking
import java.io.File
import java.nio.file.Files
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MemberOpenStorageTest {
    private val dir: File = Files.createTempDirectory("member-open").toFile()
    private val start = Instant.parse("2026-12-01T06:30:00Z")
    private val here = MemberOpenDeviceCopy.deviceTag("a1b2c3")

    private class MemoryCopy(var bytes: ByteArray? = null) : DeviceCopyStore {
        override suspend fun read() = bytes
        override fun write(bytes: ByteArray) { this.bytes = bytes }
    }

    @Test
    fun theFileKeepsTheRecordAndMirrorsEachSave() {
        val copy = MemoryCopy()
        val file = FileMemberOpenVault(File(dir, "member-open.json")) { copy.write(MemberOpenDeviceCopy.encode(it, here)) }
        val days = MemberOpenDays(file, now = { start })
        assertEquals(start, days.info().start)
        assertIs<MemberOpenRead.Found>(file.read())
        assertEquals(start, MemberOpenDeviceCopy.decode(copy.bytes, here)?.start)
    }

    @Test
    fun aReinstallGetsTheStartBackFromThisPhonesCopy() = runBlocking {
        val copy = MemoryCopy(MemberOpenDeviceCopy.encode(MemberOpenRecord(start = start), here))
        val file = FileMemberOpenVault(File(dir, "member-open.json"))
        MemberOpenRecovery.prepare(file, copy, here)
        val days = MemberOpenDays(file, now = { start.plusSeconds(9 * 86_400) })
        assertEquals(start, days.info().start)
        assertTrue(days.info().ended, "the kept start, 9 days ago: the 7 days are over")
    }

    @Test
    fun anotherPhonesCopyIsIgnored() = runBlocking {
        val copy = MemoryCopy(MemberOpenDeviceCopy.encode(MemberOpenRecord(start = start), MemberOpenDeviceCopy.deviceTag("other")))
        val file = FileMemberOpenVault(File(dir, "member-open.json"))
        MemberOpenRecovery.prepare(file, copy, here)
        assertIs<MemberOpenRead.Missing>(file.read())
        assertNull(MemberOpenDeviceCopy.decode(byteArrayOf(1, 2, 3), here))
    }

    @Test
    fun anExistingFileWinsAndGetsACopyMade() = runBlocking {
        val later = start.plusSeconds(3_600)
        val file = FileMemberOpenVault(File(dir, "member-open.json"))
        file.write(MemberOpenRecord(start = start))
        val copy = MemoryCopy(MemberOpenDeviceCopy.encode(MemberOpenRecord(start = later), MemberOpenDeviceCopy.deviceTag("other")))
        MemberOpenRecovery.prepare(file, copy, here)
        assertEquals(start, (file.read() as MemberOpenRead.Found).record.start)
        assertEquals(start, MemberOpenDeviceCopy.decode(copy.bytes, here)?.start)
    }

    @Test
    fun anUnreadableFileIsNeverReplaced() {
        val f = File(dir, "member-open.json").apply { writeText("{not json") }
        val days = MemberOpenDays(FileMemberOpenVault(f), now = { start })
        assertEquals(com.sonia.etftogo.core.models.MemberOpenInfo.off, days.info())
        assertEquals("{not json", f.readText())
    }

    @Test
    fun theDeviceTagNeverHoldsTheIdItself() {
        val tag = MemberOpenDeviceCopy.deviceTag("a1b2c3")
        assertTrue("a1b2c3" !in tag); assertEquals(64, tag.length)
    }

    @Test
    fun theRecordIsOutsideTheExportedRecordsFolder() {
        // AppStore keeps it at noBackupFilesDir/member-open.json; exports and records live under files/ETFToGo.
        val src = File("src/main/kotlin/com/sonia/etftogo/AppStore.kt").readText()
        assertTrue("File(app.noBackupFilesDir, \"member-open.json\")" in src)
    }
}
