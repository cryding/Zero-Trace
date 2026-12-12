package com.zerotrace.presentation.chat

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.GppGood
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.Lan
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.RemoveCircleOutline
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.zerotrace.domain.model.BootstrapNode
import com.zerotrace.domain.model.DiscoveredPeer
import com.zerotrace.domain.model.DiscoverySource
import com.zerotrace.domain.model.Peer
import com.zerotrace.domain.model.PeerVerificationState
import com.zerotrace.domain.model.PrivacySettings
import com.zerotrace.presentation.components.ConnectionBadge
import com.zerotrace.presentation.components.CryptoSectionCard
import com.zerotrace.presentation.components.EmptyStatePanel
import com.zerotrace.presentation.components.MonospaceCodeBox
import com.zerotrace.presentation.components.StatusPill
import com.zerotrace.presentation.components.VerificationBadge
import com.zerotrace.presentation.components.ZeroTraceTopBar

// Screen 6: Peer Discovery Screen
@Composable
fun PeerDiscoveryScreen(
    discoveredPeers: List<DiscoveredPeer>,
    bootstrapNodes: List<BootstrapNode>,
    mdnsStatus: String,
    dhtStatus: String,
    privacySettings: PrivacySettings,
    onToggleMdns: (Boolean) -> Unit,
    onToggleDht: (Boolean) -> Unit,
    onAddBootstrapNode: (label: String, host: String, port: String) -> Unit,
    onRemoveBootstrapNode: (String) -> Unit,
    onQueryBootstrap: () -> Unit,
    onConnectDiscoveredPeer: (DiscoveredPeer) -> Unit,
    onConnectByEndpoint: (host: String, port: String) -> Unit,
    onOpenQrInvite: () -> Unit
) {
    val cs = MaterialTheme.colorScheme
    var showAddNodeDialog by remember { mutableStateOf(false) }
    var showDirectIpDialog by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            ZeroTraceTopBar(
                title = "Decentralized Discovery",
                subtitle = "mDNS LAN • Kademlia DHT • Peer Exchange",
                actions = {
                    IconButton(
                        onClick = { showDirectIpDialog = true },
                        modifier = Modifier.testTag("discovery_direct_ip_button")
                    ) {
                        Icon(Icons.Default.Link, contentDescription = "Connect directly by peer IP and port")
                    }
                    IconButton(
                        onClick = onQueryBootstrap,
                        modifier = Modifier.testTag("discovery_query_dht_button")
                    ) {
                        Icon(Icons.Default.Refresh, contentDescription = "Query configured DHT bootstrap nodes")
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
            LazyColumn(
                modifier = Modifier
                    .widthIn(max = 720.dp)
                    .fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // Discovery Radios Card
                item {
                    CryptoSectionCard {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Local Wi-Fi Discovery (mDNS)", style = MaterialTheme.typography.titleMedium)
                                    Text(mdnsStatus, style = MaterialTheme.typography.labelSmall, color = cs.primary)
                                }
                                Switch(
                                    checked = privacySettings.mdnsDiscoveryEnabled,
                                    onCheckedChange = onToggleMdns,
                                    modifier = Modifier.testTag("discovery_mdns_switch")
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Kademlia UDP DHT & Peer Exchange", style = MaterialTheme.typography.titleMedium)
                                    Text(dhtStatus, style = MaterialTheme.typography.labelSmall, color = cs.secondary)
                                }
                                Switch(
                                    checked = privacySettings.dhtDiscoveryEnabled,
                                    onCheckedChange = onToggleDht,
                                    modifier = Modifier.testTag("discovery_dht_switch")
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                FilledTonalButton(
                                    onClick = { showDirectIpDialog = true },
                                    modifier = Modifier.weight(1f).testTag("connect_by_ip_port_button")
                                ) {
                                    Icon(Icons.Default.Link, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Connect IP:Port")
                                }
                                OutlinedButton(
                                    onClick = onOpenQrInvite,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Default.QrCode2, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("QR Invite")
                                }
                            }
                            Text(
                                text = "Bootstrap nodes only exchange peer routing endpoints (IP:port). They never see messages, accounts, or chat history. No TURN or central relay is used.",
                                style = MaterialTheme.typography.bodySmall,
                                color = cs.onSurfaceVariant
                            )
                        }
                    }
                }

                // Discovered Peers List
                item {
                    Text(
                        text = "DISCOVERED PEERS (${discoveredPeers.size})",
                        style = MaterialTheme.typography.labelMedium,
                        color = cs.onSurfaceVariant
                    )
                }

                if (discoveredPeers.isEmpty()) {
                    item {
                        EmptyStatePanel(
                            icon = Icons.Default.Lan,
                            title = "No Peers Discovered Yet",
                            description = "Peers running Zero Trace on the same Wi-Fi appear automatically via mDNS. Across different NAT/cellular networks, share a signed QR invitation, connect directly by IP:port, or add a community DHT node.",
                            action = {
                                OutlinedButton(onClick = onOpenQrInvite) {
                                    Icon(Icons.Default.QrCode2, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Use QR / Manual Invitation")
                                }
                            }
                        )
                    }
                } else {
                    items(discoveredPeers, key = { it.peerId }) { dPeer ->
                        CryptoSectionCard {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(dPeer.alias, style = MaterialTheme.typography.titleMedium)
                                    Text(
                                        text = "${dPeer.host}:${dPeer.port} • ${dPeer.peerId.take(16)}…",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = cs.secondary
                                    )
                                    StatusPill(
                                        text = if (dPeer.source == DiscoverySource.MDNS_LOCAL_LAN) "mDNS LAN" else "DHT PEX",
                                        color = cs.primary,
                                        containerColor = cs.primaryContainer
                                    )
                                }
                                FilledTonalButton(onClick = { onConnectDiscoveredPeer(dPeer) }) {
                                    Text("Connect")
                                }
                            }
                        }
                    }
                }

                // Configurable Community Bootstrap Peers
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "COMMUNITY BOOTSTRAP NODES (${bootstrapNodes.size})",
                            style = MaterialTheme.typography.labelMedium,
                            color = cs.onSurfaceVariant
                        )
                        FilledTonalButton(
                            onClick = { showAddNodeDialog = true },
                            modifier = Modifier.testTag("add_bootstrap_node_button")
                        ) {
                            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Add Node")
                        }
                    }
                }

                if (bootstrapNodes.isEmpty()) {
                    item {
                        CryptoSectionCard {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Default.Hub, contentDescription = null, tint = cs.secondary)
                                Text(
                                    text = "No bootstrap nodes configured. Zero Trace intentionally ships with zero hardcoded central servers. Add your own or community-operated UDP DHT nodes here.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = cs.onSurfaceVariant
                                )
                            }
                        }
                    }
                } else {
                    items(bootstrapNodes, key = { it.id }) { node ->
                        CryptoSectionCard {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Icon(Icons.Default.Dns, contentDescription = null, tint = cs.secondary, modifier = Modifier.size(16.dp))
                                        Text(node.label, style = MaterialTheme.typography.titleSmall)
                                    }
                                    Text("${node.host}:${node.port}", style = MaterialTheme.typography.labelMedium, color = cs.onSurface)
                                    Text(node.lastQueryStatus, style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant)
                                }
                                IconButton(onClick = { onRemoveBootstrapNode(node.id) }) {
                                    Icon(Icons.Default.RemoveCircleOutline, contentDescription = "Remove bootstrap node", tint = cs.error)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAddNodeDialog) {
        AddBootstrapNodeDialog(
            onDismiss = { showAddNodeDialog = false },
            onConfirm = { label, host, port ->
                showAddNodeDialog = false
                onAddBootstrapNode(label, host, port)
            }
        )
    }

    if (showDirectIpDialog) {
        ConnectByEndpointDialog(
            onDismiss = { showDirectIpDialog = false },
            onConfirm = { host, port ->
                showDirectIpDialog = false
                onConnectByEndpoint(host, port)
            }
        )
    }
}

@Composable
private fun ConnectByEndpointDialog(
    onDismiss: () -> Unit,
    onConfirm: (host: String, port: String) -> Unit
) {
    var host by remember { mutableStateOf("") }
    var port by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Connect Directly by IP & Port") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Zero Trace will contact the peer directly over TCP, request their ECDSA-signed invitation, verify its signature, and open an encrypted session.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = host,
                    onValueChange = { host = it },
                    label = { Text("Peer IP or hostname (e.g. 192.168.1.42)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("direct_ip_host_input")
                )
                OutlinedTextField(
                    value = port,
                    onValueChange = { port = it.filter { ch -> ch.isDigit() } },
                    label = { Text("Peer TCP Port") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("direct_ip_port_input")
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(host, port) },
                enabled = host.isNotBlank() && port.isNotBlank(),
                modifier = Modifier.testTag("confirm_direct_ip_connect_button")
            ) {
                Text("Verify & Connect")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
private fun AddBootstrapNodeDialog(
    onDismiss: () -> Unit,
    onConfirm: (String, String, String) -> Unit
) {
    var label by remember { mutableStateOf("") }
    var host by remember { mutableStateOf("") }
    var port by remember { mutableStateOf("4001") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add Community Bootstrap Node") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = label,
                    onValueChange = { label = it },
                    label = { Text("Label (e.g. Community EU-1)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = host,
                    onValueChange = { host = it },
                    label = { Text("Hostname or IP address") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("bootstrap_host_input")
                )
                OutlinedTextField(
                    value = port,
                    onValueChange = { port = it.filter { ch -> ch.isDigit() } },
                    label = { Text("UDP Port") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("bootstrap_port_input")
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(label, host, port) },
                modifier = Modifier.testTag("confirm_add_bootstrap_button")
            ) {
                Text("Add")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

// Screen 7: Peer Verification Screen
@Composable
fun PeerVerificationScreen(
    peer: Peer?,
    onBack: () -> Unit,
    onToggleVerified: (Boolean) -> Unit,
    onTestDirectConnection: () -> Unit,
    onRotateKeys: () -> Unit,
    onToggleBlocked: (Boolean) -> Unit,
    onRemovePeer: () -> Unit
) {
    val cs = MaterialTheme.colorScheme
    var confirmRemove by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            ZeroTraceTopBar(
                title = "Peer Verification",
                subtitle = peer?.displayAlias ?: "Unknown Peer",
                onNavigateBack = onBack
            )
        },
        containerColor = cs.background
    ) { padding ->
        if (peer == null) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                Text("Peer not found.", color = cs.onSurfaceVariant)
            }
            return@Scaffold
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentAlignment = Alignment.TopCenter
        ) {
            LazyColumn(
                modifier = Modifier
                    .widthIn(max = 640.dp)
                    .fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                if (peer.verificationState == PeerVerificationState.KEY_CHANGED_WARNING) {
                    item {
                        CryptoSectionCard(
                            borderColor = cs.error,
                            containerColor = cs.errorContainer
                        ) {
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Icon(Icons.Default.Warning, contentDescription = null, tint = cs.error)
                                Column {
                                    Text("Identity Key Changed!", style = MaterialTheme.typography.titleSmall, color = cs.error)
                                    Text(
                                        "This peer's cryptographic public key changed. Re-verify the Safety Number in person or over a trusted voice channel before sending sensitive messages.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = cs.onErrorContainer
                                    )
                                }
                            }
                        }
                    }
                }

                // 60-Digit Safety Number Card
                item {
                    CryptoSectionCard(
                        borderColor = if (peer.verificationState == PeerVerificationState.VERIFIED) cs.primary else cs.outline
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("60-Digit Safety Number", style = MaterialTheme.typography.titleMedium)
                                VerificationBadge(peer.verificationState, peer.isBlocked)
                            }
                            Text(
                                text = "Compare these 12 numeric blocks out-of-band with ${peer.displayAlias}. Matching numbers confirm no man-in-the-middle key substitution occurred.",
                                style = MaterialTheme.typography.bodySmall,
                                color = cs.onSurfaceVariant
                            )

                            val groups = peer.safetyNumber.split(" ").filter { it.isNotBlank() }
                            Surface(
                                shape = MaterialTheme.shapes.small,
                                color = cs.background,
                                border = BorderStroke(1.dp, cs.outline),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    groups.chunked(3).forEach { rowBlocks ->
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceEvenly
                                        ) {
                                            rowBlocks.forEach { block ->
                                                Text(
                                                    text = block,
                                                    fontFamily = JetBrainsMonoFontFamily,
                                                    fontSize = 18.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = cs.primary,
                                                    textAlign = TextAlign.Center
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            val isVerified = peer.verificationState == PeerVerificationState.VERIFIED
                            Button(
                                onClick = { onToggleVerified(!isVerified) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("toggle_peer_verified_button"),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (isVerified) cs.surfaceVariant else cs.primary,
                                    contentColor = if (isVerified) cs.onSurface else cs.onPrimary
                                )
                            ) {
                                Icon(
                                    if (isVerified) Icons.Default.GppGood else Icons.Default.VerifiedUser,
                                    contentDescription = null
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(if (isVerified) "Revoke Verification" else "Mark Safety Number as Verified")
                            }
                        }
                    }
                }

                // Cryptographic & Connection Metadata
                item {
                    CryptoSectionCard {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("Direct P2P Session", style = MaterialTheme.typography.titleMedium)
                                ConnectionBadge(peer.connectionState)
                            }
                            MonospaceCodeBox("Peer ID", peer.peerId)
                            MonospaceCodeBox("Short Identity Fingerprint", peer.shortFingerprint)
                            Text(
                                text = "Endpoint: ${peer.lastKnownHost ?: "Unknown"}:${peer.lastKnownPort ?: 0} • Ratchet Epoch ${peer.sessionEpoch} • TX #${peer.txSequence} / RX #${peer.rxSequence}",
                                style = MaterialTheme.typography.labelSmall,
                                color = cs.onSurfaceVariant
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                FilledTonalButton(
                                    onClick = onTestDirectConnection,
                                    modifier = Modifier.weight(1f).testTag("test_direct_connect_button")
                                ) {
                                    Icon(Icons.Default.Link, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Connect Direct")
                                }
                                OutlinedButton(
                                    onClick = onRotateKeys,
                                    modifier = Modifier.weight(1f).testTag("rotate_peer_keys_button")
                                ) {
                                    Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Rotate Keys")
                                }
                            }
                        }
                    }
                }

                // Trust Controls: Block & Remove Peer
                item {
                    CryptoSectionCard(borderColor = cs.error.copy(alpha = 0.45f)) {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text("Peer Trust Controls", style = MaterialTheme.typography.titleMedium, color = cs.error)
                            OutlinedButton(
                                onClick = { onToggleBlocked(!peer.isBlocked) },
                                modifier = Modifier.fillMaxWidth().testTag("block_peer_button"),
                                border = BorderStroke(1.dp, cs.error)
                            ) {
                                Icon(Icons.Default.Block, contentDescription = null, tint = cs.error)
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    if (peer.isBlocked) "Unblock Peer" else "Block Peer (Reject Handshakes)",
                                    color = cs.error
                                )
                            }
                            Button(
                                onClick = { confirmRemove = true },
                                modifier = Modifier.fillMaxWidth().testTag("remove_peer_button"),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = cs.errorContainer,
                                    contentColor = cs.error
                                )
                            ) {
                                Icon(Icons.Default.DeleteForever, contentDescription = null)
                                Spacer(Modifier.width(8.dp))
                                Text("Remove Peer & Local History")
                            }
                        }
                    }
                }
            }
        }
    }

    if (confirmRemove && peer != null) {
        AlertDialog(
            onDismissRequest = { confirmRemove = false },
            title = { Text("Remove ${peer.displayAlias}?") },
            text = {
                Text("This permanently deletes ${peer.displayAlias}'s cryptographic keys and all local encrypted messages from this device.")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmRemove = false
                        onRemovePeer()
                    }
                ) { Text("Remove", color = cs.error) }
            },
            dismissButton = {
                TextButton(onClick = { confirmRemove = false }) { Text("Cancel") }
            }
        )
    }
}
