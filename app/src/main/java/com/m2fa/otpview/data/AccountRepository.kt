package com.m2fa.otpview.data

import com.m2fa.otpview.crypto.BackupAccountRecord
import com.m2fa.otpview.crypto.BackupCodec
import com.m2fa.otpview.crypto.BackupDecodeResult
import com.m2fa.otpview.crypto.CryptoBox
import com.m2fa.otpview.crypto.CryptoFailureReason
import com.m2fa.otpview.crypto.CryptoResult
import com.m2fa.otpview.crypto.KeyManager
import com.m2fa.otpview.migration.MigrationAccount
import com.m2fa.otpview.migration.MigrationBuilder
import com.m2fa.otpview.otp.OtpAlgorithm
import com.m2fa.otpview.otp.OtpType
import com.m2fa.otpview.otp.OtpUriBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.nio.ByteBuffer
import java.util.UUID

sealed interface StartupHealthState {
    data object Checking : StartupHealthState
    data object Ready : StartupHealthState
    data object KeyLost : StartupHealthState
    data class DatabaseError(val message: String) : StartupHealthState
}

data class DecryptedAccount(
    val id: String,
    val issuer: String,
    val name: String,
    val secret: ByteArray,
    val type: OtpType,
    val algorithm: OtpAlgorithm,
    val digits: Int,
    val period: Int,
    val counter: Long,
    val sortOrder: Int,
    val createdAt: Long
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is DecryptedAccount) return false
        return id == other.id &&
            issuer == other.issuer &&
            name == other.name &&
            secret.contentEquals(other.secret) &&
            type == other.type &&
            algorithm == other.algorithm &&
            digits == other.digits &&
            period == other.period &&
            counter == other.counter &&
            sortOrder == other.sortOrder &&
            createdAt == other.createdAt
    }

    override fun hashCode(): Int {
        var result = id.hashCode()
        result = 31 * result + issuer.hashCode()
        result = 31 * result + name.hashCode()
        result = 31 * result + secret.contentHashCode()
        result = 31 * result + type.hashCode()
        result = 31 * result + algorithm.hashCode()
        result = 31 * result + digits
        result = 31 * result + period
        result = 31 * result + counter.hashCode()
        result = 31 * result + sortOrder
        result = 31 * result + createdAt.hashCode()
        return result
    }
}

data class ImportCandidate(
    val account: MigrationAccount,
    val alreadyExists: Boolean
)

data class ImportPreviewResult(
    val candidates: List<ImportCandidate>
) {
    val newCount: Int get() = candidates.count { !it.alreadyExists }
    val existingCount: Int get() = candidates.count { it.alreadyExists }
}

data class ImportSummary(
    val addedCount: Int,
    val skippedExistingCount: Int
)

sealed interface RestoreResult {
    data class Success(val summary: ImportSummary) : RestoreResult
    data object InvalidPasswordOrCorrupt : RestoreResult
    data object VaultError : RestoreResult
}

data class ExtractedAccountSecret(
    val id: String,
    val issuer: String,
    val name: String,
    val type: OtpType,
    val algorithm: OtpAlgorithm,
    val digits: Int,
    val period: Int,
    val counter: Long,
    val secretBase32: String,
    val otpAuthUri: String
)

class AccountRepository(
    private val database: AppDatabase,
    private val keyManager: KeyManager,
    private val prefs: UserPreferences
) {
    private val accountDao = database.accountDao()
    private val metaDao = database.metaDao()

    companion object {
        private const val META_SCHEMA_VERSION = "schema_version"
        private const val META_CANARY = "canary"
        private val CANARY_PLAINTEXT = "otpview-canary-v1".toByteArray(Charsets.UTF_8)
        private val CANARY_AAD = "meta_canary_v1".toByteArray(Charsets.UTF_8)
    }

    suspend fun performStartupHealthCheck(): StartupHealthState = withContext(Dispatchers.IO) {
        try {
            val hasDek = keyManager.hasDekFile()
            val canaryMeta = metaDao.get(META_CANARY)
            val accountCount = accountDao.count()

            if (!hasDek && canaryMeta == null && accountCount == 0) {
                return@withContext when (val initResult = keyManager.initializeFreshVault()) {
                    is CryptoResult.Success -> {
                        writeMetaCanary(initResult.value)
                        initResult.value.fill(0)
                        StartupHealthState.Ready
                    }
                    is CryptoResult.Failure -> StartupHealthState.KeyLost
                }
            }

            if (!hasDek || !keyManager.hasKekAlias()) {
                return@withContext StartupHealthState.KeyLost
            }

            val dekResult = keyManager.getDek()
            if (dekResult !is CryptoResult.Success) {
                return@withContext StartupHealthState.KeyLost
            }
            val dek = dekResult.value
            try {
                if (canaryMeta == null) {
                    if (accountCount > 0) {
                        return@withContext StartupHealthState.KeyLost
                    }
                    writeMetaCanary(dek)
                    return@withContext StartupHealthState.Ready
                }

                val decryptedCanary = CryptoBox.decrypt(dek, canaryMeta.value, CANARY_AAD)
                return@withContext when (decryptedCanary) {
                    is CryptoResult.Success -> {
                        val valid = decryptedCanary.value.contentEquals(CANARY_PLAINTEXT)
                        decryptedCanary.value.fill(0)
                        if (valid) StartupHealthState.Ready else StartupHealthState.KeyLost
                    }
                    is CryptoResult.Failure -> StartupHealthState.KeyLost
                }
            } finally {
                dek.fill(0)
            }
        } catch (e: Exception) {
            StartupHealthState.DatabaseError(e.message ?: "Database error")
        }
    }

    suspend fun resetVaultAndStartFresh(): StartupHealthState = withContext(Dispatchers.IO) {
        try {
            keyManager.deleteLocalDek()
            accountDao.deleteAll()
            metaDao.deleteAll()
            when (val init = keyManager.initializeFreshVault()) {
                is CryptoResult.Success -> {
                    writeMetaCanary(init.value)
                    init.value.fill(0)
                    StartupHealthState.Ready
                }
                is CryptoResult.Failure -> StartupHealthState.KeyLost
            }
        } catch (e: Exception) {
            StartupHealthState.DatabaseError(e.message ?: "Reset failed")
        }
    }

    fun observeAccounts(): Flow<CryptoResult<List<DecryptedAccount>>> {
        return accountDao.observeAll()
            .map { entities -> decryptEntities(entities) }
            .catch { emit(CryptoResult.Failure(CryptoFailureReason.CORRUPT_DATA, it)) }
            .flowOn(Dispatchers.IO)
    }

    suspend fun getAllDecryptedAccounts(): CryptoResult<List<DecryptedAccount>> = withContext(Dispatchers.IO) {
        decryptEntities(accountDao.getAll())
    }

    suspend fun prepareImportPreview(accounts: List<MigrationAccount>): CryptoResult<ImportPreviewResult> =
        withContext(Dispatchers.IO) {
            val dekResult = keyManager.getDek()
            if (dekResult !is CryptoResult.Success) {
                return@withContext CryptoResult.Failure(
                    (dekResult as CryptoResult.Failure).reason,
                    dekResult.cause
                )
            }
            val dek = dekResult.value
            val dedupSubkey = CryptoBox.deriveDedupSubkey(dek)
            try {
                val existingKeys = accountDao.getAllDedupKeys().toHashSet()
                val seenInBatch = HashSet<String>()
                val candidates = accounts.map { acc ->
                    val dedupKey = CryptoBox.computeDedupKey(dedupSubkey, acc.type.code, acc.secret)
                    val exists = existingKeys.contains(dedupKey) || !seenInBatch.add(dedupKey)
                    ImportCandidate(account = acc, alreadyExists = exists)
                }
                CryptoResult.Success(ImportPreviewResult(candidates))
            } finally {
                dek.fill(0)
                dedupSubkey.fill(0)
            }
        }

    suspend fun importAccounts(accounts: List<MigrationAccount>): CryptoResult<ImportSummary> =
        withContext(Dispatchers.IO) {
            if (accounts.isEmpty()) {
                return@withContext CryptoResult.Success(ImportSummary(0, 0))
            }
            val dekResult = keyManager.getDek()
            if (dekResult !is CryptoResult.Success) {
                return@withContext CryptoResult.Failure(
                    (dekResult as CryptoResult.Failure).reason,
                    dekResult.cause
                )
            }
            val dek = dekResult.value
            val dedupSubkey = CryptoBox.deriveDedupSubkey(dek)
            try {
                val existingKeys = accountDao.getAllDedupKeys().toHashSet()
                var nextSortOrder = accountDao.maxSortOrder() + 1
                val now = System.currentTimeMillis()
                val entitiesToInsert = mutableListOf<AccountEntity>()
                val seenInBatch = HashSet<String>()
                var skipped = 0

                for (acc in accounts) {
                    val dedupKey = CryptoBox.computeDedupKey(dedupSubkey, acc.type.code, acc.secret)
                    if (existingKeys.contains(dedupKey) || !seenInBatch.add(dedupKey)) {
                        skipped++
                        continue
                    }
                    val id = UUID.randomUUID().toString()
                    val encResult = CryptoBox.encrypt(
                        dek = dek,
                        plaintext = acc.secret,
                        aad = id.toByteArray(Charsets.UTF_8)
                    )
                    if (encResult !is CryptoResult.Success) {
                        return@withContext CryptoResult.Failure(
                            (encResult as CryptoResult.Failure).reason,
                            encResult.cause
                        )
                    }
                    entitiesToInsert += AccountEntity(
                        id = id,
                        issuer = acc.issuer,
                        name = acc.name,
                        secretEnc = encResult.value,
                        dedupKey = dedupKey,
                        type = acc.type.code,
                        algorithm = acc.algorithm.code,
                        digits = acc.digits,
                        period = acc.period,
                        counter = acc.counter,
                        sortOrder = nextSortOrder++,
                        createdAt = now
                    )
                }

                val insertedCount = if (entitiesToInsert.isNotEmpty()) {
                    accountDao.insertAllAtomic(entitiesToInsert)
                } else {
                    0
                }
                val skippedTotal = skipped + (entitiesToInsert.size - insertedCount)
                CryptoResult.Success(ImportSummary(addedCount = insertedCount, skippedExistingCount = skippedTotal))
            } finally {
                dek.fill(0)
                dedupSubkey.fill(0)
            }
        }

    suspend fun extractAccountSecret(accountId: String): CryptoResult<ExtractedAccountSecret?> =
        withContext(Dispatchers.IO) {
            val entity = accountDao.getById(accountId) ?: return@withContext CryptoResult.Success(null)
            when (val res = decryptEntities(listOf(entity))) {
                is CryptoResult.Failure -> res
                is CryptoResult.Success -> {
                    val acc = res.value.firstOrNull() ?: return@withContext CryptoResult.Success(null)
                    try {
                        val secretBase32 = OtpUriBuilder.encodeBase32(acc.secret)
                        val otpAuthUri = OtpUriBuilder.buildOtpAuthUri(
                            type = acc.type,
                            issuer = acc.issuer,
                            name = acc.name,
                            secretBase32 = secretBase32,
                            algorithm = acc.algorithm,
                            digits = acc.digits,
                            period = acc.period,
                            counter = acc.counter
                        )
                        CryptoResult.Success(
                            ExtractedAccountSecret(
                                id = acc.id,
                                issuer = acc.issuer,
                                name = acc.name,
                                type = acc.type,
                                algorithm = acc.algorithm,
                                digits = acc.digits,
                                period = acc.period,
                                counter = acc.counter,
                                secretBase32 = secretBase32,
                                otpAuthUri = otpAuthUri
                            )
                        )
                    } finally {
                        acc.secret.fill(0)
                    }
                }
            }
        }

    suspend fun buildExportQrUris(selectedIds: Set<String>): CryptoResult<List<String>> =
        withContext(Dispatchers.IO) {
            when (val accountsRes = getAllDecryptedAccounts()) {
                is CryptoResult.Failure -> accountsRes
                is CryptoResult.Success -> {
                    val selected = accountsRes.value
                        .filter { selectedIds.contains(it.id) }
                        .map {
                            MigrationAccount(
                                secret = it.secret,
                                name = it.name,
                                issuer = it.issuer,
                                algorithm = it.algorithm,
                                digits = it.digits,
                                type = it.type,
                                counter = it.counter,
                                period = it.period
                            )
                        }
                    val uris = MigrationBuilder.buildBatchUris(selected)
                    selected.forEach { it.secret.fill(0) }
                    accountsRes.value.forEach { it.secret.fill(0) }
                    CryptoResult.Success(uris)
                }
            }
        }

    suspend fun createBackupBytes(selectedIds: Set<String>, password: CharArray): CryptoResult<ByteArray> =
        withContext(Dispatchers.IO) {
            when (val accountsRes = getAllDecryptedAccounts()) {
                is CryptoResult.Failure -> accountsRes
                is CryptoResult.Success -> {
                    val records = accountsRes.value
                        .filter { selectedIds.contains(it.id) }
                        .map {
                            BackupAccountRecord(
                                issuer = it.issuer,
                                name = it.name,
                                secret = it.secret.copyOf(),
                                type = it.type,
                                algorithm = it.algorithm,
                                digits = it.digits,
                                period = it.period,
                                counter = it.counter,
                                sortOrder = it.sortOrder
                            )
                        }
                    try {
                        val encoded = BackupCodec.encode(records, password)
                        prefs.markBackupCreated()
                        CryptoResult.Success(encoded)
                    } finally {
                        records.forEach { it.secret.fill(0) }
                        accountsRes.value.forEach { it.secret.fill(0) }
                    }
                }
            }
        }

    suspend fun restoreFromBackup(
        fileBytes: ByteArray,
        password: CharArray,
        replaceLostVault: Boolean
    ): RestoreResult = withContext(Dispatchers.IO) {
        val decoded = BackupCodec.decode(fileBytes, password)
        if (decoded !is BackupDecodeResult.Success) {
            return@withContext RestoreResult.InvalidPasswordOrCorrupt
        }
        val migrationAccounts = decoded.accounts.map { rec ->
            MigrationAccount(
                secret = rec.secret,
                name = rec.name,
                issuer = rec.issuer,
                algorithm = rec.algorithm,
                digits = rec.digits,
                type = rec.type,
                counter = rec.counter,
                period = rec.period
            )
        }
        try {
            if (replaceLostVault) {
                val resetState = resetVaultAndStartFresh()
                if (resetState !is StartupHealthState.Ready) {
                    return@withContext RestoreResult.VaultError
                }
            }
            return@withContext when (val importRes = importAccounts(migrationAccounts)) {
                is CryptoResult.Success -> RestoreResult.Success(importRes.value)
                is CryptoResult.Failure -> RestoreResult.VaultError
            }
        } finally {
            decoded.accounts.forEach { it.secret.fill(0) }
        }
    }

    suspend fun incrementHotpCounter(accountId: String) = withContext(Dispatchers.IO) {
        accountDao.incrementCounter(accountId)
    }

    suspend fun deleteAccounts(ids: List<String>) = withContext(Dispatchers.IO) {
        if (ids.isNotEmpty()) {
            accountDao.deleteByIds(ids)
        }
    }

    suspend fun reorderAccounts(orderedIds: List<String>) = withContext(Dispatchers.IO) {
        accountDao.updateSortOrders(orderedIds)
    }

    fun clearSessionSecrets() {
        keyManager.clearInMemoryDek()
    }

    private suspend fun writeMetaCanary(dek: ByteArray) {
        val encCanary = CryptoBox.encrypt(dek, CANARY_PLAINTEXT, CANARY_AAD)
        if (encCanary is CryptoResult.Success) {
            metaDao.upsert(MetaEntity(META_CANARY, encCanary.value))
            val versionBytes = ByteBuffer.allocate(4).putInt(1).array()
            metaDao.upsert(MetaEntity(META_SCHEMA_VERSION, versionBytes))
        }
    }

    private fun decryptEntities(entities: List<AccountEntity>): CryptoResult<List<DecryptedAccount>> {
        if (entities.isEmpty()) return CryptoResult.Success(emptyList())
        val dekResult = keyManager.getDek()
        if (dekResult !is CryptoResult.Success) {
            return CryptoResult.Failure(
                (dekResult as CryptoResult.Failure).reason,
                dekResult.cause
            )
        }
        val dek = dekResult.value
        return try {
            val decryptedList = ArrayList<DecryptedAccount>(entities.size)
            for (entity in entities) {
                val decRes = CryptoBox.decrypt(
                    dek = dek,
                    blob = entity.secretEnc,
                    aad = entity.id.toByteArray(Charsets.UTF_8)
                )
                if (decRes !is CryptoResult.Success) {
                    decryptedList.forEach { it.secret.fill(0) }
                    return CryptoResult.Failure(
                        (decRes as CryptoResult.Failure).reason,
                        decRes.cause
                    )
                }
                val otpType = OtpType.fromCode(entity.type) ?: OtpType.TOTP
                val otpAlg = OtpAlgorithm.fromCode(entity.algorithm) ?: OtpAlgorithm.SHA1
                decryptedList += DecryptedAccount(
                    id = entity.id,
                    issuer = entity.issuer,
                    name = entity.name,
                    secret = decRes.value,
                    type = otpType,
                    algorithm = otpAlg,
                    digits = entity.digits,
                    period = entity.period,
                    counter = entity.counter,
                    sortOrder = entity.sortOrder,
                    createdAt = entity.createdAt
                )
            }
            CryptoResult.Success(decryptedList)
        } finally {
            dek.fill(0)
        }
    }
}
