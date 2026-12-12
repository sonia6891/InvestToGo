package com.sonia.etftogo.battle

import com.sonia.etftogo.LaunchArgs
import com.sonia.etftogo.core.game.Battle
import com.sonia.etftogo.core.game.GameState
import java.time.Instant

/**
 * The battle part of iPhone `DemoArguments` (UI tests and screenshots only; nothing here runs without `--ui-testing`):
 * - `--demo-cards`: the dex cards of [demoCards] collected now, so 對戰 has a deck to build.
 * - `--demo-training <n>`: n training points to spend, under one ledger key (`train|demo`).
 * - `--demo-battle`: the demo battle against 「小存」 finished and not yet seen, with its deck's cards collected, so
 *   對戰紀錄 has a replay (`--open battleReplay`).
 * Written straight into the fields: seeding is not playing.
 */
object BattleDemo {
    val demoCards = listOf("0050", "00878", "006208", "00679B", "00713", "0056", "00919")

    fun seed(game: GameState, args: LaunchArgs, now: Instant = Instant.now()): GameState {
        if (!args.testing) return game
        var next = game
        if (args.has("--demo-cards")) next = next.copy(collected = next.collected + demoCards.filter { it !in next.collected }.associateWith { now })
        args.value("--demo-training")?.toIntOrNull()?.let { next = next.copy(trainingLedger = next.trainingLedger + ("train|demo" to it)) }
        if (args.has("--demo-battle")) {
            next = next.copy(
                collected = next.collected + Battle.demoDeckA.map { it.code }.filter { it !in next.collected }.associateWith { now },
                battleHistory = listOf(Battle.demoRecord(now)),
            )
        }
        return next
    }

    fun wanted(args: LaunchArgs): Boolean = args.testing && listOf("--demo-cards", "--demo-training", "--demo-battle").any { it in args.list }
}
