package com.m2fa.otpview.security

import android.app.KeyguardManager
import android.content.Context
import android.os.Build
import android.os.SystemClock
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import com.m2fa.otpview.data.UserPreferences

enum class DeviceSecurityStatus {
    SECURE_AVAILABLE,
    NO_DEVICE_LOCK
}

/**
 * Manages application lock screen & re-authentication without binding any Keystore CryptoObject.
 */
class AppLockManager(
    private val context: Context,
    private val prefs: UserPreferences
) {
    private var backgroundedAtElapsedMs: Long? = null

    fun checkDeviceSecurity(): DeviceSecurityStatus {
        val km = context.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        val isSecure = km?.isDeviceSecure == true
        if (isSecure) return DeviceSecurityStatus.SECURE_AVAILABLE

        val biometricStatus = BiometricManager.from(context)
            .canAuthenticate(BIOMETRIC_WEAK or DEVICE_CREDENTIAL)
        return if (biometricStatus == BiometricManager.BIOMETRIC_SUCCESS) {
            DeviceSecurityStatus.SECURE_AVAILABLE
        } else {
            DeviceSecurityStatus.NO_DEVICE_LOCK
        }
    }

    fun onAppBackgrounded() {
        backgroundedAtElapsedMs = SystemClock.elapsedRealtime()
    }

    fun shouldLockOnForeground(): Boolean {
        val settings = prefs.settings.value
        if (!settings.biometricEnabled) return false
        val bgAt = backgroundedAtElapsedMs ?: return false
        backgroundedAtElapsedMs = null
        val elapsedSeconds = (SystemClock.elapsedRealtime() - bgAt) / 1000L
        return elapsedSeconds >= settings.lockTimeout.seconds
    }

    fun resetBackgroundTimer() {
        backgroundedAtElapsedMs = null
    }

    fun promptAuthenticate(
        activity: FragmentActivity,
        title: String,
        subtitle: String,
        negativeButtonFallback: String,
        onSuccess: () -> Unit,
        onNoDeviceLock: () -> Unit,
        onError: (String) -> Unit
    ) {
        if (checkDeviceSecurity() == DeviceSecurityStatus.NO_DEVICE_LOCK) {
            onNoDeviceLock()
            return
        }

        val executor = ContextCompat.getMainExecutor(activity)
        val callback = object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                super.onAuthenticationSucceeded(result)
                onSuccess()
            }

            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                super.onAuthenticationError(errorCode, errString)
                if (errorCode != BiometricPrompt.ERROR_USER_CANCELED &&
                    errorCode != BiometricPrompt.ERROR_CANCELED &&
                    errorCode != BiometricPrompt.ERROR_NEGATIVE_BUTTON
                ) {
                    onError(errString.toString())
                }
            }
        }

        val prompt = BiometricPrompt(activity, executor, callback)
        val builder = BiometricPrompt.PromptInfo.Builder()
            .setTitle(title)
            .setSubtitle(subtitle)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            builder.setAllowedAuthenticators(BIOMETRIC_WEAK or DEVICE_CREDENTIAL)
        } else {
            val canStrongOrWeak = BiometricManager.from(activity)
                .canAuthenticate(BIOMETRIC_WEAK or DEVICE_CREDENTIAL)
            if (canStrongOrWeak == BiometricManager.BIOMETRIC_SUCCESS) {
                @Suppress("DEPRECATION")
                builder.setDeviceCredentialAllowed(true)
            } else {
                builder.setNegativeButtonText(negativeButtonFallback)
            }
        }

        prompt.authenticate(builder.build())
    }
}
