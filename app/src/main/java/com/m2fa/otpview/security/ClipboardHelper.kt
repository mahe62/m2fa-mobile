package com.m2fa.otpview.security

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.PersistableBundle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Copies OTP codes with EXTRA_IS_SENSITIVE flag and auto-clears clipboard after 30 seconds (PRD F-06).
 */
class ClipboardHelper(context: Context) {

    private val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var clearJob: Job? = null

    fun copyOtpCode(label: String, rawCode: String) {
        val cleanCode = rawCode.replace(" ", "")
        copySensitiveText(label, cleanCode)
    }

    fun copySensitiveText(label: String, sensitiveText: String) {
        val clip = ClipData.newPlainText(label, sensitiveText).apply {
            description.extras = PersistableBundle().apply {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
                } else {
                    putBoolean("android.content.extra.IS_SENSITIVE", true)
                }
            }
        }
        clipboard.setPrimaryClip(clip)

        clearJob?.cancel()
        clearJob = scope.launch {
            delay(30_000L)
            clearIfMatches(sensitiveText)
        }
    }

    private fun clearIfMatches(expectedCode: String) {
        val current = clipboard.primaryClip
        val currentText = if (current != null && current.itemCount > 0) {
            current.getItemAt(0).text?.toString()
        } else {
            null
        }
        if (currentText == expectedCode) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                clipboard.clearPrimaryClip()
            } else {
                clipboard.setPrimaryClip(ClipData.newPlainText("", ""))
            }
        }
    }
}
