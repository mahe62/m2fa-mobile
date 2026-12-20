package com.m2fa.otpview.security

import android.content.Context
import android.provider.Settings

object TimeUtils {
    fun isAutoTimeEnabled(context: Context): Boolean {
        return runCatching {
            Settings.Global.getInt(context.contentResolver, Settings.Global.AUTO_TIME, 1) == 1
        }.getOrDefault(true)
    }
}
