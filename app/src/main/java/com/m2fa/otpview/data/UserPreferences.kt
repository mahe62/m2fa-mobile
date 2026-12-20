package com.m2fa.otpview.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class LockTimeoutOption(val seconds: Int) {
    IMMEDIATE(0),
    THIRTY_SECONDS(30),
    ONE_MINUTE(60),
    FIVE_MINUTES(300);

    companion object {
        fun fromSeconds(seconds: Int): LockTimeoutOption =
            entries.firstOrNull { it.seconds == seconds } ?: ONE_MINUTE
    }
}

enum class ThemeMode {
    SYSTEM,
    LIGHT,
    DARK
}

data class AppSettings(
    val lockTimeout: LockTimeoutOption = LockTimeoutOption.ONE_MINUTE,
    val biometricEnabled: Boolean = true,
    val allowWithoutDeviceLock: Boolean = true,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val autoCopyOnTap: Boolean = true,
    val hasCreatedBackup: Boolean = false
)

class UserPreferences(context: Context) {

    private val prefs = context.getSharedPreferences("otpview_prefs", Context.MODE_PRIVATE)

    private val _settings = MutableStateFlow(readSettings())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    fun setLockTimeout(option: LockTimeoutOption) {
        prefs.edit().putInt(KEY_LOCK_TIMEOUT, option.seconds).apply()
        _settings.value = _settings.value.copy(lockTimeout = option)
    }

    fun setBiometricEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_BIOMETRIC_ENABLED, enabled).apply()
        _settings.value = _settings.value.copy(biometricEnabled = enabled)
    }

    fun setAllowWithoutDeviceLock(allow: Boolean) {
        prefs.edit().putBoolean(KEY_ALLOW_NO_LOCK, allow).apply()
        _settings.value = _settings.value.copy(allowWithoutDeviceLock = allow)
    }

    fun setThemeMode(mode: ThemeMode) {
        prefs.edit().putString(KEY_THEME_MODE, mode.name).apply()
        _settings.value = _settings.value.copy(themeMode = mode)
    }

    fun setAutoCopyOnTap(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AUTO_COPY, enabled).apply()
        _settings.value = _settings.value.copy(autoCopyOnTap = enabled)
    }

    fun markBackupCreated() {
        prefs.edit().putBoolean(KEY_HAS_BACKUP, true).apply()
        _settings.value = _settings.value.copy(hasCreatedBackup = true)
    }

    private fun readSettings(): AppSettings {
        val timeout = LockTimeoutOption.fromSeconds(prefs.getInt(KEY_LOCK_TIMEOUT, 60))
        val biometric = prefs.getBoolean(KEY_BIOMETRIC_ENABLED, true)
        val allowNoLock = prefs.getBoolean(KEY_ALLOW_NO_LOCK, true)
        val themeStr = prefs.getString(KEY_THEME_MODE, ThemeMode.SYSTEM.name)
        val theme = ThemeMode.entries.firstOrNull { it.name == themeStr } ?: ThemeMode.SYSTEM
        val autoCopy = prefs.getBoolean(KEY_AUTO_COPY, true)
        val hasBackup = prefs.getBoolean(KEY_HAS_BACKUP, false)
        return AppSettings(
            lockTimeout = timeout,
            biometricEnabled = biometric,
            allowWithoutDeviceLock = allowNoLock,
            themeMode = theme,
            autoCopyOnTap = autoCopy,
            hasCreatedBackup = hasBackup
        )
    }

    private companion object {
        const val KEY_LOCK_TIMEOUT = "lock_timeout_seconds"
        const val KEY_BIOMETRIC_ENABLED = "biometric_enabled"
        const val KEY_ALLOW_NO_LOCK = "allow_without_device_lock"
        const val KEY_THEME_MODE = "theme_mode"
        const val KEY_AUTO_COPY = "auto_copy_on_tap"
        const val KEY_HAS_BACKUP = "has_created_backup"
    }
}
