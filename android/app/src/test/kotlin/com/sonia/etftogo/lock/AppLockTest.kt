package com.sonia.etftogo.lock

import com.sonia.etftogo.core.support.MemoryKeyValueStore
import kotlinx.coroutines.runBlocking
import java.time.Duration
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** App 上鎖's rules and state, as iPhone Tests/AppLockTests.swift checks them. */
class AppLockRulesTest {
    @Test fun onlySixPlainDigitsAreAPasscode() {
        assertTrue(Passcode.isValid("012345"))
        listOf("12345", "1234567", "12345a", "１２３４５６", "", "12 345").forEach { assertFalse(Passcode.isValid(it), it) }
    }

    @Test fun theHashMatchesOnlyTheSameCodeAndIsSalted() {
        val hash = PasscodeHash.make("123456")
        assertTrue(hash.matches("123456"))
        assertFalse(hash.matches("123457"))
        assertNotEquals(hash.digest, PasscodeHash.make("123456").digest, "a new salt each time")
        val salt = ByteArray(16) { it.toByte() }
        assertEquals(PasscodeHash.make("123456", salt).digest, PasscodeHash.make("123456", salt).digest)
        assertFalse(hash.digest.joinToString("").contains("123456"))
    }

    @Test fun fiveWrongTriesBlockForThirtySecondsAndLaterBlocksDouble() {
        val now = Instant.parse("2026-12-13T00:00:00Z")
        var b = PasscodeBackoff()
        repeat(4) { b = b.recordWrong(now).first }
        assertFalse(b.isBlocked(now))
        val (blocked, started) = b.recordWrong(now)
        assertTrue(started)
        assertEquals(Duration.ofSeconds(30), blocked.remaining(now))
        assertEquals(blocked to false, blocked.recordWrong(now), "wrong tries during a block do not count")
        assertEquals(Duration.ofSeconds(60), PasscodeBackoff.length(2))
        assertEquals(Duration.ofHours(1), PasscodeBackoff.length(20), "never more than an hour")
        // A clock set back never lengthens a block.
        assertEquals(Duration.ofSeconds(30), blocked.settle(now.minusSeconds(3600)).remaining(now.minusSeconds(3600)))
    }

    @Test fun theWaitReadsInSecondsAndMinutes() {
        assertEquals("30 秒", AppLockRules.waitText(Duration.ofMillis(29_200)))
        assertEquals("1 分 30 秒", AppLockRules.waitText(Duration.ofSeconds(90)))
        assertEquals("2 分鐘", AppLockRules.waitText(Duration.ofSeconds(120)))
        assertEquals("1 秒", AppLockRules.waitText(Duration.ZERO))
    }

    @Test fun shouldLock() {
        assertFalse(AppLockRules.shouldLock(false, true, null))
        assertTrue(AppLockRules.shouldLock(true, true, null))
        assertFalse(AppLockRules.shouldLock(true, false, null))
        assertFalse(AppLockRules.shouldLock(true, false, Duration.ofSeconds(60)))
        assertTrue(AppLockRules.shouldLock(true, false, Duration.ofSeconds(61)))
        assertTrue(AppLockRules.shouldLock(true, false, Duration.ofSeconds(-5)), "a clock set back locks")
    }

    @Test fun uiTestingIsUnlockedUnlessAskedToLock() {
        assertNull(AppLockRules.uiTestPasscode(listOf("--ui-testing")))
        assertEquals("123456", AppLockRules.uiTestPasscode(listOf("--ui-testing", "--lock")))
        assertNull(AppLockRules.uiTestPasscode(listOf("--lock")))
    }

    @Test fun aNewPasscodeIsEnteredTwiceAndChangingAsksForTheCurrentFirst() {
        var setup = PasscodeSetup.start(askingCurrent = false)
        assertEquals(PasscodeSetup.Step.NEW, setup.step)
        setup.enter("111111").also { setup = it.first; assertEquals(PasscodeSetup.Outcome.Next, it.second) }
        assertEquals(PasscodeSetup.Step.CONFIRM, setup.step)
        setup.enter("222222").also { setup = it.first; assertEquals(PasscodeSetup.Outcome.Mismatch, it.second) }
        assertEquals(PasscodeSetup.Step.NEW, setup.step, "two different entries start over")
        setup = setup.enter("333333").first
        assertEquals(PasscodeSetup.Outcome.Finished("333333"), setup.enter("333333").second)
        val change = PasscodeSetup.start(askingCurrent = true)
        assertEquals(PasscodeSetup.Step.CURRENT, change.step)
        assertEquals(PasscodeSetup.Step.NEW, change.currentAccepted().step)
    }
}

/** 圖案密碼 (快速登入), as iPhone Tests/AppLockTests.swift checks it. */
class LockPatternTest {
    @Test fun aPatternNeedsFourDifferentDotsOnTheGrid() {
        assertTrue(LockPattern.isValid(listOf(0, 1, 2, 5)))
        assertFalse(LockPattern.isValid(listOf(0, 1, 2)))
        assertFalse(LockPattern.isValid(listOf(0, 1, 2, 1)))
        assertFalse(LockPattern.isValid(listOf(0, 1, 2, 9)))
        assertEquals("0485", LockPattern.code(listOf(0, 4, 8, 5)))
    }

    @Test fun aLineStraightOverAnUnusedDotTakesItIn() {
        assertEquals(1, LockPattern.between(0, 2))
        assertEquals(4, LockPattern.between(0, 8))
        assertEquals(4, LockPattern.between(2, 6))
        assertEquals(4, LockPattern.between(1, 7))
        assertNull(LockPattern.between(0, 5))
        assertNull(LockPattern.between(0, 1))
        assertEquals(listOf(0, 1, 2), LockPattern.adding(2, listOf(0)))
        assertEquals(listOf(1, 0, 2), LockPattern.adding(2, listOf(1, 0)))
        assertEquals(listOf(0, 1), LockPattern.adding(1, listOf(0, 1)))
    }

    @Test fun uiTestsCanStartWithAPattern() {
        assertEquals(listOf(0, 1, 2, 5, 8), AppLockRules.uiTestPattern(listOf("--ui-testing", "--lock", "--lock-pattern")))
        assertNull(AppLockRules.uiTestPattern(listOf("--ui-testing", "--lock-pattern")))
    }
}

class AppLockStateTest {
    private val settings = MemoryKeyValueStore()

    /** No biometrics; the phone's owner always passes. */
    private object Stub : LockAuthenticator {
        override val biometry = LockBiometry.NONE
        override val ownerCheckAvailable = true
        override suspend fun biometrics(reason: String) = LockAuthResult.Failed("")
        override suspend fun owner(reason: String) = LockAuthResult.Success
    }

    private fun makeLock(vault: PasscodeVault = MemoryPasscodeVault()) = AppLock(vault, Stub, settings)

    @Test fun offByDefault() {
        val lock = makeLock()
        assertFalse(lock.isOn.value)
        lock.scene(LockScene.ACTIVE)
        lock.openingEnded(onboarding = false)
        assertFalse(lock.locked.value)
    }

    @Test fun turningOnStoresOnlyAHashAndAFlag() {
        val vault = MemoryPasscodeVault()
        val lock = makeLock(vault)
        lock.turnOn("123456")
        assertTrue(lock.isOn.value)
        assertTrue((vault.read() as VaultRead.Found).hash.matches("123456"))
        listOf(AppLock.onKey, AppLock.biometricKey, AppLock.backoffKey).forEach { assertFalse(settings.getString(it).orEmpty().contains("123456"), it) }
        assertEquals(AppLock.Check.RIGHT, lock.check("123456"))
        assertEquals(AppLock.Check.WRONG, lock.check("654321"))
    }

    @Test fun aColdLaunchLocksOnceTheOpeningHasGone() {
        val vault = MemoryPasscodeVault()
        makeLock(vault).turnOn("123456")
        val lock = makeLock(vault)
        lock.scene(LockScene.INACTIVE)
        lock.scene(LockScene.ACTIVE)
        assertFalse(lock.locked.value, "not while the opening plays")
        lock.openingEnded(onboarding = false)
        assertTrue(lock.locked.value)
        assertEquals(AppLock.Check.WRONG, lock.unlock("000000"))
        assertTrue(lock.locked.value)
        assertEquals(AppLock.Check.RIGHT, lock.unlock("123456"))
        assertFalse(lock.locked.value)
    }

    @Test fun anOpeningThatEndsBeforeTheAppIsInFrontLocksOnItsFirstActive() {
        val vault = MemoryPasscodeVault()
        makeLock(vault).turnOn("123456")
        val lock = makeLock(vault)
        lock.openingEnded(onboarding = false)
        assertFalse(lock.locked.value)
        lock.scene(LockScene.ACTIVE)
        assertTrue(lock.locked.value)
    }

    @Test fun onboardingIsNeverLocked() {
        val vault = MemoryPasscodeVault()
        makeLock(vault).turnOn("123456")
        val lock = makeLock(vault)
        lock.scene(LockScene.ACTIVE)
        lock.openingEnded(onboarding = true)
        assertFalse(lock.locked.value)
    }

    @Test fun returningLocksOnlyAfterAMinuteAway() {
        val lock = makeLock()
        lock.scene(LockScene.ACTIVE)
        lock.openingEnded(onboarding = false)
        lock.turnOn("123456")
        val start = Instant.parse("2026-12-13T00:00:00Z")
        lock.scene(LockScene.INACTIVE, start)
        lock.scene(LockScene.BACKGROUND, start)
        assertTrue(lock.covered.value, "the cover is up at once")
        lock.scene(LockScene.ACTIVE, start.plusSeconds(30))
        assertFalse(lock.locked.value, "30 s away")
        assertFalse(lock.covered.value)
        lock.scene(LockScene.INACTIVE, start.plusSeconds(100))
        lock.scene(LockScene.BACKGROUND, start.plusSeconds(100))
        lock.scene(LockScene.ACTIVE, start.plusSeconds(200))
        assertTrue(lock.locked.value, "100 s away")
    }

    @Test fun aWindowTheAppOpenedGetsFiveMinutesNotForever() {
        val lock = makeLock()
        lock.scene(LockScene.ACTIVE)
        lock.openingEnded(onboarding = false)
        lock.turnOn("123456")
        val start = Instant.parse("2026-12-13T00:00:00Z")
        // A file picker for 3 minutes: no cover behind it, and no lock on return.
        lock.expectSystemPrompt(start)
        lock.scene(LockScene.INACTIVE, start.plusSeconds(1))
        lock.scene(LockScene.BACKGROUND, start.plusSeconds(1))
        assertFalse(lock.covered.value, "no cover behind the picker")
        lock.scene(LockScene.ACTIVE, start.plusSeconds(181))
        assertFalse(lock.locked.value, "3 minutes in the picker")
        // Home from the picker and the phone left for an hour: the app locks when it is opened again.
        val later = start.plusSeconds(600)
        lock.expectSystemPrompt(later)
        lock.scene(LockScene.INACTIVE, later.plusSeconds(1))
        lock.scene(LockScene.BACKGROUND, later.plusSeconds(1))
        lock.scene(LockScene.ACTIVE, later.plusSeconds(3600))
        assertTrue(lock.locked.value, "an hour behind a picker")
    }

    @Test fun theCoverWaitsForTheFirstActive() {
        val vault = MemoryPasscodeVault()
        makeLock(vault).turnOn("123456")
        val lock = makeLock(vault)
        lock.scene(LockScene.INACTIVE)
        assertFalse(lock.covered.value, "a launch passes through inactive: no cover over the opening")
        lock.scene(LockScene.ACTIVE)
        lock.scene(LockScene.INACTIVE)
        assertTrue(lock.covered.value, "leaving for recents covers the screen")
        lock.scene(LockScene.ACTIVE)
        assertFalse(lock.covered.value)
    }

    @Test fun turningOffForgetsThePasscodeAndChangingReplacesIt() {
        val vault = MemoryPasscodeVault()
        val lock = makeLock(vault)
        lock.turnOn("123456")
        lock.change("987654")
        assertEquals(AppLock.Check.WRONG, lock.check("123456"))
        assertEquals(AppLock.Check.RIGHT, lock.check("987654"))
        lock.turnOff()
        assertFalse(lock.isOn.value)
        assertFalse(lock.biometricOn.value)
        assertEquals(VaultRead.Missing, vault.read())
    }

    @Test fun aBlockRefusesEvenTheRightCode() {
        val lock = makeLock()
        lock.turnOn("123456")
        val now = Instant.parse("2026-12-13T00:00:00Z")
        repeat(5) { assertEquals(AppLock.Check.WRONG, lock.check("000000", now)) }
        assertEquals(AppLock.Check.BLOCKED, lock.check("123456", now))
        assertEquals(AppLock.Check.RIGHT, lock.check("123456", now.plusSeconds(31)))
    }

    @Test fun theBackOffSurvivesARelaunch() {
        val vault = MemoryPasscodeVault()
        val now = Instant.now()
        makeLock(vault).apply { turnOn("123456"); repeat(5) { check("000000", now) } }
        assertTrue(makeLock(vault).backoff.value.isBlocked(now))
    }

    @Test fun aFlagWithoutItsHashIsOff() {
        // A phone restored from a backup carries the settings but not the Keystore-sealed hash.
        settings.putBool(AppLock.onKey, true)
        val lock = makeLock()
        lock.scene(LockScene.ACTIVE)
        lock.openingEnded(onboarding = false)
        assertFalse(lock.isOn.value)
        assertFalse(lock.locked.value)
    }

    @Test fun thePatternUnlocksAndSharesTheBackOff() {
        val patterns = MemoryPasscodeVault()
        val lock = AppLock(MemoryPasscodeVault(), Stub, settings, patternVault = patterns)
        assertTrue(runCatching { lock.setPattern(listOf(0, 1, 2, 5)) }.isFailure, "no pattern without the lock")
        lock.turnOn("123456")
        assertTrue(runCatching { lock.setPattern(listOf(0, 1)) }.isFailure, "too short")
        lock.setPattern(listOf(0, 1, 2, 5, 8))
        assertTrue(lock.patternOn.value)
        assertEquals(AppLock.Check.RIGHT, lock.checkPattern(listOf(0, 1, 2, 5, 8)))
        assertEquals(AppLock.Check.WRONG, lock.checkPattern(listOf(8, 5, 2, 1, 0)), "backwards is another pattern")
        assertEquals(AppLock.Check.RIGHT, lock.check("123456"), "the passcode still works")
        repeat(2) { lock.checkPattern(listOf(0, 3, 6, 7)) }
        repeat(3) { lock.check("000000") }
        assertEquals(AppLock.Check.BLOCKED, lock.checkPattern(listOf(0, 1, 2, 5, 8)), "wrong patterns and codes count together")
    }

    @Test fun thePatternGoesWithTheLockAndWithAForgottenPasscode() {
        val patterns = MemoryPasscodeVault()
        val lock = AppLock(MemoryPasscodeVault(), Stub, settings, patternVault = patterns)
        lock.turnOn("123456")
        lock.setPattern(listOf(0, 4, 8, 7))
        lock.reset("654321")
        assertFalse(lock.patternOn.value, "忘記密碼 turns the pattern off too")
        assertEquals(VaultRead.Missing, patterns.read())
        lock.setPattern(listOf(0, 4, 8, 7))
        lock.turnOff()
        assertFalse(lock.patternOn.value)
        assertEquals(VaultRead.Missing, patterns.read())
    }

    @Test fun aPatternFlagWithoutItsHashIsOff() {
        val vault = MemoryPasscodeVault()
        val patterns = MemoryPasscodeVault()
        AppLock(vault, Stub, settings, patternVault = patterns).apply { turnOn("123456"); setPattern(listOf(2, 4, 6, 7)) }
        patterns.remove()
        val restored = AppLock(vault, Stub, settings, patternVault = patterns)
        restored.scene(LockScene.ACTIVE)
        assertTrue(restored.isOn.value)
        assertFalse(restored.patternOn.value)
    }

    @Test fun aForgottenPasscodeIsReplacedAndUnlocks() = runBlocking {
        val vault = MemoryPasscodeVault()
        makeLock(vault).turnOn("123456")
        val lock = makeLock(vault)
        lock.scene(LockScene.ACTIVE)
        lock.openingEnded(onboarding = false)
        assertTrue(lock.locked.value)
        assertEquals(LockAuthResult.Success, lock.verifyOwner())
        lock.reset("222333")
        assertFalse(lock.locked.value)
        assertTrue(lock.isOn.value, "still locked next time, with the new code")
        assertEquals(AppLock.Check.RIGHT, lock.check("222333"))
    }

    @Test fun biometricsCannotBeTurnedOnWithoutThem() = runBlocking {
        val lock = makeLock()
        lock.turnOn("123456")
        assertIs<String>(lock.setBiometric(true))
        assertFalse(lock.biometricOn.value)
    }

    @Test fun biometricMessagesSayWhatHappened() {
        assertEquals("這支手機還沒有設定指紋。", BiometricAuthenticator.message(androidx.biometric.BiometricPrompt.ERROR_NO_BIOMETRICS, "指紋"))
        assertEquals("指紋失敗太多次，暫時無法使用，請先輸入密碼。", BiometricAuthenticator.message(androidx.biometric.BiometricPrompt.ERROR_LOCKOUT, "指紋"))
        assertEquals("這支手機沒有設定螢幕鎖定。", BiometricAuthenticator.message(androidx.biometric.BiometricPrompt.ERROR_NO_DEVICE_CREDENTIAL, ""))
        assertEquals("沒有通過驗證，請再試一次。", BiometricAuthenticator.message(androidx.biometric.BiometricPrompt.ERROR_TIMEOUT, "指紋"))
    }
}
