package com.sonia.etftogo

import com.sonia.etftogo.nav.AppRoute
import com.sonia.etftogo.nav.Feature
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** A release build ignores `--ui-testing` and everything it unlocks: any app on the phone can start MainActivity. */
class LaunchArgsTest {
    private val attack = listOf("--ui-testing", "--reset", "--demo-member", "--demo-store", "--demo-ai", "--skip-onboarding", "--open", "detail")

    @Test fun aReleaseBuildIgnoresTheTestFlags() {
        val release = LaunchArgs(attack, allowsTesting = false)
        assertFalse(release.testing)
        assertFalse(release.demoMember)
        assertFalse(release.demoAI)
        assertFalse(release.has("--reset"))
        assertEquals(emptyList(), release.openStack(), "test-only pages stay closed")
    }

    @Test fun aReleaseBuildStillOpensMemberAndSkins() {
        val tools = AppRoute.Feature(Feature.TOOLS)
        assertEquals(listOf(tools, AppRoute.Member), LaunchArgs(listOf("--open", "member"), allowsTesting = false).openStack())
        assertEquals(listOf(tools, AppRoute.Member, AppRoute.Skins),
            LaunchArgs(listOf("--ui-testing", "--open", "skins"), allowsTesting = false).openStack())
    }

    @Test fun aDebugBuildKeepsTheUITests() {
        val debug = LaunchArgs(attack, allowsTesting = true)
        assertTrue(debug.testing)
        assertTrue(debug.demoMember)
        assertTrue(debug.has("--reset"))
    }
}
