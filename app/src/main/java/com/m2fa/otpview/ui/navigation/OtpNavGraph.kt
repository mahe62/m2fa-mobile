package com.m2fa.otpview.ui.navigation

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.fragment.app.FragmentActivity
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.m2fa.otpview.data.StartupHealthState
import com.m2fa.otpview.migration.MigrationParseError
import com.m2fa.otpview.migration.MigrationParseResult
import com.m2fa.otpview.migration.MigrationParser
import com.m2fa.otpview.scan.QrCameraAnalyzer
import com.m2fa.otpview.ui.OtpSessionViewModel
import com.m2fa.otpview.ui.export.BackupPasswordScreen
import com.m2fa.otpview.ui.export.ExportQrDisplayScreen
import com.m2fa.otpview.ui.export.ExportSelectionScreen
import com.m2fa.otpview.ui.export.RestoreBackupPasswordDialog
import com.m2fa.otpview.ui.importpreview.ImportPreviewScreen
import com.m2fa.otpview.ui.list.OtpListScreen
import com.m2fa.otpview.ui.lock.LockScreen
import com.m2fa.otpview.ui.recovery.DataRecoveryScreen
import com.m2fa.otpview.ui.scan.ScannerScreen
import com.m2fa.otpview.ui.settings.SettingsScreen
import kotlinx.coroutines.launch

private object Routes {
    const val HOME = "home"
    const val SCANNER = "scanner/{fromRecovery}"
    const val IMPORT_PREVIEW = "import_preview"
    const val EXPORT_SELECT = "export_select"
    const val EXPORT_QR = "export_qr"
    const val BACKUP_PASSWORD = "backup_password"
    const val SETTINGS = "settings"

    fun scanner(fromRecovery: Boolean) = "scanner/$fromRecovery"
}

@Composable
fun OtpAppRoot(
    activity: FragmentActivity,
    viewModel: OtpSessionViewModel,
    onSuppressNextBackgroundLock: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val healthState by viewModel.healthState.collectAsState()
    val isUnlocked by viewModel.isUnlocked.collectAsState()
    val settings by viewModel.preferences.settings.collectAsState()
    val deviceSecurity by viewModel.deviceSecurityStatus.collectAsState()
    val accounts by viewModel.uiAccounts.collectAsState()
    val pendingImport by viewModel.pendingImport.collectAsState()
    val exportQrUris by viewModel.exportQrUris.collectAsState()
    val extractedSecret by viewModel.extractedSecret.collectAsState()
    val bannerMessage by viewModel.bannerMessage.collectAsState()

    var pendingRestoreUri by remember { mutableStateOf<Uri?>(null) }
    var restoreReplacesVault by remember { mutableStateOf(false) }

    val openBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            pendingRestoreUri = uri
        }
    }

    val navController = rememberNavController()

    val galleryImportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                val raw = QrCameraAnalyzer.decodeFromGalleryUri(context, uri)
                if (raw == null) {
                    viewModel.postBannerMessage("QR tidak ditemukan pada gambar yang dipilih.")
                    return@launch
                }
                when (val parsed = MigrationParser.parse(raw)) {
                    is MigrationParseResult.Failure -> {
                        val msg = when (parsed.error) {
                            MigrationParseError.SINGLE_OTPAUTH_URI,
                            MigrationParseError.NOT_MIGRATION_URI,
                            MigrationParseError.MISSING_DATA_PARAM ->
                                "QR ini bukan hasil Export dari Google Authenticator."
                            else ->
                                "QR tidak valid. Coba gambar yang lebih jelas."
                        }
                        viewModel.postBannerMessage(msg)
                    }
                    is MigrationParseResult.Success -> {
                        val ok = viewModel.prepareImport(
                            accounts = parsed.payload.accounts,
                            skippedAccounts = parsed.payload.skippedAccounts,
                            fromRecoveryFlow = false
                        )
                        if (ok) {
                            navController.navigate(Routes.IMPORT_PREVIEW)
                        }
                    }
                }
            }
        }
    }

    when (val health = healthState) {
        StartupHealthState.Checking -> {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        }

        StartupHealthState.KeyLost,
        is StartupHealthState.DatabaseError -> {
            var recoveryScanActive by remember { mutableStateOf(false) }
            var recoveryImportPreviewActive by remember { mutableStateOf(false) }

            when {
                recoveryImportPreviewActive -> {
                    ImportPreviewScreen(
                        pendingState = pendingImport,
                        onCancel = {
                            viewModel.clearPendingImport()
                            recoveryImportPreviewActive = false
                        },
                        onConfirmImport = { selectedAccounts ->
                            scope.launch {
                                viewModel.commitImport(selectedAccounts)
                                recoveryImportPreviewActive = false
                                viewModel.onUnlocked()
                            }
                        }
                    )
                }
                recoveryScanActive -> {
                    ScannerScreen(
                        onBack = { recoveryScanActive = false },
                        onBatchCompleted = { snapshot ->
                            scope.launch {
                                val ok = viewModel.prepareImport(
                                    accounts = snapshot.collectedAccounts,
                                    skippedAccounts = snapshot.skippedAccounts,
                                    fromRecoveryFlow = true
                                )
                                recoveryScanActive = false
                                if (ok) {
                                    recoveryImportPreviewActive = true
                                }
                            }
                        }
                    )
                }
                else -> {
                    DataRecoveryScreen(
                        isDatabaseError = health is StartupHealthState.DatabaseError,
                        databaseErrorMessage = (health as? StartupHealthState.DatabaseError)?.message,
                        onRestoreFromBackup = {
                            restoreReplacesVault = true
                            onSuppressNextBackgroundLock()
                            openBackupLauncher.launch(arrayOf("*/*"))
                        },
                        onRescanGoogleAuth = {
                            recoveryScanActive = true
                        },
                        onResetStartFresh = {
                            viewModel.resetVaultCompletely()
                            viewModel.onUnlocked()
                        }
                    )
                }
            }
        }

        StartupHealthState.Ready -> {
            if (!isUnlocked) {
                LockScreen(
                    deviceSecurityStatus = deviceSecurity,
                    allowWithoutDeviceLock = settings.allowWithoutDeviceLock,
                    onRequestAuth = { onError ->
                        onSuppressNextBackgroundLock()
                        viewModel.lockManager.promptAuthenticate(
                            activity = activity,
                            title = "Buka m2FA",
                            subtitle = "Verifikasi identitas untuk melihat kode OTP",
                            negativeButtonFallback = "Batal",
                            onSuccess = { viewModel.onUnlocked() },
                            onNoDeviceLock = {
                                viewModel.refreshDeviceSecurityStatus()
                            },
                            onError = onError
                        )
                    },
                    onContinueWithoutLock = { viewModel.onUnlocked() }
                )
            } else {
                NavHost(
                    navController = navController,
                    startDestination = Routes.HOME
                ) {
                    composable(Routes.HOME) {
                        OtpListScreen(
                            accounts = accounts,
                            autoCopyOnTap = settings.autoCopyOnTap,
                            hasCreatedBackup = settings.hasCreatedBackup,
                            bannerMessage = bannerMessage,
                            onConsumeBannerMessage = viewModel::consumeBannerMessage,
                            onTimeTick = viewModel::onTimeTick,
                            onCopyCode = viewModel::copyAccountCode,
                            onExtractSecret = { item ->
                                val proceedExtract: () -> Unit = {
                                    viewModel.extractAccountSecret(item.id)
                                }
                                if (settings.biometricEnabled) {
                                    onSuppressNextBackgroundLock()
                                    viewModel.lockManager.promptAuthenticate(
                                        activity = activity,
                                        title = "Konfirmasi Ekstrak Secret",
                                        subtitle = "Autentikasi ulang untuk melihat secret akun",
                                        negativeButtonFallback = "Batal",
                                        onSuccess = proceedExtract,
                                        onNoDeviceLock = proceedExtract,
                                        onError = { msg -> viewModel.postBannerMessage(msg) }
                                    )
                                } else {
                                    proceedExtract()
                                }
                            },
                            extractedSecret = extractedSecret,
                            onDismissExtractedSecret = viewModel::clearExtractedSecret,
                            onCopyExtractedSecret = viewModel::copyExtractedSecret,
                            onCopyExtractedUri = viewModel::copyExtractedOtpAuthUri,
                            onIncrementHotp = viewModel::incrementHotp,
                            onDeleteAccounts = viewModel::deleteAccounts,
                            onMoveAccount = viewModel::moveAccount,
                            onOpenScanner = { navController.navigate(Routes.scanner(false)) },
                            onOpenGalleryImport = {
                                onSuppressNextBackgroundLock()
                                galleryImportLauncher.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            },
                            onOpenExport = { navController.navigate(Routes.EXPORT_SELECT) },
                            onOpenRestoreBackup = {
                                restoreReplacesVault = false
                                onSuppressNextBackgroundLock()
                                openBackupLauncher.launch(arrayOf("*/*"))
                            },
                            onOpenSettings = { navController.navigate(Routes.SETTINGS) }
                        )
                    }

                    composable(
                        route = Routes.SCANNER,
                        arguments = listOf(navArgument("fromRecovery") { type = NavType.BoolType })
                    ) { backStackEntry ->
                        val fromRecovery = backStackEntry.arguments?.getBoolean("fromRecovery") ?: false
                        ScannerScreen(
                            onBack = { navController.popBackStack() },
                            onBatchCompleted = { snapshot ->
                                scope.launch {
                                    val ok = viewModel.prepareImport(
                                        accounts = snapshot.collectedAccounts,
                                        skippedAccounts = snapshot.skippedAccounts,
                                        fromRecoveryFlow = fromRecovery
                                    )
                                    if (ok) {
                                        navController.navigate(Routes.IMPORT_PREVIEW) {
                                            popUpTo(Routes.HOME)
                                        }
                                    } else {
                                        navController.popBackStack()
                                    }
                                }
                            }
                        )
                    }

                    composable(Routes.IMPORT_PREVIEW) {
                        ImportPreviewScreen(
                            pendingState = pendingImport,
                            onCancel = {
                                viewModel.clearPendingImport()
                                navController.popBackStack()
                            },
                            onConfirmImport = { selectedAccounts ->
                                scope.launch {
                                    viewModel.commitImport(selectedAccounts)
                                    navController.popBackStack(Routes.HOME, inclusive = false)
                                }
                            }
                        )
                    }

                    composable(Routes.EXPORT_SELECT) {
                        ExportSelectionScreen(
                            accounts = accounts,
                            onBack = { navController.popBackStack() },
                            onCreateQr = { selectedIds ->
                                val proceedQr: () -> Unit = {
                                    scope.launch {
                                        if (viewModel.generateExportQrUris(selectedIds)) {
                                            navController.navigate(Routes.EXPORT_QR)
                                        }
                                    }
                                }
                                if (settings.biometricEnabled) {
                                    onSuppressNextBackgroundLock()
                                    viewModel.lockManager.promptAuthenticate(
                                        activity = activity,
                                        title = "Konfirmasi Ekspor",
                                        subtitle = "Autentikasi ulang untuk menampilkan QR secret",
                                        negativeButtonFallback = "Batal",
                                        onSuccess = proceedQr,
                                        onNoDeviceLock = proceedQr,
                                        onError = { msg -> viewModel.postBannerMessage(msg) }
                                    )
                                } else {
                                    proceedQr()
                                }
                            },
                            onCreateBackup = { selectedIds ->
                                val proceedBackup: () -> Unit = {
                                    viewModel.setExportSelection(selectedIds)
                                    navController.navigate(Routes.BACKUP_PASSWORD)
                                }
                                if (settings.biometricEnabled) {
                                    onSuppressNextBackgroundLock()
                                    viewModel.lockManager.promptAuthenticate(
                                        activity = activity,
                                        title = "Konfirmasi Backup",
                                        subtitle = "Autentikasi ulang untuk membuat backup terenkripsi",
                                        negativeButtonFallback = "Batal",
                                        onSuccess = proceedBackup,
                                        onNoDeviceLock = proceedBackup,
                                        onError = { msg -> viewModel.postBannerMessage(msg) }
                                    )
                                } else {
                                    proceedBackup()
                                }
                            }
                        )
                    }

                    composable(Routes.EXPORT_QR) {
                        ExportQrDisplayScreen(
                            qrUris = exportQrUris,
                            onDone = {
                                viewModel.clearExportQrUris()
                                navController.popBackStack(Routes.HOME, inclusive = false)
                            }
                        )
                    }

                    composable(Routes.BACKUP_PASSWORD) {
                        BackupPasswordScreen(
                            onBack = { navController.popBackStack() },
                            onWriteBackupToUri = { uri, password ->
                                onSuppressNextBackgroundLock()
                                viewModel.createBackupFile(uri, password)
                            },
                            onBackupSuccess = {
                                navController.popBackStack(Routes.HOME, inclusive = false)
                            }
                        )
                    }

                    composable(Routes.SETTINGS) {
                        SettingsScreen(
                            preferences = viewModel.preferences,
                            onBack = { navController.popBackStack() }
                        )
                    }
                }
            }
        }
    }

    pendingRestoreUri?.let { uri ->
        RestoreBackupPasswordDialog(
            onDismiss = { pendingRestoreUri = null },
            onConfirmRestore = { password ->
                viewModel.restoreFromBackupUri(
                    uri = uri,
                    password = password,
                    replaceLostVault = restoreReplacesVault
                )
            },
            onSuccess = {
                pendingRestoreUri = null
                viewModel.onUnlocked()
            }
        )
    }
}
