package com.sonia.etftogo.widget

import com.sonia.etftogo.core.game.WidgetSnapshot
import com.sonia.etftogo.core.models.Portfolio
import com.sonia.etftogo.core.support.CoreJson
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.time.Instant

/**
 * Keeps `widget.json` up to date (iPhone `WidgetSync`): the small, amount-free file the 「連續定投」 widget reads. It is
 * written after every save, on every return to the front and on every 外觀主題 change, and only when what the widget
 * shows would differ (`writtenAt` is ignored in the comparison); each write asks the widget to draw again ([reload]).
 *
 * Plain Kotlin, so the unit tests run on the computer; AppStore wires it to the records and to Glance.
 */
class WidgetSync(
    private val directory: File?,
    private val reload: () -> Unit,
    private val skinID: () -> String,
    /**
     * True while the records cannot be trusted: a records file that could not be read (iPhone `readFailed`). Nothing is
     * written from them then, so the widget keeps its streak. (iPhone's other case, records iOS will not open before the
     * first unlock, does not arise: Android does not start the app before then.)
     */
    var locked: () -> Boolean,
    private val now: () -> Instant = Instant::now,
) {
    var writes = 0
        private set
    /** The last snapshot written (or read once from the file), without its time. */
    private var last: WidgetSnapshot? = null
    private var lastLoaded = false

    fun sync(p: Portfolio) {
        if (locked()) return
        val directory = directory ?: return
        val snapshot = WidgetSnapshot.of(p, skinID(), now())
        if (!lastLoaded) {
            lastLoaded = true
            (StreakWidgetLoad.load(directory, now()) as? StreakWidgetLoad.Found)?.let { last = it.snapshot.unchanged }
        }
        if (last == snapshot.unchanged) return
        if (!write(directory, snapshot)) return
        last = snapshot.unchanged
        writes += 1
        reload()
    }

    /**
     * 「清除這支手機的資料」 (登出 or 刪除帳號, CLEAR-ON-SIGNOUT): the widget gets a newcomer's file at once and is asked to
     * draw again, so the old streak does not stay on the home screen. Written whatever [locked] says: the records were
     * just emptied on purpose.
     */
    fun clear() {
        try {
            val directory = directory ?: return
            val snapshot = WidgetSnapshot.of(Portfolio(), skinID(), now())
            if (!write(directory, snapshot)) return
            last = snapshot.unchanged
            lastLoaded = true
            writes += 1
        } finally {
            reload()
        }
    }

    /**
     * On every return to the front: [sync], and the widget is asked to draw again even when nothing was written (a new
     * month, or a tile drawn from a file that could not be read then, is put right as soon as the app is opened).
     */
    fun returned(p: Portfolio) {
        val before = writes
        sync(p)
        if (writes == before) reload()
    }

    private fun write(directory: File, snapshot: WidgetSnapshot): Boolean = try {
        directory.mkdirs()
        val bytes = CoreJson.json.encodeToString(WidgetSnapshot.serializer(), snapshot).toByteArray()
        val target = File(directory, WidgetFile.name)
        val temp = File(directory, WidgetFile.name + ".tmp")
        temp.writeBytes(bytes)
        Files.move(temp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        true
    } catch (_: Exception) {
        false
    }
}
