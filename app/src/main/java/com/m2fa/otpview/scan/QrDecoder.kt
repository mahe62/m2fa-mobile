package com.m2fa.otpview.scan

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.annotation.OptIn
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailabilityLight
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.GlobalHistogramBinarizer
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine

/**
 * High-reliability QR code analyzer combining ML Kit (unbundled GMS) and ZXing fallback.
 *
 * Handles:
 * - Sideloaded APKs where ML Kit unbundled model isn't pre-downloaded (automatic ZXing fallback)
 * - Row-stride padding on Android Camera2/CameraX YUV_420_888 planes
 * - Dense Google Authenticator migration QR codes (Hybrid + GlobalHistogram + center crop + inverted)
 */
class QrCameraAnalyzer(
    context: Context,
    private val backgroundExecutor: Executor,
    private val onQrDetected: (String) -> Unit
) : ImageAnalysis.Analyzer {

    private val mlKitAvailableAtInit: Boolean = isGmsAvailable(context)
    private val mlKitFailed = AtomicBoolean(false)

    private val scanner by lazy {
        val options = BarcodeScannerOptions.Builder()
            .setBarcodeFormats(Barcode.FORMAT_QR_CODE)
            .build()
        BarcodeScanning.getClient(options)
    }

    private val zxingReader = QRCodeReader()
    private val isPaused = AtomicBoolean(false)
    private var lastRawValue: String? = null
    private var lastDetectedAtMs: Long = 0L

    fun setPaused(paused: Boolean) {
        isPaused.set(paused)
    }

    fun close() {
        if (mlKitAvailableAtInit) {
            runCatching { scanner.close() }
        }
    }

    @OptIn(ExperimentalGetImage::class)
    override fun analyze(imageProxy: ImageProxy) {
        if (isPaused.get()) {
            imageProxy.close()
            return
        }

        val width = imageProxy.width
        val height = imageProxy.height
        val yBytes = extractContiguousLuma(imageProxy)

        val shouldTryMlKit = mlKitAvailableAtInit && !mlKitFailed.get()
        val mediaImage = if (shouldTryMlKit) imageProxy.image else null

        if (shouldTryMlKit && mediaImage != null) {
            val inputImage = InputImage.fromMediaImage(mediaImage, imageProxy.imageInfo.rotationDegrees)
            scanner.process(inputImage)
                .addOnSuccessListener(backgroundExecutor) { barcodes ->
                    val raw = barcodes.firstOrNull { !it.rawValue.isNullOrBlank() }?.rawValue
                    if (raw != null) {
                        emitIfNotDebounced(raw)
                    } else if (yBytes != null) {
                        // Fallback to ZXing when ML Kit misses a dense/glare QR
                        decodeLumaWithZxing(yBytes, width, height)?.let { emitIfNotDebounced(it) }
                    }
                }
                .addOnFailureListener(backgroundExecutor) {
                    // e.g. ML Kit barcode module not downloaded on sideloaded APK
                    mlKitFailed.set(true)
                    if (yBytes != null) {
                        decodeLumaWithZxing(yBytes, width, height)?.let { emitIfNotDebounced(it) }
                    }
                }
                .addOnCompleteListener {
                    imageProxy.close()
                }
        } else {
            try {
                if (yBytes != null) {
                    decodeLumaWithZxing(yBytes, width, height)?.let { emitIfNotDebounced(it) }
                }
            } finally {
                imageProxy.close()
            }
        }
    }

    private fun emitIfNotDebounced(rawValue: String) {
        val now = System.currentTimeMillis()
        synchronized(this) {
            if (rawValue == lastRawValue && (now - lastDetectedAtMs) < 1500L) {
                return
            }
            lastRawValue = rawValue
            lastDetectedAtMs = now
        }
        onQrDetected(rawValue)
    }

    /**
     * Safely copies the Y (luminance) plane row-by-row, handling arbitrary rowStride and
     * truncated trailing padding on the last row (common on Qualcomm/Samsung/MediaTek HALs).
     */
    private fun extractContiguousLuma(imageProxy: ImageProxy): ByteArray? {
        return try {
            val plane = imageProxy.planes.firstOrNull() ?: return null
            val buffer = plane.buffer
            val width = imageProxy.width
            val height = imageProxy.height
            val rowStride = plane.rowStride
            val pixelStride = plane.pixelStride

            val out = ByteArray(width * height)
            val dup = buffer.duplicate()
            dup.rewind()

            if (pixelStride == 1 && rowStride == width && dup.remaining() >= width * height) {
                dup.get(out, 0, width * height)
                return out
            }

            val rowData = ByteArray(rowStride)
            for (row in 0 until height) {
                val rowStart = row * rowStride
                if (rowStart >= dup.limit()) break
                dup.position(rowStart)
                val toRead = minOf(rowStride, dup.remaining())
                dup.get(rowData, 0, toRead)
                val dstOffset = row * width
                if (pixelStride == 1) {
                    val copyLen = minOf(width, toRead)
                    System.arraycopy(rowData, 0, out, dstOffset, copyLen)
                } else {
                    for (col in 0 until width) {
                        val srcIdx = col * pixelStride
                        if (srcIdx < toRead) {
                            out[dstOffset + col] = rowData[srcIdx]
                        }
                    }
                }
            }
            out
        } catch (_: Exception) {
            null
        }
    }

    private fun decodeLumaWithZxing(luma: ByteArray, width: Int, height: Int): String? {
        // 1. Try center-cropped 75% region first (faster & cleaner when scanning phone/laptop screens)
        val cropW = (width * 3) / 4
        val cropH = (height * 3) / 4
        val cropLeft = (width - cropW) / 2
        val cropTop = (height - cropH) / 2
        val centerSource = PlanarYUVLuminanceSource(
            luma, width, height, cropLeft, cropTop, cropW, cropH, false
        )
        tryDecodeSource(centerSource)?.let { return it }

        // 2. Try full frame
        val fullSource = PlanarYUVLuminanceSource(
            luma, width, height, 0, 0, width, height, false
        )
        return tryDecodeSource(fullSource)
    }

    private fun tryDecodeSource(source: PlanarYUVLuminanceSource): String? {
        // Try HybridBinarizer first (best for general lighting)
        runCatching {
            val result = zxingReader.decode(BinaryBitmap(HybridBinarizer(source)), ZXING_HINTS)
            zxingReader.reset()
            result.text
        }.getOrNull()?.let { return it }

        zxingReader.reset()

        // Try GlobalHistogramBinarizer (often succeeds on backlit screens with glare)
        return runCatching {
            val result = zxingReader.decode(BinaryBitmap(GlobalHistogramBinarizer(source)), ZXING_HINTS)
            zxingReader.reset()
            result.text
        }.getOrNull()
    }

    companion object {
        private val ZXING_HINTS: Map<DecodeHintType, Any> = mapOf(
            DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE),
            DecodeHintType.TRY_HARDER to true,
            DecodeHintType.ALSO_INVERTED to true,
            DecodeHintType.CHARACTER_SET to "UTF-8"
        )

        fun isGmsAvailable(context: Context): Boolean {
            return runCatching {
                GoogleApiAvailabilityLight.getInstance()
                    .isGooglePlayServicesAvailable(context) == ConnectionResult.SUCCESS
            }.getOrDefault(false)
        }

        suspend fun decodeFromGalleryUri(context: Context, uri: Uri): String? {
            val bitmap = runCatching {
                context.contentResolver.openInputStream(uri)?.use { stream ->
                    BitmapFactory.decodeStream(stream)
                }
            }.getOrNull() ?: return null

            if (isGmsAvailable(context)) {
                val mlResult = decodeBitmapWithMlKit(bitmap)
                if (mlResult != null) {
                    bitmap.recycle()
                    return mlResult
                }
            }
            val zxingResult = decodeBitmapWithZxing(bitmap)
            bitmap.recycle()
            return zxingResult
        }

        private suspend fun decodeBitmapWithMlKit(bitmap: Bitmap): String? =
            suspendCancellableCoroutine { cont ->
                val options = BarcodeScannerOptions.Builder()
                    .setBarcodeFormats(Barcode.FORMAT_QR_CODE)
                    .build()
                val client = BarcodeScanning.getClient(options)
                val image = InputImage.fromBitmap(bitmap, 0)
                client.process(image)
                    .addOnSuccessListener { barcodes ->
                        val raw = barcodes.firstOrNull { !it.rawValue.isNullOrBlank() }?.rawValue
                        if (cont.isActive) cont.resume(raw)
                    }
                    .addOnFailureListener {
                        if (cont.isActive) cont.resume(null)
                    }
                    .addOnCompleteListener {
                        runCatching { client.close() }
                    }
            }

        private fun decodeBitmapWithZxing(bitmap: Bitmap): String? {
            return try {
                val width = bitmap.width
                val height = bitmap.height
                val pixels = IntArray(width * height)
                bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
                val source = RGBLuminanceSource(width, height, pixels)
                val reader = QRCodeReader()
                runCatching {
                    reader.decode(BinaryBitmap(HybridBinarizer(source)), ZXING_HINTS).text
                }.getOrElse {
                    reader.reset()
                    reader.decode(BinaryBitmap(GlobalHistogramBinarizer(source)), ZXING_HINTS).text
                }
            } catch (_: Exception) {
                null
            }
        }
    }
}
