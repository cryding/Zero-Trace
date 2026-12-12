package com.zerotrace.presentation.chat

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.FlashlightOff
import androidx.compose.material.icons.filled.FlashlightOn
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.zerotrace.presentation.components.CryptoSectionCard
import com.zerotrace.presentation.components.MonospaceCodeBox
import com.zerotrace.presentation.components.ZeroTraceTopBar
import com.zerotrace.security.QrCodeCodec
import java.util.concurrent.Executors

// Screen 4: Create Invitation Screen
@Composable
fun CreateInvitationScreen(
    invitationUri: String?,
    localLanAddress: String?,
    listeningPort: Int?,
    onBack: () -> Unit,
    onRefreshInvitation: (customHost: String?, customPort: Int?) -> Unit,
    onImportInvitation: (String) -> Unit,
    onOpenScanner: () -> Unit,
    onNotify: (String) -> Unit
) {
    val cs = MaterialTheme.colorScheme
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    var manualLinkInput by remember { mutableStateOf("") }
    var showCustomEndpoint by remember { mutableStateOf(false) }
    var customHost by remember { mutableStateOf("") }
    var customPort by remember { mutableStateOf("") }

    LaunchedEffect(localLanAddress, listeningPort) {
        if (!showCustomEndpoint || customHost.isBlank()) {
            onRefreshInvitation(null, null)
        }
    }

    val qrBitmap = remember(invitationUri) {
        invitationUri?.let { QrCodeCodec.generateQrBitmap(it, 680) }
    }

    Scaffold(
        topBar = {
            ZeroTraceTopBar(
                title = "Signed Peer Invitation",
                subtitle = "ECDSA-P256 signed • No central server",
                onNavigateBack = onBack,
                actions = {
                    IconButton(onClick = {
                        onRefreshInvitation(
                            customHost.takeIf { showCustomEndpoint && it.isNotBlank() },
                            customPort.toIntOrNull()?.takeIf { showCustomEndpoint }
                        )
                    }) {
                        Icon(Icons.Default.Refresh, contentDescription = "Refresh signed invitation")
                    }
                }
            )
        },
        containerColor = cs.background
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentAlignment = Alignment.TopCenter
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 640.dp)
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                CryptoSectionCard {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Text(
                            text = "Share Your Cryptographic QR",
                            style = MaterialTheme.typography.titleMedium
                        )
                        if (qrBitmap != null) {
                            Surface(
                                shape = MaterialTheme.shapes.medium,
                                color = Color.White,
                                modifier = Modifier
                                    .size(240.dp)
                                    .padding(4.dp)
                            ) {
                                Image(
                                    bitmap = qrBitmap.asImageBitmap(),
                                    contentDescription = "Your Zero Trace signed peer invitation QR code",
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(10.dp)
                                )
                            }
                        } else {
                            Text(
                                text = "Generating signed invitation payload...",
                                style = MaterialTheme.typography.bodySmall,
                                color = cs.onSurfaceVariant
                            )
                        }

                        val displayedHost = customHost.takeIf { showCustomEndpoint && it.isNotBlank() }
                            ?: localLanAddress
                            ?: "LAN IP unavailable"
                        val displayedPort = customPort.toIntOrNull()?.takeIf { showCustomEndpoint && it in 1..65535 }
                            ?: listeningPort
                            ?: 0
                        Text(
                            text = "Embedded direct endpoint: $displayedHost:$displayedPort",
                            style = MaterialTheme.typography.labelMedium,
                            color = cs.secondary
                        )

                        TextButton(
                            onClick = { showCustomEndpoint = !showCustomEndpoint },
                            modifier = Modifier.testTag("toggle_custom_endpoint_button")
                        ) {
                            Icon(Icons.Default.Public, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(if (showCustomEndpoint) "Hide Custom WAN Endpoint" else "Set Custom Public / Port-Forwarded IP")
                        }

                        if (showCustomEndpoint) {
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedTextField(
                                    value = customHost,
                                    onValueChange = { customHost = it },
                                    label = { Text("Public / Port-forwarded Host or IP") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth().testTag("custom_invite_host_input")
                                )
                                OutlinedTextField(
                                    value = customPort,
                                    onValueChange = { customPort = it.filter { ch -> ch.isDigit() } },
                                    label = { Text("TCP Port (default ${listeningPort ?: 0})") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth().testTag("custom_invite_port_input")
                                )
                                FilledTonalButton(
                                    onClick = {
                                        onRefreshInvitation(customHost.trim(), customPort.toIntOrNull())
                                        onNotify("Re-signed QR invitation with custom endpoint.")
                                    },
                                    modifier = Modifier.fillMaxWidth().testTag("apply_custom_endpoint_button")
                                ) {
                                    Text("Re-Sign Invitation With Endpoint")
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            FilledTonalButton(
                                onClick = {
                                    if (!invitationUri.isNullOrBlank()) {
                                        clipboard.setText(AnnotatedString(invitationUri))
                                        onNotify("Signed invitation link copied to clipboard.")
                                    }
                                },
                                modifier = Modifier.weight(1f).testTag("copy_invite_link_button")
                            ) {
                                Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Copy Link")
                            }
                            Button(
                                onClick = {
                                    if (!invitationUri.isNullOrBlank()) {
                                        val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                            type = "text/plain"
                                            putExtra(Intent.EXTRA_SUBJECT, "Zero Trace Peer Invitation")
                                            putExtra(Intent.EXTRA_TEXT, invitationUri)
                                        }
                                        context.startActivity(Intent.createChooser(shareIntent, "Share Zero Trace Invitation"))
                                    }
                                },
                                modifier = Modifier.weight(1f).testTag("share_invite_link_button")
                            ) {
                                Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Share")
                            }
                        }

                        if (!invitationUri.isNullOrBlank()) {
                            MonospaceCodeBox("Signed URI Payload", invitationUri.take(160) + "…")
                        }
                    }
                }

                // Manual invitation import section (fallback when camera/QR is not used)
                CryptoSectionCard {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Default.Link, contentDescription = null, tint = cs.primary)
                            Text("Import Manual Invitation Link", style = MaterialTheme.typography.titleMedium)
                        }
                        Text(
                            text = "Paste a zerotrace://invite?... link received out-of-band. Its ECDSA signature and Peer ID hash are verified before importing.",
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onSurfaceVariant
                        )
                        OutlinedTextField(
                            value = manualLinkInput,
                            onValueChange = { manualLinkInput = it },
                            label = { Text("zerotrace://invite?...") },
                            maxLines = 4,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("manual_invite_link_input")
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            OutlinedButton(
                                onClick = onOpenScanner,
                                modifier = Modifier.weight(1f).testTag("invite_open_scanner_button")
                            ) {
                                Icon(Icons.Default.QrCodeScanner, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Scan QR")
                            }
                            Button(
                                onClick = {
                                    if (manualLinkInput.isNotBlank()) {
                                        onImportInvitation(manualLinkInput.trim())
                                        manualLinkInput = ""
                                    }
                                },
                                enabled = manualLinkInput.isNotBlank(),
                                modifier = Modifier.weight(1f).testTag("import_manual_invite_button")
                            ) {
                                Text("Verify & Add")
                            }
                        }
                    }
                }
            }
        }
    }
}

// Screen 5: Scan QR Screen
@Composable
fun ScanQrScreen(
    onBack: () -> Unit,
    onQrScanned: (String) -> Unit
) {
    val cs = MaterialTheme.colorScheme
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        )
    }
    var scanHandled by remember { mutableStateOf(false) }
    var manualFallback by remember { mutableStateOf("") }
    var boundCamera by remember { mutableStateOf<Camera?>(null) }
    var torchEnabled by remember { mutableStateOf(false) }
    var cameraError by remember { mutableStateOf<String?>(null) }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasCameraPermission = granted
    }

    Scaffold(
        topBar = {
            ZeroTraceTopBar(
                title = "Scan Peer QR",
                subtitle = "Offline ZXing scanner • Zero cloud",
                onNavigateBack = onBack
            )
        },
        containerColor = cs.background
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentAlignment = Alignment.TopCenter
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 640.dp)
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                if (hasCameraPermission) {
                    if (cameraError != null) {
                        CryptoSectionCard(borderColor = cs.tertiary.copy(alpha = 0.5f)) {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("Camera Unavailable", style = MaterialTheme.typography.titleMedium, color = cs.tertiary)
                                Text(
                                    text = cameraError.orEmpty(),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = cs.onSurfaceVariant
                                )
                            }
                        }
                    } else {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(1f)
                                .clip(MaterialTheme.shapes.large)
                                .border(2.dp, cs.primary, MaterialTheme.shapes.large)
                        ) {
                            val analysisExecutor = remember { Executors.newSingleThreadExecutor() }
                            DisposableEffect(Unit) {
                                onDispose {
                                    runCatching {
                                        boundCamera?.cameraControl?.enableTorch(false)
                                        ProcessCameraProvider.getInstance(context).get().unbindAll()
                                    }
                                    analysisExecutor.shutdown()
                                }
                            }

                            AndroidView(
                                factory = { ctx ->
                                    val previewView = PreviewView(ctx)
                                    val providerFuture = ProcessCameraProvider.getInstance(ctx)
                                    providerFuture.addListener({
                                        runCatching {
                                            val provider = providerFuture.get()
                                            val selector = when {
                                                provider.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA) -> CameraSelector.DEFAULT_BACK_CAMERA
                                                provider.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA) -> CameraSelector.DEFAULT_FRONT_CAMERA
                                                else -> null
                                            }
                                            if (selector == null) {
                                                cameraError = "No camera hardware detected on this device. Paste the peer's invitation link below."
                                                return@runCatching
                                            }
                                            val preview = Preview.Builder().build().also {
                                                it.surfaceProvider = previewView.surfaceProvider
                                            }
                                            val analyzer = ImageAnalysis.Builder()
                                                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                                                .build()
                                                .also { analysis ->
                                                    analysis.setAnalyzer(analysisExecutor) { imageProxy ->
                                                        if (!scanHandled) {
                                                            val yPlane = imageProxy.planes[0].buffer
                                                            val bytes = ByteArray(yPlane.remaining())
                                                            yPlane.get(bytes)
                                                            val decoded = QrCodeCodec.decodeFromYuvLuminance(
                                                                bytes,
                                                                imageProxy.width,
                                                                imageProxy.height
                                                            )
                                                            if (decoded != null && decoded.startsWith("zerotrace://invite?")) {
                                                                scanHandled = true
                                                                previewView.post { onQrScanned(decoded) }
                                                            }
                                                        }
                                                        imageProxy.close()
                                                    }
                                                }
                                            provider.unbindAll()
                                            boundCamera = provider.bindToLifecycle(
                                                lifecycleOwner,
                                                selector,
                                                preview,
                                                analyzer
                                            )
                                        }.onFailure { err ->
                                            cameraError = "Unable to start camera preview: ${err.message}. Use manual invitation link below."
                                        }
                                    }, ContextCompat.getMainExecutor(ctx))
                                    previewView
                                },
                                modifier = Modifier.fillMaxSize()
                            )

                            // Minimalist target reticle overlay
                            Box(
                                modifier = Modifier
                                    .align(Alignment.Center)
                                    .size(210.dp)
                                    .border(2.dp, cs.primary.copy(alpha = 0.85f), MaterialTheme.shapes.medium)
                            )

                            if (boundCamera?.cameraInfo?.hasFlashUnit() == true) {
                                FilledTonalIconButton(
                                    onClick = {
                                        val next = !torchEnabled
                                        torchEnabled = next
                                        boundCamera?.cameraControl?.enableTorch(next)
                                    },
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(12.dp)
                                        .testTag("qr_torch_toggle_button")
                                ) {
                                    Icon(
                                        imageVector = if (torchEnabled) Icons.Default.FlashlightOff else Icons.Default.FlashlightOn,
                                        contentDescription = if (torchEnabled) "Turn off flashlight" else "Turn on flashlight"
                                    )
                                }
                            }

                            Surface(
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .padding(12.dp),
                                color = cs.background.copy(alpha = 0.8f),
                                shape = MaterialTheme.shapes.small,
                                border = BorderStroke(1.dp, cs.outline)
                            ) {
                                Text(
                                    text = "Point at a peer's Zero Trace QR code",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = cs.onBackground,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                )
                            }
                        }
                    }
                } else {
                    CryptoSectionCard {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(
                                Icons.Default.CameraAlt,
                                contentDescription = null,
                                tint = cs.primary,
                                modifier = Modifier.size(40.dp)
                            )
                            Text("Camera Permission Needed for QR Scanning", style = MaterialTheme.typography.titleMedium)
                            Text(
                                text = "Camera frames are decoded locally on-device with ZXing and never stored or transmitted.",
                                style = MaterialTheme.typography.bodySmall,
                                color = cs.onSurfaceVariant
                            )
                            Button(
                                onClick = { permissionLauncher.launch(Manifest.permission.CAMERA) },
                                modifier = Modifier.testTag("request_camera_qr_button")
                            ) {
                                Text("Grant Camera Permission")
                            }
                        }
                    }
                }

                // Always available manual fallback
                CryptoSectionCard {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Manual Invitation Link Fallback", style = MaterialTheme.typography.titleMedium)
                        OutlinedTextField(
                            value = manualFallback,
                            onValueChange = { manualFallback = it },
                            label = { Text("Paste zerotrace://invite?...") },
                            modifier = Modifier.fillMaxWidth().testTag("scan_qr_manual_input")
                        )
                        Button(
                            onClick = {
                                if (manualFallback.isNotBlank()) {
                                    onQrScanned(manualFallback.trim())
                                }
                            },
                            enabled = manualFallback.isNotBlank(),
                            modifier = Modifier.fillMaxWidth().testTag("scan_qr_manual_submit")
                        ) {
                            Text("Verify & Import Link")
                        }
                    }
                }
            }
        }
    }
}
