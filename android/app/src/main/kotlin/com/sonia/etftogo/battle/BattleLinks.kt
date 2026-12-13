package com.sonia.etftogo.battle

import com.sonia.etftogo.core.game.BattleDeck
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * A challenge link (`etftogo://battle?code=123456`, iPhone `AppRouter.challengeCode`): kept here until the app's shell
 * is up, which then opens 應戰 from the lobby (iPhone `openFromLobby(.challenge(code:))`) and clears it. Anything that
 * is not a battle link with exactly six ASCII digits is ignored.
 */
object BattleLinks {
    private val _requested = MutableStateFlow<String?>(null)
    val requested: StateFlow<String?> = _requested.asStateFlow()

    /** True when [url] was a battle link (and its code is now waiting for the shell). */
    fun request(url: String?): Boolean {
        val code = BattleDeck.codeFromLink(url) ?: return false
        _requested.value = code
        return true
    }

    fun handled() { _requested.value = null }
}
