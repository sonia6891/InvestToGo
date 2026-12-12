package com.sonia.etftogo.ui.opening

import android.content.Intent
import com.sonia.etftogo.ui.design.SkinMotion
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.sin

// 開場動畫 (iPhone App/Onboarding/Opening.swift; docs/superpowers/specs/2026-11-21-opening-animation-design.md): about
// three seconds, skippable with 略過 or a tap anywhere. The first launch then holds on 「→ 輕點開始 ←」; later launches go on.

/**
 * Whether this launch came from tapping one of the app's notifications (iPhone `OpeningLaunch`): the opening steps
 * aside, the first launch to its final frame and later launches to the lobby. Every notification the app posts opens
 * MainActivity with [extra]; a tap while the opening is already running ends it too (`onNewIntent`).
 */
object OpeningLaunch {
    /** The Intent extra every notification's tap carries (reminders/LocalReminders.kt, billing/YearlyRenewalReminder.kt). */
    const val extra = "fromNotification"
    private val _fromNotification = MutableStateFlow(false)
    val fromNotification: StateFlow<Boolean> = _fromNotification.asStateFlow()
    fun notificationOpened() { _fromNotification.value = true }

    /**
     * A tap on a notification: the Intent carries [extra] and is not the same Intent given back when the app is opened
     * again from Recents (`FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY`, developer.android.com/reference/android/content/Intent,
     * checked 2026-12-12), which is an ordinary launch.
     */
    fun fromNotification(hasExtra: Boolean, flags: Int): Boolean =
        hasExtra && flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY == 0
}

/** How the opening plays at this launch (iPhone `OpeningPlay`). */
enum class OpeningPlay { OFF, STILL, ANIMATED }

/** Where the opening is on its timeline: the step that began last. */
enum class OpeningStep { RING, DOLLAR, RAYS, TITLE, LINE, DONE }

/** When a step begins and how long it moves, in seconds. */
data class OpeningWindow(val start: Double, val length: Double) {
    val end: Double get() = start + length
}

object Opening {
    /** The timeline: the one source of timing for the poses, the landing haptic and [step]. 2.6–3.0 s is the hold. */
    val timeline: List<Pair<OpeningStep, OpeningWindow>> = listOf(
        OpeningStep.RING to OpeningWindow(0.0, 0.6),
        OpeningStep.DOLLAR to OpeningWindow(0.4, 0.75),
        OpeningStep.RAYS to OpeningWindow(0.95, 0.7),
        OpeningStep.TITLE to OpeningWindow(1.4, 0.8),
        OpeningStep.LINE to OpeningWindow(2.0, 0.6),
        OpeningStep.DONE to OpeningWindow(3.0, 0.0),
    )
    fun window(step: OpeningStep): OpeningWindow = timeline.firstOrNull { it.first == step }?.second ?: OpeningWindow(3.0, 0.0)
    val length: Double get() = window(OpeningStep.DONE).start
    /** Reduce Motion: everything fades in over [reducedFade]; later launches go on after [reducedLength]. */
    const val reducedFade = 0.8
    const val reducedLength = 1.2

    fun step(time: Double, reduceMotion: Boolean): OpeningStep {
        if (reduceMotion) return OpeningStep.DONE
        return timeline.lastOrNull { time >= it.second.start }?.first ?: OpeningStep.RING
    }

    /**
     * Whether and how the opening plays (iPhone `Opening.play`): UI tests skip it on later launches and show the final
     * frame on the first, unless `--opening`; a later launch on a day it already played (`opening.lastDay`) skips it.
     * A launch from a notification ([OpeningLaunch]) skips it like a UI test: the final frame on the first launch.
     */
    fun play(firstLaunch: Boolean, testing: Boolean, forced: Boolean, playedToday: Boolean, fromNotification: Boolean = false): OpeningPlay = when {
        testing && forced -> OpeningPlay.ANIMATED
        testing || fromNotification -> if (firstLaunch) OpeningPlay.STILL else OpeningPlay.OFF
        playedToday && !firstLaunch && !forced -> OpeningPlay.OFF
        else -> OpeningPlay.ANIMATED
    }

    /** `--ui-testing --opening`: a later launch waits on its final frame for 略過 instead of going on by itself. */
    fun holds(testing: Boolean, forced: Boolean): Boolean = testing && forced

    const val fallShare = 0.68
    const val dropHeight = 180.0
    const val squash = 0.14

    /** When the mascot lands (the light haptic): 0.91 s, or the next whole step for the stepped (pixel) skin (1.0 s). */
    fun landing(motion: SkinMotion): Double {
        val drop = window(OpeningStep.DOLLAR)
        val time = drop.start + drop.length * fallShare
        return if (motion.stepped) ceil(time * motion.stepsPerSecond) / motion.stepsPerSecond else time
    }

    /** A spring from 0 to 1 over [u] that has settled by 1; the overshoot grows with the skin's bounce. */
    fun settle(u: Double, bounce: Double): Double {
        if (u <= 0) return 0.0
        if (u >= 1) return 1.0
        val decay = 7 - 3 * bounce
        val frequency = PI * (1.5 + 2 * bounce)
        val value = 1 - exp(-decay * u) * cos(frequency * u) * (1 - u)
        return if (bounce > 0) value else min(value, 1.0)
    }
}

/** Every moving part of the opening at one moment (iPhone `OpeningPose`). [final] is the frame it ends on. */
data class OpeningPose(
    val ringScale: Double = 1.0, val ringOpacity: Double = 1.0,
    /** 1: [Opening.dropHeight] above its place; 0: landed. */
    val dollarDrop: Double = 0.0,
    /** Above 0 squashed wide, below 0 stretched tall. */
    val dollarSquash: Double = 0.0,
    val dollarOpacity: Double = 1.0,
    val raysScale: Double = 1.0, val raysTurn: Double = 0.0, val raysOpacity: Double = 1.0,
    /** Sketch draws its rays on like strokes: the share of the turn revealed. 1 for the other skins. */
    val raysSweep: Double = 1.0,
    val titleRise: Double = 1.0, val titleOpacity: Double = 1.0,
    val tagScale: Double = 1.0, val tagOpacity: Double = 1.0,
    val lineOpacity: Double = 1.0,
) {
    companion object {
        val final = OpeningPose()

        fun at(time: Double, motion: SkinMotion): OpeningPose {
            if (time >= Opening.length) return final
            fun part(start: Double, length: Double) = ((time - start) / length).coerceIn(0.0, 1.0)
            fun moving(step: OpeningStep) = Opening.window(step).let { part(it.start, it.length) }
            fun fade(u: Double, share: Double) = min(u / share, 1.0)
            val bounce = motion.bounce
            val ring = moving(OpeningStep.RING)
            val drop = moving(OpeningStep.DOLLAR)
            val f = min(drop / Opening.fallShare, 1.0)
            val squash = if (drop > Opening.fallShare) {
                val v = (drop - Opening.fallShare) / (1 - Opening.fallShare)
                Opening.squash * sin(PI * (1 + bounce) * v) * (1 - v)
            } else 0.0
            val rays = moving(OpeningStep.RAYS)
            val spread = Opening.settle(rays, bounce)
            val titleWindow = Opening.window(OpeningStep.TITLE)
            val title = part(titleWindow.start, titleWindow.length - 0.2)
            val tag = part(titleWindow.end - 0.5, 0.5)
            val line = moving(OpeningStep.LINE)
            return OpeningPose(
                ringScale = 1 - 0.4 * (1 - Opening.settle(ring, bounce)),
                ringOpacity = fade(ring, 0.25),
                dollarDrop = (1 - f) * (1 + 0.65 * f),
                dollarSquash = squash,
                dollarOpacity = fade(drop, 0.2),
                raysScale = spread,
                raysTurn = -45 * (1 - spread),
                raysOpacity = fade(rays, 0.3),
                raysSweep = if (motion.particle == SkinMotion.Particle.STROKE) 1 - (1 - rays) * (1 - rays) else 1.0,
                titleRise = Opening.settle(title, bounce),
                titleOpacity = fade(title, 0.6),
                tagScale = 1 - 0.7 * (1 - Opening.settle(tag, bounce)),
                tagOpacity = fade(tag, 0.3),
                lineOpacity = line * line * (3 - 2 * line),
            )
        }
    }
}
