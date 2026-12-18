package com.sonia.etftogo.review

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalContext
import com.google.android.play.core.review.ReviewManager
import com.google.android.play.core.review.ReviewManagerFactory
import com.sonia.etftogo.BuildConfig
import com.sonia.etftogo.core.support.KeyValueStore
import com.sonia.etftogo.core.support.ReviewDays
import com.sonia.etftogo.core.support.ReviewRules
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import java.time.LocalDate
import kotlin.coroutines.resume

/**
 * Google Play 的評分視窗 (iPhone `ReviewPrompt`; 使用者 2026-12-19: 安卓第三天也跳): Play's own In-App Review sheet, asked for
 * once ever on the third distinct day of use ([ReviewRules]), from the lobby once it has been free of sheets, notes and
 * LEVEL×UP for [SETTLE_MS]. No pre-prompt, no reward and no text of our own; Play decides whether the sheet shows and
 * does not say whether it did, so a flow that ran is counted as asked. The state is this phone's only (the app's
 * settings, never in the backup file). Never in UI tests or debug builds (Play shows nothing to a build it did not
 * deliver).
 */
object ReviewPrompt {
    const val FIRST_KEY = "review.firstDay"
    const val DAYS_KEY = "review.days"
    const val LAST_KEY = "review.lastDay"
    const val ASKED_KEY = "review.asked"
    const val SETTLE_MS = 1_500L

    fun read(settings: KeyValueStore): ReviewDays = ReviewDays(
        first = settings.getString(FIRST_KEY), days = settings.getString(DAYS_KEY)?.toIntOrNull() ?: 0,
        last = settings.getString(LAST_KEY), asked = settings.getBool(ASKED_KEY),
    )

    fun write(settings: KeyValueStore, state: ReviewDays) {
        state.first?.let { settings.putString(FIRST_KEY, it) }
        state.last?.let { settings.putString(LAST_KEY, it) }
        settings.putString(DAYS_KEY, state.days.toString())
        settings.putBool(ASKED_KEY, state.asked)
    }

    /** Counts today as a day of use and says whether to ask now. */
    fun opened(settings: KeyValueStore, today: String = LocalDate.now().toString()): Boolean {
        val state = ReviewRules.counted(read(settings), today)
        write(settings, state)
        return ReviewRules.eligible(state, today)
    }

    /** Runs Play's review flow on [activity]; true once the flow ended (shown or not, Play does not tell). */
    suspend fun ask(activity: Activity, manager: ReviewManager = ReviewManagerFactory.create(activity)): Boolean {
        val info = suspendCancellableCoroutine<com.google.android.play.core.review.ReviewInfo?> { next ->
            manager.requestReviewFlow().addOnCompleteListener { task -> next.resume(if (task.isSuccessful) task.result else null) }
        } ?: return false
        return suspendCancellableCoroutine { next ->
            manager.launchReviewFlow(activity, info).addOnCompleteListener { next.resume(true) }
        }
    }
}

private tailrec fun Context.activity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.activity()
    else -> null
}

/**
 * In the lobby: counts the day of use once the person is in the app and, when it is the day to ask, asks after the
 * lobby has stayed [free] for [ReviewPrompt.SETTLE_MS] (a sheet coming up cancels the wait; the next free moment or the
 * next open tries again).
 */
@Composable
fun ReviewAsk(settings: KeyValueStore, free: Boolean, testing: Boolean) {
    val context = LocalContext.current
    LaunchedEffect(free) {
        if (!free || testing || BuildConfig.DEBUG) return@LaunchedEffect
        if (!ReviewPrompt.opened(settings)) return@LaunchedEffect
        delay(ReviewPrompt.SETTLE_MS)
        val activity = context.activity() ?: return@LaunchedEffect
        if (ReviewPrompt.ask(activity)) ReviewPrompt.write(settings, ReviewPrompt.read(settings).copy(asked = true))
    }
}
