package com.m2fa.otpview.ui.importpreview

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.m2fa.otpview.data.ImportCandidate
import com.m2fa.otpview.migration.MigrationAccount
import com.m2fa.otpview.migration.SkipReason
import com.m2fa.otpview.ui.PendingImportState
import com.m2fa.otpview.ui.theme.OtpColors

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ImportPreviewScreen(
    pendingState: PendingImportState?,
    onCancel: () -> Unit,
    onConfirmImport: (List<MigrationAccount>) -> Unit
) {
    val candidates = pendingState?.candidates.orEmpty()
    val newCandidates = remember(candidates) {
        candidates.mapIndexedNotNull { idx, c -> if (!c.alreadyExists) idx to c else null }
    }
    val existingCandidates = remember(candidates) {
        candidates.filter { it.alreadyExists }
    }

    var selectedNewIndices by remember(candidates) {
        mutableStateOf(newCandidates.map { it.first }.toSet())
    }

    val selectedCount = selectedNewIndices.size

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text("Pratinjau Impor", fontWeight = FontWeight.SemiBold) },
                navigationIcon = {
                    IconButton(onClick = onCancel) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Kembali")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface
                )
            )
        },
        bottomBar = {
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant,
                tonalElevation = 4.dp,
                shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = if (newCandidates.isEmpty()) {
                            "Tidak ada akun baru. Semua sudah ada di aplikasi."
                        } else {
                            "$selectedCount akun baru akan ditambahkan"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Button(
                        onClick = {
                            val selectedAccounts = newCandidates
                                .filter { selectedNewIndices.contains(it.first) }
                                .map { it.second.account }
                            onConfirmImport(selectedAccounts)
                        },
                        enabled = selectedCount > 0,
                        shape = RoundedCornerShape(50),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = OtpColors.MintPrimary,
                            contentColor = OtpColors.MintOnPrimary
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                    ) {
                        Text(
                            text = if (selectedCount > 0) "Impor $selectedCount Akun" else "Tidak Ada Akun Baru",
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    TextButton(onClick = onCancel) {
                        Text("Batal", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            val skipped = pendingState?.skippedAccounts.orEmpty()
            if (skipped.isNotEmpty()) {
                item {
                    Surface(
                        color = OtpColors.WarningBgDark,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        val md5Count = skipped.count { it.reason == SkipReason.UNSUPPORTED_MD5 }
                        val msg = if (md5Count > 0) {
                            "${skipped.size} akun dilewati ($md5Count memakai MD5 yang tidak didukung)."
                        } else {
                            "${skipped.size} akun tidak valid dilewati."
                        }
                        Text(
                            text = msg,
                            color = Color(0xFFE7C67A),
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }
            }

            if (newCandidates.isNotEmpty()) {
                item {
                    Text(
                        text = "Baru (${newCandidates.size})",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(vertical = 4.dp)
                    )
                }
                itemsIndexed(newCandidates, key = { _, pair -> "new_${pair.first}" }) { _, (origIdx, item) ->
                    val checked = selectedNewIndices.contains(origIdx)
                    ImportPreviewCard(
                        candidate = item,
                        checked = checked,
                        enabled = true,
                        badgeText = "Baru",
                        isNew = true,
                        onToggle = {
                            selectedNewIndices = if (checked) {
                                selectedNewIndices - origIdx
                            } else {
                                selectedNewIndices + origIdx
                            }
                        }
                    )
                }
            }

            if (existingCandidates.isNotEmpty()) {
                item {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Sudah ada (${existingCandidates.size})",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 4.dp)
                    )
                }
                itemsIndexed(existingCandidates, key = { idx, _ -> "existing_$idx" }) { _, item ->
                    ImportPreviewCard(
                        candidate = item,
                        checked = false,
                        enabled = false,
                        badgeText = "Sudah ada",
                        isNew = false,
                        onToggle = {}
                    )
                }
            }
        }
    }
}

@Composable
private fun ImportPreviewCard(
    candidate: ImportCandidate,
    checked: Boolean,
    enabled: Boolean,
    badgeText: String,
    isNew: Boolean,
    onToggle: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = if (enabled) 1f else 0.55f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = if (enabled) 1f else 0.5f)),
        modifier = Modifier
            .fillMaxWidth()
            .then(if (enabled) Modifier.clickable(onClick = onToggle) else Modifier)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Checkbox(
                checked = checked,
                onCheckedChange = if (enabled) { _ -> onToggle() } else null,
                enabled = enabled,
                colors = CheckboxDefaults.colors(
                    checkedColor = OtpColors.MintPrimary,
                    checkmarkColor = OtpColors.MintOnPrimary
                )
            )
            Spacer(modifier = Modifier.width(6.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = candidate.account.issuer.ifBlank { candidate.account.name.ifBlank { "Akun OTP" } },
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (candidate.account.name.isNotBlank() && candidate.account.issuer.isNotBlank()) {
                    Text(
                        text = candidate.account.name,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = badgeText,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                color = if (isNew) OtpColors.BadgeNewText else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .background(
                        color = if (isNew) OtpColors.BadgeNewBg else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f),
                        shape = RoundedCornerShape(50)
                    )
                    .padding(horizontal = 10.dp, vertical = 4.dp)
            )
        }
    }
}
