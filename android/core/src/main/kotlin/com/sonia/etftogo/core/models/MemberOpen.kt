package com.sonia.etftogo.core.models

import com.sonia.etftogo.core.support.SwiftDate
import kotlinx.serialization.Required
import kotlinx.serialization.Serializable
import java.time.Instant
import java.time.ZoneId
import kotlin.math.ceil

// Port of PocketCore Models/MemberOpen.swift. 前 7 天全開，到期鎖住 (docs/superpowers/specs/2026-12-08-three-days-then-
// paywall-design.md; the owner, 2026-12-17: 7 days again instead of its 3, the rest as it is): every feature, every
// 怪獸會員 tool and every 外觀主題 is open for 7 × 24 h from the first open of the app on this phone; after them a
// non-member sees the plans and nothing else. The days are the app's own: no card, no store offer, nothing renews and
// nothing counts down by the second. This file holds the days and the notes; the app's membership store opens its one
// gate and locks the app with them, and the lobby shows them.

/** Seconds from [from] to [to], as Swift's `to.timeIntervalSince(from)`. */
private fun secondsBetween(from: Instant, to: Instant): Double =
    (to.epochSecond - from.epochSecond).toDouble() + (to.nano - from.nano) / 1e9

/** Swift's `addingTimeInterval`. */
private fun Instant.adding(seconds: Double): Instant = plusNanos(Math.round(seconds * 1e9))

/**
 * What is kept about the 7 days, in one item on this device only (never restored to another device, never in an
 * export): a reinstall reads the same start, so it never starts a new 7 days, and each note stays shown once. The
 * optional fields came later: a record kept without them decodes as before. JSON keys and dates as iPhone's.
 */
@Serializable
data class MemberOpenRecord(
    /** The first open of the app on this phone: day 1. */
    val start: SwiftDate,
    /** When each note was shown, by [MemberOpenNote.rawValue]. */
    @Required val seen: Map<String, SwiftDate> = emptyMap(),
    /** The member tools opened during the 7 days, by [MemberFeature.rawValue] ([MemberOpenDays.noteUse]). */
    @Required val used: Map<String, Int> = emptyMap(),
    /**
     * The latest moment the phone's clock has shown (written at most once an hour, and when the 7 days end): the days
     * are judged at `max(now, latest)`, so a clock put back never opens them again.
     */
    val latest: SwiftDate? = null,
    /** This person has been a member on this phone ([MemberOpenDays.quietForMember]). */
    val wasMember: Boolean? = null,
    /**
     * When the 外觀主題 worn at the end went back to 黑金 ([MemberOpenDays.takeSkinBackAtEnd]): that take-off, and only
     * that one, gets the 7 days' own notice.
     */
    val skinBack: SwiftDate? = null,
)

sealed interface MemberOpenRead {
    data class Found(val record: MemberOpenRecord) : MemberOpenRead
    data object Missing : MemberOpenRead
    /** The store cannot be read yet (a launch in the background before the phone's first unlock). */
    data object Unreadable : MemberOpenRead
}

/** Where the record is kept: the device's protected store in the app, memory in tests. */
interface MemberOpenVault {
    fun read(): MemberOpenRead
    /** Throws when the record cannot be kept. */
    fun save(record: MemberOpenRecord)
}

/** Tests: [record] survives as long as the object, which is how a test stands in for a reinstall. */
class MemoryMemberOpenVault(var record: MemberOpenRecord? = null) : MemberOpenVault {
    /** Reads as [MemberOpenRead.Unreadable] while true (a phone not yet unlocked since it started). */
    var unreadable = false
    override fun read(): MemberOpenRead {
        if (unreadable) return MemberOpenRead.Unreadable
        return record?.let { MemberOpenRead.Found(it) } ?: MemberOpenRead.Missing
    }
    override fun save(record: MemberOpenRecord) { this.record = record }
}

/** The two notes, each shown once. After the 7 days there is no note: the app is behind the paywall. */
enum class MemberOpenNote(val rawValue: String) {
    /**
     * The 7 days have started: when they end, that no card is bound and nothing is charged, that a plan is needed
     * afterwards, and that every record stays.
     */
    DAY1("day1"),
    /**
     * The last day ([MemberOpenInfo.days]): from its end on, a plan is needed to go on. Its raw value is the old day-5
     * note's, so a phone that has already seen that note is not shown this one again.
     */
    LAST_DAY("day5");

    val id: String get() = rawValue
}

/** Where the 7 days stand at a moment. */
data class MemberOpenInfo(
    val start: Instant?,
    val active: Boolean,
    val ended: Boolean,
    /** Day 1 to [days] while active, else 0. */
    val day: Int,
    /** [days] on day 1 down to 1 on the last day (never 0 while active), else 0. */
    val daysLeft: Int,
    /**
     * The phone's clock is more than a day behind the kept start: nothing is open and nothing is said until it is
     * right again (the start itself is never moved).
     */
    val clockBehind: Boolean = false,
) {
    val end: Instant? get() = start?.adding(length)

    companion object {
        const val days = 7
        const val dayLength = 86_400.0
        const val length = days * dayLength
        /** How far the phone's clock may be behind the kept start and still count as day 1. */
        const val clockSlack = dayLength

        val off = MemberOpenInfo(null, active = false, ended = false, day = 0, daysLeft = 0)

        fun of(start: Instant?, now: Instant): MemberOpenInfo {
            if (start == null) return off
            var elapsed = secondsBetween(start, now)
            if (elapsed < -clockSlack) return MemberOpenInfo(start, active = false, ended = false, day = 0, daysLeft = 0, clockBehind = true)
            elapsed = maxOf(0.0, elapsed)
            if (!(elapsed < length)) return MemberOpenInfo(start, active = false, ended = true, day = 0, daysLeft = 0)
            return MemberOpenInfo(start, active = true, ended = false, day = (elapsed / dayLength).toInt() + 1,
                daysLeft = maxOf(1, ceil((length - elapsed) / dayLength).toInt()))
        }
    }
}

/**
 * The 7 days on this phone: read (or started) from the vault, by an injected clock.
 *
 * [starts]: a first read with nothing kept starts the 7 days (a real launch). False keeps them off: UI tests without
 * `--member-open`, and unit tests.
 * [catchUp]: a note missed on its own day still shows later (day 1's note until the day before the last). UI tests,
 * which set the day themselves, see a note only on its own day.
 */
class MemberOpenDays(
    private val vault: MemberOpenVault,
    private val now: () -> Instant = Instant::now,
    val starts: Boolean = true,
    val catchUp: Boolean = true,
) {
    /** The record once read or started. */
    private var memo: MemberOpenRecord? = null
    /**
     * The start could not be kept (the vault refused it): the 7 days are off for this launch, and the next launch,
     * which cannot keep it either, does not start them again. Off is not the paywall: the member tools stay closed and
     * the rest of the app works (the paywall needs a start).
     */
    private var closed = false

    /**
     * The kept record, started at the first read when none is kept. null while the vault cannot be read, and when
     * nothing is kept and [starts] is false.
     */
    fun record(): MemberOpenRecord? {
        memo?.let { return it }
        if (closed) return null
        return when (val read = vault.read()) {
            is MemberOpenRead.Found -> { memo = read.record; read.record }
            MemberOpenRead.Unreadable -> null
            MemberOpenRead.Missing -> {
                if (!starts) return null
                val at = now()
                val record = MemberOpenRecord(start = at, latest = at)
                try {
                    vault.save(record)
                } catch (_: Exception) {
                    // Not kept, it would start again at every cold launch: off instead.
                    closed = true
                    return null
                }
                memo = record
                record
            }
        }
    }

    /** Where the 7 days stand, judged at [date]. Moves `latest` on as the clock does. */
    fun info(): MemberOpenInfo {
        val record = record() ?: return MemberOpenInfo.off
        val at = judged(record)
        advanceLatest(record, at)
        return MemberOpenInfo.of(record.start, at)
    }

    /** The moment the 7 days are judged at: the clock, never earlier than the latest moment it has already shown. */
    val date: Instant get() = judged(record())

    /** This person has been a member on this phone. */
    val wasMember: Boolean get() = record()?.wasMember == true

    private fun judged(record: MemberOpenRecord?): Instant {
        val clock = now()
        val latest = record?.latest ?: return clock
        return maxOf(clock, latest)
    }

    /** Keeps the latest moment seen: once the clock has moved on an hour, and the first time it is past the end. */
    private fun advanceLatest(record: MemberOpenRecord, at: Instant) {
        val kept = record.latest ?: record.start
        val end = record.start.adding(MemberOpenInfo.length)
        if (!(at > kept && (secondsBetween(kept, at) >= latestStep || (at >= end && kept < end)))) return
        update { it.copy(latest = at) }
    }

    /**
     * The note to show now, if any, only while the 7 days run. [member]: this account holds a plan (never a note for a
     * member). The last day's note is due on the last day; day 1's before it (with [catchUp], a day 1's note missed on
     * day 1 still shows on a later day before the last, and never once the last day's has).
     */
    fun due(member: Boolean): MemberOpenNote? {
        if (member) return null
        val record = record() ?: return null
        val info = MemberOpenInfo.of(record.start, judged(record))
        if (!info.active) return null
        fun seen(note: MemberOpenNote) = record.seen[note.rawValue] != null
        val last = MemberOpenInfo.days
        if (!seen(MemberOpenNote.LAST_DAY) && (if (catchUp) info.day >= last else info.day == last)) return MemberOpenNote.LAST_DAY
        if (!seen(MemberOpenNote.DAY1) && !seen(MemberOpenNote.LAST_DAY) && (if (catchUp) info.day < last else info.day == 1)) return MemberOpenNote.DAY1
        return null
    }

    /** The note is on screen: it is never shown again. */
    fun markSeen(note: MemberOpenNote) {
        val record = record() ?: return
        if (record.seen[note.rawValue] != null) return
        val at = judged(record)
        update { it.copy(seen = it.seen + (note.rawValue to at)) }
    }

    /**
     * A member (subscribed during the 7 days or before): kept, so a 外觀主題 taken off when a subscription lapses later
     * gets the lapse's notice, not the 7 days' ([takeSkinBackAtEnd]).
     */
    fun quietForMember() {
        val record = record() ?: return
        if (record.wasMember == true) return
        update { it.copy(wasMember = true) }
    }

    /**
     * A member tool opened during the 7 days, kept on the device. Nothing outside them, and nothing written again once
     * that tool is kept (only which were used is kept).
     */
    fun noteUse(feature: MemberFeature) {
        if ((record()?.used?.get(feature.rawValue) ?: 0) != 0) return
        if (!info().active) return
        update { it.copy(used = it.used + (feature.rawValue to 1)) }
    }

    /** The member tools opened during the 7 days, in [MemberFeature] order. */
    fun usedFeatures(): List<MemberFeature> {
        val used = record()?.used ?: emptyMap()
        return MemberFeature.entries.filter { (used[it.rawValue] ?: 0) > 0 }
    }

    private fun update(change: (MemberOpenRecord) -> MemberOpenRecord) {
        val record = change(record() ?: return)
        memo = record
        try { vault.save(record) } catch (_: Exception) { }
    }

    /**
     * The worn 外觀主題 is being taken off for want of a membership, after the 7 days ended, for someone who has never
     * been a member: true the first time only, so this take-off, the one the end caused, gets the 7 days' own notice
     * and any later one the usual wording.
     */
    fun takeSkinBackAtEnd(): Boolean {
        val record = record() ?: return false
        if (record.wasMember == true || record.skinBack != null || !info().ended) return false
        val at = judged(record)
        update { it.copy(skinBack = at) }
        return true
    }

    companion object {
        /** How far the clock moves on before `latest` is written again. */
        const val latestStep = 3_600.0

        /**
         * `--ui-testing --member-open <day>` (1–10): which day of the 7 days a UI test or screenshot is on (8 and later:
         * they have ended, so the paywall). Without it, UI tests have the 7 days off.
         */
        fun uiTestDay(arguments: List<String>): Int? {
            if ("--ui-testing" !in arguments) return null
            val i = arguments.indexOf("--member-open")
            if (i < 0 || i + 1 >= arguments.size) return null
            val day = arguments[i + 1].let { if (Regex("^[+-]?[0-9]+$").matches(it)) it.toIntOrNull() else null } ?: return null
            return if (day in 1..10) day else null
        }

        /** The start that makes [now] an hour into [day]. */
        fun uiTestStart(day: Int, now: Instant): Instant = now.adding(-(day - 1).toDouble() * MemberOpenInfo.dayLength - 3_600)
    }
}

/** What the 7 days say, in Traditional Chinese (台灣用語). */
object MemberOpenCopy {
    private const val weekdays = "日一二三四五六"

    /**
     * When the 7 days end, with its time (they are 7 × 24 h: a date alone reads as the whole day): 「11/25（三）14:30」,
     * a Gregorian date in ASCII digits and the weekday in Chinese.
     */
    fun endText(end: Instant, zone: ZoneId = ZoneId.systemDefault()): String {
        val c = end.atZone(zone)
        val weekday = weekdays[c.dayOfWeek.value % 7]
        return "${c.monthValue}/${c.dayOfMonth}（$weekday）" + "%02d:%02d".format(java.util.Locale.ROOT, c.hour, c.minute)
    }

    /** The lobby's line on every day of the 7: 「我還能免費全開陪你 6 天・11/29（日）14:30 結束・點我看方案」. null outside them. */
    fun banner(info: MemberOpenInfo, zone: ZoneId = ZoneId.systemDefault()): String? {
        if (!info.active) return null
        val end = info.end ?: return null
        return "我還能免費全開陪你 ${info.daysLeft} 天・${endText(end, zone)} 結束・點我看方案"
    }

    // Day 1's note.
    val day1Title = "前 ${MemberOpenInfo.days} 天，我全部打開給你用！"
    fun day1Ends(end: String): String = "可以用到 $end"
    const val noPayment = "不用綁卡，時間到也不會自動扣錢喔。"
    val day1Lead = "這 ${MemberOpenInfo.days} 天，所有工具和外觀主題隨你玩，AI 工具也能免費試 10 次。"
    /** Where the store has no 會員＋AI plan, nothing is said about one. */
    val day1LeadNoAI = "這 ${MemberOpenInfo.days} 天，所有工具和外觀主題隨你玩。"
    fun day1Lead(ai: Boolean): String = if (ai) day1Lead else day1LeadNoAI
    val day1After = "${MemberOpenInfo.days} 天後，會員工具和外觀主題要訂閱才能用；記帳、持股、配息和提醒可以一直免費用。你記的東西一筆都不會少。"
    // The last day's note.
    const val lastDayTitle = "今天是免費全開的最後一天喔！"
    fun lastDayEnds(end: String): String = "$end 之後，會員工具和外觀主題要訂閱才能用，記帳可以繼續免費用。"
    const val lastDayKept = "沒綁卡就不會扣錢。你記的東西都還在，基本版可以一直用。"
    // The paywall's card.
    val paywallTitle = "嗚…免費 ${MemberOpenInfo.days} 天結束了"
    /** The title for someone who was a member on this phone and whose subscription lapsed ([MemberOpenDays.wasMember]). */
    const val paywallLapsedTitle = "嗚…會員到期了"
    /** 會員＋AI is named only while it is on the page. */
    fun paywallLead(ai: Boolean): String = "訂閱${if (ai) "怪獸會員或會員＋AI" else "怪獸會員"}，全部工具和外觀主題就回來！不訂也沒關係，基本版可以繼續記帳、看持股、記配息。"
    /** iPhone names the App Store here; the Android screens carry their own store wording. */
    const val renews = "訂閱會自動續訂，不想用了隨時到 App Store 的訂閱設定取消。價格以 App Store 顯示的為準。"
    /** Under the paywall's card (使用者 2026-12-19: 7 天到了不鎖整個 App，留基本版). */
    const val basic = "先用基本版"
    const val basicNote = "基本版免費：記帳、看持股、記配息、提醒都能繼續用。"
    const val look = "看看怪獸會員"
    const val plans = "看看方案"
    const val start = "好，開始！"
    const val gotIt = "知道了"
    const val close = "關閉"
    /** The notice when a 外觀主題 worn during the 7 days goes back to 黑金 at their end. */
    val skinNotice = "免費 ${MemberOpenInfo.days} 天結束了，我先把外觀換回黑金囉"

    val everything: List<String> get() = listOf(
        day1Title, day1Ends("11/25（三）14:30"), noPayment, day1Lead, day1LeadNoAI, day1After, lastDayTitle, lastDayEnds("11/25（三）14:30"),
        lastDayKept, paywallTitle, paywallLapsedTitle, paywallLead(true), paywallLead(false), renews, look, plans, start, gotIt, close, skinNotice,
    )
}
