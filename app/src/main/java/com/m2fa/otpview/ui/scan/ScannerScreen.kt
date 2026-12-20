package com.m2fa.otpview.ui.scan

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import android.util.Size
import android.view.MotionEvent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.FlashlightOff
import androidx.compose.material.icons.outlined.FlashlightOn
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.m2fa.otpview.migration.MigrationBatchPayload
import com.m2fa.otpview.migration.MigrationParseError
import com.m2fa.otpview.migration.MigrationParseResult
import com.m2fa.otpview.migration.MigrationParser
import com.m2fa.otpview.scan.QrCameraAnalyzer
import com.m2fa.otpview.scan.ScanSession
import com.m2fa.otpview.scan.ScanSessionSnapshot
import com.m2fa.otpview.scan.ScanStepOutcome
import com.m2fa.otpview.ui.theme.OtpColors
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.launch

@SuppressLint("ClickableViewAccessibility")
@Composable
fun ScannerScreen(
    onBack: () -> Unit,
    onBatchCompleted: (ScanSessionSnapshot) -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val currentOnBatchCompleted by rememberUpdatedState(onBatchCompleted)

    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    var permissionRequestedOnce by remember { mutableStateOf(false) }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasCameraPermission = granted
        permissionRequestedOnce = true
    }

    LaunchedEffect(Unit) {
        if (!hasCameraPermission) {
            permissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    val scanSession = remember { ScanSession() }
    var sessionSnapshot by remember { mutableStateOf(scanSession.getSnapshot()) }
    var statusFeedback by remember { mutableStateOf<String?>(null) }
    var errorDialogMessage by remember { mutableStateOf<String?>(null) }
    var mismatchedBatchPayload by remember { mutableStateOf<MigrationBatchPayload?>(null) }
    var incompleteConfirmVisible by remember { mutableStateOf(false) }
    var torchEnabled by remember { mutableStateOf(false) }
    var boundCamera by remember { mutableStateOf<Camera?>(null) }

    val analyzerExecutor = remember { Executors.newSingleThreadExecutor() }
    val analyzerRef = remember { mutableStateOf<QrCameraAnalyzer?>(null) }

    fun processScannedUri(rawText: String) {
        when (val parseRes = MigrationParser.parse(rawText)) {
            is MigrationParseResult.Failure -> {
                errorDialogMessage = when (parseRes.error) {
                    MigrationParseError.SINGLE_OTPAUTH_URI,
                    MigrationParseError.NOT_MIGRATION_URI,
                    MigrationParseError.MISSING_DATA_PARAM ->
                        "QR ini bukan hasil Export dari Google Authenticator."
                    MigrationParseError.PAYLOAD_TOO_LARGE,
                    MigrationParseError.INVALID_BASE64,
                    MigrationParseError.MALFORMED_PROTOBUF,
                    MigrationParseError.NO_VALID_ACCOUNTS ->
                        "QR tidak valid. Coba pindai ulang dari layar yang lebih terang."
                }
                analyzerRef.value?.setPaused(true)
            }
            is MigrationParseResult.Success -> {
                val payload = parseRes.payload
                when (val step = scanSession.onPayloadScanned(payload)) {
                    is ScanStepOutcome.Accepted -> {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        sessionSnapshot = scanSession.getSnapshot()
                        if (step.isComplete) {
                            analyzerRef.value?.setPaused(true)
                            currentOnBatchCompleted(sessionSnapshot)
                        } else {
                            statusFeedback = "QR ${step.scannedCount} dari ${step.totalExpected} terbaca"
                        }
                    }
                    ScanStepOutcome.DuplicateQrInSession -> {
                        statusFeedback = "QR ini sudah dipindai dalam sesi ini"
                    }
                    is ScanStepOutcome.DifferentBatchSession -> {
                        mismatchedBatchPayload = step.incomingPayload
                        analyzerRef.value?.setPaused(true)
                    }
                }
            }
        }
    }

    val qrAnalyzer = remember {
        QrCameraAnalyzer(
            context = context,
            backgroundExecutor = analyzerExecutor
        ) { raw ->
            ContextCompat.getMainExecutor(context).execute {
                processScannedUri(raw)
            }
        }.also { analyzerRef.value = it }
    }

    val galleryLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                val decoded = QrCameraAnalyzer.decodeFromGalleryUri(context, uri)
                if (decoded != null) {
                    processScannedUri(decoded)
                } else {
                    errorDialogMessage = "QR tidak ditemukan pada gambar yang dipilih."
                }
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            qrAnalyzer.close()
            analyzerExecutor.shutdown()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        if (hasCameraPermission) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    val previewView = PreviewView(ctx).apply {
                        implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                        scaleType = PreviewView.ScaleType.FILL_CENTER
                    }
                    val cameraProviderFuture = ProcessCameraProvider.getInstance(ctx)
                    cameraProviderFuture.addListener({
                        val cameraProvider = cameraProviderFuture.get()
                        val preview = Preview.Builder().build().also {
                            it.surfaceProvider = previewView.surfaceProvider
                        }
                        // Target 1280x720 so dense Google Authenticator migration QR codes stay sharp
                        val analysisResolution = ResolutionSelector.Builder()
                            .setResolutionStrategy(
                                ResolutionStrategy(
                                    Size(1280, 720),
                                    ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER
                                )
                            )
                            .build()
                        val analysis = ImageAnalysis.Builder()
                            .setResolutionSelector(analysisResolution)
                            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                            .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_YUV_420_888)
                            .build()
                            .also {
                                it.setAnalyzer(analyzerExecutor, qrAnalyzer)
                            }
                        runCatching {
                            cameraProvider.unbindAll()
                            val cam = cameraProvider.bindToLifecycle(
                                lifecycleOwner,
                                CameraSelector.DEFAULT_BACK_CAMERA,
                                preview,
                                analysis
                            )
                            boundCamera = cam

                            // Trigger initial center autofocus & enable tap-to-focus
                            previewView.post {
                                val centerPoint = previewView.meteringPointFactory.createPoint(
                                    previewView.width / 2f,
                                    previewView.height / 2f
                                )
                                val action = FocusMeteringAction.Builder(centerPoint)
                                    .setAutoCancelDuration(3, TimeUnit.SECONDS)
                                    .build()
                                cam.cameraControl.startFocusAndMetering(action)
                            }
                            previewView.setOnTouchListener { _, event ->
                                if (event.action == MotionEvent.ACTION_UP) {
                                    val point = previewView.meteringPointFactory.createPoint(event.x, event.y)
                                    val action = FocusMeteringAction.Builder(point)
                                        .setAutoCancelDuration(3, TimeUnit.SECONDS)
                                        .build()
                                    cam.cameraControl.startFocusAndMetering(action)
                                }
                                true
                            }
                        }
                    }, ContextCompat.getMainExecutor(ctx))
                    previewView
                }
            )

            ScannerViewfinderOverlay()

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 40.dp, start = 12.dp, end = 16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBack) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "Kembali",
                        tint = Color.White
                    )
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.TopCenter)
                    .padding(top = 112.dp, start = 24.dp, end = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                val titleText = if (sessionSnapshot.isActive) {
                    val nextNum = (sessionSnapshot.scannedCount + 1)
                        .coerceAtMost(sessionSnapshot.expectedBatchSize)
                    "Pindai QR $nextNum dari ${sessionSnapshot.expectedBatchSize}"
                } else {
                    "Pindai QR"
                }
                Text(
                    text = titleText,
                    color = Color.White,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center
                )
                if (statusFeedback != null) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Surface(
                        color = OtpColors.MintPrimary.copy(alpha = 0.2f),
                        shape = RoundedCornerShape(50)
                    ) {
                        Text(
                            text = statusFeedback ?: "",
                            color = OtpColors.MintPrimary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                        )
                    }
                }
            }

            Text(
                text = "Arahkan ke QR Export dari\nGoogle Authenticator\n(Ketuk layar untuk fokus)",
                color = Color(0xFFD5DCD9),
                fontSize = 14.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(top = 316.dp)
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = 24.dp, vertical = 32.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    IconButton(
                        onClick = {
                            val cam = boundCamera
                            if (cam?.cameraInfo?.hasFlashUnit() == true) {
                                torchEnabled = !torchEnabled
                                cam.cameraControl.enableTorch(torchEnabled)
                            }
                        },
                        modifier = Modifier
                            .size(52.dp)
                            .background(Color.White.copy(alpha = 0.16f), CircleShape)
                    ) {
                        Icon(
                            imageVector = if (torchEnabled) Icons.Outlined.FlashlightOn else Icons.Outlined.FlashlightOff,
                            contentDescription = "Senter",
                            tint = Color.White
                        )
                    }

                    IconButton(
                        onClick = {
                            galleryLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        },
                        modifier = Modifier
                            .size(52.dp)
                            .background(Color.White.copy(alpha = 0.16f), CircleShape)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.PhotoLibrary,
                            contentDescription = "Impor dari Galeri",
                            tint = Color.White
                        )
                    }
                }

                Button(
                    onClick = {
                        if (sessionSnapshot.isActive) {
                            if (sessionSnapshot.isComplete) {
                                qrAnalyzer.setPaused(true)
                                currentOnBatchCompleted(sessionSnapshot)
                            } else {
                                incompleteConfirmVisible = true
                            }
                        } else {
                            onBack()
                        }
                    },
                    shape = RoundedCornerShape(50),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (sessionSnapshot.isActive) OtpColors.MintPrimary else Color.White.copy(alpha = 0.22f),
                        contentColor = if (sessionSnapshot.isActive) OtpColors.MintOnPrimary else Color.White
                    ),
                    modifier = Modifier.height(50.dp)
                ) {
                    Text(
                        text = "Selesai",
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 12.dp)
                    )
                }
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.background)
                    .padding(28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.CameraAlt,
                    contentDescription = null,
                    tint = OtpColors.MintPrimary,
                    modifier = Modifier.size(64.dp)
                )
                Spacer(modifier = Modifier.height(16.dp))
                Text(
                    text = "Izin Kamera Diperlukan",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "m2FA memerlukan akses kamera untuk memindai QR Export dari Google Authenticator. Anda juga dapat memilih gambar QR dari galeri.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(24.dp))
                Button(
                    onClick = {
                        if (permissionRequestedOnce) {
                            val intent = Intent(
                                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                Uri.fromParts("package", context.packageName, null)
                            )
                            context.startActivity(intent)
                        } else {
                            permissionLauncher.launch(Manifest.permission.CAMERA)
                        }
                    },
                    shape = RoundedCornerShape(50),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = OtpColors.MintPrimary,
                        contentColor = OtpColors.MintOnPrimary
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(if (permissionRequestedOnce) "Buka Pengaturan Aplikasi" else "Izinkan Kamera")
                }
                Spacer(modifier = Modifier.height(12.dp))
                OutlinedButton(
                    onClick = {
                        galleryLauncher.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                        )
                    },
                    shape = RoundedCornerShape(50),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Outlined.PhotoLibrary, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Pilih Gambar QR dari Galeri")
                }
                Spacer(modifier = Modifier.height(8.dp))
                TextButton(onClick = onBack) {
                    Text("Kembali")
                }
            }
        }
    }

    errorDialogMessage?.let { msg ->
        AlertDialog(
            onDismissRequest = {
                errorDialogMessage = null
                qrAnalyzer.setPaused(false)
            },
            title = { Text("QR Tidak Dapat Diproses", fontWeight = FontWeight.Bold) },
            text = { Text(msg) },
            confirmButton = {
                Button(
                    onClick = {
                        errorDialogMessage = null
                        qrAnalyzer.setPaused(false)
                    }
                ) {
                    Text("Pindai Lagi")
                }
            }
        )
    }

    mismatchedBatchPayload?.let { incoming ->
        AlertDialog(
            onDismissRequest = {
                mismatchedBatchPayload = null
                qrAnalyzer.setPaused(false)
            },
            title = { Text("QR dari Sesi Berbeda", fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    "QR ini berasal dari sesi ekspor Google Authenticator yang berbeda. Mulai sesi baru atau abaikan QR ini?"
                )
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        mismatchedBatchPayload = null
                        qrAnalyzer.setPaused(false)
                    }
                ) {
                    Text("Abaikan")
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        mismatchedBatchPayload = null
                        val outcome = scanSession.startNewSessionWith(incoming)
                        sessionSnapshot = scanSession.getSnapshot()
                        if (outcome is ScanStepOutcome.Accepted && outcome.isComplete) {
                            currentOnBatchCompleted(sessionSnapshot)
                        } else {
                            qrAnalyzer.setPaused(false)
                        }
                    }
                ) {
                    Text("Mulai Sesi Baru")
                }
            }
        )
    }

    if (incompleteConfirmVisible) {
        AlertDialog(
            onDismissRequest = { incompleteConfirmVisible = false },
            title = { Text("Batch Belum Lengkap", fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    "Baru terbaca ${sessionSnapshot.scannedCount} dari ${sessionSnapshot.expectedBatchSize} QR. Lanjutkan impor sebagian atau lanjutkan memindai?"
                )
            },
            dismissButton = {
                TextButton(onClick = { incompleteConfirmVisible = false }) {
                    Text("Lanjut Pindai")
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        incompleteConfirmVisible = false
                        qrAnalyzer.setPaused(true)
                        currentOnBatchCompleted(sessionSnapshot)
                    }
                ) {
                    Text("Impor Sebagian")
                }
            }
        )
    }
}

@Composable
private fun ScannerViewfinderOverlay() {
    Canvas(
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    ) {
        drawRect(color = Color.Black.copy(alpha = 0.56f))

        val boxSize = size.width * 0.68f
        val left = (size.width - boxSize) / 2f
        val top = (size.height - boxSize) / 2f - 24.dp.toPx()
        val rect = Rect(left, top, left + boxSize, top + boxSize)

        drawRoundRect(
            color = Color.Transparent,
            topLeft = rect.topLeft,
            size = androidx.compose.ui.geometry.Size(boxSize, boxSize),
            cornerRadius = CornerRadius(24.dp.toPx(), 24.dp.toPx()),
            blendMode = BlendMode.Clear
        )

        val cornerLen = 34.dp.toPx()
        val strokeW = 4.5.dp.toPx()
        val radius = 16.dp.toPx()
        val bracketColor = OtpColors.MintPrimary

        // Top-left
        drawPath(
            path = Path().apply {
                moveTo(left, top + cornerLen)
                lineTo(left, top + radius)
                quadraticTo(left, top, left + radius, top)
                lineTo(left + cornerLen, top)
            },
            color = bracketColor,
            style = Stroke(width = strokeW, cap = StrokeCap.Round)
        )
        // Top-right
        drawPath(
            path = Path().apply {
                moveTo(left + boxSize - cornerLen, top)
                lineTo(left + boxSize - radius, top)
                quadraticTo(left + boxSize, top, left + boxSize, top + radius)
                lineTo(left + boxSize, top + cornerLen)
            },
            color = bracketColor,
            style = Stroke(width = strokeW, cap = StrokeCap.Round)
        )
        // Bottom-left
        drawPath(
            path = Path().apply {
                moveTo(left, top + boxSize - cornerLen)
                lineTo(left, top + boxSize - radius)
                quadraticTo(left, top + boxSize, left + radius, top + boxSize)
                lineTo(left + cornerLen, top + boxSize)
            },
            color = bracketColor,
            style = Stroke(width = strokeW, cap = StrokeCap.Round)
        )
        // Bottom-right
        drawPath(
            path = Path().apply {
                moveTo(left + boxSize - cornerLen, top + boxSize)
                lineTo(left + boxSize - radius, top + boxSize)
                quadraticTo(left + boxSize, top + boxSize, left + boxSize, top + boxSize - radius)
                lineTo(left + boxSize, top + boxSize - cornerLen)
            },
            color = bracketColor,
            style = Stroke(width = strokeW, cap = StrokeCap.Round)
        )
    }
}
