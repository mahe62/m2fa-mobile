package com.m2fa.otpview.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.m2fa.otpview.OtpViewApplication
import com.m2fa.otpview.crypto.CryptoResult
import com.m2fa.otpview.data.AccountRepository
import com.m2fa.otpview.data.DecryptedAccount
import com.m2fa.otpview.data.ExtractedAccountSecret
import com.m2fa.otpview.data.ImportCandidate
import com.m2fa.otpview.data.ImportSummary
import com.m2fa.otpview.data.RestoreResult
import com.m2fa.otpview.data.StartupHealthState
import com.m2fa.otpview.migration.MigrationAccount
import com.m2fa.otpview.migration.SkippedMigrationAccount
import com.m2fa.otpview.otp.OtpGenerator
import com.m2fa.otpview.otp.OtpType
import com.m2fa.otpview.security.DeviceSecurityStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class AccountOtpUiItem(
    val id: String,
    val issuer: String,
    val name: String,
    val type: OtpType,
    val digits: Int,
    val period: Int,
    val counter: Long,
    val sortOrder: Int,
    val currentCode: String,
    val nextCode: String?
)

data class PendingImportState(
    val candidates: List<ImportCandidate> = emptyList(),
    val skippedAccounts: List<SkippedMigrationAccount> = emptyList(),
    val replaceLostVaultOnConfirm: Boolean = false
)

class OtpSessionViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as OtpViewApplication
    val container = app.container
    private val repository: AccountRepository = container.repository
    val preferences = container.preferences
    val lockManager = container.lockManager
    val clipboardHelper = container.clipboardHelper

    private val _healthState = MutableStateFlow<StartupHealthState>(StartupHealthState.Checking)
    val healthState: StateFlow<StartupHealthState> = _healthState.asStateFlow()

    private val _isUnlocked = MutableStateFlow(!preferences.settings.value.biometricEnabled)
    val isUnlocked: StateFlow<Boolean> = _isUnlocked.asStateFlow()

    private val _decryptedAccounts = MutableStateFlow<List<DecryptedAccount>>(emptyList())

    private val _uiAccounts = MutableStateFlow<List<AccountOtpUiItem>>(emptyList())
    val uiAccounts: StateFlow<List<AccountOtpUiItem>> = _uiAccounts.asStateFlow()

    private val _pendingImport = MutableStateFlow<PendingImportState?>(null)
    val pendingImport: StateFlow<PendingImportState?> = _pendingImport.asStateFlow()

    private val _exportSelectedIds = MutableStateFlow<Set<String>>(emptySet())
    val exportSelectedIds: StateFlow<Set<String>> = _exportSelectedIds.asStateFlow()

    private val _exportQrUris = MutableStateFlow<List<String>>(emptyList())
    val exportQrUris: StateFlow<List<String>> = _exportQrUris.asStateFlow()

    private val _extractedSecret = MutableStateFlow<ExtractedAccountSecret?>(null)
    val extractedSecret: StateFlow<ExtractedAccountSecret?> = _extractedSecret.asStateFlow()

    private val _bannerMessage = MutableStateFlow<String?>(null)
    val bannerMessage: StateFlow<String?> = _bannerMessage.asStateFlow()

    private val _deviceSecurityStatus = MutableStateFlow(lockManager.checkDeviceSecurity())
    val deviceSecurityStatus: StateFlow<DeviceSecurityStatus> = _deviceSecurityStatus.asStateFlow()

    private var observeJob: Job? = null
    private val lastSlicesByAccountId = HashMap<String, Long>()

    init {
        runHealthCheck()
    }

    fun runHealthCheck() {
        viewModelScope.launch {
            _healthState.value = StartupHealthState.Checking
            val state = repository.performStartupHealthCheck()
            _healthState.value = state
            if (state is StartupHealthState.Ready) {
                startObservingAccounts()
            }
        }
    }

    fun refreshDeviceSecurityStatus() {
        _deviceSecurityStatus.value = lockManager.checkDeviceSecurity()
    }

    fun onUnlocked() {
        _isUnlocked.value = true
        lockManager.resetBackgroundTimer()
        recomputeOtps(System.currentTimeMillis(), forceAll = true)
    }

    fun lockApp() {
        if (preferences.settings.value.biometricEnabled) {
            _extractedSecret.value = null
            _isUnlocked.value = false
        }
    }

    fun onForegroundCheckLock() {
        refreshDeviceSecurityStatus()
        if (lockManager.shouldLockOnForeground()) {
            _extractedSecret.value = null
            _isUnlocked.value = false
        }
    }

    fun onBackgrounded() {
        lockManager.onAppBackgrounded()
    }

    private fun startObservingAccounts() {
        observeJob?.cancel()
        observeJob = viewModelScope.launch {
            repository.observeAccounts().collect { res ->
                when (res) {
                    is CryptoResult.Success -> {
                        clearSecretList(_decryptedAccounts.value)
                        _decryptedAccounts.value = res.value
                        recomputeOtps(System.currentTimeMillis(), forceAll = true)
                    }
                    is CryptoResult.Failure -> {
                        clearSecretList(_decryptedAccounts.value)
                        _decryptedAccounts.value = emptyList()
                        _uiAccounts.value = emptyList()
                        _healthState.value = StartupHealthState.KeyLost
                    }
                }
            }
        }
    }

    /**
     * Recomputes TOTP codes only when an account crosses its period boundary (or on forceAll).
     */
    fun onTimeTick(nowMillis: Long) {
        val currentList = _decryptedAccounts.value
        if (currentList.isEmpty()) return

        var needsUpdate = false
        for (acc in currentList) {
            if (acc.type == OtpType.TOTP) {
                val slice = OtpGenerator.currentTimeSlice(nowMillis, acc.period)
                if (lastSlicesByAccountId[acc.id] != slice) {
                    needsUpdate = true
                    break
                }
            }
        }
        if (needsUpdate) {
            recomputeOtps(nowMillis, forceAll = false)
        }
    }

    private fun recomputeOtps(nowMillis: Long, forceAll: Boolean) {
        val list = _decryptedAccounts.value
        if (list.isEmpty()) {
            _uiAccounts.value = emptyList()
            lastSlicesByAccountId.clear()
            return
        }

        val existingById = _uiAccounts.value.associateBy { it.id }
        val updated = ArrayList<AccountOtpUiItem>(list.size)

        for (acc in list) {
            val item = if (acc.type == OtpType.HOTP) {
                val prev = existingById[acc.id]
                if (!forceAll && prev != null && prev.counter == acc.counter) {
                    prev
                } else {
                    val code = OtpGenerator.generateHotp(
                        secret = acc.secret,
                        counter = acc.counter,
                        digits = acc.digits,
                        algorithm = acc.algorithm
                    )
                    AccountOtpUiItem(
                        id = acc.id,
                        issuer = acc.issuer,
                        name = acc.name,
                        type = acc.type,
                        digits = acc.digits,
                        period = acc.period,
                        counter = acc.counter,
                        sortOrder = acc.sortOrder,
                        currentCode = code,
                        nextCode = null
                    )
                }
            } else {
                val slice = OtpGenerator.currentTimeSlice(nowMillis, acc.period)
                val prev = existingById[acc.id]
                if (!forceAll && prev != null && lastSlicesByAccountId[acc.id] == slice) {
                    prev
                } else {
                    lastSlicesByAccountId[acc.id] = slice
                    val code = OtpGenerator.generateTotp(
                        secret = acc.secret,
                        timeMillis = nowMillis,
                        periodSeconds = acc.period,
                        digits = acc.digits,
                        algorithm = acc.algorithm
                    )
                    val next = OtpGenerator.nextTotp(
                        secret = acc.secret,
                        timeMillis = nowMillis,
                        periodSeconds = acc.period,
                        digits = acc.digits,
                        algorithm = acc.algorithm
                    )
                    AccountOtpUiItem(
                        id = acc.id,
                        issuer = acc.issuer,
                        name = acc.name,
                        type = acc.type,
                        digits = acc.digits,
                        period = acc.period,
                        counter = acc.counter,
                        sortOrder = acc.sortOrder,
                        currentCode = code,
                        nextCode = next
                    )
                }
            }
            updated += item
        }
        _uiAccounts.value = updated
    }

    fun copyAccountCode(item: AccountOtpUiItem) {
        val label = item.issuer.ifBlank { item.name }.ifBlank { "m2FA" }
        clipboardHelper.copyOtpCode(label, item.currentCode)
        _bannerMessage.value = "Kode disalin (otomatis terhapus dalam 30 dtk)"
    }

    fun extractAccountSecret(accountId: String) {
        viewModelScope.launch {
            when (val res = repository.extractAccountSecret(accountId)) {
                is CryptoResult.Success -> {
                    val extracted = res.value
                    if (extracted == null) {
                        _bannerMessage.value = "Akun tidak ditemukan"
                    } else {
                        _extractedSecret.value = extracted
                    }
                }
                is CryptoResult.Failure -> {
                    _healthState.value = StartupHealthState.KeyLost
                }
            }
        }
    }

    fun clearExtractedSecret() {
        _extractedSecret.value = null
    }

    fun copyExtractedSecret(item: ExtractedAccountSecret) {
        val label = item.issuer.ifBlank { item.name }.ifBlank { "m2FA Secret" }
        clipboardHelper.copySensitiveText(label, item.secretBase32)
        _bannerMessage.value = "Secret disalin (otomatis terhapus dalam 30 dtk)"
    }

    fun copyExtractedOtpAuthUri(item: ExtractedAccountSecret) {
        val label = item.issuer.ifBlank { item.name }.ifBlank { "m2FA URI" }
        clipboardHelper.copySensitiveText(label, item.otpAuthUri)
        _bannerMessage.value = "URI otpauth disalin (otomatis terhapus dalam 30 dtk)"
    }

    fun incrementHotp(accountId: String) {
        viewModelScope.launch {
            repository.incrementHotpCounter(accountId)
        }
    }

    fun deleteAccounts(ids: List<String>) {
        viewModelScope.launch {
            repository.deleteAccounts(ids)
            _bannerMessage.value = if (ids.size == 1) {
                "Akun dihapus permanen"
            } else {
                "${ids.size} akun dihapus permanen"
            }
        }
    }

    fun moveAccount(accountId: String, direction: Int) {
        val current = _uiAccounts.value.map { it.id }.toMutableList()
        val idx = current.indexOf(accountId)
        if (idx < 0) return
        val target = idx + direction
        if (target !in current.indices) return
        val moved = current.removeAt(idx)
        current.add(target, moved)
        viewModelScope.launch {
            repository.reorderAccounts(current)
        }
    }

    fun reorderAccounts(orderedIds: List<String>) {
        viewModelScope.launch {
            repository.reorderAccounts(orderedIds)
        }
    }

    suspend fun prepareImport(
        accounts: List<MigrationAccount>,
        skippedAccounts: List<SkippedMigrationAccount>,
        fromRecoveryFlow: Boolean
    ): Boolean {
        return if (fromRecoveryFlow) {
            val candidates = accounts.map { ImportCandidate(it, alreadyExists = false) }
            _pendingImport.value = PendingImportState(
                candidates = candidates,
                skippedAccounts = skippedAccounts,
                replaceLostVaultOnConfirm = true
            )
            true
        } else {
            when (val res = repository.prepareImportPreview(accounts)) {
                is CryptoResult.Success -> {
                    _pendingImport.value = PendingImportState(
                        candidates = res.value.candidates,
                        skippedAccounts = skippedAccounts,
                        replaceLostVaultOnConfirm = false
                    )
                    true
                }
                is CryptoResult.Failure -> {
                    _healthState.value = StartupHealthState.KeyLost
                    false
                }
            }
        }
    }

    suspend fun commitImport(selectedAccounts: List<MigrationAccount>): ImportSummary? {
        val state = _pendingImport.value ?: return null
        if (state.replaceLostVaultOnConfirm) {
            val resetState = repository.resetVaultAndStartFresh()
            if (resetState !is StartupHealthState.Ready) {
                _healthState.value = resetState
                return null
            }
            _healthState.value = StartupHealthState.Ready
            startObservingAccounts()
        }

        return when (val res = repository.importAccounts(selectedAccounts)) {
            is CryptoResult.Success -> {
                val totalAlreadyExisting = state.candidates.count { it.alreadyExists } + res.value.skippedExistingCount
                val summary = ImportSummary(res.value.addedCount, totalAlreadyExisting)
                clearPendingImport()
                _bannerMessage.value = "Ditambahkan ${summary.addedCount}, dilewati ${summary.skippedExistingCount} (sudah ada)"
                summary
            }
            is CryptoResult.Failure -> {
                _healthState.value = StartupHealthState.KeyLost
                null
            }
        }
    }

    fun clearPendingImport() {
        _pendingImport.value?.candidates?.forEach { it.account.secret.fill(0) }
        _pendingImport.value = null
    }

    fun setExportSelection(selectedIds: Set<String>) {
        _exportSelectedIds.value = selectedIds
    }

    suspend fun generateExportQrUris(selectedIds: Set<String>): Boolean {
        _exportSelectedIds.value = selectedIds
        return when (val res = repository.buildExportQrUris(selectedIds)) {
            is CryptoResult.Success -> {
                _exportQrUris.value = res.value
                true
            }
            is CryptoResult.Failure -> {
                _healthState.value = StartupHealthState.KeyLost
                false
            }
        }
    }

    fun clearExportQrUris() {
        _exportQrUris.value = emptyList()
    }

    suspend fun createBackupFile(uri: Uri, password: CharArray): Boolean {
        val ids = _exportSelectedIds.value
        val result = repository.createBackupBytes(ids, password)
        password.fill('\u0000')
        return when (result) {
            is CryptoResult.Success -> {
                val written = withContext(Dispatchers.IO) {
                    runCatching {
                        app.contentResolver.openOutputStream(uri)?.use { out ->
                            out.write(result.value)
                            out.flush()
                        } ?: throw IllegalStateException("Cannot open output stream")
                    }.isSuccess
                }
                if (written) {
                    _bannerMessage.value = "Backup terenkripsi berhasil disimpan"
                }
                written
            }
            is CryptoResult.Failure -> {
                _healthState.value = StartupHealthState.KeyLost
                false
            }
        }
    }

    suspend fun restoreFromBackupUri(
        uri: Uri,
        password: CharArray,
        replaceLostVault: Boolean
    ): RestoreResult {
        val bytes = withContext(Dispatchers.IO) {
            runCatching {
                app.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            }.getOrNull()
        }
        if (bytes == null) {
            password.fill('\u0000')
            return RestoreResult.InvalidPasswordOrCorrupt
        }
        val res = repository.restoreFromBackup(bytes, password, replaceLostVault)
        password.fill('\u0000')
        when (res) {
            is RestoreResult.Success -> {
                if (replaceLostVault) {
                    _healthState.value = StartupHealthState.Ready
                    startObservingAccounts()
                }
                _bannerMessage.value =
                    "Dipulihkan: ditambahkan ${res.summary.addedCount}, dilewati ${res.summary.skippedExistingCount} (sudah ada)"
            }
            RestoreResult.VaultError -> {
                _healthState.value = StartupHealthState.KeyLost
            }
            RestoreResult.InvalidPasswordOrCorrupt -> Unit
        }
        return res
    }

    fun resetVaultCompletely() {
        viewModelScope.launch {
            _extractedSecret.value = null
            clearSecretList(_decryptedAccounts.value)
            _decryptedAccounts.value = emptyList()
            _uiAccounts.value = emptyList()
            val newState = repository.resetVaultAndStartFresh()
            _healthState.value = newState
            if (newState is StartupHealthState.Ready) {
                startObservingAccounts()
                _bannerMessage.value = "Penyimpanan lokal direset. Silakan impor akun baru."
            }
        }
    }

    fun postBannerMessage(msg: String) {
        _bannerMessage.value = msg
    }

    fun consumeBannerMessage() {
        _bannerMessage.value = null
    }

    override fun onCleared() {
        super.onCleared()
        clearSecretList(_decryptedAccounts.value)
        clearPendingImport()
        repository.clearSessionSecrets()
    }

    private fun clearSecretList(list: List<DecryptedAccount>) {
        list.forEach { it.secret.fill(0) }
    }
}
