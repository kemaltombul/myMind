package com.mymind.app.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.NotFoundException
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import com.mymind.app.core.QRPairingPayload
import com.mymind.app.core.QRPairingPayloadException
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

@Composable
fun QrScannerScreen(
    onBack: () -> Unit,
    onPayloadScanned: (String) -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val latestOnScanned by rememberUpdatedState(onPayloadScanned)

    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    var hasRequestedPermission by remember { mutableStateOf(false) }
    var scannerError by remember { mutableStateOf<String?>(null) }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasCameraPermission = granted
    }

    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasCameraPermission = ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.CAMERA
                ) == PackageManager.PERMISSION_GRANTED
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    LaunchedEffect(Unit) {
        if (!hasCameraPermission && !hasRequestedPermission) {
            hasRequestedPermission = true
            permissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    Scaffold(
        containerColor = MyMindColors.Background,
        contentWindowInsets = WindowInsets.safeDrawing.only(
            WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom
        ),
        topBar = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .windowInsetsPadding(
                        WindowInsets.safeDrawing.only(
                            WindowInsetsSides.Horizontal + WindowInsetsSides.Top
                        )
                    )
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBack) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Back",
                        tint = MyMindColors.PrimaryText
                    )
                }
                Text(
                    text = "Scan QR Code from Mac",
                    style = MaterialTheme.typography.titleMedium,
                    color = MyMindColors.PrimaryText
                )
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            if (hasCameraPermission) {
                CameraQrPreview(
                    onDecodedPayload = { raw ->
                        scannerError = null
                        latestOnScanned(raw)
                    },
                    onInvalidQrWarning = { message ->
                        scannerError = message
                    },
                    onCameraError = { message ->
                        scannerError = message
                    }
                )

                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    Surface(
                        color = MyMindColors.Background.copy(alpha = 0.85f),
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, MyMindColors.BorderSubtle)
                    ) {
                        Text(
                            text = "Open Settings on myMind Mac and click Show QR Code.",
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            style = MaterialTheme.typography.bodySmall,
                            color = MyMindColors.PrimaryText,
                            textAlign = TextAlign.Center
                        )
                    }

                    Box(
                        modifier = Modifier
                            .size(240.dp)
                            .border(
                                width = 2.dp,
                                color = MyMindColors.Accent,
                                shape = RoundedCornerShape(20.dp)
                            )
                    )

                    if (scannerError != null) {
                        Surface(
                            color = MyMindColors.Background.copy(alpha = 0.90f),
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, MyMindColors.Warning.copy(alpha = 0.45f))
                        ) {
                            Text(
                                text = scannerError.orEmpty(),
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                style = MaterialTheme.typography.bodySmall,
                                color = MyMindColors.Warning,
                                textAlign = TextAlign.Center
                            )
                        }
                    } else {
                        Spacer(modifier = Modifier.height(40.dp))
                    }
                }
            } else {
                CameraPermissionDeniedContent(
                    onRequestPermission = {
                        permissionLauncher.launch(Manifest.permission.CAMERA)
                    },
                    onOpenAppSettings = {
                        val settingsIntent = Intent(
                            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            Uri.fromParts("package", context.packageName, null)
                        )
                        runCatching { context.startActivity(settingsIntent) }
                    },
                    onCancel = onBack
                )
            }
        }
    }
}

@Composable
private fun CameraQrPreview(
    onDecodedPayload: (String) -> Unit,
    onInvalidQrWarning: (String) -> Unit,
    onCameraError: (String) -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val mainExecutor = remember(context) { ContextCompat.getMainExecutor(context) }

    val previewView = remember(context) {
        PreviewView(context).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
        }
    }

    DisposableEffect(lifecycleOwner, previewView) {
        val isDisposed = AtomicBoolean(false)
        val hasMatched = AtomicBoolean(false)
        val analysisExecutor = Executors.newSingleThreadExecutor()
        var boundProvider: ProcessCameraProvider? = null
        val cameraProviderFuture = ProcessCameraProvider.getInstance(context)
        val listener = Runnable {
            if (isDisposed.get()) return@Runnable
            try {
                val cameraProvider = cameraProviderFuture.get()
                if (isDisposed.get()) return@Runnable
                boundProvider = cameraProvider
                if (!cameraProvider.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA)) {
                    if (!isDisposed.get()) {
                        onCameraError(
                            "No back camera was found on this device. Paste your token manually in Settings."
                        )
                    }
                    return@Runnable
                }

                val preview = Preview.Builder().build().apply {
                    surfaceProvider = previewView.surfaceProvider
                }

                val qrReader = QRCodeReader()
                val decodeHints = mapOf(
                    DecodeHintType.TRY_HARDER to true,
                    DecodeHintType.CHARACTER_SET to "UTF-8"
                )

                val analysis = ImageAnalysis.Builder()
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .build()

                analysis.setAnalyzer(analysisExecutor) { imageProxy ->
                    try {
                        if (isDisposed.get() || hasMatched.get()) return@setAnalyzer
                        val decoded = decodeQrFromImageProxy(imageProxy, qrReader, decodeHints)
                        if (decoded != null) {
                            try {
                                QRPairingPayload.decode(decoded)
                                if (!isDisposed.get() && hasMatched.compareAndSet(false, true)) {
                                    mainExecutor.execute {
                                        if (!isDisposed.get()) {
                                            onDecodedPayload(decoded)
                                        }
                                    }
                                }
                            } catch (e: QRPairingPayloadException) {
                                if (!isDisposed.get()) {
                                    mainExecutor.execute {
                                        if (!isDisposed.get()) {
                                            onInvalidQrWarning(
                                                e.message
                                                    ?: "Not a myMind pairing QR code — point at the Mac QR code."
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    } finally {
                        imageProxy.close()
                    }
                }

                if (isDisposed.get()) return@Runnable
                cameraProvider.unbindAll()
                cameraProvider.bindToLifecycle(
                    lifecycleOwner,
                    CameraSelector.DEFAULT_BACK_CAMERA,
                    preview,
                    analysis
                )
            } catch (e: Exception) {
                if (!isDisposed.get()) {
                    onCameraError(e.message ?: "Could not start camera preview.")
                }
            }
        }

        cameraProviderFuture.addListener(listener, mainExecutor)

        onDispose {
            isDisposed.set(true)
            runCatching { boundProvider?.unbindAll() }
            analysisExecutor.shutdown()
        }
    }

    AndroidView(
        factory = { previewView },
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    )
}

@Composable
private fun CameraPermissionDeniedContent(
    onRequestPermission: () -> Unit,
    onOpenAppSettings: () -> Unit,
    onCancel: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp)),
            shape = RoundedCornerShape(16.dp),
            color = MyMindColors.SurfaceCard,
            border = BorderStroke(1.dp, MyMindColors.BorderSubtle)
        ) {
            Column(
                modifier = Modifier.padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.QrCodeScanner,
                    contentDescription = null,
                    modifier = Modifier.size(40.dp),
                    tint = MyMindColors.Accent
                )
                Text(
                    text = "Camera Permission Needed",
                    style = MaterialTheme.typography.titleMedium,
                    color = MyMindColors.PrimaryText,
                    textAlign = TextAlign.Center
                )
                Text(
                    text = "Allow camera access to scan the QR code from myMind on your Mac, or go back to paste your GitHub token manually.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MyMindColors.SecondaryText,
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(4.dp))
                Button(
                    onClick = onRequestPermission,
                    modifier = Modifier.fillMaxWidth(),
                    colors = primaryButtonColors()
                ) {
                    Text("Allow Camera")
                }
                OutlinedButton(
                    onClick = onOpenAppSettings,
                    modifier = Modifier.fillMaxWidth(),
                    border = BorderStroke(1.dp, MyMindColors.BorderStrong),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MyMindColors.PrimaryText)
                ) {
                    Text("Open App Settings")
                }
                OutlinedButton(
                    onClick = onCancel,
                    modifier = Modifier.fillMaxWidth(),
                    border = BorderStroke(1.dp, MyMindColors.BorderSubtle),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MyMindColors.SecondaryText)
                ) {
                    Text("Back to Settings")
                }
            }
        }
    }
}

private fun decodeQrFromImageProxy(
    image: ImageProxy,
    reader: QRCodeReader,
    hints: Map<DecodeHintType, Any>
): String? {
    val width = image.width
    val height = image.height
    if (width <= 0 || height <= 0 || image.planes.isEmpty()) {
        return null
    }

    val luminance = extractLuminanceBytes(image)
    val source = PlanarYUVLuminanceSource(
        luminance,
        width,
        height,
        0,
        0,
        width,
        height,
        false
    )

    return try {
        reader.decode(BinaryBitmap(HybridBinarizer(source)), hints).text
    } catch (_: NotFoundException) {
        try {
            reader.decode(BinaryBitmap(HybridBinarizer(source.invert())), hints).text
        } catch (_: Exception) {
            null
        }
    } catch (_: Exception) {
        null
    } finally {
        reader.reset()
    }
}

private fun extractLuminanceBytes(image: ImageProxy): ByteArray {
    val plane = image.planes[0]
    val buffer = plane.buffer
    val width = image.width
    val height = image.height
    val rowStride = plane.rowStride
    val pixelStride = plane.pixelStride

    buffer.rewind()
    if (pixelStride == 1 && rowStride == width && buffer.remaining() >= width * height) {
        val bytes = ByteArray(width * height)
        buffer.get(bytes)
        return bytes
    }

    val packed = ByteArray(width * height)
    val rowData = ByteArray(rowStride)
    for (row in 0 until height) {
        val remaining = buffer.remaining()
        if (remaining <= 0) break
        val toRead = minOf(rowStride, remaining)
        buffer.get(rowData, 0, toRead)
        val destOffset = row * width
        if (pixelStride == 1) {
            val copyLen = minOf(width, toRead)
            System.arraycopy(rowData, 0, packed, destOffset, copyLen)
        } else {
            for (col in 0 until width) {
                val srcIdx = col * pixelStride
                if (srcIdx < toRead) {
                    packed[destOffset + col] = rowData[srcIdx]
                }
            }
        }
    }
    return packed
}
