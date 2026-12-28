// Copyright 2026 MuseBridge contributors
// SPDX-License-Identifier: Apache-2.0

package com.musebridge.android.ui

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.util.Size as AndroidSize
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.WindowManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FlashlightOff
import androidx.compose.material.icons.rounded.FlashlightOn
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.common.GlobalHistogramBinarizer
import com.google.zxing.common.HybridBinarizer
import com.musebridge.android.core.pairing.PairingFile
import com.musebridge.android.pairing.PairingImport
import com.musebridge.android.ui.theme.MuseBridgeTheme
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 100% offline high-resolution QR scanner built on CameraX (1080p) + ZXing dual binarizer.
 * Zero Google Play Services dependency; sets FLAG_SECURE while open.
 */
@Composable
fun QrScannerScreen(
    onClose: () -> Unit,
    onPaired: (vmName: String) -> Unit,
) {
    val context = LocalContext.current
    val view = LocalView.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val s = MuseStrings.current

    var hasCameraPermission by remember { mutableStateOf(SystemHelpers.hasCamera(context)) }
    var torchOn by remember { mutableStateOf(false) }
    var camera by remember { mutableStateOf<Camera?>(null) }
    var previewViewRef by remember { mutableStateOf<PreviewView?>(null) }
    var verifying by remember { mutableStateOf(false) }
    var errorText by remember { mutableStateOf<String?>(null) }
    val handlingScan = remember { AtomicBoolean(false) }

    val cameraPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        hasCameraPermission = granted
    }

    LaunchedEffect(Unit) {
        if (!hasCameraPermission) {
            cameraPermLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    // Periodic center autofocus for close-up LCD monitor QR codes
    LaunchedEffect(camera, previewViewRef) {
        val cam = camera ?: return@LaunchedEffect
        val pv = previewViewRef ?: return@LaunchedEffect
        while (true) {
            delay(1800)
            if (pv.width > 0 && pv.height > 0) {
                val center = pv.meteringPointFactory.createPoint(pv.width / 2f, pv.height / 2f)
                val action = FocusMeteringAction.Builder(center, FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE)
                    .setAutoCancelDuration(2, TimeUnit.SECONDS)
                    .build()
                runCatching { cam.cameraControl.startFocusAndMetering(action) }
            }
        }
    }

    DisposableEffect(Unit) {
        val window = context.findActivity()?.window
        val hadSecure = window != null && (window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE) != 0
        window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        onDispose {
            if (!hadSecure) {
                window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF090D14)),
    ) {
        if (hasCameraPermission) {
            val analyzerExecutor = remember { Executors.newSingleThreadExecutor() }
            DisposableEffect(Unit) {
                onDispose { analyzerExecutor.shutdown() }
            }

            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    val previewView = PreviewView(ctx).apply {
                        scaleType = PreviewView.ScaleType.FILL_CENTER
                        implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                    }
                    previewViewRef = previewView

                    // Tap anywhere to lock focus & exposure on monitor QR code
                    previewView.setOnTouchListener { v, event ->
                        if (event.action == MotionEvent.ACTION_UP) {
                            val point = previewView.meteringPointFactory.createPoint(event.x, event.y)
                            val action = FocusMeteringAction.Builder(point, FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE)
                                .setAutoCancelDuration(3, TimeUnit.SECONDS)
                                .build()
                            camera?.cameraControl?.startFocusAndMetering(action)
                            v.performClick()
                        }
                        true
                    }

                    val providerFuture = ProcessCameraProvider.getInstance(ctx)
                    providerFuture.addListener({
                        val provider = runCatching { providerFuture.get() }.getOrNull() ?: return@addListener
                        val preview = Preview.Builder().build().also {
                            it.surfaceProvider = previewView.surfaceProvider
                        }
                        // High-resolution 1080p frames are essential for dense JWT pairing QR codes (~850B).
                        val resolutionSelector = ResolutionSelector.Builder()
                            .setResolutionStrategy(
                                ResolutionStrategy(
                                    AndroidSize(1920, 1080),
                                    ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER,
                                ),
                            )
                            .build()
                        val analysis = ImageAnalysis.Builder()
                            .setResolutionSelector(resolutionSelector)
                            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                            .build()
                        val analyzer = ZxingQrAnalyzer { rawText ->
                            if (!handlingScan.compareAndSet(false, true)) return@ZxingQrAnalyzer
                            scope.launch {
                                view.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
                                verifying = true
                                errorText = null
                                val result = PairingImport.importBytes(context, rawText.toByteArray(Charsets.UTF_8))
                                verifying = false
                                when (result) {
                                    is PairingImport.Result.Paired -> onPaired(result.vmName)
                                    is PairingImport.Result.Rejected -> {
                                        errorText = when (result.reason) {
                                            PairingFile.Reason.NOT_JSON -> s.qrErrNotJson
                                            PairingFile.Reason.MISSING_FIELD -> s.qrErrMissing
                                            PairingFile.Reason.HOST_NOT_ALLOWED -> s.qrErrHost
                                            PairingFile.Reason.TOO_LARGE -> s.qrErrTooLarge
                                        }
                                        handlingScan.set(false)
                                    }
                                    PairingImport.Result.AuthFailed -> {
                                        errorText = s.qrErrAuth
                                        handlingScan.set(false)
                                    }
                                    PairingImport.Result.NoNetwork -> {
                                        errorText = s.qrErrNetwork
                                        handlingScan.set(false)
                                    }
                                    PairingImport.Result.Storage, PairingImport.Result.Unreadable -> {
                                        errorText = s.qrErrStorage
                                        handlingScan.set(false)
                                    }
                                }
                            }
                        }
                        analysis.setAnalyzer(analyzerExecutor, analyzer)
                        runCatching {
                            provider.unbindAll()
                            camera = provider.bindToLifecycle(
                                lifecycleOwner,
                                CameraSelector.DEFAULT_BACK_CAMERA,
                                preview,
                                analysis,
                            )
                        }
                    }, ContextCompat.getMainExecutor(ctx))
                    previewView
                },
            )

            ScannerViewfinderOverlay()
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(32.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(
                    imageVector = Icons.Rounded.QrCodeScanner,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(48.dp),
                )
                Spacer(modifier = Modifier.height(16.dp))
                Text(
                    text = s.qrPermTitle,
                    color = Color.White,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center,
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = s.qrPermDesc,
                    color = Color(0xFF94A3B8),
                    fontSize = 14.sp,
                    textAlign = TextAlign.Center,
                )
                Spacer(modifier = Modifier.height(20.dp))
                Button(
                    onClick = { cameraPermLauncher.launch(Manifest.permission.CAMERA) },
                    shape = RoundedCornerShape(8.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = MuseBridgeTheme.colors.accent),
                ) {
                    Text(s.qrPermBtn)
                }
            }
        }

        // Top bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(
                onClick = onClose,
                modifier = Modifier.background(Color.Black.copy(alpha = 0.5f), CircleShape),
            ) {
                Icon(Icons.Rounded.Close, contentDescription = s.close, tint = Color.White)
            }
            Text(
                text = s.qrTitle,
                color = Color.White,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
            )
            IconButton(
                onClick = {
                    val next = !torchOn
                    torchOn = next
                    camera?.cameraControl?.enableTorch(next)
                },
                modifier = Modifier.background(Color.Black.copy(alpha = 0.5f), CircleShape),
            ) {
                Icon(
                    imageVector = if (torchOn) Icons.Rounded.FlashlightOn else Icons.Rounded.FlashlightOff,
                    contentDescription = s.qrTorchDesc,
                    tint = Color.White,
                )
            }
        }

        // Bottom instructions / status
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 40.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (verifying) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = Color(0xE6111827),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = Color(0xFF60A5FA),
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(s.qrVerifying, color = Color.White, fontSize = 14.sp)
                    }
                }
            } else if (errorText != null) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = Color(0xEB2A1215),
                ) {
                    Text(
                        text = errorText!!,
                        color = Color(0xFFFCA5A5),
                        fontSize = 13.sp,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                        textAlign = TextAlign.Center,
                    )
                }
            } else {
                Text(
                    text = s.qrHint,
                    color = Color(0xFFE2E8F0),
                    fontSize = 13.sp,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

@Composable
private fun ScannerViewfinderOverlay() {
    Canvas(
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen },
    ) {
        val boxSize = (size.minDimension * 0.72f).coerceIn(240.dp.toPx(), 320.dp.toPx())
        val left = (size.width - boxSize) / 2f
        val top = (size.height - boxSize) / 2f - 20.dp.toPx()

        drawRect(Color.Black.copy(alpha = 0.52f))
        drawRoundRect(
            color = Color.Transparent,
            topLeft = Offset(left, top),
            size = Size(boxSize, boxSize),
            cornerRadius = CornerRadius(14.dp.toPx(), 14.dp.toPx()),
            blendMode = BlendMode.Clear,
        )

        val cornerLen = 28.dp.toPx()
        val stroke = Stroke(width = 3.5.dp.toPx(), cap = StrokeCap.Round)
        val accent = Color(0xFF3B82F6)
        val right = left + boxSize
        val bottom = top + boxSize

        drawLine(accent, Offset(left, top + cornerLen), Offset(left, top), strokeWidth = stroke.width, cap = stroke.cap)
        drawLine(accent, Offset(left, top), Offset(left + cornerLen, top), strokeWidth = stroke.width, cap = stroke.cap)

        drawLine(accent, Offset(right - cornerLen, top), Offset(right, top), strokeWidth = stroke.width, cap = stroke.cap)
        drawLine(accent, Offset(right, top), Offset(right, top + cornerLen), strokeWidth = stroke.width, cap = stroke.cap)

        drawLine(accent, Offset(left, bottom - cornerLen), Offset(left, bottom), strokeWidth = stroke.width, cap = stroke.cap)
        drawLine(accent, Offset(left, bottom), Offset(left + cornerLen, bottom), strokeWidth = stroke.width, cap = stroke.cap)

        drawLine(accent, Offset(right - cornerLen, bottom), Offset(right, bottom), strokeWidth = stroke.width, cap = stroke.cap)
        drawLine(accent, Offset(right, bottom), Offset(right, bottom - cornerLen), strokeWidth = stroke.width, cap = stroke.cap)
    }
}

private class ZxingQrAnalyzer(
    private val onDecoded: (String) -> Unit,
) : ImageAnalysis.Analyzer {
    private val reader = MultiFormatReader().apply {
        setHints(
            mapOf(
                DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE),
                DecodeHintType.TRY_HARDER to true,
                DecodeHintType.CHARACTER_SET to "UTF-8",
                DecodeHintType.ALSO_INVERTED to true,
            ),
        )
    }
    private var reusableY = ByteArray(0)

    override fun analyze(image: ImageProxy) {
        try {
            val plane = image.planes.firstOrNull() ?: return
            val width = image.width
            val height = image.height
            val rowStride = plane.rowStride
            val buffer = plane.buffer
            val needed = width * height
            if (reusableY.size < needed) {
                reusableY = ByteArray(needed)
            }
            if (rowStride == width) {
                buffer.get(reusableY, 0, needed)
            } else {
                var dstOffset = 0
                for (row in 0 until height) {
                    buffer.position(row * rowStride)
                    buffer.get(reusableY, dstOffset, width)
                    dstOffset += width
                }
            }

            // 1. Center crop (matches viewfinder and ignores monitor bezel glare)
            val cropSize = (minOf(width, height) * 0.82f).toInt().coerceAtLeast(240)
            val cropLeft = ((width - cropSize) / 2).coerceAtLeast(0)
            val cropTop = ((height - cropSize) / 2).coerceAtLeast(0)
            val cropSource = PlanarYUVLuminanceSource(
                reusableY, width, height, cropLeft, cropTop, cropSize, cropSize, false,
            )
            decodeBothBinarizers(cropSource)?.let {
                onDecoded(it)
                return
            }

            // 2. Full frame fallback
            val fullSource = PlanarYUVLuminanceSource(
                reusableY, width, height, 0, 0, width, height, false,
            )
            decodeBothBinarizers(fullSource)?.let {
                onDecoded(it)
            }
        } finally {
            reader.reset()
            image.close()
        }
    }

    private fun decodeBothBinarizers(source: PlanarYUVLuminanceSource): String? {
        runCatching { reader.decodeWithState(BinaryBitmap(HybridBinarizer(source))) }
            .getOrNull()?.text?.takeIf { it.isNotBlank() }?.let { return it }
        reader.reset()
        return runCatching { reader.decodeWithState(BinaryBitmap(GlobalHistogramBinarizer(source))) }
            .getOrNull()?.text?.takeIf { it.isNotBlank() }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
