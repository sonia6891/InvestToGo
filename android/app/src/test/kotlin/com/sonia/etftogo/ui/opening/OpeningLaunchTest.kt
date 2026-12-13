package com.sonia.etftogo.ui.opening

import android.content.Intent
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Opened from a notification, the opening steps aside (iPhone `OpeningLaunch`, OpeningTests `testWhetherTheOpeningShows`). */
class OpeningLaunchTest {
    @Test fun aLaunchFromANotificationSkipsTheOpening() {
        // iPhone: 「Launched from a notification: no opening; a first launch still needs its splash to start」.
        assertEquals(OpeningPlay.OFF, Opening.play(firstLaunch = false, testing = false, forced = false, playedToday = false, fromNotification = true))
        assertEquals(OpeningPlay.STILL, Opening.play(firstLaunch = true, testing = false, forced = false, playedToday = false, fromNotification = true))
        // Otherwise as before.
        assertEquals(OpeningPlay.ANIMATED, Opening.play(firstLaunch = false, testing = false, forced = false, playedToday = false, fromNotification = false))
        assertEquals(OpeningPlay.ANIMATED, Opening.play(firstLaunch = true, testing = false, forced = false, playedToday = false))
        // A forced UI-test opening still plays.
        assertEquals(OpeningPlay.ANIMATED, Opening.play(firstLaunch = false, testing = true, forced = true, playedToday = false, fromNotification = true))
    }

    @Test fun onlyATapOnANotificationCounts() {
        assertTrue(OpeningLaunch.fromNotification(hasExtra = true, flags = Intent.FLAG_ACTIVITY_SINGLE_TOP))
        assertFalse(OpeningLaunch.fromNotification(hasExtra = false, flags = 0), "The launcher icon")
        assertFalse(OpeningLaunch.fromNotification(hasExtra = true, flags = Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY),
            "Reopened from Recents with the old Intent: an ordinary launch")
    }

    @Test fun everyNotificationTheAppPostsCarriesTheMark() {
        for (path in listOf("reminders/LocalReminders.kt", "billing/YearlyRenewalReminder.kt")) {
            val source = File("src/main/kotlin/com/sonia/etftogo/$path").readText()
            assertTrue(source.contains("OpeningLaunch.extra, true"), path)
        }
        assertTrue(File("src/main/kotlin/com/sonia/etftogo/MainActivity.kt").readText().contains("OpeningLaunch.notificationOpened()"))
    }
}
