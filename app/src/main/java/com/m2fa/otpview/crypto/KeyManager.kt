package com.m2fa.otpview.crypto

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.File
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.security.ProviderException
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Manages the AndroidKeyStore KEK (otpview_kek_v1) and wrapped 32-byte random DEK.
 *
 * Anti-bug design (PRD §9):
 * - Stored in noBackupFilesDir/dek.bin (excluded from Auto Backup & D2D transfer).
 * - KEK has NO setUserAuthenticationRequired, NO StrongBox, NO setUnlockedDeviceRequired,
 *   and NO setInvalidatedByBiometricEnrollment so changing PIN/fingerprints never invalidates secrets.
 * - All Keystore/Cipher exceptions are caught and returned as CryptoResult.Failure.
 */
class KeyManager(context: Context) {

    companion object {
        const val KEK_ALIAS = "otpview_kek_v1"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val DEK_FILENAME = "dek.bin"
        private const val DEK_TEMP_FILENAME = "dek.bin.tmp"
        private const val DEK_FORMAT_VERSION: Byte = 1
        private const val DEK_BYTES = 32
        private const val NONCE_BYTES = 12
        private const val TAG_BITS = 128
    }

    private val noBackupDir: File = context.noBackupFilesDir
    private val dekFile: File = File(noBackupDir, DEK_FILENAME)
    private val dekTempFile: File = File(noBackupDir, DEK_TEMP_FILENAME)

    @Volatile
    private var cachedDek: ByteArray? = null

    private val lock = Any()

    fun hasDekFile(): Boolean = dekFile.exists() && dekFile.length() > 0L

    fun hasKekAlias(): Boolean {
        return try {
            val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            ks.containsAlias(KEK_ALIAS)
        } catch (_: Exception) {
            false
        }
    }

    fun initializeFreshVault(): CryptoResult<ByteArray> = synchronized(lock) {
        return try {
            clearInMemoryDekInternal()
            val kek = createOrReplaceKek()
            val newDek = ByteArray(DEK_BYTES).also { SecureRandom().nextBytes(it) }
            val wrapped = wrapDek(kek, newDek)
            writeAtomic(wrapped)
            cachedDek = newDek.copyOf()
            CryptoResult.Success(newDek)
        } catch (e: GeneralSecurityException) {
            CryptoResult.Failure(CryptoFailureReason.KEYSTORE_UNAVAILABLE, e)
        } catch (e: ProviderException) {
            CryptoResult.Failure(CryptoFailureReason.KEYSTORE_UNAVAILABLE, e)
        } catch (e: IOException) {
            CryptoResult.Failure(CryptoFailureReason.IO_ERROR, e)
        }
    }

    fun getDek(): CryptoResult<ByteArray> = synchronized(lock) {
        cachedDek?.let { return CryptoResult.Success(it.copyOf()) }
        return unlockDekInternal()
    }

    fun unlockDek(): CryptoResult<ByteArray> = synchronized(lock) {
        return unlockDekInternal()
    }

    fun clearInMemoryDek() = synchronized(lock) {
        clearInMemoryDekInternal()
    }

    fun deleteLocalDek(): Boolean = synchronized(lock) {
        clearInMemoryDekInternal()
        val tempDeleted = !dekTempFile.exists() || dekTempFile.delete()
        val dekDeleted = !dekFile.exists() || dekFile.delete()
        tempDeleted && dekDeleted
    }

    private fun clearInMemoryDekInternal() {
        cachedDek?.fill(0)
        cachedDek = null
    }

    private fun unlockDekInternal(): CryptoResult<ByteArray> {
        if (!hasDekFile()) {
            return CryptoResult.Failure(CryptoFailureReason.DEK_MISSING)
        }
        return try {
            val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            if (!ks.containsAlias(KEK_ALIAS)) {
                return CryptoResult.Failure(CryptoFailureReason.KEK_MISSING)
            }
            val kek = ks.getKey(KEK_ALIAS, null) as? SecretKey
                ?: return CryptoResult.Failure(CryptoFailureReason.KEK_MISSING)

            val wrapped = dekFile.readBytes()
            val dek = unwrapDek(kek, wrapped)
                ?: return CryptoResult.Failure(CryptoFailureReason.CORRUPT_DATA)

            cachedDek = dek.copyOf()
            CryptoResult.Success(dek)
        } catch (e: GeneralSecurityException) {
            CryptoResult.Failure(CryptoFailureReason.DECRYPTION_FAILED, e)
        } catch (e: ProviderException) {
            CryptoResult.Failure(CryptoFailureReason.KEYSTORE_UNAVAILABLE, e)
        } catch (e: IOException) {
            CryptoResult.Failure(CryptoFailureReason.IO_ERROR, e)
        }
    }

    private fun createOrReplaceKek(): SecretKey {
        val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        if (ks.containsAlias(KEK_ALIAS)) {
            ks.deleteEntry(KEK_ALIAS)
        }
        val keyGen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            KEK_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setRandomizedEncryptionRequired(true)
            // Explicitly DO NOT bind to user auth or StrongBox (PRD §9)
            .build()
        keyGen.init(spec)
        return keyGen.generateKey()
    }

    private fun wrapDek(kek: SecretKey, dek: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, kek)
        val nonce = cipher.iv
        val ciphertext = cipher.doFinal(dek)
        val output = ByteArray(1 + nonce.size + ciphertext.size)
        output[0] = DEK_FORMAT_VERSION
        System.arraycopy(nonce, 0, output, 1, nonce.size)
        System.arraycopy(ciphertext, 0, output, 1 + nonce.size, ciphertext.size)
        return output
    }

    private fun unwrapDek(kek: SecretKey, blob: ByteArray): ByteArray? {
        if (blob.size < 1 + NONCE_BYTES + DEK_BYTES + 16) return null
        if (blob[0] != DEK_FORMAT_VERSION) return null
        val nonce = blob.copyOfRange(1, 1 + NONCE_BYTES)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, kek, GCMParameterSpec(TAG_BITS, nonce))
        val dek = cipher.doFinal(blob, 1 + NONCE_BYTES, blob.size - 1 - NONCE_BYTES)
        return if (dek.size == DEK_BYTES) dek else null
    }

    private fun writeAtomic(bytes: ByteArray) {
        if (!noBackupDir.exists()) {
            noBackupDir.mkdirs()
        }
        if (dekTempFile.exists()) {
            dekTempFile.delete()
        }
        dekTempFile.writeBytes(bytes)
        if (dekFile.exists() && !dekFile.delete()) {
            // If rename fails on overwrite, delete first; otherwise rename directly
        }
        if (!dekTempFile.renameTo(dekFile)) {
            throw IOException("Failed atomic rename of DEK file")
        }
    }
}
