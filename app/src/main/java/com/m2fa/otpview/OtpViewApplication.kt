package com.m2fa.otpview

import android.app.Application
import com.m2fa.otpview.crypto.KeyManager
import com.m2fa.otpview.data.AccountRepository
import com.m2fa.otpview.data.AppDatabase
import com.m2fa.otpview.data.UserPreferences
import com.m2fa.otpview.security.AppLockManager
import com.m2fa.otpview.security.ClipboardHelper

class AppContainer(application: Application) {
    val preferences = UserPreferences(application)
    val keyManager = KeyManager(application)
    val database = AppDatabase.build(application)
    val repository = AccountRepository(database, keyManager, preferences)
    val lockManager = AppLockManager(application, preferences)
    val clipboardHelper = ClipboardHelper(application)
}

class OtpViewApplication : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}
