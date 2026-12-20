package com.m2fa.otpview.migration

import com.m2fa.otpview.otp.OtpAlgorithm
import com.m2fa.otpview.otp.OtpType
import java.net.URLDecoder
import java.util.Base64

/**
 * Parses Google Authenticator `otpauth-migration://offline?data=...` URIs.
 * Pure Kotlin/Java implementation (no Android Uri dependency) so unit tests run directly on JVM.
 */
object MigrationParser {

    private const val MAX_PAYLOAD_BYTES = 65_536
    private const val MAX_URI_LENGTH = 100_000

    fun parse(rawUri: String): MigrationParseResult {
        val trimmed = rawUri.trim()
        if (trimmed.isEmpty() || trimmed.length > MAX_URI_LENGTH) {
            return MigrationParseResult.Failure(MigrationParseError.NOT_MIGRATION_URI)
        }
        if (trimmed.startsWith("otpauth://", ignoreCase = true)) {
            return MigrationParseResult.Failure(MigrationParseError.SINGLE_OTPAUTH_URI)
        }
        if (!trimmed.startsWith("otpauth-migration://", ignoreCase = true)) {
            return MigrationParseResult.Failure(MigrationParseError.NOT_MIGRATION_URI)
        }

        val rawDataParam = extractQueryParameter(trimmed, "data")
            ?: return MigrationParseResult.Failure(MigrationParseError.MISSING_DATA_PARAM)

        if (rawDataParam.isBlank()) {
            return MigrationParseResult.Failure(MigrationParseError.MISSING_DATA_PARAM)
        }

        val decodedUriData = try {
            // Preserve '+' if someone passed literal '+' before URL decoding
            val plusPreserved = rawDataParam.replace("+", "%2B")
            URLDecoder.decode(plusPreserved, "UTF-8")
        } catch (_: IllegalArgumentException) {
            rawDataParam
        }

        val normalizedBase64 = normalizeBase64(decodedUriData)
        if (normalizedBase64.isEmpty()) {
            return MigrationParseResult.Failure(MigrationParseError.INVALID_BASE64)
        }

        // Guard decoded size before allocating large buffers
        if ((normalizedBase64.length * 3) / 4 > MAX_PAYLOAD_BYTES + 16) {
            return MigrationParseResult.Failure(MigrationParseError.PAYLOAD_TOO_LARGE)
        }

        val payloadBytes = try {
            Base64.getDecoder().decode(normalizedBase64)
        } catch (_: IllegalArgumentException) {
            return MigrationParseResult.Failure(MigrationParseError.INVALID_BASE64)
        }

        if (payloadBytes.size > MAX_PAYLOAD_BYTES) {
            return MigrationParseResult.Failure(MigrationParseError.PAYLOAD_TOO_LARGE)
        }

        return parseProtobufPayload(payloadBytes)
    }

    internal fun parseProtobufPayload(payloadBytes: ByteArray): MigrationParseResult {
        return try {
            val reader = ProtobufReader(payloadBytes)
            val accounts = mutableListOf<MigrationAccount>()
            val skipped = mutableListOf<SkippedMigrationAccount>()
            var version = 1
            var batchSize = 1
            var batchIndex = 0
            var batchId = 0

            while (reader.hasNext()) {
                val tag = reader.readTag()
                val fieldNumber = tag ushr 3
                val wireType = tag and 0x07

                when (fieldNumber) {
                    1 -> if (wireType == 2) {
                        val entryBytes = reader.readBytes()
                        parseOtpParameters(entryBytes, accounts, skipped)
                    } else {
                        reader.skipField(wireType)
                    }
                    2 -> if (wireType == 0) version = reader.readVarint32() else reader.skipField(wireType)
                    3 -> if (wireType == 0) batchSize = reader.readVarint32() else reader.skipField(wireType)
                    4 -> if (wireType == 0) batchIndex = reader.readVarint32() else reader.skipField(wireType)
                    5 -> if (wireType == 0) batchId = reader.readVarint32() else reader.skipField(wireType)
                    else -> reader.skipField(wireType)
                }
            }

            if (accounts.isEmpty() && skipped.isEmpty()) {
                MigrationParseResult.Failure(MigrationParseError.NO_VALID_ACCOUNTS)
            } else {
                MigrationParseResult.Success(
                    MigrationBatchPayload(
                        accounts = accounts,
                        skippedAccounts = skipped,
                        version = version,
                        batchSize = batchSize.coerceAtLeast(1),
                        batchIndex = batchIndex.coerceAtLeast(0),
                        batchId = batchId
                    )
                )
            }
        } catch (_: ProtobufException) {
            MigrationParseResult.Failure(MigrationParseError.MALFORMED_PROTOBUF)
        }
    }

    private fun parseOtpParameters(
        bytes: ByteArray,
        outAccounts: MutableList<MigrationAccount>,
        outSkipped: MutableList<SkippedMigrationAccount>
    ) {
        val reader = ProtobufReader(bytes)
        var secret = ByteArray(0)
        var rawName = ""
        var rawIssuer = ""
        var rawAlgorithm = 0
        var rawDigits = 0
        var rawType = 0
        var counter = 0L

        while (reader.hasNext()) {
            val tag = reader.readTag()
            val fieldNumber = tag ushr 3
            val wireType = tag and 0x07
            when (fieldNumber) {
                1 -> if (wireType == 2) secret = reader.readBytes() else reader.skipField(wireType)
                2 -> if (wireType == 2) rawName = reader.readString() else reader.skipField(wireType)
                3 -> if (wireType == 2) rawIssuer = reader.readString() else reader.skipField(wireType)
                4 -> if (wireType == 0) rawAlgorithm = reader.readVarint32() else reader.skipField(wireType)
                5 -> if (wireType == 0) rawDigits = reader.readVarint32() else reader.skipField(wireType)
                6 -> if (wireType == 0) rawType = reader.readVarint32() else reader.skipField(wireType)
                7 -> if (wireType == 0) counter = reader.readVarint64() else reader.skipField(wireType)
                else -> reader.skipField(wireType)
            }
        }

        val issuer = rawIssuer.trim()
        val name = normalizeName(rawName, issuer)

        if (secret.isEmpty()) {
            outSkipped += SkippedMigrationAccount(issuer, name, SkipReason.EMPTY_SECRET)
            return
        }

        val algorithm = when (rawAlgorithm) {
            0, 1 -> OtpAlgorithm.SHA1
            2 -> OtpAlgorithm.SHA256
            3 -> OtpAlgorithm.SHA512
            else -> {
                outSkipped += SkippedMigrationAccount(issuer, name, SkipReason.UNSUPPORTED_MD5)
                return
            }
        }

        val digits = when (rawDigits) {
            0, 1 -> 6
            2 -> 8
            else -> {
                outSkipped += SkippedMigrationAccount(issuer, name, SkipReason.UNSUPPORTED_DIGITS)
                return
            }
        }

        val otpType = when (rawType) {
            0, 2 -> OtpType.TOTP
            1 -> OtpType.HOTP
            else -> {
                outSkipped += SkippedMigrationAccount(issuer, name, SkipReason.UNKNOWN_OTP_TYPE)
                return
            }
        }

        outAccounts += MigrationAccount(
            secret = secret,
            name = name,
            issuer = issuer,
            algorithm = algorithm,
            digits = digits,
            type = otpType,
            counter = counter,
            period = 30
        )
    }

    internal fun normalizeName(rawName: String, trimmedIssuer: String): String {
        val trimmedName = rawName.trim()
        if (trimmedIssuer.isNotEmpty() && trimmedName.startsWith("$trimmedIssuer:")) {
            val stripped = trimmedName.removePrefix("$trimmedIssuer:").trim()
            if (stripped.isNotEmpty()) {
                return stripped
            }
        }
        return trimmedName
    }

    private fun extractQueryParameter(uri: String, key: String): String? {
        val queryStart = uri.indexOf('?')
        if (queryStart < 0 || queryStart == uri.lastIndex) return null
        val fragmentStart = uri.indexOf('#', queryStart + 1)
        val query = if (fragmentStart >= 0) {
            uri.substring(queryStart + 1, fragmentStart)
        } else {
            uri.substring(queryStart + 1)
        }
        for (pair in query.split('&')) {
            if (pair.isEmpty()) continue
            val eqIdx = pair.indexOf('=')
            val paramName = if (eqIdx >= 0) pair.substring(0, eqIdx) else pair
            if (paramName == key) {
                return if (eqIdx >= 0) pair.substring(eqIdx + 1) else ""
            }
        }
        return null
    }

    private fun normalizeBase64(input: String): String {
        val sb = StringBuilder(input.length + 4)
        for (ch in input) {
            when (ch) {
                ' ', '+' -> sb.append('+')
                '-' -> sb.append('+')
                '_' -> sb.append('/')
                '\n', '\r', '\t' -> Unit
                else -> sb.append(ch)
            }
        }
        val remainder = sb.length % 4
        if (remainder == 2) sb.append("==")
        else if (remainder == 3) sb.append('=')
        return sb.toString()
    }
}
