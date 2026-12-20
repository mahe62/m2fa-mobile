package com.m2fa.otpview

import android.content.Context
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.m2fa.otpview.crypto.CryptoBox
import com.m2fa.otpview.crypto.CryptoResult
import com.m2fa.otpview.crypto.KeyManager
import com.m2fa.otpview.data.AccountRepository
import com.m2fa.otpview.data.AppDatabase
import com.m2fa.otpview.data.RestoreResult
import com.m2fa.otpview.data.StartupHealthState
import com.m2fa.otpview.data.UserPreferences
import com.m2fa.otpview.migration.MigrationAccount
import com.m2fa.otpview.otp.OtpAlgorithm
import com.m2fa.otpview.otp.OtpType
import java.security.KeyStore
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class VaultSecurityInstrumentedTest {

    private lateinit var context: Context
    private lateinit var db: AppDatabase
    private lateinit var keyManager: KeyManager
    private lateinit var prefs: UserPreferences
    private lateinit var repository: AccountRepository

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        keyManager = KeyManager(context).apply { deleteLocalDek() }
        prefs = UserPreferences(context)
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .addCallback(object : androidx.room.RoomDatabase.Callback() {
                override fun onOpen(db: SupportSQLiteDatabase) {
                    db.query("PRAGMA secure_delete = ON").use { it.moveToFirst() }
                }
            })
            .build()
        repository = AccountRepository(db, keyManager, prefs)
    }

    @After
    fun tearDown() {
        db.close()
        keyManager.deleteLocalDek()
    }

    @Test
    fun incrementalImport_neverDuplicates() = runBlocking {
        assertEquals(StartupHealthState.Ready, repository.performStartupHealthCheck())

        val acc1 = MigrationAccount(
            secret = "SECRET_ONE".toByteArray(),
            name = "mul@email.com",
            issuer = "GitHub",
            algorithm = OtpAlgorithm.SHA1,
            digits = 6,
            type = OtpType.TOTP,
            counter = 0L
        )
        val acc2 = MigrationAccount(
            secret = "SECRET_TWO".toByteArray(),
            name = "mul@email.com",
            issuer = "Google",
            algorithm = OtpAlgorithm.SHA1,
            digits = 6,
            type = OtpType.TOTP,
            counter = 0L
        )

        val first = repository.importAccounts(listOf(acc1)) as CryptoResult.Success
        assertEquals(1, first.value.addedCount)

        // Second import includes acc1 (different label, same secret) + acc2
        val acc1Renamed = acc1.copy(issuer = "GitHub Renamed", name = "other@email.com")
        val second = repository.importAccounts(listOf(acc1Renamed, acc2)) as CryptoResult.Success
        assertEquals(1, second.value.addedCount)
        assertEquals(1, second.value.skippedExistingCount)
        assertEquals(2, db.accountDao().count())
    }

    @Test
    fun keyLostSimulation_showsKeyLostWithoutDeletingData() = runBlocking {
        assertEquals(StartupHealthState.Ready, repository.performStartupHealthCheck())
        val acc = MigrationAccount(
            secret = "SECRET_KEEP".toByteArray(),
            name = "user@test.id",
            issuer = "TestApp",
            algorithm = OtpAlgorithm.SHA1,
            digits = 6,
            type = OtpType.TOTP,
            counter = 0L
        )
        repository.importAccounts(listOf(acc))
        assertEquals(1, db.accountDao().count())

        // Simulate restore to new device: delete Keystore KEK alias, clear in-memory DEK
        keyManager.clearInMemoryDek()
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        ks.deleteEntry(KeyManager.KEK_ALIAS)

        val health = repository.performStartupHealthCheck()
        assertEquals(StartupHealthState.KeyLost, health)
        // Crucial PRD §9 check: encrypted rows must NOT be auto-deleted
        assertEquals(1, db.accountDao().count())
    }

    @Test
    fun backupAndRestore_onCleanOrLostVault() = runBlocking {
        assertEquals(StartupHealthState.Ready, repository.performStartupHealthCheck())
        val acc = MigrationAccount(
            secret = "BACKUP_SECRET_123".toByteArray(),
            name = "mul@example.com",
            issuer = "AWS",
            algorithm = OtpAlgorithm.SHA256,
            digits = 8,
            type = OtpType.TOTP,
            counter = 0L
        )
        repository.importAccounts(listOf(acc))
        val all = (repository.getAllDecryptedAccounts() as CryptoResult.Success).value
        val password = "VeryStrongBackupPassword!99".toCharArray()
        val backupBytes = (repository.createBackupBytes(setOf(all.first().id), password) as CryptoResult.Success).value

        // Simulate wrong password
        assertEquals(
            RestoreResult.InvalidPasswordOrCorrupt,
            repository.restoreFromBackup(backupBytes, "WrongPassword123!".toCharArray(), replaceLostVault = true)
        )

        // Simulate 1-byte modification
        val corrupted = backupBytes.copyOf()
        corrupted[corrupted.lastIndex] = (corrupted.last().toInt() xor 0xFF).toByte()
        assertEquals(
            RestoreResult.InvalidPasswordOrCorrupt,
            repository.restoreFromBackup(corrupted, password, replaceLostVault = true)
        )

        // Valid restore replacing lost vault
        val restored = repository.restoreFromBackup(backupBytes, password, replaceLostVault = true)
        assertTrue(restored is RestoreResult.Success)
        assertEquals(1, (restored as RestoreResult.Success).summary.addedCount)
        assertEquals(1, db.accountDao().count())
    }
}
