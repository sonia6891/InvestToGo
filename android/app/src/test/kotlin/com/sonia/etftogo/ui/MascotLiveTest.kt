package com.sonia.etftogo.ui

import com.sonia.etftogo.ui.mascot.MascotDirector
import com.sonia.etftogo.ui.mascot.MascotLiveCamera
import com.sonia.etftogo.ui.mascot.MascotLiveHit
import com.sonia.etftogo.ui.mascot.MascotLivePose
import com.sonia.etftogo.ui.mascot.MascotLiveSpec
import com.sonia.etftogo.ui.mascot.MascotSpin
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The real-time 3D mascot (使用者 2026-12-13), as the approved preview page design/mascot/v2/realtime/lobby3d.html. */
class MascotLiveTest {
    private val durations = mapOf("idle" to 2.0, "wave" to 2.8, "hop" to 1.3, "turn" to 3.6, "think" to 3.0, "lookaround" to 3.2, "cheer" to 2.4)

    @Test fun theModelHasTheSevenNamedClips() {
        val glb = File("src/main/assets/${MascotLiveSpec.asset}")
        assertTrue(glb.exists(), "the GLB is in the app's assets")
        val bytes = glb.readBytes()
        val b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(0x46546C67, b.getInt(0), "a binary glTF")
        val jsonLength = b.getInt(12)
        val json = String(bytes, 20, jsonLength)
        for (name in listOf(MascotLiveSpec.idle) + MascotLiveSpec.actions) assertTrue("\"name\":\"$name\"" in json.replace(" ", ""), "clip $name")
    }

    @Test fun pageNumbers() {
        assertEquals(listOf("wave", "hop", "turn", "think", "lookaround", "cheer"), MascotLiveSpec.actions)
        assertEquals(listOf("wave", "hop"), MascotLiveSpec.tap)
        assertEquals(5.0, MascotLiveSpec.returnAfter)
        assertEquals(0.3, MascotLiveSpec.fade)
        // A full swipe across a 400 dp phone is about one turn.
        assertEquals(1.0, 400 * 1.15 * MascotLiveSpec.radiansPerDp(400f) / (2 * PI), 1e-9)
        assertEquals(MascotLiveSpec.radiansPerDp(320f), MascotLiveSpec.radiansPerDp(200f))
        assertEquals(MascotLiveSpec.radiansPerDp(520f), MascotLiveSpec.radiansPerDp(900f))
    }

    @Test fun lensGivesThePagesFieldOfView() {
        val fov = 2 * Math.toDegrees(atan(MascotLiveCamera.filmHeight / 2 / MascotLiveCamera.focalLength))
        assertEquals(26.0, fov, 1e-9)
    }

    @Test fun dragSpinsAndFlingSlowsDown() {
        val spin = MascotSpin()
        spin.press(0.0)
        spin.drag(50f, 0.05, 400f)
        spin.drag(50f, 0.1, 400f)
        assertEquals(100 * MascotLiveSpec.radiansPerDp(400f), spin.angle, 1e-9)
        spin.release(0.11)
        assertTrue(spin.velocity > 0)
        val v = spin.velocity
        spin.step(0.1, 0.21)
        assertTrue(spin.velocity in 0.0..v, "slows down")
    }

    @Test fun heldStillBeforeLettingGoFlingsNothing() {
        val spin = MascotSpin()
        spin.press(0.0)
        spin.drag(80f, 0.05, 400f)
        spin.release(0.5)
        assertEquals(0.0, spin.velocity)
    }

    @Test fun flingIsCapped() {
        val spin = MascotSpin()
        spin.press(0.0)
        spin.drag(400f, 0.001, 400f)
        spin.release(0.002)
        assertEquals(MascotLiveSpec.maxSpin, spin.velocity)
    }

    @Test fun turnsBackToTheNearestFrontFiveSecondsAfterLettingGo() {
        val spin = MascotSpin()
        spin.press(0.0)
        spin.drag(1.5f / MascotLiveSpec.radiansPerDp(400f).toFloat(), 1.0, 400f) // about 86 degrees
        spin.release(2.0)
        val turned = spin.angle
        var t = 2.0
        while (t < 6.9) { t += 1.0 / 60; spin.step(1.0 / 60, t) }
        assertEquals(turned, spin.angle, 1e-9, "stays put for 5 s")
        while (t < 14.0) { t += 1.0 / 60; spin.step(1.0 / 60, t) }
        assertEquals(0.0, spin.angle, 1e-3)
        // Past half a turn it goes on to the next front, not back the long way.
        val far = MascotSpin()
        far.press(0.0); far.drag((1.6 * PI / MascotLiveSpec.radiansPerDp(400f)).toFloat(), 1.0, 400f); far.release(2.0)
        t = 2.0
        while (t < 16.0) { t += 1.0 / 60; far.step(1.0 / 60, t) }
        assertEquals(2 * PI, far.angle, 1e-3)
    }

    @Test fun idlesThenPlaysAnActionAndBlends() {
        val d = MascotDirector(durations, Random(1))
        d.update(1.0)
        assertNull(d.current)
        assertEquals("idle", d.pose(1.0).clip)
        assertEquals(1.0, d.pose(1.0).time, 1e-9)
        d.update(MascotLiveSpec.firstAction)
        val action = assertNotNull(d.current)
        assertTrue(action in MascotLiveSpec.actions)
        val mid = d.pose(MascotLiveSpec.firstAction + 0.15)
        assertEquals(action, mid.clip)
        assertEquals("idle", mid.from)
        assertEquals(0.5, mid.weight, 1e-9)
        assertNull(d.pose(MascotLiveSpec.firstAction + 0.31).from, "blend done after 0.3 s")
    }

    @Test fun actionRunsOutBackToIdleAndWaitsFourToEightSeconds() {
        val d = MascotDirector(durations, Random(2))
        d.update(2.5)
        val action = d.current!!
        val end = 2.5 + durations.getValue(action) + 1e-9
        d.update(end - 0.01)
        assertEquals(action, d.current)
        d.update(end)
        assertNull(d.current)
        assertTrue(d.nextAutoAt - end in 4.0..8.0)
        // The clip being left holds its last frame while idle fades in.
        val p = d.pose(end + 0.1)
        assertEquals("idle", p.clip); assertEquals(action, p.from); assertEquals(durations.getValue(action), p.fromTime, 1e-6)
    }

    @Test fun neverTheSameActionTwiceRunning() {
        val d = MascotDirector(durations, Random(3))
        var t = 0.0
        var last: String? = null
        repeat(40) {
            while (d.current == null) { t += 0.1; d.update(t) }
            val now = d.current!!
            assertTrue(now != last, "$now twice")
            last = now
            while (d.current != null) { t += 0.1; d.update(t) }
        }
    }

    @Test fun tapPlaysWaveOrHopAndHoldsOffAutoWhileDragging() {
        val d = MascotDirector(durations, Random(4))
        d.tap(1.0)
        assertTrue(d.current in MascotLiveSpec.tap)
        val e = MascotDirector(durations, Random(5))
        e.update(10.0, allowAuto = false)
        assertNull(e.current)
    }

    @Test fun idleLoops() {
        val d = MascotDirector(durations, Random(6))
        assertEquals(0.5, d.pose(2.5).time, 1e-9)
        assertEquals(MascotLivePose.home, MascotLivePose("idle", 0.0))
    }

    @Test fun tapAreaIsTheBody() {
        assertTrue(MascotLiveHit.contains(0.5f, 0.6f))
        assertTrue(!MascotLiveHit.contains(0.05f, 0.6f))
        assertTrue(!MascotLiveHit.contains(0.5f, 0.02f))
        assertTrue(abs(MascotLiveCamera.viewHeight * MascotLiveCamera.heightShare - 1) < 1e-9)
    }
}
