package com.sonia.etftogo.lock

import android.app.KeyguardManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import kotlinx.coroutines.suspendCancellableCoroutine
import java.lang.ref.WeakReference
import kotlin.coroutines.resume

/** The activity a prompt is shown over; `MainActivity` sets itself here while it exists. */
object LockHost {
    private var ref: WeakReference<FragmentActivity>? = null
    fun attach(activity: FragmentActivity) { ref = WeakReference(activity) }
    fun detach(activity: FragmentActivity) { if (ref?.get() === activity) ref = null }
    val activity: FragmentActivity? get() = ref?.get()
}

/**
 * The phone's biometrics and screen lock through AndroidX `BiometricPrompt` (iPhone `SystemAuthenticator`,
 * LocalAuthentication). Biometrics: `BIOMETRIC_WEAK` (the app lock guards a screen, no key is unlocked), with 「輸入密碼」
 * as the way back to the pad. The owner (忘記密碼): biometrics or the screen lock (`BIOMETRIC_WEAK | DEVICE_CREDENTIAL`,
 * the combination AndroidX supports from API 28; `DEVICE_CREDENTIAL` alone needs API 30).
 */
class BiometricAuthenticator(private val context: Context) : LockAuthenticator {
    override val biometry: LockBiometry
        get() {
            // As iPhone's biometryType: known also when nothing is enrolled yet (turning it on then says so).
            val status = BiometricManager.from(context).canAuthenticate(BIOMETRIC_WEAK)
            if (status == BiometricManager.BIOMETRIC_ERROR_NO_HARDWARE || status == BiometricManager.BIOMETRIC_ERROR_UNSUPPORTED) return LockBiometry.NONE
            val pm = context.packageManager
            val finger = pm.hasSystemFeature(PackageManager.FEATURE_FINGERPRINT)
            val face = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && pm.hasSystemFeature(PackageManager.FEATURE_FACE)
            val iris = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && pm.hasSystemFeature(PackageManager.FEATURE_IRIS)
            return when {
                finger && !face && !iris -> LockBiometry.FINGERPRINT
                face && !finger && !iris -> LockBiometry.FACE
                finger || face || iris -> LockBiometry.BIOMETRIC
                else -> LockBiometry.NONE
            }
        }

    override val ownerCheckAvailable: Boolean
        get() = context.getSystemService(KeyguardManager::class.java)?.isDeviceSecure == true

    override suspend fun biometrics(reason: String): LockAuthResult {
        val sensor = biometry.title.ifEmpty { "生物辨識" }
        when (BiometricManager.from(context).canAuthenticate(BIOMETRIC_WEAK)) {
            BiometricManager.BIOMETRIC_SUCCESS -> Unit
            BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED -> return LockAuthResult.Failed(message(BiometricPrompt.ERROR_NO_BIOMETRICS, sensor))
            else -> return LockAuthResult.Failed(message(BiometricPrompt.ERROR_HW_UNAVAILABLE, sensor))
        }
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle("存股獸")
            .setSubtitle(reason)
            .setAllowedAuthenticators(BIOMETRIC_WEAK)
            .setNegativeButtonText("輸入密碼")
            .build()
        return prompt(info, sensor)
    }

    override suspend fun owner(reason: String): LockAuthResult {
        if (!ownerCheckAvailable) return LockAuthResult.Failed(message(BiometricPrompt.ERROR_NO_DEVICE_CREDENTIAL, ""))
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle("存股獸")
            .setSubtitle(reason)
            .setAllowedAuthenticators(BIOMETRIC_WEAK or DEVICE_CREDENTIAL)
            .build()
        return prompt(info, biometry.title.ifEmpty { "生物辨識" })
    }

    private suspend fun prompt(info: BiometricPrompt.PromptInfo, sensor: String): LockAuthResult {
        val activity = LockHost.activity ?: return LockAuthResult.Failed("沒有通過驗證，請再試一次。")
        return suspendCancellableCoroutine { continuation ->
            val prompt = BiometricPrompt(activity, ContextCompat.getMainExecutor(activity), object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    if (continuation.isActive) continuation.resume(LockAuthResult.Success)
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    if (!continuation.isActive) return
                    continuation.resume(if (errorCode in cancelled) LockAuthResult.Cancelled else LockAuthResult.Failed(message(errorCode, sensor)))
                }
                // onAuthenticationFailed: one wrong finger; the prompt stays up and says so itself.
            })
            continuation.invokeOnCancellation { runCatching { prompt.cancelAuthentication() } }
            try {
                prompt.authenticate(info)
            } catch (_: Exception) {
                if (continuation.isActive) continuation.resume(LockAuthResult.Failed("沒有通過驗證，請再試一次。"))
            }
        }
    }

    companion object {
        private val cancelled = setOf(BiometricPrompt.ERROR_USER_CANCELED, BiometricPrompt.ERROR_NEGATIVE_BUTTON, BiometricPrompt.ERROR_CANCELED)

        /** iPhone `SystemAuthenticator.message`, in Android's words ("iPhone" → 手機, 密碼 → 螢幕鎖定). */
        fun message(code: Int, sensor: String): String {
            val name = sensor.ifEmpty { "生物辨識" }
            return when (code) {
                BiometricPrompt.ERROR_NO_BIOMETRICS -> "這支手機還沒有設定$name。"
                BiometricPrompt.ERROR_HW_UNAVAILABLE, BiometricPrompt.ERROR_HW_NOT_PRESENT -> "現在無法使用$name。"
                BiometricPrompt.ERROR_LOCKOUT, BiometricPrompt.ERROR_LOCKOUT_PERMANENT -> "${name}失敗太多次，暫時無法使用，請先輸入密碼。"
                BiometricPrompt.ERROR_NO_DEVICE_CREDENTIAL -> "這支手機沒有設定螢幕鎖定。"
                else -> "沒有通過驗證，請再試一次。"
            }
        }
    }
}
