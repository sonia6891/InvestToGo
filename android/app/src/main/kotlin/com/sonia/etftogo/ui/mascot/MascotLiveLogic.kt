package com.sonia.etftogo.ui.mascot

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.round
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * The real-time 3D mascot's numbers, as the preview page the owner approved (design/mascot/v2/realtime/lobby3d.html,
 * 使用者 2026-12-13: 立體存股獸可以換進 App). The iPhone plays the same clips on the same timing.
 */
object MascotLiveSpec {
    /** One GLB with seven named clips (design/mascot/v2/realtime/mascot-all.glb). */
    const val asset = "mascot-all.glb"
    const val idle = "idle"
    val actions = listOf("wave", "hop", "turn", "think", "lookaround", "cheer")
    /** A tap on the mascot plays one of these. */
    val tap = listOf("wave", "hop")
    /** Seconds of idle between the actions it plays by itself, and before the first one. */
    const val idleMin = 4.0
    const val idleMax = 8.0
    const val firstAction = 2.5
    /** Seconds without a touch before it turns back to face the front. */
    const val returnAfter = 5.0
    /** Seconds to blend from one clip into the next (back to idle a little longer). */
    const val fade = 0.3
    const val fadeBack = 0.35
    /** Fastest fling, radians a second. */
    const val maxSpin = 12.0
    /** A press that moved less than this (dp) and lasted less than [tapTime] seconds is a tap. */
    const val tapSlop = 10f
    const val tapTime = 0.4
    /** A finger held still this long (s) before letting go flings nothing. */
    const val stillBeforeRelease = 0.08

    /** After the lobby's first frame, how long before the 3D engine starts (ms). */
    const val startDelayMillis = 400L

    /** Radians per dp of drag: about one turn for a full swipe across a phone. */
    fun radiansPerDp(widthDp: Float): Double = 2 * PI / (max(320f, min(widthDp, 520f)) * 1.15)
}

/** Drag to spin about the vertical axis, a fling that slows down, and a spring back to the front after [MascotLiveSpec.returnAfter]. */
class MascotSpin {
    var angle = 0.0
        private set
    var velocity = 0.0
        private set
    var dragging = false
        private set
    private var lastTouch = -1e9
    private var lastMove = 0.0

    fun press(now: Double) {
        dragging = true; velocity = 0.0; lastTouch = now; lastMove = now
    }

    fun drag(dxDp: Float, now: Double, widthDp: Float) {
        if (!dragging) return
        val dt = max(0.001, now - lastMove)
        val turn = dxDp * MascotLiveSpec.radiansPerDp(widthDp)
        angle += turn
        velocity = 0.7 * (turn / dt) + 0.3 * velocity
        lastMove = now; lastTouch = now
    }

    fun release(now: Double) {
        if (!dragging) return
        dragging = false
        lastTouch = now
        if (now - lastMove > MascotLiveSpec.stillBeforeRelease) velocity = 0.0
        velocity = velocity.coerceIn(-MascotLiveSpec.maxSpin, MascotLiveSpec.maxSpin)
    }

    /** A tap stops the turn where it is. */
    fun halt() { velocity = 0.0 }

    fun step(dt: Double, now: Double) {
        if (dragging || dt <= 0) return
        if (now - lastTouch > MascotLiveSpec.returnAfter) {
            // Critically damped spring to the nearest front: starts gently and settles without overshoot.
            val front = round(angle / (2 * PI)) * 2 * PI
            val k = 5.0; val c = 2 * sqrt(k)
            velocity += (k * (front - angle) - c * velocity) * dt
            angle += velocity * dt
            if (abs(front - angle) < 1e-4 && abs(velocity) < 1e-3) { angle = front; velocity = 0.0 }
            return
        }
        angle += velocity * dt
        velocity *= exp(-2.4 * dt)
        if (abs(velocity) < 0.01) velocity = 0.0
    }

    /** Back to the front at once (for the still pose). */
    fun reset() { angle = 0.0; velocity = 0.0; dragging = false; lastTouch = -1e9 }
}

/**
 * Which clip shows at a moment: [clip] at [time], blended from [from] at [fromTime] by [weight] (1 = all [clip]).
 * [from] is null when there is nothing to blend.
 */
data class MascotLivePose(val clip: String, val time: Double, val from: String? = null, val fromTime: Double = 0.0, val weight: Double = 1.0) {
    companion object {
        /** The home pose: idle's first frame. */
        val home = MascotLivePose(MascotLiveSpec.idle, 0.0)
    }
}

/**
 * What plays when (the page's mixer): idle on a loop; every [MascotLiveSpec.idleMin]–[MascotLiveSpec.idleMax] seconds a
 * random action, never the same one twice running; a tap plays a wave or a hop. Each change cross-fades. Clip lengths
 * come from the model.
 */
class MascotDirector(private val durations: Map<String, Double>, private val random: Random = Random.Default) {
    private data class Playing(val clip: String, val startedAt: Double)

    private var playing = Playing(MascotLiveSpec.idle, 0.0)
    private var previous: Playing? = null
    private var previousFrozenAt = 0.0
    private var fadeStart = 0.0
    private var fadeLength = MascotLiveSpec.fade
    private var lastAuto = ""
    var nextAutoAt = MascotLiveSpec.firstAction
        private set

    /** The action playing, or null while idling. */
    val current: String? get() = playing.clip.takeIf { it != MascotLiveSpec.idle }

    private fun duration(clip: String): Double = durations[clip] ?: 0.0
    private fun has(clip: String): Boolean = duration(clip) > 0

    fun play(clip: String, now: Double) {
        if (clip == MascotLiveSpec.idle) { backToIdle(now); return }
        if (!has(clip)) return
        if (playing.clip == clip) { playing = Playing(clip, now); return }
        startFade(Playing(clip, now), now, MascotLiveSpec.fade)
    }

    fun tap(now: Double) {
        val pool = MascotLiveSpec.tap.filter(::has)
        if (pool.isNotEmpty()) play(pool[random.nextInt(pool.size)], now)
    }

    private fun backToIdle(now: Double) {
        if (current == null) return
        startFade(Playing(MascotLiveSpec.idle, now), now, MascotLiveSpec.fadeBack)
        nextAutoAt = now + MascotLiveSpec.idleMin + random.nextDouble() * (MascotLiveSpec.idleMax - MascotLiveSpec.idleMin)
    }

    private fun startFade(next: Playing, now: Double, length: Double) {
        // The clip being left keeps its pose at the moment of the switch (as a one-shot clamps on its last frame).
        previousFrozenAt = clipTime(playing, now)
        previous = playing
        playing = next
        fadeStart = now; fadeLength = length
    }

    private fun clipTime(p: Playing, now: Double): Double {
        val d = duration(p.clip)
        val t = now - p.startedAt
        if (d <= 0) return 0.0
        return if (p.clip == MascotLiveSpec.idle) t.mod(d) else min(t, d)
    }

    /** Moves on at [now]: an action that ran out goes back to idle; an idle that lasted long enough plays one. */
    fun update(now: Double, allowAuto: Boolean = true) {
        val action = current
        if (action != null && now - playing.startedAt >= duration(action)) backToIdle(now)
        else if (action == null && allowAuto && now >= nextAutoAt) {
            val pool = MascotLiveSpec.actions.filter { it != lastAuto && has(it) }
            if (pool.isNotEmpty()) {
                val pick = pool[random.nextInt(pool.size)]
                lastAuto = pick
                play(pick, now)
            }
        }
    }

    fun pose(now: Double): MascotLivePose {
        val t = clipTime(playing, now)
        val from = previous
        val w = if (from == null || fadeLength <= 0) 1.0 else ((now - fadeStart) / fadeLength).coerceIn(0.0, 1.0)
        if (from == null || w >= 1.0) { previous = null; return MascotLivePose(playing.clip, t) }
        return MascotLivePose(playing.clip, t, from.clip, previousFrozenAt, w)
    }
}
