package com.zerotrace.presentation.home

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.GroupAdd
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.WifiTethering
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FloatingActionButton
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.zerotrace.domain.model.GroupChat
import com.zerotrace.domain.model.LocalIdentity
import com.zerotrace.domain.model.Peer
import com.zerotrace.domain.model.PeerVerificationState
import com.zerotrace.presentation.components.ConnectionBadge
import com.zerotrace.presentation.components.CryptoSectionCard
import com.zerotrace.presentation.components.EmptyStatePanel
import com.zerotrace.presentation.components.PeerAvatar
import com.zerotrace.presentation.components.StatusPill
import com.zerotrace.presentation.components.VerificationBadge
import com.zerotrace.presentation.components.ZeroTraceTopBar
import com.zerotrace.presentation.components.formatTimestamp

// Screen 3: Home Screen
@Composable
fun HomeScreen(
    identity: LocalIdentity?,
    peers: List<Peer>,
    groups: List<GroupChat>,
    localLanAddress: String?,
    listeningPort: Int?,
    activePeerCount: Int,
    onOpenDirectChat: (String) -> Unit,
    onOpenGroupChat: (String) -> Unit,
    onOpenPeerVerification: (String) -> Unit,
    onOpenCreateInvitation: () -> Unit,
    onOpenScanQr: () -> Unit,
    onOpenDiscovery: () -> Unit,
    onCreateGroup: (name: String, memberPeerIds: List<String>) -> Unit
) {
    val cs = MaterialTheme.colorScheme
    var showCreateGroupDialog by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            ZeroTraceTopBar(
                title = "Zero Trace",
                subtitle = identity?.let { "${it.displayAlias} • ${it.peerId.take(14)}…" },
                actions = {
                    IconButton(
                        onClick = onOpenScanQr,
                        modifier = Modifier.testTag("home_scan_qr_button")
                    ) {
                        Icon(Icons.Default.QrCodeScanner, contentDescription = "Scan peer QR code")
                    }
                    IconButton(
                        onClick = onOpenCreateInvitation,
                        modifier = Modifier.testTag("home_share_invite_button")
                    ) {
                        Icon(Icons.Default.QrCode2, contentDescription = "Create peer invitation QR")
                    }
                }
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = { showCreateGroupDialog = true },
                containerColor = cs.primary,
                contentColor = cs.onPrimary,
                modifier = Modifier.testTag("home_new_group_fab")
            ) {
                Icon(Icons.Default.GroupAdd, contentDescription = "Create encrypted group")
            }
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
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 92.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Live P2P Node Telemetry Strip
                item {
                    CryptoSectionCard(
                        borderColor = cs.primary.copy(alpha = 0.35f),
                        containerColor = cs.surface
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        Icons.Default.WifiTethering,
                                        contentDescription = null,
                                        tint = cs.primary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Text(
                                        text = "Local P2P Node",
                                        style = MaterialTheme.typography.titleMedium
                                    )
                                }
                                StatusPill(
                                    text = if (listeningPort != null) "$activePeerCount DIRECT" else "STARTING",
                                    color = cs.primary,
                                    containerColor = cs.primaryContainer
                                )
                            }
                            Text(
                                text = if (listeningPort != null) {
                                    "Listening directly on ${localLanAddress ?: "LAN"}:$listeningPort • Zero central relays"
                                } else {
                                    "Initializing local encrypted TCP listener..."
                                },
                                style = MaterialTheme.typography.labelMedium,
                                color = cs.onSurfaceVariant
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                FilledTonalButton(
                                    onClick = onOpenCreateInvitation,
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                                    modifier = Modifier.weight(1f).testTag("home_card_invite_btn")
                                ) {
                                    Icon(Icons.Default.QrCode2, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Invite", maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                OutlinedButton(
                                    onClick = onOpenScanQr,
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                                    modifier = Modifier.weight(1f).testTag("home_card_scan_btn")
                                ) {
                                    Icon(Icons.Default.QrCodeScanner, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Scan", maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                OutlinedButton(
                                    onClick = onOpenDiscovery,
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                                    modifier = Modifier.weight(1f).testTag("home_card_discover_btn")
                                ) {
                                    Icon(Icons.Default.WifiTethering, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Mesh", maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                }

                // Direct Peer Chats Section
                item {
                    Text(
                        text = "DIRECT ENCRYPTED PEERS (${peers.size})",
                        style = MaterialTheme.typography.labelMedium,
                        color = cs.onSurfaceVariant,
                        modifier = Modifier.padding(top = 6.dp, start = 4.dp)
                    )
                }

                if (peers.isEmpty()) {
                    item {
                        EmptyStatePanel(
                            icon = Icons.Default.Security,
                            title = "No Peers Added Yet",
                            description = "Exchange a signed QR invitation or paste a peer link to establish an authenticated end-to-end encrypted session.",
                            action = {
                                FilledTonalButton(
                                    onClick = onOpenCreateInvitation,
                                    modifier = Modifier.testTag("empty_share_invite_button")
                                ) {
                                    Icon(Icons.Default.Add, contentDescription = null)
                                    Spacer(Modifier.width(6.dp))
                                    Text("Create / Import Invitation")
                                }
                            }
                        )
                    }
                } else {
                    items(peers, key = { it.peerId }) { peer ->
                        PeerConversationCard(
                            peer = peer,
                            onClick = { onOpenDirectChat(peer.peerId) },
                            onVerifyClick = { onOpenPeerVerification(peer.peerId) }
                        )
                    }
                }

                // Encrypted Groups Section
                if (groups.isNotEmpty()) {
                    item {
                        Text(
                            text = "ENCRYPTED GROUPS (${groups.size})",
                            style = MaterialTheme.typography.labelMedium,
                            color = cs.onSurfaceVariant,
                            modifier = Modifier.padding(top = 10.dp, start = 4.dp)
                        )
                    }
                    items(groups, key = { it.groupId }) { group ->
                        GroupConversationCard(
                            group = group,
                            onClick = { onOpenGroupChat(group.groupId) }
                        )
                    }
                }
            }
        }
    }

    if (showCreateGroupDialog) {
        CreateGroupDialog(
            peers = peers.filterNot { it.isBlocked },
            onDismiss = { showCreateGroupDialog = false },
            onConfirm = { name, selectedIds ->
                showCreateGroupDialog = false
                onCreateGroup(name, selectedIds)
            }
        )
    }
}

@Composable
private fun PeerConversationCard(
    peer: Peer,
    onClick: () -> Unit,
    onVerifyClick: () -> Unit
) {
    val cs = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .testTag("peer_card_${peer.peerId}"),
        shape = MaterialTheme.shapes.medium,
        color = cs.surface,
        border = BorderStroke(1.dp, cs.outline)
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            PeerAvatar(
                alias = peer.displayAlias,
                verified = peer.verificationState == PeerVerificationState.VERIFIED
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = peer.displayAlias,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = formatTimestamp(peer.lastSeenAtMillis),
                        style = MaterialTheme.typography.labelSmall,
                        color = cs.onSurfaceVariant
                    )
                }
                Text(
                    text = peer.lastKnownHost?.let { "$it:${peer.lastKnownPort ?: "-"}" } ?: "Endpoint pending discovery",
                    style = MaterialTheme.typography.labelSmall,
                    color = cs.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    VerificationBadge(peer.verificationState, peer.isBlocked)
                    ConnectionBadge(peer.connectionState)
                }
            }
            IconButton(
                onClick = onVerifyClick,
                modifier = Modifier.testTag("verify_peer_btn_${peer.peerId}")
            ) {
                Icon(
                    imageVector = Icons.Default.Security,
                    contentDescription = "Verify safety number for ${peer.displayAlias}",
                    tint = cs.secondary
                )
            }
        }
    }
}

@Composable
private fun GroupConversationCard(
    group: GroupChat,
    onClick: () -> Unit
) {
    val cs = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .testTag("group_card_${group.groupId}"),
        shape = MaterialTheme.shapes.medium,
        color = cs.surface,
        border = BorderStroke(1.dp, cs.secondary.copy(alpha = 0.4f))
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Surface(
                shape = MaterialTheme.shapes.small,
                color = cs.secondaryContainer,
                modifier = Modifier.size(44.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(Icons.Default.Group, contentDescription = null, tint = cs.secondary)
                }
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(group.name, style = MaterialTheme.typography.titleMedium)
                Text(
                    text = "${group.memberPeerIds.size} member(s) • Key Epoch ${group.keyEpoch} • ${group.keyFingerprint}",
                    style = MaterialTheme.typography.labelSmall,
                    color = cs.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun CreateGroupDialog(
    peers: List<Peer>,
    onDismiss: () -> Unit,
    onConfirm: (String, List<String>) -> Unit
) {
    var groupName by remember { mutableStateOf("") }
    val selected = remember { mutableStateListOf<String>() }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Create Encrypted Group") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = groupName,
                    onValueChange = { if (it.length <= 48) groupName = it },
                    label = { Text("Group name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("create_group_name_input")
                )
                Text(
                    text = "Uses an epoch-based AES-256-GCM group key distributed over pairwise 1:1 E2EE sessions. Removing any member rotates the key immediately.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (peers.isEmpty()) {
                    Text(
                        text = "No peers added yet. You can still initialize the group locally and add verified peers later.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.tertiary
                    )
                } else {
                    peers.forEach { peer ->
                        val checked = peer.peerId in selected
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    if (checked) selected.remove(peer.peerId) else selected.add(peer.peerId)
                                }
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                checked = checked,
                                onCheckedChange = {
                                    if (it) selected.add(peer.peerId) else selected.remove(peer.peerId)
                                }
                            )
                            Spacer(Modifier.width(8.dp))
                            Column {
                                Text(peer.displayAlias, style = MaterialTheme.typography.bodyMedium)
                                Text(peer.shortFingerprint, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(groupName.ifBlank { "Encrypted Group" }, selected.toList()) },
                modifier = Modifier.testTag("confirm_create_group_button")
            ) {
                Text("Create")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
