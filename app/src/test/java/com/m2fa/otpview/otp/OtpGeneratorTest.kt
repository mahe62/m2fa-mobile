package com.m2fa.otpview.otp

import org.junit.Assert.assertEquals
import org.junit.Test

class OtpGeneratorTest {

    private val sha1Secret = "12345678901234567890".toByteArray(Charsets.US_ASCII)
    private val sha256Secret = "12345678901234567890123456789012".toByteArray(Charsets.US_ASCII)
    private val sha512Secret =
        "1234567890123456789012345678901234567890123456789012345678901234"
            .toByteArray(Charsets.US_ASCII)

    @Test
    fun rfc4226_hotp_vectors_0_to_9() {
        val expected = listOf(
            "755224", "287082", "359152", "969429", "338314",
            "254676", "287922", "162583", "399871", "520489"
        )
        expected.forEachIndexed { counter, expectedOtp ->
            val actual = OtpGenerator.generateHotp(
                secret = sha1Secret,
                counter = counter.toLong(),
                digits = 6,
                algorithm = OtpAlgorithm.SHA1
            )
            assertEquals("Mismatch at counter=$counter", expectedOtp, actual)
        }
    }

    @Test
    fun rfc6238_totp_vectors_8_digits() {
        assertEquals(
            "94287082",
            OtpGenerator.generateTotp(
                secret = sha1Secret,
                timeMillis = 59L * 1000L,
                periodSeconds = 30,
                digits = 8,
                algorithm = OtpAlgorithm.SHA1
            )
        )
        assertEquals(
            "46119246",
            OtpGenerator.generateTotp(
                secret = sha256Secret,
                timeMillis = 59L * 1000L,
                periodSeconds = 30,
                digits = 8,
                algorithm = OtpAlgorithm.SHA256
            )
        )
        assertEquals(
            "90693936",
            OtpGenerator.generateTotp(
                secret = sha512Secret,
                timeMillis = 59L * 1000L,
                periodSeconds = 30,
                digits = 8,
                algorithm = OtpAlgorithm.SHA512
            )
        )
        assertEquals(
            "07081804",
            OtpGenerator.generateTotp(
                secret = sha1Secret,
                timeMillis = 1_111_111_109L * 1000L,
                periodSeconds = 30,
                digits = 8,
                algorithm = OtpAlgorithm.SHA1
            )
        )
    }

    @Test
    fun formatGrouped_and_remainingTime() {
        assertEquals("847 293", OtpGenerator.formatGrouped("847293"))
        assertEquals("9428 7082", OtpGenerator.formatGrouped("94287082"))
        assertEquals(30, OtpGenerator.remainingSeconds(0L, 30))
        assertEquals(1, OtpGenerator.remainingSeconds(29_500L, 30))
        assertEquals(30, OtpGenerator.remainingSeconds(30_000L, 30))
    }
}
