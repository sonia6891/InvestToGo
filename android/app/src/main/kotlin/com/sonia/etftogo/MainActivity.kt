package com.sonia.etftogo

import android.content.Intent
import android.os.Bundle
import com.sonia.etftogo.billing.YearlyRenewalReminder
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import com.sonia.etftogo.ui.shell.LaunchGate

/**
 * One activity; everything is Compose. The launch arguments come in the Intent's "args" extra ([LaunchArgs]). A
 * `FragmentActivity` (still a `ComponentActivity`) because AndroidX `BiometricPrompt` shows over one (App 上鎖).
 */
class MainActivity : FragmentActivity() {
    private val store: AppStore by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val launch = LaunchArgs.from(intent)
        // Meta App Events: off without an app id (none yet on Android) and in UI tests (telemetry/MetaEvents.kt).
        com.sonia.etftogo.telemetry.MetaEvents.start(application, launch.testing)
        store.start(launch)
        routeFrom(intent)
        com.sonia.etftogo.lock.LockHost.attach(this)
        lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) = store.returnedToFront()
            override fun onStop(owner: LifecycleOwner) {
                store.leftFront()
                store.lock.scene(com.sonia.etftogo.lock.LockScene.BACKGROUND)
            }
            override fun onResume(owner: LifecycleOwner) = store.lock.scene(com.sonia.etftogo.lock.LockScene.ACTIVE)
            override fun onPause(owner: LifecycleOwner) = store.lock.scene(com.sonia.etftogo.lock.LockScene.INACTIVE)
        })
        setContent { LaunchGate(store) }
    }

    override fun onDestroy() {
        com.sonia.etftogo.lock.LockHost.detach(this)
        super.onDestroy()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        routeFrom(intent)
    }

    /** A tapped 年繳續訂提醒 opens 會員 (iPhone `NotificationRouter.route`). */
    private fun routeFrom(intent: Intent?) {
        // Any notification tapped: the opening steps aside (iPhone `NotificationRouter` → `OpeningLaunch`).
        if (intent != null && com.sonia.etftogo.ui.opening.OpeningLaunch.fromNotification(
                intent.hasExtra(com.sonia.etftogo.ui.opening.OpeningLaunch.extra), intent.flags)) {
            com.sonia.etftogo.ui.opening.OpeningLaunch.notificationOpened()
        }
        // A challenge link (etftogo://battle?code=…): 應戰, from the lobby (iPhone `onOpenURL` → `challengeCode`).
        if (com.sonia.etftogo.battle.BattleLinks.request(intent?.dataString)) return
        if (intent?.getStringExtra(YearlyRenewalReminder.routeExtra) == YearlyRenewalReminder.routeMember) store.requestMember()
        // 扣款日提醒 (記一筆), 除息提醒 (配息行事曆), 到價提醒 (its list): the shell opens it (reminders/LocalReminders.kt).
        else com.sonia.etftogo.reminders.NotificationRoutes.request(intent?.getStringExtra(com.sonia.etftogo.reminders.NotificationRoutes.extra))
    }
}
