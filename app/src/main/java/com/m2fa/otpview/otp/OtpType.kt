package com.m2fa.otpview.otp

enum class OtpType(val code: Int) {
    HOTP(1),
    TOTP(2);

    companion object {
        fun fromCode(code: Int): OtpType? = entries.firstOrNull { it.code == code }
    }
}
