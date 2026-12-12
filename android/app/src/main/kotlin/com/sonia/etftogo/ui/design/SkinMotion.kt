package com.sonia.etftogo.ui.design

import android.content.Context
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.LinearEasing
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlin.math.floor
import kotlin.math.max

/**
 * How a skin moves (iPhone `SkinMotion`, App/Design/Motion.swift): smooth and rich (black-gold), stepped like 8-bit
 * (voxel), bouncy (stitch), jittery (sketch), swaying stalks (收成). Decorative only: never tied to prices.
 */
data class SkinMotion(
    val bounce: Double,
    val stepped: Boolean,
    val stepsPerSecond: Double,
    val bobAmplitude: Float,
    val particle: Particle,
    val jitter: Boolean,
    val sway: Double = 0.0,
) {
    enum class Particle { DUST, SQUARE, DOT, STROKE, GRAIN }

    /** A time in seconds as this skin shows it: whole steps for the stepped skin (iPhone `clock`). */
    fun clock(time: Double): Double = if (stepped) floor(time * stepsPerSecond) / stepsPerSecond else time

    /** The least time between two redraws of an always-on clock: 1/60 s, or one step of the stepped skin. */
    val frameInterval: Double get() = if (stepped) 1 / max(stepsPerSecond, 1.0) else 1.0 / 60

    /** The skin's spring for presses and entrances (a short linear step for the stepped skin). */
    fun <T> spring(): AnimationSpec<T> = if (stepped) tween(120, easing = LinearEasing)
        else spring(dampingRatio = max(0.35, 1 - bounce).toFloat(), stiffness = Spring.StiffnessMediumLow)

    companion object {
        fun of(skin: AppSkin): SkinMotion = when (skin.id) {
            "voxel" -> SkinMotion(0.0, true, 8.0, 6f, Particle.SQUARE, false)
            "stitch" -> SkinMotion(0.55, false, 0.0, 6f, Particle.DOT, false)
            "sketch" -> SkinMotion(0.25, false, 0.0, 6f, Particle.STROKE, true)
            "harvest" -> SkinMotion(0.1, false, 0.0, 2f, Particle.GRAIN, false, sway = 2.5)
            else -> SkinMotion(0.2, false, 0.0, 6f, Particle.DUST, false)
        }
    }
}

/** `--ui-testing`: ambient motion off and openings on their final frame (iPhone `AmbientMotion.uiTesting`). */
val LocalUiTesting = compositionLocalOf { false }

/**
 * Android's 「移除動畫」 (animator duration scale 0) is iPhone's Reduce Motion here: openings fade, nothing moves on its own.
 */
fun reduceMotion(context: Context): Boolean =
    runCatching { Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }.getOrDefault(false)

/** Reduce Motion as above, read when composed. */
@Composable
fun rememberReduceMotion(): Boolean {
    val context = LocalContext.current
    return remember(context) { reduceMotion(context) }
}

/**
 * Ambient motion runs only when nothing argues against it (iPhone `AmbientMotion.allowed`): not under Reduce Motion,
 * battery saver or UI tests, only while [onScreen] and the app is in front (resumed).
 */
@Composable
fun ambientAllowed(onScreen: Boolean = true): Boolean {
    val context = LocalContext.current
    val testing = LocalUiTesting.current
    val reduce = rememberReduceMotion()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val resumed by produceState(lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED), lifecycle) {
        value = lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            value = true
            try { kotlinx.coroutines.awaitCancellation() } finally { value = false }
        }
    }
    val lowPower = remember(context, resumed) { (context.getSystemService(Context.POWER_SERVICE) as? PowerManager)?.isPowerSaveMode == true }
    return !reduce && !lowPower && !testing && onScreen && resumed
}

/**
 * Seconds since this clock started, ticking every frame while [running] (iPhone `TimelineView(.animation)`); it holds
 * where it is while paused.
 */
@Composable
fun rememberClock(running: Boolean): State<Float> {
    val time = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(running) {
        if (!running) return@LaunchedEffect
        val base = time.floatValue
        var start = -1L
        while (true) {
            withFrameNanos { nanos ->
                if (start < 0) start = nanos
                time.floatValue = base + (nanos - start) / 1e9f
            }
        }
    }
    return time
}
