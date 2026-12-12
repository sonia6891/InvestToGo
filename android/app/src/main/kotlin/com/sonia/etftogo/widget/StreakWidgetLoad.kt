package com.sonia.etftogo.widget

import com.sonia.etftogo.core.game.WidgetHero
import com.sonia.etftogo.core.game.WidgetSnapshot
import java.io.File
import java.time.Duration
import java.time.Instant

/**
 * Where the 「連續定投」 widget's file lives (iPhone `WidgetFile`): `widget.json` in the app's own files folder. The app
 * ([WidgetSync], the writer) and the widget ([StreakWidget], the reader) both use this name, so they cannot disagree.
 * Android's widget runs in the app's own process, so no shared container is needed.
 */
object WidgetFile {
    const val name = "widget.json"
}

/**
 * What the widget found when it looked for the app's file (iPhone `StreakWidgetLoad`). "No file" and "a file it could
 * not read" are told apart: the first is a newcomer and lasts until the month turns; the second (a damaged file, or one
 * from a newer app) draws a redacted placeholder and asks again in 15 minutes, never 「今天開始」 over a real streak.
 */
sealed interface StreakWidgetLoad {
    /** No folder, or no file in it. */
    data object Missing : StreakWidgetLoad
    /** The file is there but cannot be read, or does not decode. */
    data object Unreadable : StreakWidgetLoad
    data class Found(val snapshot: WidgetSnapshot) : StreakWidgetLoad

    /** When the widget should draw again: the next Taipei month start, or in 15 minutes for an unreadable file. */
    fun reloadDate(after: Instant): Instant =
        if (this is Unreadable) after.plus(retryInterval) else WidgetSnapshot.nextMonthStart(after)

    /** True when the widget should draw its placeholder, redacted, instead of a snapshot. */
    val redacted: Boolean get() = this is Unreadable

    /** The snapshot drawn: the file's, the newcomer's for no file, or a sample (drawn redacted) for an unreadable one. */
    fun snapshot(now: Instant): WidgetSnapshot = when (this) {
        Missing -> WidgetSnapshot.newbie(now)
        Unreadable -> WidgetSnapshot.sample(streak = 12, done = 2, now = now)
        is Found -> snapshot
    }

    companion object {
        /** How soon an unreadable file is tried again. */
        val retryInterval: Duration = Duration.ofMinutes(15)

        fun load(directory: File?, now: Instant): StreakWidgetLoad {
            directory ?: return Missing
            val file = File(directory, WidgetFile.name)
            if (!file.exists()) return Missing
            val bytes = try { file.readBytes() } catch (_: Exception) { return Unreadable }
            return WidgetSnapshot.decode(bytes)?.let(::Found) ?: Unreadable
        }
    }
}

/**
 * What one tile shows, worked out before it is drawn (iPhone `StreakWidgetView`, `StreakSmallView`, `StreakMediumView`):
 * the big number and the words around it, this month's quests for the wide tile, and what TalkBack says. No amount
 * appears anywhere.
 */
data class StreakWidgetContent(
    val hero: WidgetHero,
    /** 「本月任務 2/3」, on the wide tile. */
    val questLine: String,
    /** At most three quests: title and tick. */
    val quests: List<Pair<String, Boolean>>,
    val skinID: String,
    val wide: Boolean,
    val redacted: Boolean,
    /** TalkBack's words for the whole tile. */
    val spoken: String,
) {
    companion object {
        /** What TalkBack says for the redacted placeholder: only the widget's name. */
        const val placeholderLabel = "連續定投"

        fun of(snapshot: WidgetSnapshot, wide: Boolean, redacted: Boolean): StreakWidgetContent = StreakWidgetContent(
            hero = WidgetHero.of(snapshot),
            questLine = snapshot.questLine,
            quests = snapshot.quests.take(3).map { it.title to it.done },
            skinID = snapshot.skinID,
            wide = wide,
            redacted = redacted,
            spoken = if (redacted) placeholderLabel else spoken(snapshot, wide),
        )

        /**
         * 「連續定投 12 個月」 or 「第 1 個月，今天開始」 (the lobby's words); after a break both tiles add 「，最長紀錄 5 個月」,
         * and the wide tile always ends with 「，本月任務 2/3」 (iPhone `StreakWidgetView.spoken`).
         */
        fun spoken(s: WidgetSnapshot, wide: Boolean): String {
            val hero = WidgetHero.of(s)
            var line = if (s.streak > 0) "${hero.top} ${hero.value} ${hero.bottom}"
                else listOfNotNull(hero.bottom, hero.top, hero.record).joinToString("，")
            if (wide) line += "，${s.questLine}"
            return line
        }
    }
}
