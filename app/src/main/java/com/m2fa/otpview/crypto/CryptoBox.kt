package com.m2fa.otpview.crypto

import java.security.GeneralSecurityException
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * AES-256-GCM encryption/decryption using the in-memory DEK and HMAC-SHA256 dedup key derivation.
 * Blob format: version(1B = 1) || nonce(12B) || ciphertext || tag(16B)
 */
object CryptoBox {

    const val BLOB_VERSION_1: Byte = 1
    private const val NONCE_BYTES = 12
    private const val TAG_BITS = 128
    private const val TAG_BYTES = 16
    private const val HEADER_AND_TAG_MIN = 1 + NONCE_BYTES + TAG_BYTES
    private val DEDUP_LABEL = "otpview-dedup-v1".toByteArray(Charsets.UTF_8)

    private val secureRandom = SecureRandom()

    fun encrypt(
        dek: ByteArray,
        plaintext: ByteArray,
        aad: ByteArray
    ): CryptoResult<ByteArray> {
        if (dek.size != 32) {
            return CryptoResult.Failure(CryptoFailureReason.CORRUPT_DATA)
        }
        return try {
            val nonce = ByteArray(NONCE_BYTES).also { secureRandom.nextBytes(it) }
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(
                Cipher.ENCRYPT_MODE,
                SecretKeySpec(dek, "AES"),
                GCMParameterSpec(TAG_BITS, nonce)
            )
            if (aad.isNotEmpty()) {
                cipher.updateAAD(aad)
            }
            val ciphertextWithTag = cipher.doFinal(plaintext)
            val result = ByteArray(1 + NONCE_BYTES + ciphertextWithTag.size)
            result[0] = BLOB_VERSION_1
            System.arraycopy(nonce, 0, result, 1, NONCE_BYTES)
            System.arraycopy(ciphertextWithTag, 0, result, 1 + NONCE_BYTES, ciphertextWithTag.size)
            CryptoResult.Success(result)
        } catch (e: GeneralSecurityException) {
            CryptoResult.Failure(CryptoFailureReason.DECRYPTION_FAILED, e)
        }
    }

    fun decrypt(
        dek: ByteArray,
        blob: ByteArray,
        aad: ByteArray
    ): CryptoResult<ByteArray> {
        if (dek.size != 32 || blob.size < HEADER_AND_TAG_MIN) {
            return CryptoResult.Failure(CryptoFailureReason.CORRUPT_DATA)
        }
        if (blob[0] != BLOB_VERSION_1) {
            return CryptoResult.Failure(CryptoFailureReason.CORRUPT_DATA)
        }
        return try {
            val nonce = blob.copyOfRange(1, 1 + NONCE_BYTES)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(
                Cipher.DECRYPT_MODE,
                SecretKeySpec(dek, "AES"),
                GCMParameterSpec(TAG_BITS, nonce)
            )
            if (aad.isNotEmpty()) {
                cipher.updateAAD(aad)
            }
            val plaintext = cipher.doFinal(blob, 1 + NONCE_BYTES, blob.size - 1 - NONCE_BYTES)
            CryptoResult.Success(plaintext)
        } catch (e: GeneralSecurityException) {
            CryptoResult.Failure(CryptoFailureReason.DECRYPTION_FAILED, e)
        }
    }

    fun deriveDedupSubkey(dek: ByteArray): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(dek, "HmacSHA256"))
        return mac.doFinal(DEDUP_LABEL)
    }

    fun computeDedupKey(dedupSubkey: ByteArray, otpTypeCode: Int, secret: ByteArray): String {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(dedupSubkey, "HmacSHA256"))
        mac.update(otpTypeCode.toByte())
        val digest = mac.doFinal(secret)
        return buildString(digest.size * 2) {
            for (b in digest) {
                val v = b.toInt() and 0xFF
                append("0123456789abcdef"[v ushr 4])
                append("0123456789abcdef"[v and 0x0F])
            }
        }
    }
}
