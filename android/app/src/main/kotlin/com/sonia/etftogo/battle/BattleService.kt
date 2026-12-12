package com.sonia.etftogo.battle

import com.sonia.etftogo.AppStore
import com.sonia.etftogo.account.AuthError
import com.sonia.etftogo.core.game.BattleRecord
import com.sonia.etftogo.core.game.BattleReward
import com.sonia.etftogo.core.game.BattleText
import com.sonia.etftogo.core.game.BattleTransportError
import com.sonia.etftogo.core.game.ChallengePreview
import com.sonia.etftogo.core.game.DeckCard
import com.sonia.etftogo.core.game.GameState
import com.sonia.etftogo.core.game.NicknameRules
import com.sonia.etftogo.core.game.ServerBattle
import com.sonia.etftogo.core.game.recordBattle
import com.sonia.etftogo.core.game.refreshAchievements
import com.sonia.etftogo.core.models.Portfolio
import com.sonia.etftogo.net.HttpClient
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.Instant
import java.util.WeakHashMap

/** Why the battle service did not call the server at all: no account on this phone. */
class BattleSignedOut : Exception(BattleText.signedOut)

/** Where the service keeps finished battles (the game progress) — the app's records, or a test's. */
interface BattleGames {
    fun update(change: (GameState) -> GameState)
    fun portfolio(): Portfolio
}

/**
 * 對戰 (contract 2026-12-06 §C.4, iPhone `BattleService`): the nickname, the challenges this account is waiting on, and the
 * battles it has played, kept in `GameState` like any other progress. Every call goes with the account's own access
 * token; nothing is called while the phone is signed out.
 */
class BattleService(
    val backend: BattleBackend,
    private val signedInNow: () -> Boolean,
    private val token: suspend (refresh: Boolean) -> String,
    private val sync: suspend () -> Unit,
    private val games: BattleGames,
    private val now: () -> Instant = Instant::now,
) {
    private val _nickname = MutableStateFlow<String?>(null)
    val nickname: StateFlow<String?> = _nickname.asStateFlow()
    private val _nicknameLoaded = MutableStateFlow(false)
    /** The nickname has been asked for at least once this launch (null then means the account has none). */
    val nicknameLoaded: StateFlow<Boolean> = _nicknameLoaded.asStateFlow()
    private val _waiting = MutableStateFlow<List<ServerBattle>>(emptyList())
    /** Challenges this account issued that nobody has accepted yet, newest first. */
    val waiting: StateFlow<List<ServerBattle>> = _waiting.asStateFlow()
    private val _rewards = MutableStateFlow<Map<String, BattleReward>>(emptyMap())
    /** What recording each battle paid this launch, by battle id. */
    val rewards: StateFlow<Map<String, BattleReward>> = _rewards.asStateFlow()
    private var lastRefresh: Instant? = null

    val signedIn: Boolean get() = signedInNow()

    suspend fun loadNickname() {
        val name = authorized { backend.nickname(it) }
        _nickname.value = name
        _nicknameLoaded.value = true
    }

    /** Checked here first with the server's own rules, so a refused nickname costs no round trip. */
    suspend fun setNickname(text: String) {
        NicknameRules.problem(text)?.let { throw BattleTransportError.Server(NicknameRules.message(it)) }
        val folded = NicknameRules.fold(text)
        val saved = authorized { backend.setNickname(folded, it) }
        _nickname.value = saved
        _nicknameLoaded.value = true
    }

    /** Syncs first, so the server checks the deck against this phone's latest training and cards. */
    suspend fun issue(deck: List<DeckCard>): ServerBattle {
        if (!signedIn) throw BattleSignedOut()
        sync()
        val battle = authorized { backend.issue(deck, it) }
        _waiting.value = listOf(battle) + _waiting.value.filter { it.id != battle.id }
        return battle
    }

    suspend fun peek(code: String): ChallengePreview = authorized { backend.peek(code, it) }

    /** Syncs first, accepts, and keeps the battle in the game progress. Returns the battle's id for its replay. */
    suspend fun accept(code: String, deck: List<DeckCard>): String {
        if (!signedIn) throw BattleSignedOut()
        sync()
        val battle = authorized { backend.accept(code, deck, it) }
        val record = battle.record() ?: throw BattleTransportError.Server(BattleText.unreadable)
        keep(record)
        return record.id
    }

    /** Finished battles go into the game progress (each paid once); waiting ones are listed for sharing. */
    suspend fun refresh() {
        val battles = authorized { backend.list(it) }
        lastRefresh = now()
        for (battle in battles) if (battle.status == ServerBattle.Status.DONE) battle.record()?.let { keep(it) }
        _waiting.value = battles.filter { it.status == ServerBattle.Status.WAITING && it.side == com.sonia.etftogo.core.game.BattleSide.A }
            .sortedByDescending { it.createdAt }
    }

    /** The lobby's refresh: only when signed in and at least five minutes after the last try; failures stay quiet. */
    suspend fun refreshIfStale(at: Instant = now()) {
        if (!signedIn) return
        lastRefresh?.let { if (at.epochSecond - it.epochSecond < 300) return }
        lastRefresh = at
        runCatching { refresh() }
    }

    /** Records a finished battle once and checks the achievements it may unlock. */
    fun keep(record: BattleRecord): BattleReward {
        var reward = BattleReward(new = false, coins = 0, training = 0)
        games.update { game -> game.recordBattle(record, now()).let { reward = it.second; it.first } }
        games.update { game -> game.refreshAchievements(games.portfolio(), now()).first }
        if (reward.new) _rewards.value = _rewards.value + (record.id to reward)
        return reward
    }

    /** Calls with the account's token; a refused token is refreshed once and the call tried again. */
    private suspend fun <T> authorized(call: suspend (String) -> T): T {
        if (!signedIn) throw BattleSignedOut()
        val first = token(false)
        return try {
            call(first)
        } catch (_: BattleTransportError.Unauthorized) {
            call(token(true))
        }
    }

    companion object {
        /** What a battle screen shows for a failed call. */
        fun message(error: Throwable): String = when (error) {
            is BattleTransportError.Server -> error.text
            BattleTransportError.Offline -> BattleText.offline
            BattleTransportError.Unauthorized -> BattleText.expired
            AuthError.Offline -> BattleText.offline
            AuthError.Expired, AuthError.Cancelled -> BattleText.expired
            is AuthError.Refused -> error.text
            is BattleSignedOut -> BattleText.signedOut
            else -> BattleText.unknown
        }

        private val services = WeakHashMap<AppStore, BattleService>()

        /**
         * The app's one service (iPhone `BattleService.shared`): in memory for a `--ui-testing` launch (as iPhone's
         * simulated launch; `--demo-nickname` starts with one), the Edge Function otherwise.
         */
        fun of(store: AppStore): BattleService = synchronized(services) {
            services.getOrPut(store) {
                if (NicknameRules.words.contains.isEmpty()) {
                    NicknameRules.load(runCatching { store.getApplication<android.app.Application>().assets.open("nickname-blocklist.json").use { it.readBytes() } }.getOrNull())
                }
                val backend: BattleBackend = if (store.args.testing) MemoryBattleBackend(if (store.args.has("--demo-nickname")) MemoryBattleBackend.demoNickname else null)
                    else SupabaseBattleBackend(HttpClient())
                BattleService(backend, { store.account.session.value != null }, { store.account.accessToken(it) }, { store.cloudSync.sync() },
                    object : BattleGames {
                        override fun update(change: (GameState) -> GameState) { store.data.updateGame(change) }
                        override fun portfolio(): Portfolio = store.data.portfolio.value
                    })
            }
        }
    }
}
