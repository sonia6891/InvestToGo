package com.sonia.etftogo.ui.design

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import android.view.HapticFeedbackConstants
import android.view.View
import com.sonia.etftogo.R
import com.sonia.etftogo.core.design.SkinFeedback

/**
 * Each 外觀主題's sound and touch (iPhone App/Design/Feedback.swift; spec 7.1: SoundPool, VibrationEffect). The sounds
 * are the iPhone's .caf files, re-boxed as WAV at build time (`:app:convertSharedSounds`). One per app: keep it in the
 * shell and call [play] after the moment it celebrates (a save, a reward). Sound follows the `pocket.sound` setting.
 */
class SkinFeedbackPlayer(context: Context) {
    private val pool = SoundPool.Builder().setMaxStreams(2)
        .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
        .build()
    private val ids: Map<String, Int> = mapOf(
        "thud" to pool.load(context, R.raw.thud, 1),
        "chip" to pool.load(context, R.raw.chip, 1),
        "snip" to pool.load(context, R.raw.snip, 1),
        "scribble" to pool.load(context, R.raw.scribble, 1),
    )

    /** The skin's sound (if [soundOn]) and its touch on [view]. */
    fun play(skin: AppSkin, view: View?, soundOn: Boolean = true) {
        if (soundOn) ids[skin.feedback.sound]?.let { pool.play(it, 0.8f, 0.8f, 1, 0, 1f) }
        view?.performHapticFeedback(when (skin.feedback.haptic) {
            SkinFeedback.HapticKind.HEAVY -> HapticFeedbackConstants.LONG_PRESS
            SkinFeedback.HapticKind.TRIPLE -> HapticFeedbackConstants.CONFIRM
            SkinFeedback.HapticKind.TAP -> HapticFeedbackConstants.VIRTUAL_KEY
            SkinFeedback.HapticKind.FAINT -> HapticFeedbackConstants.CLOCK_TICK
        })
    }

    fun release() = pool.release()
}
