package com.sonia.etftogo.nav

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Every iPhone `AppRoute` case has an Android route of the same name, registered in the NavHost. */
class RouteListTest {
    private val swift = File("../../App/HomeScreens.swift").readText()

    /** The case names of `enum AppRoute` in App/HomeScreens.swift, in order. */
    private fun iosCases(): List<String> {
        val body = swift.substringAfter("enum AppRoute: Hashable {").lines().takeWhile { it != "}" }
        // Only the enum's own cases (4 spaces in), not cases of switches inside its computed properties.
        return body.filter { it.startsWith("    case ") }.map { it.trim() }.flatMap { line ->
            // "case a(X), b, c(y: Z)" -> a, b, c (commas inside parentheses are not separators)
            var depth = 0
            val parts = mutableListOf(StringBuilder())
            for (ch in line.removePrefix("case ")) {
                when (ch) { '(' -> depth++; ')' -> depth-- }
                if (ch == ',' && depth == 0) parts.add(StringBuilder()) else parts.last().append(ch)
            }
            parts.map { it.toString().trim().substringBefore('(').trim() }
        }
    }

    @Test
    fun everyIPhoneCaseHasARouteOfTheSameName() {
        assertEquals(iosCases().sorted(), allRouteSamples.map { it.iosName }.sorted())
    }

    /** Each page pushed without an iPhone `AppRoute` case is one the iPhone pushes as a view (`ComponentsView`). */
    @Test
    fun pushedPagesArePushedOnTheIPhone() {
        val research = File("../../App/ResearchViews.swift").readText()
        assertEquals(listOf("components"), pushedPageSamples.map { it.iosName })
        assertTrue("NavigationLink(destination: ComponentsView(symbol:" in research)
        assertEquals("0050 成分股", AppRoute.Components("0050").title)
    }

    @Test
    fun everyRouteIsRegistered() {
        val registered = File("src/main/kotlin/com/sonia/etftogo/nav/AppRoutes.kt").readText()
        for (route in allRouteSamples + pushedPageSamples) {
            assertTrue("screen<AppRoute.${route::class.simpleName}>" in registered, "${route.iosName} is not registered")
        }
    }

    @Test
    fun formsHideTheGameBarAndScreensOpenedFromTheLobbyNameIt() {
        assertTrue(AppRoute.HoldingForm().hidesGameBar)
        assertTrue(!AppRoute.Watchlist.hidesGameBar)
        assertEquals("對戰", AppRoute.DeckBuilder().barTitle)
        assertEquals("工具", AppRoute.Feature(Feature.TOOLS).barTitle)
        assertEquals(Feature.DIVIDENDS, AppRoute.DividendCalendar.notificationFeature)
    }
}
