package com.zerotrace.presentation.home

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.PublicOff
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.WifiTethering
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.zerotrace.presentation.components.CryptoSectionCard
import com.zerotrace.presentation.components.MonospaceCodeBox
import com.zerotrace.presentation.components.StatusPill
import com.zerotrace.presentation.components.ZeroTraceTopBar
import com.zerotrace.security.CryptoEngine

// Screen 1: Welcome Screen
@Composable
fun WelcomeScreen(
    onGetStarted: () -> Unit,
    onReadLimitations: () -> Unit
) {
    val cs = MaterialTheme.colorScheme
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(cs.background)
            .statusBarsPadding()
            .navigationBarsPadding(),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 640.dp)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Hero Banner with custom generated dark cryptographic mesh art
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(210.dp)
                    .clip(MaterialTheme.shapes.large)
            ) {
                Image(
                    painter = painterResource(id = R.drawable.img_zero_trace_hero_1797057280412),
                    contentDescription = "Decentralized peer-to-peer mesh constellation artwork",
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    Color.Transparent,
                                    cs.background.copy(alpha = 0.88f)
                                )
                            )
                        )
                )
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(18.dp)
                ) {
                    StatusPill(
                        text = "DECENTRALIZED P2P • ZERO SERVERS",
                        color = cs.primary,
                        containerColor = cs.primaryContainer.copy(alpha = 0.9f),
                        icon = Icons.Default.Shield
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = "Zero Trace",
                        style = MaterialTheme.typography.displaySmall,
                        color = cs.onBackground
                    )
                    Text(
                        text = "Direct. Encrypted. Strictly Local.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = cs.onSurfaceVariant
                    )
                }
            }

            // Architecture Guarantees
            PillarItem(
                icon = Icons.Default.WifiTethering,
                title = "Direct Peer-to-Peer Mesh",
                body = "Discover nearby peers via LAN mDNS, optional community DHT nodes, or signed QR invitations. Messages travel directly between devices."
            )
            PillarItem(
                icon = Icons.Default.Lock,
                title = "End-to-End Authenticated Encryption",
                body = "ECDSA P-256 device identity, ephemeral ECDH handshakes, HKDF-SHA256 ratcheting, AES-256-GCM AEAD, and 60-digit Safety Numbers."
            )
            PillarItem(
                icon = Icons.Default.Storage,
                title = "Local-Only Encrypted Storage",
                body = "No cloud database, no accounts, and no offline relay. Undelivered messages stay encrypted on your device until your peer is directly reachable."
            )

            // Honest limitations disclosure right up front
            CryptoSectionCard(
                borderColor = cs.tertiary.copy(alpha = 0.45f),
                containerColor = cs.tertiaryContainer.copy(alpha = 0.35f)
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Icon(
                        imageVector = Icons.Default.PublicOff,
                        contentDescription = null,
                        tint = cs.tertiary,
                        modifier = Modifier.size(20.dp)
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = "Honest Connectivity & Privacy Boundaries",
                            style = MaterialTheme.typography.titleSmall,
                            color = cs.tertiary
                        )
                        Text(
                            text = "Zero Trace does not guarantee complete anonymity. Peers, Wi-Fi operators, ISPs, and optional bootstrap nodes may observe IP addresses and timing. Restrictive NATs or firewalls can block direct P2P links because no relay fallback is used.",
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onSurfaceVariant
                        )
                    }
                }
            }

            Spacer(Modifier.height(4.dp))

            Button(
                onClick = onGetStarted,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp)
                    .testTag("welcome_create_identity_button"),
                shape = MaterialTheme.shapes.medium,
                colors = ButtonDefaults.buttonColors(
                    containerColor = cs.primary,
                    contentColor = cs.onPrimary
                )
            ) {
                Icon(Icons.Default.Fingerprint, contentDescription = null)
                Spacer(Modifier.width(10.dp))
                Text("Generate Local Device Identity", style = MaterialTheme.typography.labelLarge)
            }

            TextButton(
                onClick = onReadLimitations,
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .testTag("welcome_limitations_button")
            ) {
                Text("Read Architecture, Threat Model & Limitations", color = cs.secondary)
            }
        }
    }
}

@Composable
private fun PillarItem(icon: ImageVector, title: String, body: String) {
    val cs = MaterialTheme.colorScheme
    CryptoSectionCard {
        Row(
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.Top
        ) {
            Surface(
                shape = MaterialTheme.shapes.small,
                color = cs.primaryContainer,
                border = BorderStroke(1.dp, cs.primary.copy(alpha = 0.35f))
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = cs.primary,
                    modifier = Modifier.padding(10.dp).size(22.dp)
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium, color = cs.onSurface)
                Text(body, style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant)
            }
        }
    }
}

// Screen 2: Local Identity Creation Screen
@Composable
fun IdentityCreationScreen(
    onBack: () -> Unit,
    onCreateIdentity: (alias: String, bundle: com.zerotrace.security.DeviceKeyBundle) -> Unit
) {
    val cs = MaterialTheme.colorScheme
    var alias by remember { mutableStateOf("") }
    var rollNonce by remember { mutableStateOf(0) }
    var previewBundle by remember { mutableStateOf<com.zerotrace.security.DeviceKeyBundle?>(null) }

    androidx.compose.runtime.LaunchedEffect(rollNonce) {
        previewBundle = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            CryptoEngine.generateDeviceKeyBundle()
        }
    }

    Scaffold(
        topBar = {
            ZeroTraceTopBar(
                title = "Create Local Identity",
                subtitle = "No email • No phone • Keys stay on device",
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
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                CryptoSectionCard {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(Icons.Default.Key, contentDescription = null, tint = cs.primary)
                            Text(
                                text = "Local Display Alias (Optional)",
                                style = MaterialTheme.typography.titleMedium
                            )
                        }
                        Text(
                            text = "Shared only inside peer invitations you choose to send. Never registered on any server.",
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onSurfaceVariant
                        )
                        OutlinedTextField(
                            value = alias,
                            onValueChange = { if (it.length <= 36) alias = it },
                            label = { Text("Device alias (e.g. Alex-Pixel)") },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("identity_alias_input")
                        )
                    }
                }

                CryptoSectionCard {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(Icons.Default.Memory, contentDescription = null, tint = cs.secondary)
                                Text("Cryptographic Identity Keys", style = MaterialTheme.typography.titleMedium)
                            }
                            OutlinedButton(
                                onClick = { rollNonce++ },
                                modifier = Modifier.testTag("regenerate_entropy_button")
                            ) {
                                Icon(Icons.Default.Refresh, contentDescription = "Regenerate keys", modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Roll")
                            }
                        }

                        val currentBundle = previewBundle
                        if (currentBundle != null) {
                            MonospaceCodeBox("Derived Peer ID", currentBundle.peerId)
                            MonospaceCodeBox("ECDSA P-256 Key Fingerprint", currentBundle.fingerprintHex)
                        } else {
                            Text(
                                text = "Generating ECDSA-P256 & ECDH-P256 keys via SecureRandom…",
                                style = MaterialTheme.typography.bodySmall,
                                color = cs.secondary
                            )
                        }

                        Text(
                            text = "This exact ECDSA-P256 and ECDH-P256 keypair will be persisted locally and its private keys wrapped inside Android Keystore AES-256-GCM.",
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onSurfaceVariant
                        )
                    }
                }

                Spacer(Modifier.height(6.dp))

                Button(
                    onClick = {
                        val bundle = previewBundle ?: return@Button
                        onCreateIdentity(alias.ifBlank { "ZeroTrace-Node" }, bundle)
                    },
                    enabled = previewBundle != null,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(54.dp)
                        .testTag("confirm_create_identity_button"),
                    shape = MaterialTheme.shapes.medium,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = cs.primary,
                        contentColor = cs.onPrimary
                    )
                ) {
                    Icon(Icons.Default.Shield, contentDescription = null)
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = "Initialize Encrypted Identity",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}
