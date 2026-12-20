package com.m2fa.otpview.crypto

import com.m2fa.otpview.otp.OtpAlgorithm
import com.m2fa.otpview.otp.OtpType
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

data class BackupAccountRecord(
    val issuer: String,
    val name: String,
    val secret: ByteArray,
    val type: OtpType,
    val algorithm: OtpAlgorithm,
    val digits: Int,
    val period: Int,
    val counter: Long,
    val sortOrder: Int
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is BackupAccountRecord) return false
        return issuer == other.issuer &&
            name == other.name &&
            secret.contentEquals(other.secret) &&
            type == other.type &&
            algorithm == other.algorithm &&
            digits == other.digits &&
            period == other.period &&
            counter == other.counter &&
            sortOrder == other.sortOrder
    }

    override fun hashCode(): Int {
        var result = issuer.hashCode()
        result = 31 * result + name.hashCode()
        result = 31 * result + secret.contentHashCode()
        result = 31 * result + type.hashCode()
        result = 31 * result + algorithm.hashCode()
        result = 31 * result + digits
        result = 31 * result + period
        result = 31 * result + counter.hashCode()
        result = 31 * result + sortOrder
        return result
    }
}

sealed interface BackupDecodeResult {
    data class Success(val accounts: List<BackupAccountRecord>) : BackupDecodeResult
    data object InvalidPasswordOrCorrupt : BackupDecodeResult
}

/**
 * `.otpbak` portable encrypted backup codec (PRD §8.6).
 *
 * File format:
 *   magic 'OTPB'(4B) | version(1B=1) | kdf_id(1B=1) | iterations(4B BE) | salt(16B) |
 *   nonce(12B) | ciphertext + GCM tag(16B)
 * AAD = 26-byte header before nonce.
 */
object BackupCodec {

    private val FILE_MAGIC = byteArrayOf('O'.code.toByte(), 'T'.code.toByte(), 'P'.code.toByte(), 'B'.code.toByte())
    private val PAYLOAD_MAGIC = byteArrayOf('O'.code.toByte(), 'T'.code.toByte(), 'P'.code.toByte(), 'D'.code.toByte())
    private const val FILE_VERSION: Byte = 1
    private const val KDF_PBKDF2_SHA256: Byte = 1
    const val DEFAULT_ITERATIONS = 600_000
    const val MIN_PASSWORD_LENGTH = 12
    private const val HEADER_BYTES = 4 + 1 + 1 + 4 + 16
    private const val SALT_BYTES = 16
    private const val NONCE_BYTES = 12
    private const val TAG_BITS = 128

    fun encode(
        accounts: List<BackupAccountRecord>,
        password: CharArray,
        iterations: Int = DEFAULT_ITERATIONS
    ): ByteArray {
        require(password.size >= MIN_PASSWORD_LENGTH) {
            "Password must be at least $MIN_PASSWORD_LENGTH characters"
        }
        require(iterations >= DEFAULT_ITERATIONS) {
            "Iterations must be at least $DEFAULT_ITERATIONS"
        }

        val rng = SecureRandom()
        val salt = ByteArray(SALT_BYTES).also { rng.nextBytes(it) }
        val nonce = ByteArray(NONCE_BYTES).also { rng.nextBytes(it) }

        val headerOut = ByteArrayOutputStream(HEADER_BYTES)
        DataOutputStream(headerOut).use { dos ->
            dos.write(FILE_MAGIC)
            dos.writeByte(FILE_VERSION.toInt())
            dos.writeByte(KDF_PBKDF2_SHA256.toInt())
            dos.writeInt(iterations)
            dos.write(salt)
        }
        val header = headerOut.toByteArray()

        val keyBytes = deriveKey(password, salt, iterations)
        val plaintext = encodePayload(accounts)

        return try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(
                Cipher.ENCRYPT_MODE,
                SecretKeySpec(keyBytes, "AES"),
                GCMParameterSpec(TAG_BITS, nonce)
            )
            cipher.updateAAD(header)
            val ciphertext = cipher.doFinal(plaintext)

            ByteArray(header.size + nonce.size + ciphertext.size).also { out ->
                System.arraycopy(header, 0, out, 0, header.size)
                System.arraycopy(nonce, 0, out, header.size, nonce.size)
                System.arraycopy(ciphertext, 0, out, header.size + nonce.size, ciphertext.size)
            }
        } finally {
            keyBytes.fill(0)
            plaintext.fill(0)
        }
    }

    fun decode(fileBytes: ByteArray, password: CharArray): BackupDecodeResult {
        if (fileBytes.size < HEADER_BYTES + NONCE_BYTES + 16) {
            return BackupDecodeResult.InvalidPasswordOrCorrupt
        }
        if (!fileBytes.copyOfRange(0, 4).contentEquals(FILE_MAGIC)) {
            return BackupDecodeResult.InvalidPasswordOrCorrupt
        }

        val header = fileBytes.copyOfRange(0, HEADER_BYTES)
        val dis = DataInputStream(ByteArrayInputStream(header))
        return try {
            val magic = ByteArray(4).also { dis.readFully(it) }
            if (!magic.contentEquals(FILE_MAGIC)) return BackupDecodeResult.InvalidPasswordOrCorrupt
            val version = dis.readByte()
            val kdfId = dis.readByte()
            val iterations = dis.readInt()
            val salt = ByteArray(SALT_BYTES).also { dis.readFully(it) }

            if (version != FILE_VERSION || kdfId != KDF_PBKDF2_SHA256 || iterations < 100_000 || iterations > 5_000_000) {
                return BackupDecodeResult.InvalidPasswordOrCorrupt
            }

            val nonce = fileBytes.copyOfRange(HEADER_BYTES, HEADER_BYTES + NONCE_BYTES)
            val keyBytes = deriveKey(password, salt, iterations)
            try {
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(
                    Cipher.DECRYPT_MODE,
                    SecretKeySpec(keyBytes, "AES"),
                    GCMParameterSpec(TAG_BITS, nonce)
                )
                cipher.updateAAD(header)
                val plaintext = cipher.doFinal(
                    fileBytes,
                    HEADER_BYTES + NONCE_BYTES,
                    fileBytes.size - HEADER_BYTES - NONCE_BYTES
                )
                try {
                    val accounts = decodePayload(plaintext)
                        ?: return BackupDecodeResult.InvalidPasswordOrCorrupt
                    BackupDecodeResult.Success(accounts)
                } finally {
                    plaintext.fill(0)
                }
            } finally {
                keyBytes.fill(0)
            }
        } catch (_: GeneralSecurityException) {
            BackupDecodeResult.InvalidPasswordOrCorrupt
        } catch (_: IOException) {
            BackupDecodeResult.InvalidPasswordOrCorrupt
        }
    }

    /**
     * Evaluates password strength on a 0..5 scale for UI meter.
     */
    fun evaluatePasswordStrength(password: String): Int {
        if (password.isEmpty()) return 0
        var score = 0
        if (password.length >= 8) score++
        if (password.length >= MIN_PASSWORD_LENGTH) score++
        if (password.any { it.isLowerCase() } && password.any { it.isUpperCase() }) score++
        if (password.any { it.isDigit() }) score++
        if (password.any { !it.isLetterOrDigit() } || password.length >= 16) score++
        return score.coerceIn(1, 5)
    }

    private fun deriveKey(password: CharArray, salt: ByteArray, iterations: Int): ByteArray {
        val spec = PBEKeySpec(password, salt, iterations, 256)
        return try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
                .generateSecret(spec)
                .encoded
        } finally {
            spec.clearPassword()
        }
    }

    private fun encodePayload(accounts: List<BackupAccountRecord>): ByteArray {
        val out = ByteArrayOutputStream()
        DataOutputStream(out).use { dos ->
            dos.write(PAYLOAD_MAGIC)
            dos.writeByte(1) // payload format version
            dos.writeInt(accounts.size)
            for (acc in accounts) {
                dos.writeByte(acc.type.code)
                dos.writeByte(acc.algorithm.code)
                dos.writeByte(acc.digits)
                dos.writeInt(acc.period)
                dos.writeLong(acc.counter)
                dos.writeInt(acc.sortOrder)
                writeLengthPrefixedBytes(dos, acc.issuer.toByteArray(Charsets.UTF_8))
                writeLengthPrefixedBytes(dos, acc.name.toByteArray(Charsets.UTF_8))
                writeLengthPrefixedBytes(dos, acc.secret)
            }
        }
        return out.toByteArray()
    }

    private fun decodePayload(bytes: ByteArray): List<BackupAccountRecord>? {
        val dis = DataInputStream(ByteArrayInputStream(bytes))
        return try {
            val magic = ByteArray(4).also { dis.readFully(it) }
            if (!magic.contentEquals(PAYLOAD_MAGIC)) return null
            val version = dis.readByte().toInt()
            if (version != 1) return null
            val count = dis.readInt()
            if (count < 0 || count > 10_000) return null

            val result = ArrayList<BackupAccountRecord>(count)
            repeat(count) {
                val typeCode = dis.readByte().toInt()
                val algCode = dis.readByte().toInt()
                val digits = dis.readByte().toInt()
                val period = dis.readInt()
                val counter = dis.readLong()
                val sortOrder = dis.readInt()

                val issuerBytes = readLengthPrefixedBytes(dis, 1024) ?: return null
                val nameBytes = readLengthPrefixedBytes(dis, 1024) ?: return null
                val secret = readLengthPrefixedBytes(dis, 1024) ?: return null

                val type = OtpType.fromCode(typeCode) ?: return null
                val alg = OtpAlgorithm.fromCode(algCode) ?: return null
                if ((digits != 6 && digits != 8) || period <= 0 || secret.isEmpty()) return null

                result += BackupAccountRecord(
                    issuer = String(issuerBytes, Charsets.UTF_8),
                    name = String(nameBytes, Charsets.UTF_8),
                    secret = secret,
                    type = type,
                    algorithm = alg,
                    digits = digits,
                    period = period,
                    counter = counter,
                    sortOrder = sortOrder
                )
            }
            result
        } catch (_: IOException) {
            null
        }
    }

    private fun writeLengthPrefixedBytes(dos: DataOutputStream, data: ByteArray) {
        dos.writeInt(data.size)
        dos.write(data)
    }

    private fun readLengthPrefixedBytes(dis: DataInputStream, maxLen: Int): ByteArray? {
        val len = dis.readInt()
        if (len < 0 || len > maxLen) return null
        return ByteArray(len).also { dis.readFully(it) }
    }
}
