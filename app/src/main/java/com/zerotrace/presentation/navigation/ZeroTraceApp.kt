package com.zerotrace.presentation.navigation

import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.ChatBubble
import androidx.compose.material.icons.filled.FolderCopy
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.FolderCopy
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.zerotrace.domain.model.CallMediaType
import com.zerotrace.domain.model.CallStatus
import com.zerotrace.presentation.ZeroTraceViewModel
import com.zerotrace.presentation.calls.VideoCallScreen
import com.zerotrace.presentation.calls.VoiceCallScreen
import com.zerotrace.presentation.chat.CreateInvitationScreen
import com.zerotrace.presentation.chat.DirectChatScreen
import com.zerotrace.presentation.chat.GroupChatScreen
import com.zerotrace.presentation.chat.PeerDiscoveryScreen
import com.zerotrace.presentation.chat.PeerVerificationScreen
import com.zerotrace.presentation.chat.ScanQrScreen
import com.zerotrace.presentation.files.FileTransferScreen
import com.zerotrace.presentation.home.HomeScreen
import com.zerotrace.presentation.home.IdentityCreationScreen
import com.zerotrace.presentation.home.WelcomeScreen
import com.zerotrace.presentation.settings.AboutLimitationsScreen
import com.zerotrace.presentation.settings.PrivacySettingsScreen
import com.zerotrace.presentation.settings.SecuritySettingsScreen
import com.zerotrace.presentation.settings.SettingsHubScreen
import com.zerotrace.presentation.settings.StorageManagementScreen

object Routes {
    const val WELCOME = "welcome"
    const val IDENTITY_CREATE = "identity_create"
    const val HOME = "home"
    const val CREATE_INVITATION = "create_invitation"
    const val SCAN_QR = "scan_qr"
    const val DISCOVERY = "discovery"
    const val VERIFY_PEER = "verify_peer/{peerId}"
    const val DIRECT_CHAT = "direct_chat/{peerId}"
    const val GROUP_CHAT = "group_chat/{groupId}"
    const val VOICE_CALL = "voice_call"
    const val VIDEO_CALL = "video_call"
    const val FILES = "files"
    const val FILES_FOR_PEER = "files/{peerId}"
    const val SETTINGS_HUB = "settings_hub"
    const val PRIVACY_SETTINGS = "privacy_settings"
    const val SECURITY_SETTINGS = "security_settings"
    const val STORAGE_SETTINGS = "storage_settings"
    const val ABOUT_LIMITATIONS = "about_limitations"

    fun verifyPeer(peerId: String) = "verify_peer/${Uri.encode(peerId)}"
    fun directChat(peerId: String) = "direct_chat/${Uri.encode(peerId)}"
    fun groupChat(groupId: String) = "group_chat/${Uri.encode(groupId)}"
    fun filesForPeer(peerId: String) = "files/${Uri.encode(peerId)}"
}

private data class TopLevelTab(
    val route: String,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
)

private val topLevelTabs = listOf(
    TopLevelTab(Routes.HOME, "Chats", Icons.Filled.ChatBubble, Icons.Outlined.ChatBubbleOutline, "tab_chats"),
    TopLevelTab(Routes.DISCOVERY, "Discovery", Icons.Filled.Hub, Icons.Outlined.Hub, "tab_discovery"),
    TopLevelTab(Routes.FILES, "Files", Icons.Filled.FolderCopy, Icons.Outlined.FolderCopy, "tab_files"),
    TopLevelTab(Routes.SETTINGS_HUB, "Settings", Icons.Filled.Settings, Icons.Outlined.Settings, "tab_settings")
)

@Composable
fun ZeroTraceApp(
    viewModel: ZeroTraceViewModel,
    pendingDeepLinkInvite: String? = null,
    onDeepLinkConsumed: () -> Unit = {}
) {
    val identityLoaded by viewModel.identityLoaded.collectAsStateWithLifecycle()
    val initialHasIdentity by viewModel.initialHasIdentity.collectAsStateWithLifecycle()
    val localIdentity by viewModel.localIdentity.collectAsStateWithLifecycle()
    val peers by viewModel.peers.collectAsStateWithLifecycle()
    val groups by viewModel.groups.collectAsStateWithLifecycle()
    val fileTransfers by viewModel.fileTransfers.collectAsStateWithLifecycle()
    val bootstrapNodes by viewModel.bootstrapNodes.collectAsStateWithLifecycle()
    val privacySettings by viewModel.privacySettings.collectAsStateWithLifecycle()
    val discoveredPeers by viewModel.discoveredPeers.collectAsStateWithLifecycle()
    val activeCall by viewModel.activeCall.collectAsStateWithLifecycle()
    val listeningPort by viewModel.listeningPort.collectAsStateWithLifecycle()
    val localLanAddress by viewModel.localLanAddress.collectAsStateWithLifecycle()
    val activePeerCount by viewModel.activePeerCount.collectAsStateWithLifecycle()
    val mdnsStatus by viewModel.mdnsStatus.collectAsStateWithLifecycle()
    val dhtStatus by viewModel.dhtStatus.collectAsStateWithLifecycle()
    val invitationUri by viewModel.invitationUri.collectAsStateWithLifecycle()
    val storageStats by viewModel.storageStats.collectAsStateWithLifecycle()
    val snackbarMessage by viewModel.snackbarMessage.collectAsStateWithLifecycle()

    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(snackbarMessage) {
        val msg = snackbarMessage
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            viewModel.consumeSnackbar()
        }
    }

    LaunchedEffect(pendingDeepLinkInvite, localIdentity) {
        if (!pendingDeepLinkInvite.isNullOrBlank() && localIdentity != null) {
            viewModel.importInvitationLink(pendingDeepLinkInvite)
            onDeepLinkConsumed()
        }
    }

    if (!identityLoaded) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
        }
        return
    }

    val navController = rememberNavController()
    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = navBackStackEntry?.destination?.route
    val startDestination = remember(identityLoaded, initialHasIdentity) {
        if (initialHasIdentity) Routes.HOME else Routes.WELCOME
    }
    val showTopLevelNav = currentRoute in setOf(
        Routes.HOME,
        Routes.DISCOVERY,
        Routes.FILES,
        Routes.SETTINGS_HUB
    )

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 600.dp

        Row(modifier = Modifier.fillMaxSize()) {
            if (showTopLevelNav && useRail) {
                NavigationRail(
                    containerColor = MaterialTheme.colorScheme.surface
                ) {
                    topLevelTabs.forEach { tab ->
                        val selected = currentRoute == tab.route
                        NavigationRailItem(
                            selected = selected,
                            onClick = {
                                navController.navigate(tab.route) {
                                    popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            icon = { Icon(if (selected) tab.selectedIcon else tab.unselectedIcon, contentDescription = tab.label) },
                            label = { Text(tab.label) },
                            modifier = Modifier.testTag(tab.testTag)
                        )
                    }
                }
            }

            Scaffold(
                modifier = Modifier.weight(1f),
                containerColor = MaterialTheme.colorScheme.background,
                snackbarHost = { SnackbarHost(snackbarHostState) },
                bottomBar = {
                    if (showTopLevelNav && !useRail) {
                        NavigationBar(
                            containerColor = MaterialTheme.colorScheme.surface,
                            windowInsets = WindowInsets.navigationBars
                        ) {
                            topLevelTabs.forEach { tab ->
                                val selected = currentRoute == tab.route
                                NavigationBarItem(
                                    selected = selected,
                                    onClick = {
                                        navController.navigate(tab.route) {
                                            popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                                            launchSingleTop = true
                                            restoreState = true
                                        }
                                    },
                                    icon = { Icon(if (selected) tab.selectedIcon else tab.unselectedIcon, contentDescription = tab.label) },
                                    label = { Text(tab.label) },
                                    modifier = Modifier.testTag(tab.testTag)
                                )
                            }
                        }
                    }
                }
            ) { innerPadding ->
                Box(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
                    NavHost(
                        navController = navController,
                        startDestination = startDestination
                    ) {
                        // 1. Welcome Screen
                        composable(Routes.WELCOME) {
                            WelcomeScreen(
                                onGetStarted = { navController.navigate(Routes.IDENTITY_CREATE) },
                                onReadLimitations = { navController.navigate(Routes.ABOUT_LIMITATIONS) }
                            )
                        }

                        // 2. Local Identity Creation Screen
                        composable(Routes.IDENTITY_CREATE) {
                            IdentityCreationScreen(
                                onBack = { navController.popBackStack() },
                                onCreateIdentity = { alias, bundle ->
                                    viewModel.createIdentity(alias, bundle) {
                                        navController.navigate(Routes.HOME) {
                                            popUpTo(Routes.WELCOME) { inclusive = true }
                                        }
                                    }
                                }
                            )
                        }

                        // 3. Home Screen
                        composable(Routes.HOME) {
                            HomeScreen(
                                identity = localIdentity,
                                peers = peers,
                                groups = groups,
                                localLanAddress = localLanAddress,
                                listeningPort = listeningPort,
                                activePeerCount = activePeerCount,
                                onOpenDirectChat = { navController.navigate(Routes.directChat(it)) },
                                onOpenGroupChat = { navController.navigate(Routes.groupChat(it)) },
                                onOpenPeerVerification = { navController.navigate(Routes.verifyPeer(it)) },
                                onOpenCreateInvitation = { navController.navigate(Routes.CREATE_INVITATION) },
                                onOpenScanQr = { navController.navigate(Routes.SCAN_QR) },
                                onOpenDiscovery = { navController.navigate(Routes.DISCOVERY) },
                                onCreateGroup = { name, members ->
                                    viewModel.createGroup(name, members, privacySettings.defaultTtlSeconds) { grp ->
                                        navController.navigate(Routes.groupChat(grp.groupId))
                                    }
                                }
                            )
                        }

                        // 4. Create Invitation Screen
                        composable(Routes.CREATE_INVITATION) {
                            CreateInvitationScreen(
                                invitationUri = invitationUri,
                                localLanAddress = localLanAddress,
                                listeningPort = listeningPort,
                                onBack = { navController.popBackStack() },
                                onRefreshInvitation = { host, port ->
                                    viewModel.refreshInvitation(host, port)
                                },
                                onImportInvitation = { link ->
                                    viewModel.importInvitationLink(link) { peer ->
                                        navController.navigate(Routes.verifyPeer(peer.peerId))
                                    }
                                },
                                onOpenScanner = { navController.navigate(Routes.SCAN_QR) },
                                onNotify = { viewModel.showNotice(it) }
                            )
                        }

                        // 5. Scan QR Screen
                        composable(Routes.SCAN_QR) {
                            ScanQrScreen(
                                onBack = { navController.popBackStack() },
                                onQrScanned = { rawLink ->
                                    viewModel.importInvitationLink(rawLink) { peer ->
                                        navController.navigate(Routes.verifyPeer(peer.peerId)) {
                                            popUpTo(Routes.SCAN_QR) { inclusive = true }
                                        }
                                    }
                                }
                            )
                        }

                        // 6. Peer Discovery Screen
                        composable(Routes.DISCOVERY) {
                            PeerDiscoveryScreen(
                                discoveredPeers = discoveredPeers,
                                bootstrapNodes = bootstrapNodes,
                                mdnsStatus = mdnsStatus,
                                dhtStatus = dhtStatus,
                                privacySettings = privacySettings,
                                onToggleMdns = { enabled ->
                                    viewModel.updatePrivacySettings { it.copy(mdnsDiscoveryEnabled = enabled) }
                                },
                                onToggleDht = { enabled ->
                                    viewModel.updatePrivacySettings { it.copy(dhtDiscoveryEnabled = enabled) }
                                },
                                onAddBootstrapNode = { label, host, port ->
                                    viewModel.addBootstrapNode(label, host, port)
                                },
                                onRemoveBootstrapNode = { viewModel.removeBootstrapNode(it) },
                                onQueryBootstrap = { viewModel.triggerBootstrapQuery() },
                                onConnectDiscoveredPeer = { discovered ->
                                    viewModel.updatePeerEndpointFromDiscovery(discovered) { importedPeer ->
                                        navController.navigate(Routes.verifyPeer(importedPeer.peerId))
                                    }
                                },
                                onConnectByEndpoint = { host, port ->
                                    viewModel.connectByEndpoint(host, port) { connectedPeer ->
                                        navController.navigate(Routes.verifyPeer(connectedPeer.peerId))
                                    }
                                },
                                onOpenQrInvite = { navController.navigate(Routes.CREATE_INVITATION) }
                            )
                        }

                        // 7. Peer Verification Screen
                        composable(
                            route = Routes.VERIFY_PEER,
                            arguments = listOf(navArgument("peerId") { type = NavType.StringType })
                        ) { backStack ->
                            val peerId = backStack.arguments?.getString("peerId").orEmpty()
                            val peer = peers.firstOrNull { it.peerId == peerId }
                            PeerVerificationScreen(
                                peer = peer,
                                onBack = { navController.popBackStack() },
                                onToggleVerified = { viewModel.verifyPeer(peerId, it) },
                                onTestDirectConnection = { viewModel.testDirectPeerConnection(peerId) },
                                onRotateKeys = { viewModel.rotateSessionKeys(peerId) },
                                onToggleBlocked = { viewModel.setPeerBlocked(peerId, it) },
                                onRemovePeer = {
                                    viewModel.removePeer(peerId) {
                                        navController.popBackStack(Routes.HOME, inclusive = false)
                                    }
                                }
                            )
                        }

                        // 8. One-to-One Chat Screen
                        composable(
                            route = Routes.DIRECT_CHAT,
                            arguments = listOf(navArgument("peerId") { type = NavType.StringType })
                        ) { backStack ->
                            val peerId = backStack.arguments?.getString("peerId").orEmpty()
                            val peer = peers.firstOrNull { it.peerId == peerId }
                            val messages by remember(peerId) { viewModel.observeMessages(peerId) }
                                .collectAsStateWithLifecycle(initialValue = emptyList())
                            DirectChatScreen(
                                peer = peer,
                                messages = messages,
                                defaultTtlSeconds = privacySettings.defaultTtlSeconds,
                                defaultNoHistory = privacySettings.noHistoryDefault,
                                onBack = { navController.popBackStack() },
                                onSendMessage = { body, ttl, noHist ->
                                    viewModel.sendDirectMessage(peerId, body, ttl, noHist)
                                },
                                onEditMessage = { msgId, newBody ->
                                    viewModel.editMessage(peerId, msgId, newBody)
                                },
                                onDeleteMessage = { msgId ->
                                    viewModel.deleteMessage(peerId, msgId)
                                },
                                onRetryPending = { viewModel.retryPendingForPeer(peerId) },
                                onOpenVerification = { navController.navigate(Routes.verifyPeer(peerId)) },
                                onStartVoiceCall = {
                                    peer?.let {
                                        viewModel.startCall(it, CallMediaType.VOICE)
                                        navController.navigate(Routes.VOICE_CALL)
                                    }
                                },
                                onStartVideoCall = {
                                    peer?.let {
                                        viewModel.startCall(it, CallMediaType.VIDEO)
                                        navController.navigate(Routes.VIDEO_CALL)
                                    }
                                },
                                onOpenFileTransfer = { navController.navigate(Routes.filesForPeer(peerId)) }
                            )
                        }

                        // 9. Group Chat Screen
                        composable(
                            route = Routes.GROUP_CHAT,
                            arguments = listOf(navArgument("groupId") { type = NavType.StringType })
                        ) { backStack ->
                            val groupId = backStack.arguments?.getString("groupId").orEmpty()
                            val group = groups.firstOrNull { it.groupId == groupId }
                            val messages by remember(groupId) { viewModel.observeMessages(groupId) }
                                .collectAsStateWithLifecycle(initialValue = emptyList())
                            GroupChatScreen(
                                group = group,
                                allPeers = peers,
                                localPeerId = localIdentity?.peerId,
                                messages = messages,
                                defaultNoHistory = privacySettings.noHistoryDefault,
                                onBack = { navController.popBackStack() },
                                onSendGroupMessage = { body, ttl, noHist ->
                                    viewModel.sendGroupMessage(groupId, body, ttl, noHist)
                                },
                                onDeleteGroupMessage = { msgId ->
                                    viewModel.deleteGroupMessage(groupId, msgId)
                                },
                                onAddMember = { peerId -> viewModel.addMemberToGroup(groupId, peerId) },
                                onRemoveMemberAndRekey = { peerId -> viewModel.removeMemberAndRotateGroupKey(groupId, peerId) }
                            )
                        }

                        // 10. Voice Call Screen
                        composable(Routes.VOICE_CALL) {
                            VoiceCallScreen(
                                call = activeCall,
                                onAccept = { hasPerm -> viewModel.acceptIncomingCall(hasPerm) },
                                onReject = {
                                    viewModel.rejectIncomingCall()
                                    navController.popBackStack()
                                },
                                onToggleMute = { viewModel.toggleMute() },
                                onToggleSpeaker = { viewModel.toggleSpeaker() },
                                onEndCall = { viewModel.endCall() },
                                onClose = {
                                    viewModel.dismissEndedCall()
                                    navController.popBackStack()
                                }
                            )
                        }

                        // 11. Video Call Screen
                        composable(Routes.VIDEO_CALL) {
                            VideoCallScreen(
                                call = activeCall,
                                onAccept = { hasPerm -> viewModel.acceptIncomingCall(hasPerm) },
                                onReject = {
                                    viewModel.rejectIncomingCall()
                                    navController.popBackStack()
                                },
                                onToggleMute = { viewModel.toggleMute() },
                                onToggleSpeaker = { viewModel.toggleSpeaker() },
                                onToggleCamera = { viewModel.toggleCamera() },
                                onSwitchCamera = { viewModel.switchCamera() },
                                onEndCall = { viewModel.endCall() },
                                onClose = {
                                    viewModel.dismissEndedCall()
                                    navController.popBackStack()
                                }
                            )
                        }

                        // 12. File Transfer Screen (Top-Level & Peer-scoped)
                        composable(Routes.FILES) {
                            FileTransferScreen(
                                peers = peers,
                                transfers = fileTransfers,
                                onSendFile = { peerId, uri -> viewModel.sendFile(peerId, uri) },
                                onCancelTransfer = { viewModel.cancelFileTransfer(it) }
                            )
                        }
                        composable(
                            route = Routes.FILES_FOR_PEER,
                            arguments = listOf(navArgument("peerId") { type = NavType.StringType })
                        ) { backStack ->
                            val peerId = backStack.arguments?.getString("peerId")
                            FileTransferScreen(
                                peers = peers,
                                transfers = fileTransfers,
                                preselectedPeerId = peerId,
                                onBack = { navController.popBackStack() },
                                onSendFile = { pid, uri -> viewModel.sendFile(pid, uri) },
                                onCancelTransfer = { viewModel.cancelFileTransfer(it) }
                            )
                        }

                        // Settings Hub
                        composable(Routes.SETTINGS_HUB) {
                            SettingsHubScreen(
                                identity = localIdentity,
                                onUpdateAlias = { viewModel.updateAlias(it) },
                                onOpenPrivacy = { navController.navigate(Routes.PRIVACY_SETTINGS) },
                                onOpenSecurity = { navController.navigate(Routes.SECURITY_SETTINGS) },
                                onOpenStorage = { navController.navigate(Routes.STORAGE_SETTINGS) },
                                onOpenAbout = { navController.navigate(Routes.ABOUT_LIMITATIONS) }
                            )
                        }

                        // 13. Privacy Settings
                        composable(Routes.PRIVACY_SETTINGS) {
                            PrivacySettingsScreen(
                                settings = privacySettings,
                                blockedPeers = peers.filter { it.isBlocked },
                                onBack = { navController.popBackStack() },
                                onUpdateSettings = { viewModel.updatePrivacySettings(it) },
                                onUnblockPeer = { viewModel.setPeerBlocked(it, false) }
                            )
                        }

                        // 14. Security Settings
                        composable(Routes.SECURITY_SETTINGS) {
                            SecuritySettingsScreen(
                                identity = localIdentity,
                                peers = peers,
                                settings = privacySettings,
                                onBack = { navController.popBackStack() },
                                onUpdateSettings = { viewModel.updatePrivacySettings(it) },
                                onRotateSessionKeys = { viewModel.rotateSessionKeys(it) }
                            )
                        }

                        // 15. Local Storage Management
                        composable(Routes.STORAGE_SETTINGS) {
                            StorageManagementScreen(
                                stats = storageStats,
                                onBack = { navController.popBackStack() },
                                onRefreshStats = { viewModel.refreshStorageStats() },
                                onPurgeExpired = { viewModel.purgeExpiredNow() },
                                onDeleteAllMessages = { viewModel.deleteAllMessagesOnly() },
                                onWipeEverything = {
                                    viewModel.wipeAllLocalDataAndIdentity {
                                        navController.navigate(Routes.WELCOME) {
                                            popUpTo(0) { inclusive = true }
                                        }
                                    }
                                }
                            )
                        }

                        // 16. About and Limitations
                        composable(Routes.ABOUT_LIMITATIONS) {
                            AboutLimitationsScreen(onBack = { navController.popBackStack() })
                        }
                    }

                    // Global Incoming Call Banner when on another screen
                    val incoming = activeCall
                    if (incoming != null &&
                        incoming.status == CallStatus.INCOMING_RINGING &&
                        currentRoute != Routes.VOICE_CALL &&
                        currentRoute != Routes.VIDEO_CALL
                    ) {
                        Surface(
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .statusBarsPadding()
                                .padding(14.dp)
                                .fillMaxWidth(),
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.primaryContainer,
                            border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary),
                            shadowElevation = 8.dp
                        ) {
                            Row(
                                modifier = Modifier.padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Incoming Encrypted ${if (incoming.mediaType == CallMediaType.VIDEO) "Video" else "Voice"} Call",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    Text(incoming.peerAlias, style = MaterialTheme.typography.titleMedium)
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    IconButton(onClick = { viewModel.rejectIncomingCall() }) {
                                        Icon(Icons.Default.CallEnd, contentDescription = "Decline call", tint = MaterialTheme.colorScheme.error)
                                    }
                                    IconButton(onClick = {
                                        navController.navigate(
                                            if (incoming.mediaType == CallMediaType.VIDEO) Routes.VIDEO_CALL else Routes.VOICE_CALL
                                        )
                                    }) {
                                        Icon(Icons.Default.Call, contentDescription = "Open incoming call", tint = MaterialTheme.colorScheme.primary)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
