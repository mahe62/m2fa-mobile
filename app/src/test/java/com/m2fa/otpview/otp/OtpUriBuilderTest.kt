package com.m2fa.otpview.otp

import org.junit.Assert.assertEquals
import org.junit.Test

class OtpUriBuilderTest {

    @Test
    fun encodeBase32_rfc4648VectorsWithoutPadding() {
        assertEquals("", OtpUriBuilder.encodeBase32(byteArrayOf()))
        assertEquals("MY", OtpUriBuilder.encodeBase32("f".toByteArray(Charsets.US_ASCII)))
        assertEquals("MZXQ", OtpUriBuilder.encodeBase32("fo".toByteArray(Charsets.US_ASCII)))
        assertEquals("MZXW6", OtpUriBuilder.encodeBase32("foo".toByteArray(Charsets.US_ASCII)))
        assertEquals("MZXW6YQ", OtpUriBuilder.encodeBase32("foob".toByteArray(Charsets.US_ASCII)))
        assertEquals("MZXW6YTB", OtpUriBuilder.encodeBase32("fooba".toByteArray(Charsets.US_ASCII)))
        assertEquals("MZXW6YTBOI", OtpUriBuilder.encodeBase32("foobar".toByteArray(Charsets.US_ASCII)))
        assertEquals(
            "GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ",
            OtpUriBuilder.encodeBase32("12345678901234567890".toByteArray(Charsets.US_ASCII))
        )
    }

    @Test
    fun buildOtpAuthUri_totpAndHotp() {
        val totpUri = OtpUriBuilder.buildOtpAuthUri(
            type = OtpType.TOTP,
            issuer = "GitHub",
            name = "user@example.com",
            secretBase32 = "JBSWY3DPEHPK3PXP",
            algorithm = OtpAlgorithm.SHA1,
            digits = 6,
            period = 30,
            counter = 0L
        )
        assertEquals(
            "otpauth://totp/GitHub:user%40example.com?secret=JBSWY3DPEHPK3PXP&issuer=GitHub&algorithm=SHA1&digits=6&period=30",
            totpUri
        )

        val hotpUri = OtpUriBuilder.buildOtpAuthUri(
            type = OtpType.HOTP,
            issuer = "My Service",
            name = "alice",
            secretBase32 = "MZXW6YTBOI",
            algorithm = OtpAlgorithm.SHA256,
            digits = 8,
            period = 30,
            counter = 42L
        )
        assertEquals(
            "otpauth://hotp/My%20Service:alice?secret=MZXW6YTBOI&issuer=My%20Service&algorithm=SHA256&digits=8&counter=42",
            hotpUri
        )
    }
}
