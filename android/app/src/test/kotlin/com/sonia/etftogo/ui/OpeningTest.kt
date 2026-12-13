package com.sonia.etftogo.ui

import com.sonia.etftogo.ui.design.AppSkins
import com.sonia.etftogo.ui.design.SkinMotion
import com.sonia.etftogo.ui.mascot.MascotClipName
import com.sonia.etftogo.ui.mascot.MascotClipPack
import com.sonia.etftogo.ui.mascot.MascotPose
import com.sonia.etftogo.ui.mascot.MascotReel
import com.sonia.etftogo.ui.mascot.MascotSpot
import com.sonia.etftogo.ui.opening.Onboarding
import com.sonia.etftogo.ui.opening.Opening
import com.sonia.etftogo.ui.opening.OpeningPlay
import com.sonia.etftogo.ui.opening.OpeningPose
import com.sonia.etftogo.ui.opening.OpeningStep
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** iPhone OpeningTests / MascotReelTests / OnboardingTests, on the ported pure logic. */
class OpeningTest {
    private val gold = SkinMotion.of(AppSkins.named("blackgold"))
    private val voxel = SkinMotion.of(AppSkins.named("voxel"))

    @Test
    fun theTimelineAndItsSteps() {
        assertEquals(3.0, Opening.length)
        assertEquals(OpeningStep.RING, Opening.step(0.1, false))
        assertEquals(OpeningStep.DOLLAR, Opening.step(0.5, false))
        assertEquals(OpeningStep.LINE, Opening.step(2.7, false))
        assertEquals(OpeningStep.DONE, Opening.step(3.0, false))
        assertEquals(OpeningStep.DONE, Opening.step(0.0, true))
    }

    @Test
    fun theLandingIsAt091OrTheNextPixelStep() {
        assertEquals(0.91, Opening.landing(gold), 1e-9)
        assertEquals(1.0, Opening.landing(voxel), 1e-9)
    }

    @Test
    fun whenItPlays() {
        assertEquals(OpeningPlay.ANIMATED, Opening.play(firstLaunch = true, testing = false, forced = false, playedToday = false))
        assertEquals(OpeningPlay.OFF, Opening.play(firstLaunch = false, testing = false, forced = false, playedToday = true))
        assertEquals(OpeningPlay.ANIMATED, Opening.play(firstLaunch = true, testing = false, forced = false, playedToday = true))
        assertEquals(OpeningPlay.STILL, Opening.play(firstLaunch = true, testing = true, forced = false, playedToday = false))
        assertEquals(OpeningPlay.OFF, Opening.play(firstLaunch = false, testing = true, forced = false, playedToday = false))
        assertEquals(OpeningPlay.ANIMATED, Opening.play(firstLaunch = false, testing = true, forced = true, playedToday = true))
    }

    @Test
    fun thePoses() {
        val start = OpeningPose.at(0.0, gold)
        assertEquals(0.0, start.ringOpacity)
        assertEquals(1.0, start.dollarDrop, 1e-9)
        assertEquals(0.0, OpeningPose.at(0.4 + 0.75 * Opening.fallShare, gold).dollarDrop, 1e-9)
        assertEquals(OpeningPose.final, OpeningPose.at(3.0, gold))
        // No bounce never passes 1.
        assertTrue((0..100).all { Opening.settle(it / 100.0, 0.0) <= 1.0 })
        assertEquals(0.0, Opening.settle(0.0, 0.5)); assertEquals(1.0, Opening.settle(1.0, 0.5))
        // Sketch draws its rays on; the others show them whole.
        assertEquals(1.0, OpeningPose.at(1.0, gold).raysSweep)
        assertTrue(OpeningPose.at(1.0, SkinMotion.of(AppSkins.named("sketch"))).raysSweep < 1.0)
    }

    @Test
    fun theReelCyclesThroughItsClips() {
        assertEquals(MascotSpot.home, MascotReel.at(0.0))
        assertEquals(MascotSpot(MascotClipName.IDLE, 30), MascotReel.at(1.0))
        assertEquals(MascotSpot(MascotClipName.HOP, 0), MascotReel.at(4.0))
        assertEquals(60 * 7 + 84 + 40 + 110, MascotReel.length)
        assertEquals(MascotSpot.home, MascotReel.at(MascotReel.cycle))
        assertEquals(MascotSpot.home, MascotReel.at(Double.NaN))
    }

    @Test
    fun theFlatMascotBreathesAndHops() {
        assertEquals(MascotPose.still, MascotPose())
        assertEquals(0f, MascotPose.at(1.0).lift)
        assertTrue(MascotPose.at(3.7 + 0.9 * 0.475).lift > 20f)
    }

    @Test
    fun aPackedClipReadsItsFrames() {
        val frames = listOf(byteArrayOf(1, 2, 3), byteArrayOf(4, 5))
        val header = "MCL1".toByteArray() + byteArrayOf(30, 0, 2, 0) + byteArrayOf(3, 0, 0, 0) + byteArrayOf(2, 0, 0, 0)
        val pack = assertNotNull(MascotClipPack.parse(header + frames[0] + frames[1]))
        assertEquals(30, pack.fps); assertEquals(2, pack.count)
        assertEquals(frames[1].toList(), pack.frameBytes(1)!!.toList())
        assertNull(pack.frameBytes(2))
        assertNull(MascotClipPack.parse("NOPE".toByteArray() + ByteArray(8)))
        assertNull(MascotClipPack.parse(header + frames[0]))
    }

    @Test
    fun theShippedClipsAreWhatTheReelExpects() {
        val dir = generateSequence(File("").absoluteFile) { it.parentFile }.map { File(it, "App/Resources/Mascot3D") }.firstOrNull { it.isDirectory }
            ?: return
        for (clip in MascotClipName.entries) {
            val pack = assertNotNull(MascotClipPack.parse(File(dir, "mascot-${clip.raw}.clip").readBytes()))
            assertEquals(MascotReel.frames(clip), pack.count, clip.raw)
            assertEquals(30, pack.fps)
        }
    }

    @Test
    fun onboardingHelpers() {
        assertEquals("STEP×02", Onboarding.stepLabel(2))
        assertEquals("00919", Onboarding.typedCode(" 00919 "))
        assertEquals("00631L", Onboarding.typedCode("00631l"))
        assertNull(Onboarding.typedCode("  "))
        assertEquals(1, Onboarding.startPage(null)); assertEquals(4, Onboarding.startPage(9))
        assertEquals(listOf(3, 4, 5, 6, 7, 8, 9), Onboarding.days)
    }
}
