package com.zerotrace.presentation.settings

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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PrivacyTip
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.zerotrace.domain.model.LocalIdentity
import com.zerotrace.domain.model.Peer
import com.zerotrace.domain.model.PrivacySettings
import com.zerotrace.domain.model.StorageStats
import com.zerotrace.presentation.components.CryptoSectionCard
import com.zerotrace.presentation.components.MonospaceCodeBox
import com.zerotrace.presentation.components.StatusPill
import com.zerotrace.presentation.components.ZeroTraceTopBar
import com.zerotrace.presentation.components.formatFileSize
import com.zerotrace.presentation.components.formatTtlLabel

// Settings Hub connecting Screens 13, 14, 15, 16
@Composable
fun SettingsHubScreen(
    identity: LocalIdentity?,
    onUpdateAlias: (String) -> Unit,
    onOpenPrivacy: () -> Unit,
    onOpenSecurity: () -> Unit,
    onOpenStorage: () -> Unit,
    onOpenAbout: () -> Unit
) {
    val cs = MaterialTheme.colorScheme
    var showEditAliasDialog by remember { mutableStateOf(false) }

    Scaffold(
        topBar = { ZeroTraceTopBar(title = "Settings", subtitle = "Local controls • Zero telemetry") },
        containerColor = cs.background
    ) { padding ->
        Box(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentAlignment = Alignment.TopCenter
        ) {
            LazyColumn(
                modifier = Modifier.widthIn(max = 720.dp).fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (identity != null) {
                    item {
                        CryptoSectionCard(borderColor = cs.primary.copy(alpha = 0.4f)) {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Text(
                                            text = identity.displayAlias,
                                            style = MaterialTheme.typography.titleLarge,
                                            modifier = Modifier.weight(1f, fill = false)
                                        )
                                        IconButton(
                                            onClick = { showEditAliasDialog = true },
                                            modifier = Modifier.testTag("settings_edit_alias_button")
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.Edit,
                                                contentDescription = "Edit local display alias",
                                                tint = cs.secondary,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                    }
                                    StatusPill(
                                        text = if (identity.hardwareBackedKeystore) "HARDWARE KEYSTORE" else "KEYSTORE AES-256",
                                        color = cs.primary,
                                        containerColor = cs.primaryContainer
                                    )
                                }
                                Text(identity.peerId, style = MaterialTheme.typography.labelMedium, color = cs.secondary)
                            }
                        }
                    }
                }
                item {
                    SettingsNavRow(
                        icon = Icons.Default.PrivacyTip,
                        title = "Privacy Settings",
                        subtitle = "No-history default, disappearing messages, screenshot guard, blocklist",
                        testTag = "nav_privacy_settings",
                        onClick = onOpenPrivacy
                    )
                }
                item {
                    SettingsNavRow(
                        icon = Icons.Default.Security,
                        title = "Security & Cryptography",
                        subtitle = "Device identity keys, Keystore status, manual session key rotation",
                        testTag = "nav_security_settings",
                        onClick = onOpenSecurity
                    )
                }
                item {
                    SettingsNavRow(
                        icon = Icons.Default.Storage,
                        title = "Local Storage Management",
                        subtitle = "Encrypted Room footprint, purge expired messages, emergency full wipe",
                        testTag = "nav_storage_settings",
                        onClick = onOpenStorage
                    )
                }
                item {
                    SettingsNavRow(
                        icon = Icons.Default.Info,
                        title = "About & Limitations",
                        subtitle = "Decentralized P2P architecture, NAT boundaries, metadata & threat model",
                        testTag = "nav_about_limitations",
                        onClick = onOpenAbout
                    )
                }
            }
        }
    }

    if (showEditAliasDialog && identity != null) {
        var aliasDraft by remember(identity.displayAlias) { mutableStateOf(identity.displayAlias) }
        AlertDialog(
            onDismissRequest = { showEditAliasDialog = false },
            title = { Text("Update Local Display Alias") },
            text = {
                OutlinedTextField(
                    value = aliasDraft,
                    onValueChange = { if (it.length <= 36) aliasDraft = it },
                    label = { Text("Device alias") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("edit_alias_input")
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (aliasDraft.isNotBlank()) {
                            onUpdateAlias(aliasDraft.trim())
                            showEditAliasDialog = false
                        }
                    },
                    enabled = aliasDraft.isNotBlank(),
                    modifier = Modifier.testTag("confirm_edit_alias_button")
                ) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { showEditAliasDialog = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun SettingsNavRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    testTag: String,
    onClick: () -> Unit
) {
    val cs = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .testTag(testTag),
        shape = MaterialTheme.shapes.medium,
        color = cs.surface,
        border = BorderStroke(1.dp, cs.outline)
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Icon(icon, contentDescription = null, tint = cs.primary, modifier = Modifier.size(24.dp))
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
            }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = cs.onSurfaceVariant)
        }
    }
}

// Screen 13: Privacy Settings Screen
@Composable
fun PrivacySettingsScreen(
    settings: PrivacySettings,
    blockedPeers: List<Peer>,
    onBack: () -> Unit,
    onUpdateSettings: ((PrivacySettings) -> PrivacySettings) -> Unit,
    onUnblockPeer: (String) -> Unit
) {
    val cs = MaterialTheme.colorScheme
    Scaffold(
        topBar = { ZeroTraceTopBar(title = "Privacy Settings", onNavigateBack = onBack) },
        containerColor = cs.background
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.TopCenter) {
            LazyColumn(
                modifier = Modifier.widthIn(max = 720.dp).fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                item {
                    CryptoSectionCard {
                        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                            ToggleRow(
                                title = "No-History Mode by Default",
                                subtitle = "Keep new messages in volatile RAM only; never write them to local SQLite.",
                                checked = settings.noHistoryDefault,
                                testTag = "privacy_no_history_switch",
                                onCheckedChange = { v -> onUpdateSettings { it.copy(noHistoryDefault = v) } }
                            )
                            ToggleRow(
                                title = "Screenshot & Recents Protection",
                                subtitle = "Sets Android FLAG_SECURE to block OS screenshots and recents previews (may appear blank on screen-mirroring or emulator streams).",
                                checked = settings.screenshotProtectionEnabled,
                                testTag = "privacy_screenshot_switch",
                                onCheckedChange = { v -> onUpdateSettings { it.copy(screenshotProtectionEnabled = v) } }
                            )
                            ToggleRow(
                                title = "Local LAN Discovery (mDNS)",
                                subtitle = "Broadcasts local Peer ID over _zerotrace._tcp. on your Wi-Fi network.",
                                checked = settings.mdnsDiscoveryEnabled,
                                testTag = "privacy_mdns_switch",
                                onCheckedChange = { v -> onUpdateSettings { it.copy(mdnsDiscoveryEnabled = v) } }
                            )
                        }
                    }
                }

                item {
                    CryptoSectionCard {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text("Default Disappearing Message Timer", style = MaterialTheme.typography.titleMedium)
                            LazyRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                items(listOf(0L, 30L, 300L, 3600L, 86400L)) { sec ->
                                    FilterChip(
                                        selected = settings.defaultTtlSeconds == sec,
                                        onClick = { onUpdateSettings { it.copy(defaultTtlSeconds = sec) } },
                                        label = { Text(formatTtlLabel(sec)) }
                                    )
                                }
                            }
                        }
                    }
                }

                item {
                    CryptoSectionCard(
                        borderColor = cs.tertiary.copy(alpha = 0.45f),
                        containerColor = cs.tertiaryContainer.copy(alpha = 0.35f)
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("Metadata Transparency", style = MaterialTheme.typography.titleSmall, color = cs.tertiary)
                            Text(
                                text = "Zero Trace uses no analytics, ad SDKs, or accounts. However, direct P2P connections expose your IP address and timing to connected peers, ISPs, Wi-Fi operators, and any bootstrap nodes you configure. Zero Trace does not guarantee complete anonymity.",
                                style = MaterialTheme.typography.bodySmall,
                                color = cs.onSurfaceVariant
                            )
                        }
                    }
                }

                item {
                    Text(
                        text = "BLOCKED PEERS (${blockedPeers.size})",
                        style = MaterialTheme.typography.labelMedium,
                        color = cs.onSurfaceVariant
                    )
                }

                if (blockedPeers.isEmpty()) {
                    item {
                        Text(
                            text = "No blocked peers.",
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onSurfaceVariant
                        )
                    }
                } else {
                    items(blockedPeers, key = { it.peerId }) { peer ->
                        CryptoSectionCard {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column {
                                    Text(peer.displayAlias, style = MaterialTheme.typography.titleSmall)
                                    Text(peer.peerId.take(18) + "…", style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant)
                                }
                                OutlinedButton(onClick = { onUnblockPeer(peer.peerId) }) {
                                    Text("Unblock")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

// Screen 14: Security Settings Screen
@Composable
fun SecuritySettingsScreen(
    identity: LocalIdentity?,
    peers: List<Peer>,
    settings: PrivacySettings,
    onBack: () -> Unit,
    onUpdateSettings: ((PrivacySettings) -> PrivacySettings) -> Unit,
    onRotateSessionKeys: (String) -> Unit
) {
    val cs = MaterialTheme.colorScheme
    Scaffold(
        topBar = { ZeroTraceTopBar(title = "Security Settings", onNavigateBack = onBack) },
        containerColor = cs.background
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.TopCenter) {
            LazyColumn(
                modifier = Modifier.widthIn(max = 720.dp).fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                if (identity != null) {
                    item {
                        CryptoSectionCard {
                            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Icon(Icons.Default.Key, contentDescription = null, tint = cs.primary)
                                    Text("Local Cryptographic Identity", style = MaterialTheme.typography.titleMedium)
                                }
                                MonospaceCodeBox("Peer ID (SHA-256 of Public Key)", identity.peerId)
                                MonospaceCodeBox("ECDSA P-256 Fingerprint", identity.fingerprintHex)
                                Text(
                                    text = "Private keys are wrapped with Android Keystore AES-256-GCM (Hardware-backed TEE/StrongBox: ${if (identity.hardwareBackedKeystore) "Yes" else "Software fallback on this environment"}) and are never transmitted.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = cs.onSurfaceVariant
                                )
                            }
                        }
                    }
                }

                item {
                    CryptoSectionCard {
                        ToggleRow(
                            title = "Strict Verified-Peers-Only Messaging",
                            subtitle = "Block sending messages to any peer whose 60-digit Safety Number has not been manually verified.",
                            checked = settings.strictVerifiedPeersOnly,
                            testTag = "security_strict_verified_switch",
                            onCheckedChange = { v -> onUpdateSettings { it.copy(strictVerifiedPeersOnly = v) } }
                        )
                    }
                }

                item {
                    CryptoSectionCard {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Icon(Icons.Default.Lock, contentDescription = null, tint = cs.secondary)
                                Text("Cryptographic Primitives (Standard JCA)", style = MaterialTheme.typography.titleMedium)
                            }
                            Text(
                                text = "• Signatures: ECDSA secp256r1 (SHA256withECDSA)\n" +
                                    "• Key Agreement: Ephemeral ECDH secp256r1\n" +
                                    "• KDF & Ratchet: RFC 5869 HKDF-SHA256 + HMAC-SHA256 chain\n" +
                                    "• AEAD Cipher: AES-256-GCM (96-bit IV, 128-bit tag, bound AAD)\n" +
                                    "• Replay Guard: 64-packet sliding bitmap + monotonic sequence",
                                style = MaterialTheme.typography.bodySmall,
                                color = cs.onSurfaceVariant
                            )
                        }
                    }
                }

                item {
                    Text(
                        text = "ACTIVE PEER SESSIONS & KEY ROTATION (${peers.size})",
                        style = MaterialTheme.typography.labelMedium,
                        color = cs.onSurfaceVariant
                    )
                }

                items(peers, key = { it.peerId }) { peer ->
                    CryptoSectionCard {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(peer.displayAlias, style = MaterialTheme.typography.titleSmall)
                                Text(
                                    text = "Epoch ${peer.sessionEpoch} • TX #${peer.txSequence} • RX #${peer.rxSequence}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = cs.onSurfaceVariant
                                )
                            }
                            FilledTonalButton(onClick = { onRotateSessionKeys(peer.peerId) }) {
                                Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Rotate")
                            }
                        }
                    }
                }
            }
        }
    }
}

// Screen 15: Local Storage Management Screen
@Composable
fun StorageManagementScreen(
    stats: StorageStats,
    onBack: () -> Unit,
    onRefreshStats: () -> Unit,
    onPurgeExpired: () -> Unit,
    onDeleteAllMessages: () -> Unit,
    onWipeEverything: () -> Unit
) {
    val cs = MaterialTheme.colorScheme
    var confirmDeleteMessages by remember { mutableStateOf(false) }
    var confirmFullWipe by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) { onRefreshStats() }

    Scaffold(
        topBar = { ZeroTraceTopBar(title = "Local Storage", subtitle = "Encrypted on-device only • No cloud backup", onNavigateBack = onBack) },
        containerColor = cs.background
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.TopCenter) {
            LazyColumn(
                modifier = Modifier.widthIn(max = 720.dp).fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                item {
                    CryptoSectionCard {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text("Encrypted Local Footprint", style = MaterialTheme.typography.titleMedium)
                            Text(
                                text = "Estimated encrypted disk usage: ${formatFileSize(stats.estimatedSizeBytes)}",
                                style = MaterialTheme.typography.headlineSmall,
                                color = cs.primary
                            )
                            Text(
                                text = "Peers: ${stats.peerCount}  •  Messages: ${stats.messageCount}  •  Groups: ${stats.groupCount}  •  Files: ${stats.fileTransferCount}",
                                style = MaterialTheme.typography.labelMedium,
                                color = cs.onSurfaceVariant
                            )
                            if (stats.expiredMessageCount > 0) {
                                Text(
                                    text = "${stats.expiredMessageCount} expired temporary message(s) pending immediate purge.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = cs.tertiary
                                )
                            }
                            FilledTonalButton(
                                onClick = onPurgeExpired,
                                modifier = Modifier.fillMaxWidth().testTag("purge_expired_button")
                            ) {
                                Icon(Icons.Default.CleaningServices, contentDescription = null)
                                Spacer(Modifier.width(8.dp))
                                Text("Purge Expired Messages Now")
                            }
                        }
                    }
                }

                item {
                    CryptoSectionCard(
                        borderColor = cs.error.copy(alpha = 0.55f),
                        containerColor = cs.errorContainer.copy(alpha = 0.35f)
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.Warning, contentDescription = null, tint = cs.error)
                                Text("Permanent Local Deletion Warning", style = MaterialTheme.typography.titleMedium, color = cs.error)
                            }
                            Text(
                                text = "Zero Trace stores zero data in the cloud and disables Android Auto Backup. Deleting local data or uninstalling the app permanently removes your message history and cryptographic keys with no recovery option.",
                                style = MaterialTheme.typography.bodySmall,
                                color = cs.onSurface
                            )
                            OutlinedButton(
                                onClick = { confirmDeleteMessages = true },
                                modifier = Modifier.fillMaxWidth().testTag("delete_all_messages_button"),
                                border = BorderStroke(1.dp, cs.error)
                            ) {
                                Text("Delete All Local Messages (Keep Identity & Peers)", color = cs.error)
                            }
                            Button(
                                onClick = { confirmFullWipe = true },
                                modifier = Modifier.fillMaxWidth().height(50.dp).testTag("emergency_wipe_all_button"),
                                colors = ButtonDefaults.buttonColors(containerColor = cs.error, contentColor = cs.onError)
                            ) {
                                Icon(Icons.Default.DeleteForever, contentDescription = null)
                                Spacer(Modifier.width(8.dp))
                                Text("Emergency Local Data Reset (Destroy Everything)")
                            }
                        }
                    }
                }
            }
        }
    }

    if (confirmDeleteMessages) {
        AlertDialog(
            onDismissRequest = { confirmDeleteMessages = false },
            title = { Text("Delete All Local Messages?") },
            text = { Text("All encrypted 1:1 and group messages stored on this device will be permanently removed. Your identity and verified peers remain.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDeleteMessages = false
                    onDeleteAllMessages()
                }) { Text("Delete Messages", color = cs.error) }
            },
            dismissButton = { TextButton(onClick = { confirmDeleteMessages = false }) { Text("Cancel") } }
        )
    }

    if (confirmFullWipe) {
        AlertDialog(
            onDismissRequest = { confirmFullWipe = false },
            title = { Text("Destroy Identity & All Data?") },
            text = { Text("This permanently destroys your Android Keystore master key, cryptographic identity, peers, groups, messages, and received files. This action cannot be undone.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmFullWipe = false
                        onWipeEverything()
                    },
                    modifier = Modifier.testTag("confirm_emergency_wipe_button")
                ) { Text("Destroy Everything", color = cs.error) }
            },
            dismissButton = { TextButton(onClick = { confirmFullWipe = false }) { Text("Cancel") } }
        )
    }
}

// Screen 16: About and Limitations Screen
@Composable
fun AboutLimitationsScreen(onBack: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Scaffold(
        topBar = { ZeroTraceTopBar(title = "About & Limitations", subtitle = "Zero Trace v1.0 • Transparent Architecture", onNavigateBack = onBack) },
        containerColor = cs.background
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.TopCenter) {
            LazyColumn(
                modifier = Modifier.widthIn(max = 720.dp).fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                item {
                    InfoDocCard(
                        title = "Decentralized Direct P2P Architecture",
                        body = "Zero Trace has no central messaging server, no user directory, no cloud chat database, and no central file host. Devices discover each other via local Wi-Fi mDNS, optional user-configured UDP DHT bootstrap nodes, or ECDSA-signed QR invitations, then establish direct encrypted TCP sessions."
                    )
                }
                item {
                    InfoDocCard(
                        title = "Strict Local-Only Offline Policy",
                        body = "When a recipient is offline, Zero Trace never uploads your message to a third-party queue or cloud relay. Pending messages remain encrypted in your local Room database and automatically retry direct delivery once your peer is reachable again. The recipient cannot receive messages while offline."
                    )
                }
                item {
                    InfoDocCard(
                        title = "Worldwide Connectivity & NAT Limitations",
                        body = "Because Zero Trace refuses to introduce hidden TURN relays or SFU servers, direct connections across restrictive corporate firewalls or symmetric carrier-grade NAT (CGNAT) can fail. On the same Wi-Fi/LAN, connections work automatically via mDNS. Across WANs, direct reachability requires compatible NAT/IPv6 or port forwarding."
                    )
                }
                item {
                    InfoDocCard(
                        title = "Privacy & Anonymity Boundaries",
                        body = "Zero Trace does NOT claim to be unhackable or to guarantee complete anonymity. End-to-end encryption protects message plaintext, files, and call audio, but peers, Wi-Fi operators, ISPs, and configured bootstrap nodes can still observe IP addresses, connection timing, and packet sizes."
                    )
                }
                item {
                    InfoDocCard(
                        title = "Threat Model Summary",
                        body = "• Malicious peers: Mitigated by ECDSA handshakes, AES-256-GCM AAD, 64-packet replay window, safe file allowlist/25 MB cap, and group epoch re-keying on removal.\n" +
                            "• Compromised or lost devices: Mitigated by Android Keystore AES-256-GCM master key, allowBackup=false, FLAG_SECURE, disappearing timers, and Emergency Local Wipe.\n" +
                            "• Malicious discovery nodes: Bootstrap nodes only handle IP:port routing and never receive plaintext or pass ECDSA identity handshakes."
                    )
                }
                item {
                    InfoDocCard(
                        title = "Open-Source Libraries & Licenses",
                        body = "Kotlin & Coroutines (Apache 2.0) • Jetpack Compose & Material 3 (Apache 2.0) • AndroidX Room & DataStore (Apache 2.0) • CameraX (Apache 2.0) • ZXing Core 3.5.3 (Apache 2.0) • Coil Compose (Apache 2.0) • JUnit 4 / Robolectric (EPL 1.0 / MIT)."
                    )
                }
            }
        }
    }
}

@Composable
private fun InfoDocCard(title: String, body: String) {
    CryptoSectionCard {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
            Text(body, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun ToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    testTag: String,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(2.dp))
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(testTag)
        )
    }
}
