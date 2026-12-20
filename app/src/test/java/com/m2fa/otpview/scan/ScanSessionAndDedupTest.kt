package com.m2fa.otpview.scan

import com.m2fa.otpview.crypto.CryptoBox
import com.m2fa.otpview.crypto.CryptoResult
import com.m2fa.otpview.migration.MigrationAccount
import com.m2fa.otpview.migration.MigrationBatchPayload
import com.m2fa.otpview.otp.OtpAlgorithm
import com.m2fa.otpview.otp.OtpType
import java.security.SecureRandom
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ScanSessionAndDedupTest {

    private fun account(secretText: String, issuer: String, name: String) = MigrationAccount(
        secret = secretText.toByteArray(Charsets.UTF_8),
        name = name,
        issuer = issuer,
        algorithm = OtpAlgorithm.SHA1,
        digits = 6,
        type = OtpType.TOTP,
        counter = 0L
    )

    @Test
    fun scanSession_tracksBatch_ignoresDuplicate_detectsDifferentBatchId() {
        val session = ScanSession()
        val p0 = MigrationBatchPayload(
            accounts = listOf(account("s1", "GitHub", "a@b.com")),
            skippedAccounts = emptyList(),
            version = 1,
            batchSize = 3,
            batchIndex = 0,
            batchId = 1001
        )
        val p1 = p0.copy(
            accounts = listOf(account("s2", "Google", "a@b.com")),
            batchIndex = 1
        )
        val p2 = p0.copy(
            accounts = listOf(account("s3", "AWS", "a@b.com")),
            batchIndex = 2
        )
        val otherBatch = p0.copy(batchId = 9999, batchIndex = 0)

        assertEquals(ScanStepOutcome.Accepted(1, 3, false), session.onPayloadScanned(p0))
        // Duplicate QR in same session ignored
        assertEquals(ScanStepOutcome.DuplicateQrInSession, session.onPayloadScanned(p0))
        // Different batchId triggers prompt
        assertTrue(session.onPayloadScanned(otherBatch) is ScanStepOutcome.DifferentBatchSession)
        // Finish original batch
        assertEquals(ScanStepOutcome.Accepted(2, 3, false), session.onPayloadScanned(p1))
        assertEquals(ScanStepOutcome.Accepted(3, 3, true), session.onPayloadScanned(p2))
        assertEquals(3, session.getSnapshot().collectedAccounts.size)
    }

    @Test
    fun dedupKey_matchesSameSecretRegardlessOfLabel_differsOnDifferentSecret() {
        val dek = ByteArray(32).also { SecureRandom().nextBytes(it) }
        val subkey = CryptoBox.deriveDedupSubkey(dek)

        val secretA = "SECRET_A".toByteArray()
        val secretB = "SECRET_B".toByteArray()

        val keyA1 = CryptoBox.computeDedupKey(subkey, OtpType.TOTP.code, secretA)
        val keyA2 = CryptoBox.computeDedupKey(subkey, OtpType.TOTP.code, secretA)
        val keyAHotp = CryptoBox.computeDedupKey(subkey, OtpType.HOTP.code, secretA)
        val keyB = CryptoBox.computeDedupKey(subkey, OtpType.TOTP.code, secretB)

        assertEquals(keyA1, keyA2)
        assertNotEquals(keyA1, keyAHotp)
        assertNotEquals(keyA1, keyB)
    }

    @Test
    fun cryptoBox_encryptDecrypt_failsOnWrongAad() {
        val dek = ByteArray(32).also { SecureRandom().nextBytes(it) }
        val secret = "SUPER_SECRET".toByteArray()
        val aad = "account-uuid-1".toByteArray()

        val enc = CryptoBox.encrypt(dek, secret, aad) as CryptoResult.Success
        val decOk = CryptoBox.decrypt(dek, enc.value, aad) as CryptoResult.Success
        assertTrue(secret.contentEquals(decOk.value))

        val decWrongAad = CryptoBox.decrypt(dek, enc.value, "wrong-uuid".toByteArray())
        assertTrue(decWrongAad is CryptoResult.Failure)
    }
}
