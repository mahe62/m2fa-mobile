package com.m2fa.otpview.otp

import java.net.URLEncoder

/**
 * Encodes raw OTP secret bytes to RFC 4648 Base32 and builds standard `otpauth://` URIs.
 */
object OtpUriBuilder {

    private const val BASE32_ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567"

    fun encodeBase32(bytes: ByteArray): String {
        if (bytes.isEmpty()) return ""
        val out = StringBuilder((bytes.size * 8 + 4) / 5)
        var buffer = 0
        var bitsLeft = 0
        for (b in bytes) {
            buffer = (buffer shl 8) or (b.toInt() and 0xFF)
            bitsLeft += 8
            while (bitsLeft >= 5) {
                val index = (buffer shr (bitsLeft - 5)) and 0x1F
                out.append(BASE32_ALPHABET[index])
                bitsLeft -= 5
            }
        }
        if (bitsLeft > 0) {
            val index = (buffer shl (5 - bitsLeft)) and 0x1F
            out.append(BASE32_ALPHABET[index])
        }
        return out.toString()
    }

    fun buildOtpAuthUri(
        type: OtpType,
        issuer: String,
        name: String,
        secretBase32: String,
        algorithm: OtpAlgorithm,
        digits: Int,
        period: Int,
        counter: Long
    ): String {
        val typeSegment = when (type) {
            OtpType.TOTP -> "totp"
            OtpType.HOTP -> "hotp"
        }
        val label = when {
            issuer.isNotBlank() && name.isNotBlank() -> "$issuer:$name"
            issuer.isNotBlank() -> issuer
            name.isNotBlank() -> name
            else -> "Account"
        }
        val encodedLabel = urlEncodePathSegment(label)

        val params = buildList {
            add("secret=$secretBase32")
            if (issuer.isNotBlank()) {
                add("issuer=${urlEncodeQueryValue(issuer)}")
            }
            add("algorithm=${algorithm.name}")
            add("digits=$digits")
            when (type) {
                OtpType.TOTP -> add("period=$period")
                OtpType.HOTP -> add("counter=$counter")
            }
        }
        return "otpauth://$typeSegment/$encodedLabel?${params.joinToString("&")}"
    }

    private fun urlEncodePathSegment(value: String): String {
        return URLEncoder.encode(value, "UTF-8")
            .replace("+", "%20")
            .replace("%3A", ":")
    }

    private fun urlEncodeQueryValue(value: String): String {
        return URLEncoder.encode(value, "UTF-8").replace("+", "%20")
    }
}
