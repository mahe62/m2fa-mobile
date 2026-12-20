package com.m2fa.otpview.ui.list

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.FileUpload
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material.icons.outlined.SelectAll
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.SwapVert
import androidx.compose.material.icons.outlined.VpnKey
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.m2fa.otpview.data.ExtractedAccountSecret
import com.m2fa.otpview.otp.OtpGenerator
import com.m2fa.otpview.otp.OtpType
import com.m2fa.otpview.security.TimeUtils
import com.m2fa.otpview.ui.AccountOtpUiItem
import com.m2fa.otpview.ui.theme.OtpColors

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OtpListScreen(
    accounts: List<AccountOtpUiItem>,
    autoCopyOnTap: Boolean,
    hasCreatedBackup: Boolean,
    bannerMessage: String?,
    onConsumeBannerMessage: () -> Unit,
    onTimeTick: (Long) -> Unit,
    onCopyCode: (AccountOtpUiItem) -> Unit,
    onExtractSecret: (AccountOtpUiItem) -> Unit,
    extractedSecret: ExtractedAccountSecret?,
    onDismissExtractedSecret: () -> Unit,
    onCopyExtractedSecret: (ExtractedAccountSecret) -> Unit,
    onCopyExtractedUri: (ExtractedAccountSecret) -> Unit,
    onIncrementHotp: (String) -> Unit,
    onDeleteAccounts: (List<String>) -> Unit,
    onMoveAccount: (String, Int) -> Unit,
    onOpenScanner: () -> Unit,
    onOpenGalleryImport: () -> Unit,
    onOpenExport: () -> Unit,
    onOpenRestoreBackup: () -> Unit,
    onOpenSettings: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val snackbarHostState = remember { SnackbarHostState() }

    var nowMillis by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var isAutoTimeOn by remember { mutableStateOf(TimeUtils.isAutoTimeEnabled(context)) }
    var backupReminderDismissed by remember { mutableStateOf(false) }

    var searchActive by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var menuExpanded by remember { mutableStateOf(false) }

    var selectionMode by remember { mutableStateOf(false) }
    var selectedIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var reorderMode by remember { mutableStateOf(false) }

    var contextItem by remember { mutableStateOf<AccountOtpUiItem?>(null) }
    var deleteTargets by remember { mutableStateOf<List<AccountOtpUiItem>>(emptyList()) }

    // Single synchronized 60/120 FPS clock for all countdown rings and exact boundary updates
    LaunchedEffect(Unit) {
        while (true) {
            withFrameNanos {
                val now = System.currentTimeMillis()
                nowMillis = now
                onTimeTick(now)
            }
        }
    }

    // Re-check automatic date/time when returning to foreground
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                isAutoTimeOn = TimeUtils.isAutoTimeEnabled(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(bannerMessage) {
        if (bannerMessage != null) {
            snackbarHostState.showSnackbar(bannerMessage)
            onConsumeBannerMessage()
        }
    }

    val filteredAccounts = remember(accounts, searchQuery) {
        if (searchQuery.isBlank()) {
            accounts
        } else {
            val q = searchQuery.trim()
            accounts.filter {
                it.issuer.contains(q, ignoreCase = true) || it.name.contains(q, ignoreCase = true)
            }
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
            when {
                selectionMode -> {
                    TopAppBar(
                        navigationIcon = {
                            IconButton(onClick = {
                                selectionMode = false
                                selectedIds = emptySet()
                            }) {
                                Icon(Icons.Rounded.Close, contentDescription = "Batal pilih")
                            }
                        },
                        title = { Text("${selectedIds.size} dipilih", fontWeight = FontWeight.SemiBold) },
                        actions = {
                            IconButton(onClick = {
                                selectedIds = if (selectedIds.size == filteredAccounts.size) {
                                    emptySet()
                                } else {
                                    filteredAccounts.map { it.id }.toSet()
                                }
                            }) {
                                Icon(Icons.Outlined.SelectAll, contentDescription = "Pilih semua")
                            }
                            IconButton(
                                enabled = selectedIds.isNotEmpty(),
                                onClick = {
                                    deleteTargets = accounts.filter { selectedIds.contains(it.id) }
                                }
                            ) {
                                Icon(
                                    Icons.Outlined.Delete,
                                    contentDescription = "Hapus terpilih",
                                    tint = if (selectedIds.isNotEmpty()) OtpColors.DangerRed else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        },
                        colors = TopAppBarDefaults.topAppBarColors(
                            containerColor = MaterialTheme.colorScheme.surface
                        )
                    )
                }
                reorderMode -> {
                    TopAppBar(
                        navigationIcon = {
                            IconButton(onClick = { reorderMode = false }) {
                                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Selesai urutkan")
                            }
                        },
                        title = { Text("Urutkan Akun", fontWeight = FontWeight.SemiBold) },
                        actions = {
                            TextButton(onClick = { reorderMode = false }) {
                                Text("Selesai", fontWeight = FontWeight.SemiBold)
                            }
                        },
                        colors = TopAppBarDefaults.topAppBarColors(
                            containerColor = MaterialTheme.colorScheme.surface
                        )
                    )
                }
                searchActive -> {
                    TopAppBar(
                        navigationIcon = {
                            IconButton(onClick = {
                                searchActive = false
                                searchQuery = ""
                            }) {
                                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Tutup pencarian")
                            }
                        },
                        title = {
                            OutlinedTextField(
                                value = searchQuery,
                                onValueChange = { searchQuery = it },
                                placeholder = { Text("Cari issuer atau akun...") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                        },
                        actions = {
                            if (searchQuery.isNotEmpty()) {
                                IconButton(onClick = { searchQuery = "" }) {
                                    Icon(Icons.Rounded.Close, contentDescription = "Hapus teks")
                                }
                            }
                        },
                        colors = TopAppBarDefaults.topAppBarColors(
                            containerColor = MaterialTheme.colorScheme.surface
                        )
                    )
                }
                else -> {
                    TopAppBar(
                        title = {
                            Column {
                                Text("Kode OTP", fontWeight = FontWeight.Bold, fontSize = 22.sp)
                                Text(
                                    text = "m2FA",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        },
                        actions = {
                            IconButton(onClick = { searchActive = true }) {
                                Icon(Icons.Rounded.Search, contentDescription = "Cari")
                            }
                            Box {
                                IconButton(onClick = { menuExpanded = true }) {
                                    Icon(Icons.Rounded.MoreVert, contentDescription = "Menu")
                                }
                                DropdownMenu(
                                    expanded = menuExpanded,
                                    onDismissRequest = { menuExpanded = false }
                                ) {
                                    DropdownMenuItem(
                                        text = { Text("Ekspor / Backup") },
                                        leadingIcon = { Icon(Icons.Outlined.FileUpload, null) },
                                        enabled = accounts.isNotEmpty(),
                                        onClick = {
                                            menuExpanded = false
                                            onOpenExport()
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Pulihkan dari Backup") },
                                        leadingIcon = { Icon(Icons.Outlined.Restore, null) },
                                        onClick = {
                                            menuExpanded = false
                                            onOpenRestoreBackup()
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Impor QR dari Galeri") },
                                        leadingIcon = { Icon(Icons.Outlined.PhotoLibrary, null) },
                                        onClick = {
                                            menuExpanded = false
                                            onOpenGalleryImport()
                                        }
                                    )
                                    if (accounts.isNotEmpty()) {
                                        DropdownMenuItem(
                                            text = { Text("Pilih banyak / Hapus") },
                                            leadingIcon = { Icon(Icons.Outlined.SelectAll, null) },
                                            onClick = {
                                                menuExpanded = false
                                                selectionMode = true
                                                selectedIds = emptySet()
                                            }
                                        )
                                        if (accounts.size > 1) {
                                            DropdownMenuItem(
                                                text = { Text("Urutkan daftar") },
                                                leadingIcon = { Icon(Icons.Outlined.SwapVert, null) },
                                                onClick = {
                                                    menuExpanded = false
                                                    reorderMode = true
                                                }
                                            )
                                        }
                                    }
                                    DropdownMenuItem(
                                        text = { Text("Pengaturan") },
                                        leadingIcon = { Icon(Icons.Outlined.Settings, null) },
                                        onClick = {
                                            menuExpanded = false
                                            onOpenSettings()
                                        }
                                    )
                                }
                            }
                        },
                        colors = TopAppBarDefaults.topAppBarColors(
                            containerColor = MaterialTheme.colorScheme.background
                        )
                    )
                }
            }
        },
        floatingActionButton = {
            if (!selectionMode && !reorderMode) {
                FloatingActionButton(
                    onClick = onOpenScanner,
                    shape = CircleShape,
                    containerColor = OtpColors.MintPrimary,
                    contentColor = OtpColors.MintOnPrimary
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = "Pindai QR Google Authenticator")
                }
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            if (!isAutoTimeOn) {
                AutoTimeWarningBanner(
                    onClick = {
                        context.startActivity(Intent(Settings.ACTION_DATE_SETTINGS))
                    }
                )
            }

            if (accounts.isNotEmpty() && !hasCreatedBackup && !backupReminderDismissed) {
                BackupReminderBanner(
                    onBackupClick = onOpenExport,
                    onDismiss = { backupReminderDismissed = true }
                )
            }

            if (filteredAccounts.isEmpty()) {
                EmptyOtpListState(
                    isSearching = searchQuery.isNotBlank(),
                    onScanClick = onOpenScanner,
                    onRestoreClick = onOpenRestoreBackup
                )
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 92.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    itemsIndexed(
                        items = filteredAccounts,
                        key = { _, item -> item.id }
                    ) { index, item ->
                        OtpAccountCard(
                            item = item,
                            nowMillis = nowMillis,
                            selectionMode = selectionMode,
                            isSelected = selectedIds.contains(item.id),
                            reorderMode = reorderMode,
                            canMoveUp = index > 0,
                            canMoveDown = index < filteredAccounts.lastIndex,
                            onMoveUp = { onMoveAccount(item.id, -1) },
                            onMoveDown = { onMoveAccount(item.id, 1) },
                            onClick = {
                                if (selectionMode) {
                                    selectedIds = if (selectedIds.contains(item.id)) {
                                        selectedIds - item.id
                                    } else {
                                        selectedIds + item.id
                                    }
                                } else if (!reorderMode && autoCopyOnTap) {
                                    onCopyCode(item)
                                }
                            },
                            onCopyClick = { onCopyCode(item) },
                            onLongClick = {
                                if (!selectionMode && !reorderMode) {
                                    contextItem = item
                                }
                            },
                            onIncrementHotp = { onIncrementHotp(item.id) }
                        )
                    }
                }
            }
        }
    }

    contextItem?.let { item ->
        ModalBottomSheet(onDismissRequest = { contextItem = null }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 24.dp)
            ) {
                Text(
                    text = listOf(item.issuer, item.name).filter { it.isNotBlank() }.joinToString(" — "),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)
                )
                SheetActionRow(
                    icon = Icons.Outlined.ContentCopy,
                    label = "Salin kode",
                    onClick = {
                        onCopyCode(item)
                        contextItem = null
                    }
                )
                SheetActionRow(
                    icon = Icons.Outlined.VpnKey,
                    label = "Ekstrak secret",
                    onClick = {
                        contextItem = null
                        onExtractSecret(item)
                    }
                )
                if (accounts.size > 1) {
                    SheetActionRow(
                        icon = Icons.Outlined.SwapVert,
                        label = "Urutkan daftar",
                        onClick = {
                            contextItem = null
                            reorderMode = true
                        }
                    )
                }
                SheetActionRow(
                    icon = Icons.Outlined.SelectAll,
                    label = "Pilih banyak",
                    onClick = {
                        contextItem = null
                        selectionMode = true
                        selectedIds = setOf(item.id)
                    }
                )
                SheetActionRow(
                    icon = Icons.Outlined.Delete,
                    label = "Hapus akun",
                    tint = OtpColors.DangerRed,
                    onClick = {
                        contextItem = null
                        deleteTargets = listOf(item)
                    }
                )
            }
        }
    }

    if (deleteTargets.isNotEmpty()) {
        DeleteConfirmDialog(
            targets = deleteTargets,
            onDismiss = { deleteTargets = emptyList() },
            onConfirmDelete = {
                val ids = deleteTargets.map { it.id }
                deleteTargets = emptyList()
                selectionMode = false
                selectedIds = emptySet()
                onDeleteAccounts(ids)
            }
        )
    }

    extractedSecret?.let { secret ->
        ExtractedSecretDialog(
            item = secret,
            onDismiss = onDismissExtractedSecret,
            onCopySecret = { onCopyExtractedSecret(secret) },
            onCopyUri = { onCopyExtractedUri(secret) }
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun OtpAccountCard(
    item: AccountOtpUiItem,
    nowMillis: Long,
    selectionMode: Boolean,
    isSelected: Boolean,
    reorderMode: Boolean,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onClick: () -> Unit,
    onCopyClick: () -> Unit,
    onLongClick: () -> Unit,
    onIncrementHotp: () -> Unit
) {
    val isTotp = item.type == OtpType.TOTP
    val remainingSec = if (isTotp) OtpGenerator.remainingSeconds(nowMillis, item.period) else 0
    val remainingFrac = if (isTotp) OtpGenerator.remainingFraction(nowMillis, item.period) else 0f
    val isUrgent = isTotp && remainingSec <= 5
    val groupedCode = remember(item.currentCode) { OtpGenerator.formatGrouped(item.currentCode) }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        border = BorderStroke(
            width = if (isSelected) 1.5.dp else 1.dp,
            color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
        ),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick
            )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (selectionMode) {
                Checkbox(
                    checked = isSelected,
                    onCheckedChange = { onClick() },
                    colors = CheckboxDefaults.colors(
                        checkedColor = OtpColors.MintPrimary,
                        checkmarkColor = OtpColors.MintOnPrimary
                    ),
                    modifier = Modifier.padding(end = 8.dp)
                )
            }

            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = item.issuer.ifBlank { item.name.ifBlank { "Akun OTP" } },
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (!isTotp) {
                        Text(
                            text = "HOTP",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier
                                .background(
                                    MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f),
                                    RoundedCornerShape(6.dp)
                                )
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }

                if (item.name.isNotBlank() && item.issuer.isNotBlank()) {
                    Text(
                        text = item.name,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Spacer(modifier = Modifier.height(8.dp))

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = groupedCode,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = if (item.digits == 8) 23.sp else 27.sp,
                        letterSpacing = 1.2.sp,
                        color = if (isUrgent) OtpColors.DangerRed else MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    IconButton(
                        onClick = onCopyClick,
                        modifier = Modifier.size(36.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.ContentCopy,
                            contentDescription = "Salin kode",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }

                if (isUrgent && item.nextCode != null) {
                    Text(
                        text = "Berikutnya: ${OtpGenerator.formatGrouped(item.nextCode)}",
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Spacer(modifier = Modifier.width(12.dp))

            when {
                reorderMode -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = onMoveUp, enabled = canMoveUp) {
                            Icon(Icons.Outlined.ArrowUpward, contentDescription = "Naikkan")
                        }
                        IconButton(onClick = onMoveDown, enabled = canMoveDown) {
                            Icon(Icons.Outlined.ArrowDownward, contentDescription = "Turunkan")
                        }
                    }
                }
                isTotp -> {
                    CountdownRing(
                        remainingSeconds = remainingSec,
                        fraction = remainingFrac,
                        isUrgent = isUrgent
                    )
                }
                else -> {
                    OutlinedButton(
                        onClick = onIncrementHotp,
                        shape = RoundedCornerShape(50),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
                    ) {
                        Text(
                            text = "Kode berikutnya",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CountdownRing(
    remainingSeconds: Int,
    fraction: Float,
    isUrgent: Boolean
) {
    val activeColor = if (isUrgent) OtpColors.DangerRed else OtpColors.MintPrimary
    val trackColor = activeColor.copy(alpha = 0.18f)

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier.size(58.dp)
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val strokePx = 4.5.dp.toPx()
            drawArc(
                color = trackColor,
                startAngle = -90f,
                sweepAngle = 360f,
                useCenter = false,
                style = Stroke(width = strokePx)
            )
            drawArc(
                color = activeColor,
                startAngle = -90f,
                sweepAngle = 360f * fraction,
                useCenter = false,
                style = Stroke(width = strokePx, cap = StrokeCap.Round)
            )
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = remainingSeconds.toString(),
                color = activeColor,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                lineHeight = 16.sp
            )
            Text(
                text = "dtk",
                color = activeColor.copy(alpha = 0.85f),
                fontSize = 10.sp,
                lineHeight = 10.sp
            )
        }
    }
}

@Composable
private fun AutoTimeWarningBanner(onClick: () -> Unit) {
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val bg = if (isDark) OtpColors.WarningBgDark else OtpColors.WarningBgLight
    val fg = if (isDark) Color(0xFFE7BC64) else OtpColors.WarningTextLight
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(bg)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = Icons.Rounded.WarningAmber,
            contentDescription = null,
            tint = OtpColors.WarningAmber,
            modifier = Modifier.size(20.dp)
        )
        Spacer(modifier = Modifier.width(10.dp))
        Text(
            text = "Aktifkan Tanggal & waktu otomatis",
            color = fg,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium
        )
    }
}

@Composable
private fun BackupReminderBanner(
    onBackupClick: () -> Unit,
    onDismiss: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Belum pernah membuat backup terenkripsi",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f)
            )
            TextButton(onClick = onBackupClick) {
                Text("Backup", fontWeight = FontWeight.SemiBold)
            }
            IconButton(onClick = onDismiss, modifier = Modifier.size(28.dp)) {
                Icon(Icons.Rounded.Close, contentDescription = "Tutup", modifier = Modifier.size(16.dp))
            }
        }
    }
}

@Composable
private fun EmptyOtpListState(
    isSearching: Boolean,
    onScanClick: () -> Unit,
    onRestoreClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = if (isSearching) Icons.Rounded.Search else Icons.Rounded.QrCodeScanner,
            contentDescription = null,
            tint = OtpColors.MintPrimary,
            modifier = Modifier.size(64.dp)
        )
        Spacer(modifier = Modifier.height(16.dp))
        Text(
            text = if (isSearching) "Akun tidak ditemukan" else "Belum ada akun OTP",
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = if (isSearching) {
                "Coba kata kunci issuer atau nama akun lain."
            } else {
                "Pindai QR 'Transfer accounts → Export accounts' dari Google Authenticator atau pulihkan dari berkas backup."
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center
        )
        if (!isSearching) {
            Spacer(modifier = Modifier.height(24.dp))
            Button(
                onClick = onScanClick,
                shape = RoundedCornerShape(50),
                colors = ButtonDefaults.buttonColors(
                    containerColor = OtpColors.MintPrimary,
                    contentColor = OtpColors.MintOnPrimary
                )
            ) {
                Text("Pindai dari Google Authenticator", fontWeight = FontWeight.SemiBold)
            }
            Spacer(modifier = Modifier.height(10.dp))
            TextButton(onClick = onRestoreClick) {
                Text("Pulihkan dari Backup (.otpbak)")
            }
        }
    }
}

@Composable
private fun SheetActionRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    tint: Color = MaterialTheme.colorScheme.onSurface,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(22.dp))
        Spacer(modifier = Modifier.width(16.dp))
        Text(label, style = MaterialTheme.typography.bodyLarge, color = tint)
    }
}

@Composable
private fun DeleteConfirmDialog(
    targets: List<AccountOtpUiItem>,
    onDismiss: () -> Unit,
    onConfirmDelete: () -> Unit
) {
    val summary = if (targets.size == 1) {
        val item = targets.first()
        val label = listOf(item.issuer, item.name).filter { it.isNotBlank() }.joinToString(" — ")
        "$label akan dihapus permanen."
    } else {
        "${targets.size} akun terpilih akan dihapus permanen."
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = if (targets.size == 1) "Hapus Akun?" else "Hapus ${targets.size} Akun?",
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(text = summary, style = MaterialTheme.typography.bodyLarge)
                Text(
                    text = "Pastikan Anda masih bisa masuk ke layanan tersebut.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = OtpColors.DangerRed
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Batal", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirmDelete,
                shape = RoundedCornerShape(50),
                colors = ButtonDefaults.buttonColors(
                    containerColor = OtpColors.DangerRed,
                    contentColor = Color.White
                )
            ) {
                Text("Hapus", fontWeight = FontWeight.SemiBold)
            }
        }
    )
}

@Composable
private fun ExtractedSecretDialog(
    item: ExtractedAccountSecret,
    onDismiss: () -> Unit,
    onCopySecret: () -> Unit,
    onCopyUri: () -> Unit
) {
    val accountTitle = listOf(item.issuer, item.name)
        .filter { it.isNotBlank() }
        .joinToString(" — ")
        .ifBlank { "Akun OTP" }
    val timingInfo = if (item.type == OtpType.TOTP) "${item.period} dtk" else "counter ${item.counter}"
    val metadata = "${item.type.name} • ${item.algorithm.name} • ${item.digits} digit • $timingInfo"

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = "Ekstrak Secret",
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = accountTitle,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = metadata,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "Secret Key (Base32)",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        SelectionContainer {
                            Text(
                                text = item.secretBase32,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.SemiBold,
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                    }
                }

                Button(
                    onClick = onCopySecret,
                    shape = RoundedCornerShape(50),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = OtpColors.MintPrimary,
                        contentColor = OtpColors.MintOnPrimary
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(
                        imageVector = Icons.Outlined.ContentCopy,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Salin Secret", fontWeight = FontWeight.SemiBold)
                }

                OutlinedButton(
                    onClick = onCopyUri,
                    shape = RoundedCornerShape(50),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(
                        imageVector = Icons.Outlined.ContentCopy,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Salin URI (otpauth://)", fontWeight = FontWeight.Medium)
                }

                Text(
                    text = "Jangan bagikan secret ini kepada siapa pun. Siapa pun yang memilikinya dapat menghasilkan kode OTP Anda.",
                    style = MaterialTheme.typography.bodySmall,
                    color = OtpColors.DangerRed
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Tutup", fontWeight = FontWeight.SemiBold)
            }
        }
    )
}
