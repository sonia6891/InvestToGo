package com.sonia.etftogo.core.game

import com.sonia.etftogo.core.models.Portfolio
import java.time.Instant

/**
 * A `var GameState` with the Swift tests' mutating calls: each one replaces the state and returns what the Swift
 * function returns, so the ported tests read like the Swift ones.
 */
class MutGame(var g: GameState = GameState()) {
    fun levelUp(code: String): TrainingError? = g.levelUp(code).also { g = it.first }.second
    fun allocate(code: String, stat: BattleStat): TrainingError? = g.allocate(code, stat).also { g = it.first }.second
    fun respec(code: String, now: Instant): TrainingError? = g.respec(code, now).also { g = it.first }.second
    fun chooseLv10(code: String, choice: Lv10Choice): TrainingError? = g.chooseLv10(code, choice).also { g = it.first }.second
    fun earnTraining(key: String, points: Int): Int = g.earnTraining(key, points).also { g = it.first }.second
    fun checkIn(now: Instant): Int = g.checkIn(now).also { g = it.first }.second
    fun collect(code: String, now: Instant): List<XPEvent> = g.collect(code, now).also { g = it.first }.second
    fun logBuy(on: Instant, now: Instant): List<XPEvent> = g.logBuy(on, now).also { g = it.first }.second
    fun recordBattle(record: BattleRecord, now: Instant): BattleReward = g.recordBattle(record, now).also { g = it.first }.second
    fun markBattleSeen(id: String) { g = g.markBattleSeen(id) }
    fun refreshAchievements(p: Portfolio, now: Instant): List<String> = g.refreshAchievements(p, now).also { g = it.first }.second

    fun collectAt(code: String, at: Instant) { g = g.copy(collected = g.collected + (code to at)) }
    fun ledger(key: String, points: Int) { g = g.copy(trainingLedger = g.trainingLedger + (key to points)) }
    fun setTraining(code: String, t: CardTraining) { g = g.copy(cardTraining = g.cardTraining + (code to t)) }
}
