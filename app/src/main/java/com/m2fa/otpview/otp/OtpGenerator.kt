package com.m2fa.otpview.otp

import java.nio.ByteBuffer
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * RFC 4226 (HOTP) & RFC 6238 (TOTP) generator.
 * Creates a fresh Mac instance per invocation and zeroes intermediate buffers after use.
 */
object OtpGenerator {

    private val POW10 = longArrayOf(
        1L, 10L, 100L, 1_000L, 10_000L, 100_000L,
        1_000_000L, 10_000_000L, 100_000_000L, 1_000_000_000L
    )

    fun generateHotp(
        secret: ByteArray,
        counter: Long,
        digits: Int = 6,
        algorithm: OtpAlgorithm = OtpAlgorithm.SHA1
    ): String {
        require(secret.isNotEmpty()) { "OTP secret must not be empty" }
        require(digits == 6 || digits == 8) { "Supported digits are 6 or 8, got $digits" }

        val counterBytes = ByteBuffer.allocate(8).putLong(counter).array()
        var hmac: ByteArray? = null
        return try {
            val mac = Mac.getInstance(algorithm.hmacName)
            mac.init(SecretKeySpec(secret, algorithm.hmacName))
            hmac = mac.doFinal(counterBytes)

            val offset = hmac[hmac.size - 1].toInt() and 0x0F
            val binary = ((hmac[offset].toInt() and 0x7F) shl 24) or
                ((hmac[offset + 1].toInt() and 0xFF) shl 16) or
                ((hmac[offset + 2].toInt() and 0xFF) shl 8) or
                (hmac[offset + 3].toInt() and 0xFF)

            val otp = (binary.toLong() and 0x7FFF_FFFFL) % POW10[digits]
            otp.toString().padStart(digits, '0')
        } finally {
            counterBytes.fill(0)
            hmac?.fill(0)
        }
    }

    fun generateTotp(
        secret: ByteArray,
        timeMillis: Long = System.currentTimeMillis(),
        periodSeconds: Int = 30,
        digits: Int = 6,
        algorithm: OtpAlgorithm = OtpAlgorithm.SHA1
    ): String {
        require(periodSeconds > 0) { "TOTP period must be positive" }
        val unixSeconds = Math.floorDiv(timeMillis, 1000L)
        val counter = Math.floorDiv(unixSeconds, periodSeconds.toLong())
        return generateHotp(secret, counter, digits, algorithm)
    }

    fun nextTotp(
        secret: ByteArray,
        timeMillis: Long = System.currentTimeMillis(),
        periodSeconds: Int = 30,
        digits: Int = 6,
        algorithm: OtpAlgorithm = OtpAlgorithm.SHA1
    ): String {
        require(periodSeconds > 0) { "TOTP period must be positive" }
        val unixSeconds = Math.floorDiv(timeMillis, 1000L)
        val counter = Math.floorDiv(unixSeconds, periodSeconds.toLong()) + 1L
        return generateHotp(secret, counter, digits, algorithm)
    }

    fun currentTimeSlice(timeMillis: Long, periodSeconds: Int): Long {
        val safePeriod = periodSeconds.coerceAtLeast(1)
        val unixSeconds = Math.floorDiv(timeMillis, 1000L)
        return Math.floorDiv(unixSeconds, safePeriod.toLong())
    }

    fun remainingSeconds(timeMillis: Long, periodSeconds: Int): Int {
        val safePeriod = periodSeconds.coerceAtLeast(1)
        val unixSeconds = Math.floorDiv(timeMillis, 1000L)
        val elapsed = Math.floorMod(unixSeconds, safePeriod.toLong()).toInt()
        return safePeriod - elapsed
    }

    fun remainingFraction(timeMillis: Long, periodSeconds: Int): Float {
        val safePeriodMs = periodSeconds.coerceAtLeast(1) * 1000L
        val elapsedMs = Math.floorMod(timeMillis, safePeriodMs)
        return ((safePeriodMs - elapsedMs).toDouble() / safePeriodMs.toDouble())
            .toFloat()
            .coerceIn(0f, 1f)
    }

    fun formatGrouped(code: String): String {
        return when (code.length) {
            6 -> "${code.substring(0, 3)} ${code.substring(3, 6)}"
            8 -> "${code.substring(0, 4)} ${code.substring(4, 8)}"
            else -> code
        }
    }
}
