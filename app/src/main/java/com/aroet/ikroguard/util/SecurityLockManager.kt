package com.aroet.ikroguard.util

import android.content.Context
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity

/** Fingerprint / face / PIN / pattern verification built on androidx.biometric. */
object SecurityLockManager {

    // BIOMETRIC_WEAK | DEVICE_CREDENTIAL works on every supported Android version (API 24+),
    // unlike BIOMETRIC_STRONG | DEVICE_CREDENTIAL which is rejected on Android 9-10.
    private const val AUTHENTICATORS =
        BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL

    /** True when the device has a screen lock or biometric the user can verify with. */
    fun isDeviceSecure(context: Context): Boolean {
        return try {
            BiometricManager.from(context).canAuthenticate(AUTHENTICATORS) == BiometricManager.BIOMETRIC_SUCCESS
        } catch (e: Exception) {
            false
        }
    }

    /**
     * Shows the system prompt. [onFailure] receives a user-readable message; it is also called
     * when the user cancels, so the caller can keep the app locked.
     */
    fun authenticate(
        activity: FragmentActivity,
        title: String,
        subtitle: String,
        onSuccess: () -> Unit,
        onFailure: (String) -> Unit
    ) {
        try {
            val executor = ContextCompat.getMainExecutor(activity)
            val prompt = BiometricPrompt(activity, executor, object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    onSuccess()
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    onFailure(errString.toString())
                }
            })
            val info = BiometricPrompt.PromptInfo.Builder()
                .setTitle(title)
                .setSubtitle(subtitle)
                .setAllowedAuthenticators(AUTHENTICATORS)
                .build()
            prompt.authenticate(info)
        } catch (e: Exception) {
            e.printStackTrace()
            onFailure(e.localizedMessage ?: "Authentication unavailable")
        }
    }
}
