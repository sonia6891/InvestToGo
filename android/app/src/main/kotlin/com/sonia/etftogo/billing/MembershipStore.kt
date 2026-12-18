package com.sonia.etftogo.billing

import com.sonia.etftogo.core.models.MemberFeature
import com.sonia.etftogo.core.models.MemberOpenDays
import com.sonia.etftogo.core.models.MemberOpenInfo
import com.sonia.etftogo.core.models.MemberOpenNote
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.Instant

/**
 * Membership as the screens see it (iPhone `MembershipStore`): Google Play's answer ([billing]) and this phone's
 * 前 7 天全開 ([days]), put together in [access]. Plain class, so it runs in unit tests with a fake [BillingGateway], a
 * memory vault and a fixed clock.
 *
 * [days] is null until the 7 days' record has been read (at launch, after the Block Store copy is put back); until
 * then nothing is open by the 7 days and nothing is locked.
 */
const val BASIC_KEY = "member.basic"

class MembershipStore(
    val billing: BillingGateway,
    private val scope: CoroutineScope,
    private val skipsAnswer: Boolean = false,
    /** 開發者帳號 (AppStore.developer): the account is on the server's list and its switch is on. */
    private val developer: StateFlow<Boolean> = MutableStateFlow(false),
    /** `--ui-testing --demo-ai`: the AI tools open with canned answers. */
    private val demoAI: Boolean = false,
    /** Where 「先用基本版」 is kept (this phone's settings); null in tests that never choose it. */
    private val settings: com.sonia.etftogo.core.support.KeyValueStore? = null,
) {
    var days: MemberOpenDays? = null
        private set

    private val _open = MutableStateFlow(MemberOpenInfo.off)
    val open: StateFlow<MemberOpenInfo> = _open.asStateFlow()
    private val _judged = MutableStateFlow(Instant.EPOCH)
    /** A note (day 1, last day) has been shown or closed: read again. */
    private val _notesTick = MutableStateFlow(0)

    /** 「先用基本版」 (使用者 2026-12-19): after the 7 days the app is not locked; the member tools and themes wait for a plan. */
    private val _basic = MutableStateFlow(settings?.getBool(BASIC_KEY) ?: false)

    val access: StateFlow<MemberAccess> = combine(
        combine(billing.entitlement, billing.gaveUp) { e, g -> e to g }, combine(_open, _basic) { o, b -> o to b }, _judged, billing.quotes, developer,
    ) { (e, gaveUp), (open, basic), at, quotes, dev ->
        MemberAccess(e, open, at, developer = dev, skipsAnswer = skipsAnswer, aiOnSale = MembershipProducts.ai.any { it in quotes }, playGaveUp = gaveUp, demoAI = demoAI, basic = basic)
    }.stateIn(
        scope, SharingStarted.Eagerly,
        MemberAccess(billing.entitlement.value, MemberOpenInfo.off, Instant.EPOCH, developer = developer.value, skipsAnswer = skipsAnswer, demoAI = demoAI, basic = _basic.value),
    )

    /** 「先用基本版」 on the plan page after the 7 days: kept on this phone, and the lobby comes back. */
    fun chooseBasic() {
        settings?.putBool(BASIC_KEY, true)
        _basic.value = true
    }

    val paywalled: StateFlow<Boolean> = access.map { it.paywalled }.stateIn(scope, SharingStarted.Eagerly, false)

    /** The note due over the lobby now, if any (iPhone `MemberOpenDays.due`). */
    val dueNote: StateFlow<MemberOpenNote?> = combine(access, _notesTick) { a, _ ->
        if (!a.opensBanner) null else days?.due(member = a.seesAsMember)
    }.stateIn(scope, SharingStarted.Eagerly, null)

    private var turn: Job? = null

    init {
        // A plan held: kept on the record, so a later lapse reads as 「嗚…會員到期了」 (挽回) and never as the 7 days' end.
        scope.launch { billing.entitlement.collect { if (it.isMember) days?.quietForMember() } }
    }

    /** The 7 days' record is ready: start following them. */
    fun attach(days: MemberOpenDays) {
        this.days = days
        refreshOpen()
    }

    /** Reads the 7 days again (launch, each return to the front, each day's turn and their end). */
    fun refreshOpen() {
        val d = days ?: return
        _open.value = d.info()
        _judged.value = d.date
        if (billing.entitlement.value.isMember) d.quietForMember()
        scheduleTurn()
    }

    /** Wakes at the next moment the 7 days change: the next day's start, or their end. */
    private fun scheduleTurn() {
        turn?.cancel()
        val info = _open.value
        val start = info.start ?: return
        if (!info.active) return
        val next = start.plusSeconds((info.day * MemberOpenInfo.dayLength).toLong())
        val wait = Duration.between(days?.date ?: return, next).toMillis().coerceAtLeast(1_000)
        turn = scope.launch { delay(wait); refreshOpen() }
    }

    /** A member tool opened during the 7 days by someone who is not a member: kept on the device. */
    fun noteUse(feature: MemberFeature) {
        val a = access.value
        if (!a.openNow || a.seesAsMember) return
        days?.noteUse(feature)
    }

    /** The note is on screen: never again. */
    fun markSeen(note: MemberOpenNote) {
        days?.markSeen(note)
        _notesTick.value++
    }

    val wasMember: Boolean get() = days?.wasMember == true
}
