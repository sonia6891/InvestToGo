package com.sonia.etftogo.lock

import com.sonia.etftogo.account.SessionCipher
import com.sonia.etftogo.core.support.CoreJson
import com.sonia.etftogo.core.support.KeyValueStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.time.Duration
import java.time.Instant

// App 上鎖 (iPhone App/Lock/AppLock.swift): the lock's state, the vault that holds the passcode's hash, and the
// phone's biometrics and screen lock (BiometricPrompt, `lock/BiometricAuthenticator.kt`). Nothing here touches the network.

/** The phone's biometric sensor, by what Android says it has (iPhone `LockBiometry`: Face ID / Touch ID). */
enum class LockBiometry(val title: String) {
    NONE(""),
    FINGERPRINT("指紋"),
    FACE("臉部辨識"),
    /** More than one kind, or one Android does not name. */
    BIOMETRIC("生物辨識"),
}

sealed class LockAuthResult {
    data object Success : LockAuthResult()
    /** Cancelled, or 「輸入密碼」 chosen instead: nothing to say. */
    data object Cancelled : LockAuthResult()
    /** Failed or not possible, with the reason to show. */
    data class Failed(val message: String) : LockAuthResult()
}

/** Biometrics, and the phone's owner (biometrics or the screen lock) for 忘記密碼 (iPhone `LockAuthenticator`). */
interface LockAuthenticator {
    val biometry: LockBiometry
    /** The phone has a screen lock, so the owner can be asked for when the app passcode is forgotten. */
    val ownerCheckAvailable: Boolean
    suspend fun biometrics(reason: String): LockAuthResult
    suspend fun owner(reason: String): LockAuthResult
}

/** UI tests (`--ui-testing`): no biometrics, and no phone owner to ask. */
object UITestAuthenticator : LockAuthenticator {
    override val biometry = LockBiometry.NONE
    override val ownerCheckAvailable = true
    override suspend fun biometrics(reason: String) = LockAuthResult.Failed("UI 測試不使用生物辨識。")
    override suspend fun owner(reason: String) = LockAuthResult.Failed("UI 測試無法確認手機的主人。")
}

sealed class VaultRead {
    data class Found(val hash: PasscodeHash) : VaultRead()
    data object Missing : VaultRead()
    /** The vault cannot be read now: the lock keeps its state. */
    data object Unreadable : VaultRead()
}

/** Where the passcode's hash is kept (iPhone `PasscodeVault`). */
interface PasscodeVault {
    fun read(): VaultRead
    fun save(hash: PasscodeHash)
    fun remove()
}

/** UI tests and unit tests: nothing on disk. */
class MemoryPasscodeVault(private var hash: PasscodeHash? = null) : PasscodeVault {
    override fun read(): VaultRead = hash?.let { VaultRead.Found(it) } ?: VaultRead.Missing
    override fun save(hash: PasscodeHash) { this.hash = hash }
    override fun remove() { hash = null }
}

/**
 * The hash in one file sealed with a key that never leaves the Android Keystore (`KeystoreCipher`), in
 * `noBackupFilesDir`: never in Google's backup or a device transfer, never in the app's own backup file (iPhone: the
 * Keychain, `WhenUnlockedThisDeviceOnly`). A file the key cannot open (the key is gone) reads as missing, so the lock
 * turns off rather than locking the records away for good.
 */
class FilePasscodeVault(private val file: File, private val cipher: SessionCipher) : PasscodeVault {
    override fun read(): VaultRead {
        if (!file.exists()) return VaultRead.Missing
        val sealed = try { file.readBytes() } catch (_: Exception) { return VaultRead.Unreadable }
        return try {
            VaultRead.Found(CoreJson.json.decodeFromString(PasscodeHash.serializer(), String(cipher.open(sealed))))
        } catch (_: Exception) {
            VaultRead.Missing
        }
    }

    override fun save(hash: PasscodeHash) {
        val sealed = cipher.seal(CoreJson.json.encodeToString(PasscodeHash.serializer(), hash).toByteArray())
        file.parentFile?.mkdirs()
        val temp = File(file.parentFile, file.name + ".tmp")
        temp.writeBytes(sealed)
        Files.move(temp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
    }

    override fun remove() { file.delete() }
}

/** The app's place in the foreground (iPhone `ScenePhase`): Android `ON_START`/`ON_RESUME` = active, `ON_PAUSE` = inactive, `ON_STOP` = background. */
enum class LockScene { ACTIVE, INACTIVE, BACKGROUND }

/**
 * The lock (iPhone `AppLock`). `isOn` is a flag in the settings (it says only that the lock is on); the passcode lives
 * only as a hash in the vault, and the lock counts as on only while both are there: a phone restored from a backup
 * carries the flag but not the vault, and then the lock is off. Nothing here is part of the app's backup file or the
 * cloud sync (`SyncSettings.neverSynced`), so importing one never carries or changes the lock.
 *
 * It locks on every cold launch once the opening has gone ([openingEnded]), and on a return from the background after
 * more than 60 s; with the lock on, a cover hides the screen as the app leaves the front. Onboarding is never locked.
 */
class AppLock(
    private val vault: PasscodeVault,
    val authenticator: LockAuthenticator,
    private val settings: KeyValueStore,
    private val clock: () -> Instant = Instant::now,
    /** 快速登入's 圖案密碼, kept like the passcode in a vault of its own. */
    private val patternVault: PasscodeVault = MemoryPasscodeVault(),
) {
    private val _isOn = MutableStateFlow(settings.getBool(onKey))
    val isOn: StateFlow<Boolean> = _isOn.asStateFlow()
    private val _biometricOn = MutableStateFlow(settings.getBool(biometricKey))
    /** 用指紋解鎖 (iPhone `faceIDOn`). */
    val biometricOn: StateFlow<Boolean> = _biometricOn.asStateFlow()
    private val _patternOn = MutableStateFlow(settings.getBool(onKey) && settings.getBool(patternKey))
    /** 圖案密碼 (快速登入): the lock screen asks for the pattern first; 「改用密碼」 still takes the passcode. */
    val patternOn: StateFlow<Boolean> = _patternOn.asStateFlow()
    private val _locked = MutableStateFlow(false)
    val locked: StateFlow<Boolean> = _locked.asStateFlow()
    private val _covered = MutableStateFlow(false)
    val covered: StateFlow<Boolean> = _covered.asStateFlow()
    private val _backoff = MutableStateFlow(readBackoff().settle(clock()))
    val backoff: StateFlow<PasscodeBackoff> = _backoff.asStateFlow()
    private val _biometry = MutableStateFlow(authenticator.biometry)
    val biometry: StateFlow<LockBiometry> = _biometry.asStateFlow()
    private val _active = MutableStateFlow(false)
    /** The app is in front (the lock screen's biometric prompt waits for it). */
    val active: StateFlow<Boolean> = _active.asStateFlow()
    private val _released = MutableStateFlow(!settings.getBool(onKey))
    /**
     * The app's own screens may be drawn (iPhone `lobbyReleased`): with the lock on, not until the cold launch has been
     * decided, so the lobby never shows for a frame before the lock screen does.
     */
    val released: StateFlow<Boolean> = _released.asStateFlow()
    private val _lockCount = MutableStateFlow(0)
    /** Counts the times the app has locked, so the lock screen opens biometrics by itself once each time. */
    val lockCount: StateFlow<Int> = _lockCount.asStateFlow()

    private var cachedHash: PasscodeHash? = null
    private var cachedPattern: PasscodeHash? = null
    private var coldPending = true
    private var openingDone = false
    private var phase: LockScene? = null
    private var awaySince: Instant? = null
    /** The app went to the background under a window of its own (a picker, a prompt): see [PROMPT_GRACE]. */
    private var awayInPrompt = false
    /** A biometric or screen-lock prompt is up: the activity may pause under it, which is not leaving the app. */
    private var authenticating = false
    /**
     * A system window the app itself opened (a permission request, a file or photo picker, Google sign-in, a Play
     * purchase) is expected until then: the app pausing or stopping under it is not leaving it, so no cover flashes
     * behind it and the time spent there does not count as away (iPhone `expectSystemPrompt`).
     */
    private var promptUntil: Instant? = null

    /** Called right before the app opens a system window of its own (see [promptUntil]). */
    fun expectSystemPrompt(now: Instant = clock(), within: Duration = Duration.ofSeconds(10)) {
        promptUntil = now.plus(within)
    }

    private fun promptUp(now: Instant): Boolean = promptUntil?.let { now.isBefore(it) } ?: false

    // MARK: Launch and the scene

    /**
     * The opening has gone, or there was none: a cold launch locks now (with the lock on). [onboarding]: the
     * first-launch flow is showing, which is never locked.
     */
    fun openingEnded(onboarding: Boolean) {
        if (!coldPending) return
        openingDone = true
        if (onboarding) { coldPending = false; _released.value = true; return }
        // In front now: decide at once; otherwise the next ACTIVE does.
        if (_active.value) decideColdLaunch()
    }

    fun scene(new: LockScene, now: Instant = clock()) {
        val previous = phase
        phase = new
        when (new) {
            LockScene.BACKGROUND -> {
                _active.value = false
                // The screen-lock prompt is an activity of its own on older Android, and so are pickers and the Play
                // purchase screen: under them the app has not left.
                val staying = authenticating || promptUp(now)
                // The time still counts: someone can go Home from the picker and leave the phone, and Android tells
                // the app nothing more until it is back (unlike the iPhone, whose pickers never take it to the
                // background). It only gets longer than a minute, so choosing a file does not lock the app.
                if (awaySince == null) { awaySince = now; awayInPrompt = staying }
                if (_isOn.value && !staying) _covered.value = true
            }
            LockScene.INACTIVE -> {
                _active.value = false
                if (_isOn.value && previous == LockScene.ACTIVE && !authenticating && !promptUp(now)) _covered.value = true
            }
            LockScene.ACTIVE -> {
                promptUntil = null
                refresh()
                if (coldPending) {
                    if (openingDone) decideColdLaunch()
                } else {
                    val away = awaySince
                    if (away != null) {
                        val span = Duration.between(away, now)
                        val grace = awayInPrompt && !span.isNegative && span <= PROMPT_GRACE
                        if (!grace && AppLockRules.shouldLock(_isOn.value, false, span)) lock()
                    }
                }
                awaySince = null
                awayInPrompt = false
                _covered.value = false
                _active.value = true
            }
        }
    }

    private fun decideColdLaunch() {
        coldPending = false
        refresh()
        if (AppLockRules.shouldLock(_isOn.value, true, null)) lock()
        _released.value = true
    }

    private fun lock() {
        if (_locked.value) return
        _locked.value = true
        _lockCount.value += 1
    }

    /** The flag without its hash (a phone restored from a backup) is off. Biometrics' availability may have changed. */
    private fun refresh() {
        _isOn.value = settings.getBool(onKey)
        _biometricOn.value = settings.getBool(biometricKey)
        _patternOn.value = _isOn.value && settings.getBool(patternKey)
        _biometry.value = authenticator.biometry
        if (!_isOn.value) return
        if (vault.read() == VaultRead.Missing) {
            cachedHash = null
            setFlags(on = false, biometric = false)
            setPatternFlag(false)
            return
        }
        if (_patternOn.value && patternVault.read() == VaultRead.Missing) {
            cachedPattern = null
            setPatternFlag(false)
        }
    }

    private fun setPatternFlag(on: Boolean) {
        settings.putBool(patternKey, on)
        _patternOn.value = on
    }

    private fun setFlags(on: Boolean, biometric: Boolean) {
        settings.putBool(onKey, on)
        settings.putBool(biometricKey, biometric)
        _isOn.value = on
        _biometricOn.value = biometric
    }

    // MARK: Checking

    enum class Check { RIGHT, WRONG, BLOCKED }

    /** Checks a passcode against the stored hash, with the back-off: during a block nothing is checked. */
    fun check(code: String, now: Instant = clock()): Check {
        if (_backoff.value.isBlocked(now)) return Check.BLOCKED
        val hash = storedHash() ?: return Check.WRONG
        if (hash.matches(code)) {
            saveBackoff(PasscodeBackoff())
            return Check.RIGHT
        }
        saveBackoff(_backoff.value.recordWrong(now).first)
        return Check.WRONG
    }

    /**
     * Checks a 圖案密碼 against its hash, with the same back-off as the passcode (a wrong pattern counts as a wrong try).
     * A line through fewer than four dots is not a try: the screen says so and nothing is counted.
     */
    fun checkPattern(dots: List<Int>, now: Instant = clock()): Check {
        if (_backoff.value.isBlocked(now)) return Check.BLOCKED
        val hash = (if (_patternOn.value) storedPattern() else null) ?: return Check.WRONG
        if (hash.matches(LockPattern.code(dots))) {
            saveBackoff(PasscodeBackoff())
            return Check.RIGHT
        }
        saveBackoff(_backoff.value.recordWrong(now).first)
        return Check.WRONG
    }

    /** The lock screen's 圖案密碼. */
    fun unlockPattern(dots: List<Int>): Check = checkPattern(dots).also { if (it == Check.RIGHT) unlocked() }

    /** The lock screen's passcode. */
    fun unlock(code: String): Check = check(code).also { if (it == Check.RIGHT) unlocked() }

    /** The lock screen's biometrics. */
    suspend fun unlockWithBiometrics(): LockAuthResult =
        biometricCheck("解鎖存股獸").also { if (it == LockAuthResult.Success) unlocked() }

    /** Biometrics in place of the passcode (also during a block); a success starts the back-off over. */
    suspend fun biometricCheck(reason: String): LockAuthResult {
        if (!_biometricOn.value) return LockAuthResult.Cancelled
        val result = authenticate { authenticator.biometrics(reason) }
        if (result == LockAuthResult.Success) saveBackoff(PasscodeBackoff())
        return result
    }

    /** 忘記密碼: the phone's owner, by biometrics or the screen lock. */
    suspend fun verifyOwner(): LockAuthResult =
        authenticate { authenticator.owner("確認你是這支手機的主人，就能設定新的 App 密碼") }

    private suspend fun authenticate(body: suspend () -> LockAuthResult): LockAuthResult {
        authenticating = true
        return try { body() } finally { authenticating = false }
    }

    private fun unlocked() {
        saveBackoff(PasscodeBackoff())
        _locked.value = false
    }

    private fun storedPattern(): PasscodeHash? {
        cachedPattern?.let { return it }
        val found = patternVault.read() as? VaultRead.Found ?: return null
        cachedPattern = found.hash
        return found.hash
    }

    private fun storedHash(): PasscodeHash? {
        cachedHash?.let { return it }
        val found = vault.read() as? VaultRead.Found ?: return null
        cachedHash = found.hash
        return found.hash
    }

    private fun readBackoff(): PasscodeBackoff =
        settings.getString(backoffKey)?.let { runCatching { CoreJson.json.decodeFromString(PasscodeBackoff.serializer(), it) }.getOrNull() } ?: PasscodeBackoff()

    private fun saveBackoff(value: PasscodeBackoff) {
        _backoff.value = value
        settings.putString(backoffKey, CoreJson.json.encodeToString(PasscodeBackoff.serializer(), value))
    }

    // MARK: Settings

    fun turnOn(passcode: String) {
        store(passcode)
        saveBackoff(PasscodeBackoff())
        setFlags(on = true, biometric = false)
    }

    fun change(passcode: String) = store(passcode)

    /**
     * After 忘記密碼: the new passcode, and the app opens. The records stay as they are. A 圖案密碼 goes off with it;
     * it can be set again in 快速登入.
     */
    fun reset(passcode: String) {
        store(passcode)
        setFlags(on = true, biometric = _biometricOn.value)
        turnOffPattern()
        unlocked()
    }

    fun turnOff() {
        runCatching { vault.remove() }
        cachedHash = null
        turnOffPattern()
        saveBackoff(PasscodeBackoff())
        setFlags(on = false, biometric = false)
    }

    /**
     * 用指紋解鎖. Turning it on asks for biometrics once. A message when it could not be turned on.
     */
    suspend fun setBiometric(on: Boolean): String? {
        if (!on) { setFlags(_isOn.value, false); return null }
        if (!_isOn.value) return null
        val result = authenticate { authenticator.biometrics("開啟後，就能用${_biometry.value.title}解鎖存股獸") }
        _biometry.value = authenticator.biometry
        return when (result) {
            LockAuthResult.Success -> { setFlags(true, true); null }
            LockAuthResult.Cancelled -> null
            is LockAuthResult.Failed -> result.message
        }
    }

    /** 快速登入 › 圖案密碼: a new pattern (drawn twice), only while the lock is on. */
    fun setPattern(dots: List<Int>) {
        require(_isOn.value && LockPattern.isValid(dots)) { "not a pattern" }
        val hash = PasscodeHash.make(LockPattern.code(dots))
        patternVault.save(hash)
        cachedPattern = hash
        setPatternFlag(true)
    }

    fun turnOffPattern() {
        runCatching { patternVault.remove() }
        cachedPattern = null
        setPatternFlag(false)
    }

    private fun store(passcode: String) {
        require(Passcode.isValid(passcode)) { "not a passcode" }
        val hash = PasscodeHash.make(passcode)
        vault.save(hash)
        cachedHash = hash
    }

    companion object {
        /** iPhone `AppLock.onKey`, `faceIDKey`, `backoffKey` (never synced: `SyncSettings.neverSynced`). */
        const val onKey = "appLock.on"
        const val biometricKey = "appLock.faceID"
        const val backoffKey = "appLock.backoff"
        /** iPhone `AppLock.patternKey` (never synced). */
        const val patternKey = "appLock.pattern"
        /**
         * How long the app may stay in the background under a window it opened itself (a file or photo picker, Google
         * sign-in, a Play purchase) before coming back asks for the passcode: longer than the one-minute rule, so
         * looking for a file does not lock the app, but never unlimited.
         */
        val PROMPT_GRACE: Duration = Duration.ofMinutes(5)
    }
}

/** Opens a system window of the app's own (a picker, a permission request) without the lock taking it for leaving. */
fun <I> androidx.activity.result.ActivityResultLauncher<I>.launchExpecting(lock: AppLock, input: I) {
    lock.expectSystemPrompt()
    launch(input)
}
