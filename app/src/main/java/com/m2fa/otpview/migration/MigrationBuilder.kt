package com.m2fa.otpview.migration

import com.m2fa.otpview.otp.OtpAlgorithm
import com.m2fa.otpview.otp.OtpType
import java.net.URLEncoder
import java.security.SecureRandom
import java.util.Base64

/**
 * Encodes accounts into Google Authenticator compatible `otpauth-migration://offline?data=...` URIs.
 */
object MigrationBuilder {

    const val DEFAULT_ACCOUNTS_PER_QR = 7

    fun buildBatchUris(
        accounts: List<MigrationAccount>,
        maxAccountsPerQr: Int = DEFAULT_ACCOUNTS_PER_QR,
        batchId: Int = generateBatchId()
    ): List<String> {
        if (accounts.isEmpty()) return emptyList()
        val chunkSize = maxAccountsPerQr.coerceIn(1, 10)
        val chunks = accounts.chunked(chunkSize)
        val batchSize = chunks.size

        return chunks.mapIndexed { index, chunk ->
            val payloadBytes = encodePayload(
                accounts = chunk,
                version = 1,
                batchSize = batchSize,
                batchIndex = index,
                batchId = batchId
            )
            val base64 = Base64.getEncoder().encodeToString(payloadBytes)
            val encoded = URLEncoder.encode(base64, "UTF-8")
            "otpauth-migration://offline?data=$encoded"
        }
    }

    internal fun encodePayload(
        accounts: List<MigrationAccount>,
        version: Int = 1,
        batchSize: Int = 1,
        batchIndex: Int = 0,
        batchId: Int = 1
    ): ByteArray {
        val writer = ProtobufWriter()
        for (account in accounts) {
            writer.writeBytesField(1, encodeOtpParameters(account))
        }
        writer.writeVarintField(2, version.toLong())
        writer.writeVarintField(3, batchSize.toLong())
        writer.writeVarintField(4, batchIndex.toLong())
        writer.writeVarintField(5, batchId.toLong())
        return writer.toByteArray()
    }

    private fun encodeOtpParameters(account: MigrationAccount): ByteArray {
        val writer = ProtobufWriter()
        writer.writeBytesField(1, account.secret)
        if (account.name.isNotEmpty()) {
            writer.writeStringField(2, account.name)
        }
        if (account.issuer.isNotEmpty()) {
            writer.writeStringField(3, account.issuer)
        }
        val algProto = when (account.algorithm) {
            OtpAlgorithm.SHA1 -> 1L
            OtpAlgorithm.SHA256 -> 2L
            OtpAlgorithm.SHA512 -> 3L
        }
        writer.writeVarintField(4, algProto)

        val digitsProto = when (account.digits) {
            8 -> 2L
            else -> 1L
        }
        writer.writeVarintField(5, digitsProto)

        val typeProto = when (account.type) {
            OtpType.HOTP -> 1L
            OtpType.TOTP -> 2L
        }
        writer.writeVarintField(6, typeProto)

        if (account.type == OtpType.HOTP || account.counter != 0L) {
            writer.writeVarintField(7, account.counter)
        }
        return writer.toByteArray()
    }

    private fun generateBatchId(): Int {
        // Positive 31-bit integer so Google Authenticator never sees negative varints
        return (SecureRandom().nextInt() and 0x7FFF_FFFF).coerceAtLeast(1)
    }
}
