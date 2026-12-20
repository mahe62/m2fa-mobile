package com.m2fa.otpview.migration

import com.m2fa.otpview.otp.OtpAlgorithm
import com.m2fa.otpview.otp.OtpType
import java.net.URLEncoder
import java.util.Base64
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MigrationCodecTest {

    private fun sampleAccount(index: Int, type: OtpType = OtpType.TOTP): MigrationAccount {
        return MigrationAccount(
            secret = "SECRET_KEY_$index".toByteArray(Charsets.UTF_8),
            name = "user$index@example.com",
            issuer = "Service$index",
            algorithm = when (index % 3) {
                0 -> OtpAlgorithm.SHA1
                1 -> OtpAlgorithm.SHA256
                else -> OtpAlgorithm.SHA512
            },
            digits = if (index % 2 == 0) 6 else 8,
            type = type,
            counter = if (type == OtpType.HOTP) index.toLong() + 5L else 0L
        )
    }

    @Test
    fun roundTrip_singleAndMultiQrBatch() {
        val accounts = (1..16).map { i ->
            sampleAccount(i, if (i == 5) OtpType.HOTP else OtpType.TOTP)
        }
        val uris = MigrationBuilder.buildBatchUris(accounts, maxAccountsPerQr = 7, batchId = 4242)
        assertEquals(3, uris.size)

        val parsedAccounts = mutableListOf<MigrationAccount>()
        uris.forEachIndexed { idx, uri ->
            val result = MigrationParser.parse(uri)
            assertTrue("Expected success for QR $idx", result is MigrationParseResult.Success)
            val payload = (result as MigrationParseResult.Success).payload
            assertEquals(3, payload.batchSize)
            assertEquals(idx, payload.batchIndex)
            assertEquals(4242, payload.batchId)
            parsedAccounts += payload.accounts
        }

        assertEquals(accounts, parsedAccounts)
    }

    @Test
    fun parse_rejectsSingleOtpauthUri() {
        val res = MigrationParser.parse("otpauth://totp/GitHub:mul?secret=JBSWY3DPEHPK3PXP&issuer=GitHub")
        assertEquals(MigrationParseResult.Failure(MigrationParseError.SINGLE_OTPAUTH_URI), res)
    }

    @Test
    fun parse_handlesPlusConvertedToSpacesInQuery() {
        val account = sampleAccount(1)
        val uri = MigrationBuilder.buildBatchUris(listOf(account), batchId = 99).first()
        // Simulate broken transport turning '+' into space
        val rawDataIdx = uri.indexOf("data=") + 5
        val corruptedSpaceUri = uri.substring(0, rawDataIdx) +
            uri.substring(rawDataIdx).replace("%2B", " ").replace("+", " ")

        val res = MigrationParser.parse(corruptedSpaceUri)
        assertTrue(res is MigrationParseResult.Success)
        val payload = (res as MigrationParseResult.Success).payload
        assertEquals(listOf(account), payload.accounts)
    }

    @Test
    fun parse_skipsUnknownFields_emptySecret_and_md5() {
        val validEntry = ProtobufWriter().apply {
            writeBytesField(1, "12345678901234567890".toByteArray())
            writeStringField(2, "GitHub: mul@email.com")
            writeStringField(3, "GitHub")
            writeVarintField(4, 1) // SHA1
            writeVarintField(5, 1) // 6 digits
            writeVarintField(6, 2) // TOTP
            writeVarintField(99, 12345L) // unknown varint field
            writeStringField(100, "extra-unknown") // unknown string field
        }.toByteArray()

        val md5Entry = ProtobufWriter().apply {
            writeBytesField(1, "1234567890".toByteArray())
            writeStringField(2, "legacy@example.com")
            writeStringField(3, "Legacy")
            writeVarintField(4, 4) // MD5
            writeVarintField(5, 1)
            writeVarintField(6, 2)
        }.toByteArray()

        val emptySecretEntry = ProtobufWriter().apply {
            writeBytesField(1, ByteArray(0))
            writeStringField(2, "broken@example.com")
            writeStringField(3, "Broken")
        }.toByteArray()

        val payloadBytes = ProtobufWriter().apply {
            writeBytesField(1, validEntry)
            writeBytesField(1, md5Entry)
            writeBytesField(1, emptySecretEntry)
            writeVarintField(2, 1)
            writeVarintField(3, 1)
            writeVarintField(4, 0)
            writeVarintField(5, 777)
            writeVarintField(88, 999L) // unknown top-level field
        }.toByteArray()

        val b64 = Base64.getEncoder().encodeToString(payloadBytes)
        val uri = "otpauth-migration://offline?data=${URLEncoder.encode(b64, "UTF-8")}"

        val res = MigrationParser.parse(uri)
        assertTrue(res is MigrationParseResult.Success)
        val parsed = (res as MigrationParseResult.Success).payload
        assertEquals(1, parsed.accounts.size)
        assertEquals("GitHub", parsed.accounts[0].issuer)
        assertEquals("mul@email.com", parsed.accounts[0].name)
        assertEquals(2, parsed.skippedAccounts.size)
        assertEquals(SkipReason.UNSUPPORTED_MD5, parsed.skippedAccounts[0].reason)
        assertEquals(SkipReason.EMPTY_SECRET, parsed.skippedAccounts[1].reason)
    }

    @Test
    fun parse_truncatedProtobuf_returnsFailureWithoutThrowing() {
        val truncated = byteArrayOf(0x0A, 0x10, 0x01, 0x02) // claims 16 bytes, only 2 present
        val b64 = Base64.getEncoder().encodeToString(truncated)
        val res = MigrationParser.parse("otpauth-migration://offline?data=$b64")
        assertEquals(MigrationParseResult.Failure(MigrationParseError.MALFORMED_PROTOBUF), res)
    }
}
