package com.zerotrace.presentation.files

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.zerotrace.domain.model.FileTransferDirection
import com.zerotrace.domain.model.FileTransferRecord
import com.zerotrace.domain.model.FileTransferStatus
import com.zerotrace.domain.model.Peer
import com.zerotrace.presentation.components.CryptoSectionCard
import com.zerotrace.presentation.components.EmptyStatePanel
import com.zerotrace.presentation.components.StatusPill
import com.zerotrace.presentation.components.ZeroTraceTopBar
import com.zerotrace.presentation.components.formatFileSize

// Screen 12: Direct Encrypted File Transfer Screen
@Composable
fun FileTransferScreen(
    peers: List<Peer>,
    transfers: List<FileTransferRecord>,
    preselectedPeerId: String? = null,
    onBack: (() -> Unit)? = null,
    onSendFile: (peerId: String, uri: Uri) -> Unit,
    onCancelTransfer: (transferId: String) -> Unit
) {
    val cs = MaterialTheme.colorScheme
    val eligiblePeers = remember(peers) { peers.filterNot { it.isBlocked } }
    var selectedPeerId by remember(preselectedPeerId) {
        mutableStateOf(
            preselectedPeerId?.takeIf { id -> eligiblePeers.any { it.peerId == id } }
                ?: eligiblePeers.firstOrNull()?.peerId
        )
    }
    androidx.compose.runtime.LaunchedEffect(eligiblePeers) {
        if (selectedPeerId == null || eligiblePeers.none { it.peerId == selectedPeerId }) {
            selectedPeerId = preselectedPeerId?.takeIf { id -> eligiblePeers.any { it.peerId == id } }
                ?: eligiblePeers.firstOrNull()?.peerId
        }
    }

    // Play Policy compliant zero-permission Android Photo Picker (images & videos)
    val mediaPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        val peerId = selectedPeerId
        if (uri != null && peerId != null) {
            onSendFile(peerId, uri)
        }
    }

    // Play Policy compliant Storage Access Framework document picker
    val documentPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        val peerId = selectedPeerId
        if (uri != null && peerId != null) {
            onSendFile(peerId, uri)
        }
    }

    Scaffold(
        topBar = {
            ZeroTraceTopBar(
                title = "Direct File Transfer",
                subtitle = "64 KB E2EE chunks • SHA-256 verified • Max 25 MB",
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
            LazyColumn(
                modifier = Modifier
                    .widthIn(max = 720.dp)
                    .fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                item {
                    CryptoSectionCard {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(Icons.Default.Lock, contentDescription = null, tint = cs.primary, modifier = Modifier.size(18.dp))
                                Text("Send Encrypted File Directly", style = MaterialTheme.typography.titleMedium)
                            }
                            Text(
                                text = "Files stream directly between devices in encrypted 64 KB chunks with SHA-256 verification. Executable payloads (.apk, .dex, .so, .sh, .exe) are blocked. Zero cloud hosting.",
                                style = MaterialTheme.typography.bodySmall,
                                color = cs.onSurfaceVariant
                            )

                            if (eligiblePeers.isEmpty()) {
                                Text(
                                    text = "Add a peer via QR invitation first to select a recipient.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = cs.tertiary
                                )
                            } else {
                                Text("Recipient Peer", style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant)
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    items(eligiblePeers, key = { it.peerId }) { peer ->
                                        FilterChip(
                                            selected = selectedPeerId == peer.peerId,
                                            onClick = { selectedPeerId = peer.peerId },
                                            label = { Text(peer.displayAlias) }
                                        )
                                    }
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Button(
                                        onClick = {
                                            mediaPickerLauncher.launch(
                                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)
                                            )
                                        },
                                        enabled = selectedPeerId != null,
                                        modifier = Modifier.weight(1f).testTag("pick_media_file_button")
                                    ) {
                                        Icon(Icons.Default.Image, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Photo / Video")
                                    }
                                    FilledTonalButton(
                                        onClick = {
                                            documentPickerLauncher.launch(
                                                arrayOf(
                                                    "application/pdf",
                                                    "text/plain",
                                                    "text/csv",
                                                    "application/json",
                                                    "application/msword",
                                                    "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
                                                )
                                            )
                                        },
                                        enabled = selectedPeerId != null,
                                        modifier = Modifier.weight(1f).testTag("pick_document_file_button")
                                    ) {
                                        Icon(Icons.Default.Description, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Document")
                                    }
                                }
                            }
                        }
                    }
                }

                item {
                    Text(
                        text = "TRANSFER HISTORY (${transfers.size})",
                        style = MaterialTheme.typography.labelMedium,
                        color = cs.onSurfaceVariant
                    )
                }

                if (transfers.isEmpty()) {
                    item {
                        EmptyStatePanel(
                            icon = Icons.Default.FolderOpen,
                            title = "No File Transfers Yet",
                            description = "Pick an image, video, or safe document above to transfer directly over your peer-to-peer E2EE channel."
                        )
                    }
                } else {
                    items(transfers, key = { it.transferId }) { transfer ->
                        FileTransferCard(
                            record = transfer,
                            onCancel = { onCancelTransfer(transfer.transferId) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun FileTransferCard(
    record: FileTransferRecord,
    onCancel: () -> Unit
) {
    val cs = MaterialTheme.colorScheme
    val progress = if (record.totalBytes > 0L) {
        (record.transferredBytes.toFloat() / record.totalBytes.toFloat()).coerceIn(0f, 1f)
    } else 0f

    CryptoSectionCard {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Default.UploadFile, contentDescription = null, tint = cs.secondary)
                    Column {
                        Text(
                            text = record.fileName,
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${if (record.direction == FileTransferDirection.OUTGOING) "To" else "From"} ${record.peerAlias} • ${formatFileSize(record.totalBytes)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = cs.onSurfaceVariant
                        )
                    }
                }
                if (record.status == FileTransferStatus.TRANSFERRING || record.status == FileTransferStatus.OFFERING) {
                    IconButton(onClick = onCancel) {
                        Icon(Icons.Default.Cancel, contentDescription = "Cancel transfer", tint = cs.error)
                    }
                }
            }

            if (record.status == FileTransferStatus.TRANSFERRING || record.status == FileTransferStatus.OFFERING) {
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier.fillMaxWidth().height(6.dp),
                    color = cs.primary,
                    trackColor = cs.surfaceVariant
                )
                Text(
                    text = "Chunk ${record.completedChunks} / ${record.totalChunks} (${(progress * 100).toInt()}%)",
                    style = MaterialTheme.typography.labelSmall,
                    color = cs.secondary
                )
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                when (record.status) {
                    FileTransferStatus.COMPLETED ->
                        StatusPill("SHA-256 VERIFIED", cs.primary, cs.primaryContainer, Icons.Default.CheckCircle)
                    FileTransferStatus.TRANSFERRING, FileTransferStatus.OFFERING, FileTransferStatus.PREPARING, FileTransferStatus.VERIFYING_HASH ->
                        StatusPill("IN PROGRESS", cs.secondary, cs.secondaryContainer)
                    FileTransferStatus.CANCELLED ->
                        StatusPill("CANCELLED", cs.tertiary, cs.tertiaryContainer)
                    FileTransferStatus.REJECTED_UNSAFE ->
                        StatusPill("BLOCKED UNSAFE", cs.error, cs.errorContainer, Icons.Default.ErrorOutline)
                    FileTransferStatus.FAILED_UNREACHABLE ->
                        StatusPill("PEER UNREACHABLE", cs.error, cs.errorContainer, Icons.Default.ErrorOutline)
                }
            }

            if (record.sha256Hex.isNotBlank()) {
                Text(
                    text = "SHA-256: ${record.sha256Hex.take(24)}…",
                    style = MaterialTheme.typography.labelSmall,
                    color = cs.onSurfaceVariant
                )
            }
            if (!record.errorDetail.isNullOrBlank()) {
                Text(
                    text = record.errorDetail,
                    style = MaterialTheme.typography.bodySmall,
                    color = cs.error
                )
            }
        }
    }
}
