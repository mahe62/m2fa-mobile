package com.m2fa.otpview.migration

import com.m2fa.otpview.otp.OtpAlgorithm
import com.m2fa.otpview.otp.OtpType

data class MigrationAccount(
    val secret: ByteArray,
    val name: String,
    val issuer: String,
    val algorithm: OtpAlgorithm,
    val digits: Int,
    val type: OtpType,
    val counter: Long,
    val period: Int = 30
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is MigrationAccount) return false
        return secret.contentEquals(other.secret) &&
            name == other.name &&
            issuer == other.issuer &&
            algorithm == other.algorithm &&
            digits == other.digits &&
            type == other.type &&
            counter == other.counter &&
            period == other.period
    }

    override fun hashCode(): Int {
        var result = secret.contentHashCode()
        result = 31 * result + name.hashCode()
        result = 31 * result + issuer.hashCode()
        result = 31 * result + algorithm.hashCode()
        result = 31 * result + digits
        result = 31 * result + type.hashCode()
        result = 31 * result + counter.hashCode()
        result = 31 * result + period
        return result
    }
}

enum class SkipReason {
    UNSUPPORTED_MD5,
    EMPTY_SECRET,
    UNKNOWN_OTP_TYPE,
    UNSUPPORTED_DIGITS
}

data class SkippedMigrationAccount(
    val issuer: String,
    val name: String,
    val reason: SkipReason
)

data class MigrationBatchPayload(
    val accounts: List<MigrationAccount>,
    val skippedAccounts: List<SkippedMigrationAccount>,
    val version: Int,
    val batchSize: Int,
    val batchIndex: Int,
    val batchId: Int
)

enum class MigrationParseError {
    SINGLE_OTPAUTH_URI,
    NOT_MIGRATION_URI,
    MISSING_DATA_PARAM,
    PAYLOAD_TOO_LARGE,
    INVALID_BASE64,
    MALFORMED_PROTOBUF,
    NO_VALID_ACCOUNTS
}

sealed interface MigrationParseResult {
    data class Success(val payload: MigrationBatchPayload) : MigrationParseResult
    data class Failure(val error: MigrationParseError) : MigrationParseResult
}
