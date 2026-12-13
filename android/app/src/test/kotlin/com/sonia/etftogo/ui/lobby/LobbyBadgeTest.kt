package com.sonia.etftogo.ui.lobby

import com.sonia.etftogo.core.models.Portfolio
import com.sonia.etftogo.core.models.PriceAlert
import com.sonia.etftogo.core.sources.OfficialDividends
import com.sonia.etftogo.ui.records.AppNotice
import java.io.File
import java.time.Instant
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The red dot on the lobby's 通知 object (iPhone LobbyView `badge(_:unreadNotices:)`, LobbyShortcutTests). */
class LobbyBadgeTest {
    private val zone = ZoneId.of("Asia/Taipei")
    private val now = Instant.parse("2026-12-12T02:00:00Z")

    /** iPhone `testBadgeTextCountsUpToNine`. */
    @Test fun badgeTextCountsUpToNine() {
        assertNull(LobbyShortcut.badgeText(0))
        assertNull(LobbyShortcut.badgeText(-1))
        assertEquals("1", LobbyShortcut.badgeText(1))
        assertEquals("9", LobbyShortcut.badgeText(9))
        assertEquals("9+", LobbyShortcut.badgeText(10))
    }

    /** Only 通知 counts unread notices; 圖鑑 and 會員 have no dot, 對戰's is on the bottom bar ([DockItem.badges]). */
    @Test fun onlyNoticesCarryTheUnreadCount() {
        assertEquals(3, LobbyShortcut.badge(LobbyShortcut.NOTICES, 3))
        assertEquals(0, LobbyShortcut.badge(LobbyShortcut.DEX, 3))
        assertEquals(0, LobbyShortcut.badge(LobbyShortcut.MEMBER, 3))
        assertEquals(0, LobbyShortcut.badge(LobbyShortcut.BATTLE, 3))
        assertEquals("通知中心，3 則未讀", LobbyShortcut.spoken(LobbyShortcut.NOTICES, LobbyShortcut.badge(LobbyShortcut.NOTICES, 3)))
        assertEquals("我的圖鑑", LobbyShortcut.spoken(LobbyShortcut.DEX, LobbyShortcut.badge(LobbyShortcut.DEX, 3)))
    }

    /** The number is 通知中心's own: a fired 到價提醒 is unread until read; app news from before the start never counts. */
    @Test fun theDotCountsWhat通知中心ShowsUnread() {
        val fired = PriceAlert(symbol = "0050", above = true, price = 200.0, enabled = false, firedAt = now.minusSeconds(3600))
        val all = AppNotice.all(Portfolio(), listOf(fired), OfficialDividends(), now, zone)
        val alert = all.single { it.id.startsWith("alert-") }
        val news = all.filter { it.id.startsWith("app-") }
        // Started after the welcome news: only the alert.
        assertEquals(1, AppNotice.unreadCount(all, "", "2026-12-10"))
        // Started before it (or before the day was kept): the news too.
        assertEquals(1 + news.size, AppNotice.unreadCount(all, "", null))
        assertEquals(news.size, AppNotice.unreadCount(all, alert.id, null))
        assertEquals(0, AppNotice.unreadCount(all, AppNotice.stored(all.map { it.id }.toSet(), all.map { it.id }), null))
        assertEquals("1", LobbyShortcut.badgeText(LobbyShortcut.badge(LobbyShortcut.NOTICES, AppNotice.unreadCount(all, "", "2026-12-10"))))
    }

    /** The lobby passes the count to its 通知 corner button as the iPhone does. */
    @Test fun theLobbyShowsTheDot() {
        val lobby = File("src/main/kotlin/com/sonia/etftogo/ui/lobby/LobbyScreen.kt").readText()
        assertTrue(lobby.contains("LobbyShortcut.badge(notices, unreadNotices)"))
        assertTrue(lobby.contains("AppNotice.unreadCount("))
        val swift = File("../../App/Lobby/LobbyView.swift").readText()
        assertTrue(swift.contains("unreadNotices"))
    }
}
