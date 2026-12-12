package com.zerotrace.presentation.calls

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.PublicOff
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.VideocamOff
import androidx.compose.material.icons.filled.VolumeOff
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.zerotrace.domain.model.ActiveCallSession
import com.zerotrace.domain.model.CallMediaType
import com.zerotrace.domain.model.CallStatus
import com.zerotrace.presentation.components.CryptoSectionCard
import com.zerotrace.presentation.components.PeerAvatar
import com.zerotrace.presentation.components.StatusPill
import kotlinx.coroutines.delay

// Screen 10: Direct P2P Encrypted Voice Call Screen
@Composable
fun VoiceCallScreen(
    call: ActiveCallSession?,
    onAccept: (hasAudioPerm: Boolean) -> Unit,
    onReject: () -> Unit,
    onToggleMute: () -> Unit,
    onToggleSpeaker: () -> Unit,
    onEndCall: () -> Unit,
    onClose: () -> Unit
) {
    DirectCallSurface(
        call = call,
        isVideoMode = false,
        onAccept = onAccept,
        onReject = onReject,
        onToggleMute = onToggleMute,
        onToggleSpeaker = onToggleSpeaker,
        onToggleCamera = {},
        onSwitchCamera = {},
        onEndCall = onEndCall,
        onClose = onClose
    )
}

// Screen 11: Direct P2P Encrypted Video Call Screen
@Composable
fun VideoCallScreen(
    call: ActiveCallSession?,
    onAccept: (hasAudioPerm: Boolean) -> Unit,
    onReject: () -> Unit,
    onToggleMute: () -> Unit,
    onToggleSpeaker: () -> Unit,
    onToggleCamera: () -> Unit,
    onSwitchCamera: () -> Unit,
    onEndCall: () -> Unit,
    onClose: () -> Unit
) {
    DirectCallSurface(
        call = call,
        isVideoMode = true,
        onAccept = onAccept,
        onReject = onReject,
        onToggleMute = onToggleMute,
        onToggleSpeaker = onToggleSpeaker,
        onToggleCamera = onToggleCamera,
        onSwitchCamera = onSwitchCamera,
        onEndCall = onEndCall,
        onClose = onClose
    )
}

@Composable
private fun DirectCallSurface(
    call: ActiveCallSession?,
    isVideoMode: Boolean,
    onAccept: (hasAudioPerm: Boolean) -> Unit,
    onReject: () -> Unit,
    onToggleMute: () -> Unit,
    onToggleSpeaker: () -> Unit,
    onToggleCamera: () -> Unit,
    onSwitchCamera: () -> Unit,
    onEndCall: () -> Unit,
    onClose: () -> Unit
) {
    val cs = MaterialTheme.colorScheme
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var hasAudioPerm by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        )
    }
    var hasCameraPerm by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        )
    }

    val permissionsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        hasAudioPerm = grants[Manifest.permission.RECORD_AUDIO] ?: hasAudioPerm
        hasCameraPerm = grants[Manifest.permission.CAMERA] ?: hasCameraPerm
    }

    LaunchedEffect(isVideoMode) {
        val needed = buildList {
            if (!hasAudioPerm) add(Manifest.permission.RECORD_AUDIO)
            if (isVideoMode && !hasCameraPerm) add(Manifest.permission.CAMERA)
        }
        if (needed.isNotEmpty()) {
            permissionsLauncher.launch(needed.toTypedArray())
        }
    }

    val shouldBindCamera = isVideoMode &&
        call?.isCameraEnabled == true &&
        hasCameraPerm &&
        call.status != CallStatus.FAILED_NAT_UNREACHABLE &&
        call.status != CallStatus.ENDED

    androidx.compose.runtime.DisposableEffect(shouldBindCamera) {
        if (!shouldBindCamera) {
            val future = ProcessCameraProvider.getInstance(context)
            future.addListener({
                runCatching { future.get().unbindAll() }
            }, ContextCompat.getMainExecutor(context))
        }
        onDispose {
            val future = ProcessCameraProvider.getInstance(context)
            future.addListener({
                runCatching { future.get().unbindAll() }
            }, ContextCompat.getMainExecutor(context))
        }
    }

    var elapsedSeconds by remember(call?.callId) { mutableLongStateOf(0L) }
    LaunchedEffect(call?.status, call?.startedAtMillis) {
        while (call?.status == CallStatus.ACTIVE_E2EE && call.startedAtMillis != null) {
            elapsedSeconds = ((System.currentTimeMillis() - call.startedAtMillis) / 1000L).coerceAtLeast(0L)
            delay(1000L)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(cs.background, cs.surface, cs.background)
                )
            )
            .statusBarsPadding()
            .navigationBarsPadding(),
        contentAlignment = Alignment.Center
    ) {
        if (call == null) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.padding(24.dp)
            ) {
                Text("Call Ended", style = MaterialTheme.typography.headlineSmall)
                Button(onClick = onClose, modifier = Modifier.testTag("call_return_button")) {
                    Text("Return to Chat")
                }
            }
            return@Box
        }

        Column(
            modifier = Modifier
                .widthIn(max = 560.dp)
                .fillMaxSize()
                .padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            // Top E2EE Media Cipher Banner
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                StatusPill(
                    text = if (isVideoMode) "DIRECT P2P VIDEO • NO SFU / TURN" else "DIRECT P2P VOICE • NO SFU / TURN",
                    color = cs.primary,
                    containerColor = cs.primaryContainer,
                    icon = Icons.Default.Lock
                )
                if (call.mediaKeyFingerprint.isNotBlank()) {
                    Text(
                        text = "E2EE Media Key: ${call.mediaKeyFingerprint}",
                        style = MaterialTheme.typography.labelMedium,
                        color = cs.secondary
                    )
                }
            }

            // Center Stage: Video Preview or Voice Avatar + Status
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                if (shouldBindCamera) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(290.dp)
                            .clip(MaterialTheme.shapes.large)
                            .border(1.5.dp, cs.primary.copy(alpha = 0.5f), MaterialTheme.shapes.large)
                    ) {
                        val preferredSelector = if (call.isFrontCamera) {
                            CameraSelector.DEFAULT_FRONT_CAMERA
                        } else {
                            CameraSelector.DEFAULT_BACK_CAMERA
                        }
                        val fallbackSelector = if (call.isFrontCamera) {
                            CameraSelector.DEFAULT_BACK_CAMERA
                        } else {
                            CameraSelector.DEFAULT_FRONT_CAMERA
                        }
                        AndroidView(
                            factory = { ctx ->
                                PreviewView(ctx)
                            },
                            update = { previewView ->
                                val providerFuture = ProcessCameraProvider.getInstance(previewView.context)
                                providerFuture.addListener({
                                    runCatching {
                                        val provider = providerFuture.get()
                                        val selector = when {
                                            provider.hasCamera(preferredSelector) -> preferredSelector
                                            provider.hasCamera(fallbackSelector) -> fallbackSelector
                                            else -> return@runCatching
                                        }
                                        val preview = Preview.Builder().build().also {
                                            it.surfaceProvider = previewView.surfaceProvider
                                        }
                                        provider.unbindAll()
                                        provider.bindToLifecycle(lifecycleOwner, selector, preview)
                                    }
                                }, ContextCompat.getMainExecutor(previewView.context))
                            },
                            modifier = Modifier.fillMaxSize()
                        )
                        Surface(
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .padding(10.dp),
                            color = cs.background.copy(alpha = 0.78f),
                            shape = MaterialTheme.shapes.small
                        ) {
                            Text(
                                text = "Local Camera Preview (Direct E2EE)",
                                style = MaterialTheme.typography.labelSmall,
                                color = cs.onBackground,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }
                } else {
                    PeerAvatar(
                        alias = call.peerAlias,
                        verified = true,
                        modifier = Modifier.size(96.dp)
                    )
                }

                Text(call.peerAlias, style = MaterialTheme.typography.headlineMedium)

                val statusLabel = when (call.status) {
                    CallStatus.OUTGOING_INVITING -> "Ringing peer directly…"
                    CallStatus.INCOMING_RINGING -> "Incoming direct encrypted ${if (call.mediaType == CallMediaType.VIDEO) "video" else "voice"} call"
                    CallStatus.CONNECTING_DIRECT -> "Establishing direct P2P encrypted media channel…"
                    CallStatus.ACTIVE_E2EE -> {
                        val mins = elapsedSeconds / 60
                        val secs = elapsedSeconds % 60
                        "Encrypted Direct Call • %02d:%02d".format(mins, secs)
                    }
                    CallStatus.FAILED_NAT_UNREACHABLE -> "Direct P2P Call Unreachable"
                    CallStatus.REJECTED -> "Call Declined"
                    CallStatus.ENDED, CallStatus.IDLE -> "Call Ended"
                }
                Text(
                    text = statusLabel,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (call.status == CallStatus.FAILED_NAT_UNREACHABLE) cs.error else cs.onSurfaceVariant
                )

                if (!hasAudioPerm || (isVideoMode && !hasCameraPerm)) {
                    CryptoSectionCard(borderColor = cs.tertiary.copy(alpha = 0.5f)) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = "Hardware Permission Required",
                                style = MaterialTheme.typography.titleSmall,
                                color = cs.tertiary
                            )
                            Text(
                                text = "Grant microphone${if (isVideoMode) " and camera" else ""} permission to transmit encrypted direct P2P media.",
                                style = MaterialTheme.typography.bodySmall,
                                color = cs.onSurfaceVariant
                            )
                            Button(
                                onClick = {
                                    permissionsLauncher.launch(
                                        if (isVideoMode) arrayOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.CAMERA)
                                        else arrayOf(Manifest.permission.RECORD_AUDIO)
                                    )
                                },
                                modifier = Modifier.testTag("call_grant_permissions_button")
                            ) {
                                Text("Grant Permissions")
                            }
                        }
                    }
                }

                if (call.status == CallStatus.FAILED_NAT_UNREACHABLE || call.status == CallStatus.REJECTED) {
                    CryptoSectionCard(
                        borderColor = cs.error.copy(alpha = 0.6f),
                        containerColor = cs.errorContainer.copy(alpha = 0.45f)
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Icon(Icons.Default.PublicOff, contentDescription = null, tint = cs.error)
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text("Direct P2P Only — No Relay Fallback", style = MaterialTheme.typography.titleSmall, color = cs.error)
                                Text(
                                    text = call.failureReason
                                        ?: "Direct P2P connection failed due to NAT, firewall, or peer offline status. Zero Trace intentionally avoids SFU and TURN relays.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = cs.onSurface
                                )
                            }
                        }
                    }
                }
            }

            // Bottom Call Controls
            if (call.status == CallStatus.INCOMING_RINGING) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    CallActionCircle(
                        icon = Icons.Default.CallEnd,
                        label = "Decline",
                        containerColor = cs.error,
                        contentColor = cs.onError,
                        testTag = "call_reject_button",
                        onClick = onReject
                    )
                    CallActionCircle(
                        icon = Icons.Default.Call,
                        label = "Accept",
                        containerColor = cs.primary,
                        contentColor = cs.onPrimary,
                        testTag = "call_accept_button",
                        onClick = { onAccept(hasAudioPerm) }
                    )
                }
            } else if (call.status == CallStatus.FAILED_NAT_UNREACHABLE || call.status == CallStatus.REJECTED) {
                Button(
                    onClick = onClose,
                    modifier = Modifier.fillMaxWidth().height(52.dp).testTag("call_dismiss_failed_button"),
                    colors = ButtonDefaults.buttonColors(containerColor = cs.surfaceVariant, contentColor = cs.onSurface)
                ) {
                    Text("Close Call Screen")
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CallActionCircle(
                        icon = if (call.isMuted) Icons.Default.MicOff else Icons.Default.Mic,
                        label = if (call.isMuted) "Unmute" else "Mute",
                        containerColor = if (call.isMuted) cs.tertiaryContainer else cs.surfaceVariant,
                        contentColor = if (call.isMuted) cs.tertiary else cs.onSurface,
                        testTag = "call_mute_button",
                        onClick = onToggleMute
                    )
                    CallActionCircle(
                        icon = if (call.isSpeakerOn) Icons.Default.VolumeUp else Icons.Default.VolumeOff,
                        label = "Speaker",
                        containerColor = if (call.isSpeakerOn) cs.secondaryContainer else cs.surfaceVariant,
                        contentColor = if (call.isSpeakerOn) cs.secondary else cs.onSurface,
                        testTag = "call_speaker_button",
                        onClick = onToggleSpeaker
                    )
                    if (isVideoMode) {
                        CallActionCircle(
                            icon = if (call.isCameraEnabled) Icons.Default.Videocam else Icons.Default.VideocamOff,
                            label = "Camera",
                            containerColor = if (call.isCameraEnabled) cs.primaryContainer else cs.surfaceVariant,
                            contentColor = if (call.isCameraEnabled) cs.primary else cs.onSurface,
                            testTag = "call_camera_toggle_button",
                            onClick = onToggleCamera
                        )
                        CallActionCircle(
                            icon = Icons.Default.Cameraswitch,
                            label = "Flip",
                            containerColor = cs.surfaceVariant,
                            contentColor = cs.onSurface,
                            testTag = "call_flip_camera_button",
                            onClick = onSwitchCamera
                        )
                    }
                    CallActionCircle(
                        icon = Icons.Default.CallEnd,
                        label = "End",
                        containerColor = cs.error,
                        contentColor = cs.onError,
                        testTag = "call_end_button",
                        onClick = {
                            onEndCall()
                            onClose()
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun CallActionCircle(
    icon: ImageVector,
    label: String,
    containerColor: androidx.compose.ui.graphics.Color,
    contentColor: androidx.compose.ui.graphics.Color,
    testTag: String,
    onClick: () -> Unit
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        FilledIconButton(
            onClick = onClick,
            modifier = Modifier.size(58.dp).testTag(testTag),
            shape = CircleShape,
            colors = IconButtonDefaults.filledIconButtonColors(
                containerColor = containerColor,
                contentColor = contentColor
            )
        ) {
            Icon(icon, contentDescription = label, modifier = Modifier.size(26.dp))
        }
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
