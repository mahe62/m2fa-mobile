package com.m2fa.otpview.otp

enum class OtpAlgorithm(val code: Int, val hmacName: String) {
    SHA1(1, "HmacSHA1"),
    SHA256(2, "HmacSHA256"),
    SHA512(3, "HmacSHA512");

    companion object {
        fun fromCode(code: Int): OtpAlgorithm? = entries.firstOrNull { it.code == code }
    }
}
