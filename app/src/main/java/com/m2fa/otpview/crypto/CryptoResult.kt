package com.m2fa.otpview.crypto

enum class CryptoFailureReason {
    KEYSTORE_UNAVAILABLE,
    KEK_MISSING,
    DEK_MISSING,
    DECRYPTION_FAILED,
    CORRUPT_DATA,
    IO_ERROR
}

sealed interface CryptoResult<out T> {
    data class Success<T>(val value: T) : CryptoResult<T>
    data class Failure(
        val reason: CryptoFailureReason,
        val cause: Throwable? = null
    ) : CryptoResult<Nothing>
}
