package com.m2fa.otpview

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.m2fa.otpview.ui.OtpSessionViewModel
import com.m2fa.otpview.ui.navigation.OtpAppRoot
import com.m2fa.otpview.ui.theme.OtpViewTheme

class MainActivity : FragmentActivity() {

    private val sessionViewModel: OtpSessionViewModel by viewModels()
    private var suppressNextLockCheck = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // PRD §12 S-03: Protect all screens with FLAG_SECURE (hide Recents preview & block screenshots)
        window.setFlags(
            WindowManager.LayoutParams.FLAG_SECURE,
            WindowManager.LayoutParams.FLAG_SECURE
        )
        enableEdgeToEdge()

        lifecycle.addObserver(LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP -> {
                    if (!suppressNextLockCheck && !isChangingConfigurations) {
                        sessionViewModel.onBackgrounded()
                    }
                }
                Lifecycle.Event.ON_START -> {
                    if (suppressNextLockCheck) {
                        suppressNextLockCheck = false
                        sessionViewModel.lockManager.resetBackgroundTimer()
                    } else {
                        sessionViewModel.onForegroundCheckLock()
                    }
                }
                else -> Unit
            }
        })

        setContent {
            val settings by sessionViewModel.preferences.settings.collectAsState()
            OtpViewTheme(themeMode = settings.themeMode) {
                OtpAppRoot(
                    activity = this,
                    viewModel = sessionViewModel,
                    onSuppressNextBackgroundLock = {
                        suppressNextLockCheck = true
                    }
                )
            }
        }
    }
}
