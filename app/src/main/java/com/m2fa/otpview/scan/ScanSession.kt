package com.m2fa.otpview.scan

import com.m2fa.otpview.migration.MigrationAccount
import com.m2fa.otpview.migration.MigrationBatchPayload
import com.m2fa.otpview.migration.SkippedMigrationAccount

sealed interface ScanStepOutcome {
    data class Accepted(
        val scannedCount: Int,
        val totalExpected: Int,
        val isComplete: Boolean
    ) : ScanStepOutcome

    data object DuplicateQrInSession : ScanStepOutcome

    data class DifferentBatchSession(
        val incomingPayload: MigrationBatchPayload
    ) : ScanStepOutcome
}

data class ScanSessionSnapshot(
    val batchId: Int? = null,
    val expectedBatchSize: Int = 1,
    val scannedIndices: Set<Int> = emptySet(),
    val collectedAccounts: List<MigrationAccount> = emptyList(),
    val skippedAccounts: List<SkippedMigrationAccount> = emptyList()
) {
    val scannedCount: Int get() = scannedIndices.size
    val isActive: Boolean get() = batchId != null
    val isComplete: Boolean get() = isActive && scannedIndices.size >= expectedBatchSize
}

/**
 * Tracks multi-QR batch migration sessions (PRD I-02).
 */
class ScanSession {
    private var snapshot = ScanSessionSnapshot()

    fun getSnapshot(): ScanSessionSnapshot = snapshot

    fun reset() {
        snapshot = ScanSessionSnapshot()
    }

    fun onPayloadScanned(payload: MigrationBatchPayload): ScanStepOutcome {
        val currentBatchId = snapshot.batchId
        if (currentBatchId == null) {
            snapshot = ScanSessionSnapshot(
                batchId = payload.batchId,
                expectedBatchSize = payload.batchSize.coerceAtLeast(1),
                scannedIndices = setOf(payload.batchIndex),
                collectedAccounts = payload.accounts,
                skippedAccounts = payload.skippedAccounts
            )
            return ScanStepOutcome.Accepted(
                scannedCount = snapshot.scannedCount,
                totalExpected = snapshot.expectedBatchSize,
                isComplete = snapshot.isComplete
            )
        }

        if (payload.batchId != currentBatchId) {
            return ScanStepOutcome.DifferentBatchSession(payload)
        }

        if (snapshot.scannedIndices.contains(payload.batchIndex)) {
            return ScanStepOutcome.DuplicateQrInSession
        }

        snapshot = snapshot.copy(
            expectedBatchSize = maxOf(snapshot.expectedBatchSize, payload.batchSize),
            scannedIndices = snapshot.scannedIndices + payload.batchIndex,
            collectedAccounts = snapshot.collectedAccounts + payload.accounts,
            skippedAccounts = snapshot.skippedAccounts + payload.skippedAccounts
        )
        return ScanStepOutcome.Accepted(
            scannedCount = snapshot.scannedCount,
            totalExpected = snapshot.expectedBatchSize,
            isComplete = snapshot.isComplete
        )
    }

    fun startNewSessionWith(payload: MigrationBatchPayload): ScanStepOutcome {
        reset()
        return onPayloadScanned(payload)
    }
}
