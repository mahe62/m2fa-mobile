package com.m2fa.otpview.crypto

import com.m2fa.otpview.otp.OtpAlgorithm
import com.m2fa.otpview.otp.OtpType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupCodecTest {

    private val sampleRecords = listOf(
        BackupAccountRecord(
            issuer = "GitHub",
            name = "mul@email.com",
            secret = "12345678901234567890".toByteArray(),
            type = OtpType.TOTP,
            algorithm = OtpAlgorithm.SHA1,
            digits = 6,
            period = 30,
            counter = 0L,
            sortOrder = 0
        ),
        BackupAccountRecord(
            issuer = "GitLab",
            name = "dev@gitlab.com",
            secret = "ABCDEFGHIJKLMNOP".toByteArray(),
            type = OtpType.HOTP,
            algorithm = OtpAlgorithm.SHA256,
            digits = 8,
            period = 30,
            counter = 12L,
            sortOrder = 1
        )
    )

    @Test
    fun encodeDecode_roundTrip_and_tamperDetection() {
        val password = "StrongBackupPassword!2026".toCharArray()
        val encoded = BackupCodec.encode(sampleRecords, password)

        val ok = BackupCodec.decode(encoded, password)
        assertTrue(ok is BackupDecodeResult.Success)
        assertEquals(sampleRecords, (ok as BackupDecodeResult.Success).accounts)

        // Wrong password must fail
        val wrongPw = BackupCodec.decode(encoded, "WrongBackupPassword!2026".toCharArray())
        assertEquals(BackupDecodeResult.InvalidPasswordOrCorrupt, wrongPw)

        // Modify 1 byte in ciphertext -> must fail
        val tamperedCipher = encoded.copyOf()
        tamperedCipher[tamperedCipher.lastIndex] = (tamperedCipher.last().toInt() xor 0x01).toByte()
        assertEquals(
            BackupDecodeResult.InvalidPasswordOrCorrupt,
            BackupCodec.decode(tamperedCipher, password)
        )

        // Modify 1 byte in AAD header -> must fail
        val tamperedHeader = encoded.copyOf()
        tamperedHeader[15] = (tamperedHeader[15].toInt() xor 0x01).toByte()
        assertEquals(
            BackupDecodeResult.InvalidPasswordOrCorrupt,
            BackupCodec.decode(tamperedHeader, password)
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun encode_rejectsShortPassword() {
        BackupCodec.encode(sampleRecords, "short".toCharArray())
    }
}
