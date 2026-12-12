package com.zerotrace.presentation

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.zerotrace.domain.model.ActiveCallSession
import com.zerotrace.domain.model.BootstrapNode
import com.zerotrace.domain.model.CallMediaType
import com.zerotrace.domain.model.ChatMessage
import com.zerotrace.domain.model.DiscoveredPeer
import com.zerotrace.domain.model.FileTransferRecord
import com.zerotrace.domain.model.GroupChat
import com.zerotrace.domain.model.LocalIdentity
import com.zerotrace.domain.model.Peer
import com.zerotrace.domain.model.PeerVerificationState
import com.zerotrace.domain.model.PrivacySettings
import com.zerotrace.domain.model.StorageStats
import com.zerotrace.domain.repository.ZeroTraceRepository
import com.zerotrace.networking.peers.ZeroTraceEngine
import com.zerotrace.security.CryptoEngine
import com.zerotrace.security.DeviceKeyBundle
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class ZeroTraceViewModel(
    private val repository: ZeroTraceRepository,
    private val engine: ZeroTraceEngine
) : ViewModel() {

    val localIdentity: StateFlow<LocalIdentity?> = repository.localIdentity.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = null
    )

    val peers: StateFlow<List<Peer>> = repository.peers.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    val groups: StateFlow<List<GroupChat>> = repository.groups.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    val fileTransfers: StateFlow<List<FileTransferRecord>> = repository.fileTransfers.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    val bootstrapNodes: StateFlow<List<BootstrapNode>> = repository.bootstrapNodes.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    val privacySettings: StateFlow<PrivacySettings> = repository.privacySettings.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = PrivacySettings()
    )

    val discoveredPeers: StateFlow<List<DiscoveredPeer>> = engine.discoveredPeers.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    val activeCall: StateFlow<ActiveCallSession?> = engine.callEngine.activeCall
    val listeningPort: StateFlow<Int?> = engine.listeningPort
    val localLanAddress: StateFlow<String?> = engine.localLanAddress
    val activePeerCount: StateFlow<Int> = engine.activePeerCount
    val mdnsStatus: StateFlow<String> = engine.mdnsStatus
    val dhtStatus: StateFlow<String> = engine.dhtStatus

    private val _invitationUri = MutableStateFlow<String?>(null)
    val invitationUri: StateFlow<String?> = _invitationUri.asStateFlow()

    private val _storageStats = MutableStateFlow(StorageStats())
    val storageStats: StateFlow<StorageStats> = _storageStats.asStateFlow()

    private val _snackbarMessage = MutableStateFlow<String?>(null)
    val snackbarMessage: StateFlow<String?> = _snackbarMessage.asStateFlow()

    private val _identityLoaded = MutableStateFlow(false)
    val identityLoaded: StateFlow<Boolean> = _identityLoaded.asStateFlow()

    private val _initialHasIdentity = MutableStateFlow(false)
    val initialHasIdentity: StateFlow<Boolean> = _initialHasIdentity.asStateFlow()

    init {
        viewModelScope.launch {
            val existing = runCatching { repository.getLocalIdentitySnapshot() }.getOrNull()
            _initialHasIdentity.value = existing != null
            _identityLoaded.value = true
            if (existing != null) {
                engine.startNodeIfIdentityExists()
                refreshInvitation()
            }
            runCatching { refreshStorageStats() }
        }
        viewModelScope.launch {
            combine(engine.listeningPort, repository.localIdentity) { port, id ->
                port to id
            }.collect { (port, id) ->
                if (id != null && port != null) {
                    refreshInvitation()
                }
            }
        }
        viewModelScope.launch {
            engine.lastNetworkNotice.collect { notice ->
                if (!notice.isNullOrBlank()) {
                    _snackbarMessage.value = notice
                    engine.clearNotice()
                }
            }
        }
    }

    fun consumeSnackbar() {
        _snackbarMessage.value = null
    }

    fun showNotice(message: String) {
        _snackbarMessage.value = message
    }

    fun createIdentity(
        alias: String,
        preGeneratedBundle: DeviceKeyBundle? = null,
        onCreated: () -> Unit
    ) {
        viewModelScope.launch {
            runCatching {
                repository.createLocalIdentity(alias, preGeneratedBundle)
            }.onSuccess {
                _initialHasIdentity.value = true
                engine.startNodeIfIdentityExists()
                refreshInvitation()
                refreshStorageStats()
                _snackbarMessage.value = "Local cryptographic identity created."
                onCreated()
            }.onFailure {
                _snackbarMessage.value = "Failed to generate identity: ${it.message}"
            }
        }
    }

    fun updateAlias(alias: String) {
        viewModelScope.launch {
            repository.updateDisplayAlias(alias)
            refreshInvitation()
            _snackbarMessage.value = "Local alias updated."
        }
    }

    fun refreshInvitation(customHost: String? = null, customPort: Int? = null) {
        viewModelScope.launch {
            runCatching {
                val host = customHost?.trim()?.ifBlank { null }
                    ?: engine.transport.refreshLocalLanAddress()
                val port = customPort?.takeIf { it in 1..65535 }
                    ?: engine.listeningPort.value
                val inv = repository.createSignedInvitation(host, port)
                CryptoEngine.encodeInvitationUri(inv)
            }.onSuccess { uri ->
                _invitationUri.value = uri
            }
        }
    }

    fun importInvitationLink(rawUri: String, onImported: (Peer) -> Unit = {}) {
        viewModelScope.launch {
            val parsed = CryptoEngine.parseAndVerifyInvitation(rawUri)
            if (parsed.isFailure) {
                _snackbarMessage.value = parsed.exceptionOrNull()?.message ?: "Invalid invitation"
                return@launch
            }
            runCatching {
                repository.importVerifiedInvitation(parsed.getOrThrow())
            }.onSuccess { peer ->
                refreshStorageStats()
                _snackbarMessage.value = "Added ${peer.displayAlias}. Verify Safety Number before sharing sensitive info."
                onImported(peer)
            }.onFailure { err ->
                _snackbarMessage.value = err.message ?: "Unable to import peer invitation."
            }
        }
    }

    fun updatePeerEndpointFromDiscovery(discovered: DiscoveredPeer, onImported: (Peer) -> Unit = {}) {
        viewModelScope.launch {
            val existing = repository.getPeer(discovered.peerId)
            if (existing != null) {
                repository.upsertPeerEndpoint(discovered.peerId, discovered.host, discovered.port)
                val res = engine.testDirectConnection(discovered.peerId)
                _snackbarMessage.value = if (res.isSuccess) {
                    "Connected directly to ${existing.displayAlias} (${discovered.host}:${discovered.port})."
                } else {
                    res.exceptionOrNull()?.message ?: "Direct connection failed."
                }
            } else {
                val res = engine.connectAndImportByEndpoint(discovered.host, discovered.port)
                res.onSuccess { peer ->
                    refreshStorageStats()
                    _snackbarMessage.value =
                        "Verified signed invite & connected directly to ${peer.displayAlias}. Confirm Safety Number before sharing sensitive info."
                    onImported(peer)
                }.onFailure { err ->
                    _snackbarMessage.value = err.message
                        ?: "Direct invite exchange failed for ${discovered.alias}. Use QR invitation."
                }
            }
        }
    }

    fun connectByEndpoint(host: String, portText: String, onConnected: (Peer) -> Unit = {}) {
        val port = portText.trim().toIntOrNull()
        if (host.isBlank() || port == null || port !in 1..65535) {
            _snackbarMessage.value = "Enter a valid peer IP/hostname and TCP port (1–65535)."
            return
        }
        viewModelScope.launch {
            val res = engine.connectAndImportByEndpoint(host.trim(), port)
            res.onSuccess { peer ->
                refreshStorageStats()
                _snackbarMessage.value =
                    "Added & connected directly to ${peer.displayAlias}. Verify Safety Number before sensitive chats."
                onConnected(peer)
            }.onFailure { err ->
                _snackbarMessage.value = err.message ?: "Unable to connect directly to $host:$port."
            }
        }
    }

    fun testDirectPeerConnection(peerId: String) {
        viewModelScope.launch {
            val res = engine.testDirectConnection(peerId)
            _snackbarMessage.value = if (res.isSuccess) {
                "Direct encrypted P2P session established."
            } else {
                res.exceptionOrNull()?.message ?: "Peer unreachable via direct P2P."
            }
        }
    }

    fun verifyPeer(peerId: String, verified: Boolean) {
        viewModelScope.launch {
            val next = if (verified) PeerVerificationState.VERIFIED else PeerVerificationState.UNVERIFIED
            repository.updatePeerVerification(peerId, next)
            _snackbarMessage.value = if (verified) "Peer Safety Number verified." else "Verification revoked."
        }
    }

    fun setPeerBlocked(peerId: String, blocked: Boolean) {
        viewModelScope.launch {
            repository.setPeerBlocked(peerId, blocked)
            if (blocked) engine.transport.disconnectPeer(peerId)
            _snackbarMessage.value = if (blocked) "Peer blocked." else "Peer unblocked."
        }
    }

    fun removePeer(peerId: String, onRemoved: () -> Unit = {}) {
        viewModelScope.launch {
            engine.transport.disconnectPeer(peerId)
            repository.removePeer(peerId)
            refreshStorageStats()
            _snackbarMessage.value = "Peer and local messages removed."
            onRemoved()
        }
    }

    fun rotateSessionKeys(peerId: String) {
        viewModelScope.launch {
            val nextEpoch = engine.rotatePeerSessionAndNotify(peerId)
            _snackbarMessage.value = "Rotated E2EE session keys to Epoch $nextEpoch."
        }
    }

    fun observeMessages(conversationId: String): Flow<List<ChatMessage>> =
        repository.observeMessages(conversationId)

    fun sendDirectMessage(peerId: String, text: String, ttlSeconds: Long, noHistory: Boolean) {
        viewModelScope.launch {
            val result = engine.sendDirectMessage(peerId, text, ttlSeconds, noHistory)
            if (result.isFailure) {
                _snackbarMessage.value = result.exceptionOrNull()?.message
            }
            refreshStorageStats()
        }
    }

    fun editMessage(peerId: String, messageId: String, newBody: String) {
        viewModelScope.launch {
            engine.editDirectMessage(peerId, messageId, newBody)
        }
    }

    fun deleteMessage(peerId: String, messageId: String) {
        viewModelScope.launch {
            engine.deleteDirectMessage(peerId, messageId)
            refreshStorageStats()
        }
    }

    fun deleteGroupMessage(groupId: String, messageId: String) {
        viewModelScope.launch {
            engine.deleteGroupMessage(groupId, messageId)
            refreshStorageStats()
        }
    }

    fun retryPendingForPeer(peerId: String) {
        viewModelScope.launch {
            val res = engine.retryPendingMessages(peerId)
            _snackbarMessage.value = if (res.isSuccess) {
                "Direct retry sent ${res.getOrDefault(0)} pending message(s)."
            } else {
                res.exceptionOrNull()?.message ?: "Peer still unreachable."
            }
        }
    }

    fun createGroup(name: String, memberPeerIds: List<String>, ttlSeconds: Long = 0L, onCreated: (GroupChat) -> Unit) {
        viewModelScope.launch {
            runCatching {
                engine.createGroupAndDistributeKeys(name, memberPeerIds, ttlSeconds)
            }.onSuccess { group ->
                refreshStorageStats()
                _snackbarMessage.value = "Created encrypted group \"${group.name}\" (Epoch ${group.keyEpoch})."
                onCreated(group)
            }.onFailure {
                _snackbarMessage.value = it.message ?: "Unable to create group."
            }
        }
    }

    fun sendGroupMessage(groupId: String, text: String, ttlSeconds: Long, noHistory: Boolean) {
        viewModelScope.launch {
            val res = engine.sendGroupMessage(groupId, text, ttlSeconds, noHistory)
            if (res.isFailure) {
                _snackbarMessage.value = res.exceptionOrNull()?.message
            }
            refreshStorageStats()
        }
    }

    fun addMemberToGroup(groupId: String, peerId: String) {
        viewModelScope.launch {
            val updated = engine.addGroupMemberAndShareKey(groupId, peerId)
            if (updated != null) {
                _snackbarMessage.value = "Member added and current group key distributed via direct E2EE."
            }
        }
    }

    fun removeMemberAndRotateGroupKey(groupId: String, peerId: String) {
        viewModelScope.launch {
            val updated = engine.removeGroupMemberAndRekey(groupId, peerId)
            if (updated != null) {
                _snackbarMessage.value =
                    "Member removed. Group key rotated immediately to Epoch ${updated.keyEpoch}."
            }
        }
    }

    fun sendFile(peerId: String, uri: Uri) {
        engine.sendFileDirect(peerId, uri)
        _snackbarMessage.value = "Preparing direct encrypted chunked file transfer..."
    }

    fun cancelFileTransfer(transferId: String) {
        engine.cancelFileTransfer(transferId)
    }

    fun startCall(peer: Peer, mediaType: CallMediaType) {
        engine.callEngine.startOutgoingCall(viewModelScope, peer, mediaType)
    }

    fun acceptIncomingCall(hasAudioPermission: Boolean) {
        engine.callEngine.acceptIncomingCall(viewModelScope, hasAudioPermission)
    }

    fun rejectIncomingCall() {
        engine.callEngine.rejectIncomingCall(viewModelScope)
    }

    fun toggleMute() = engine.callEngine.toggleMute()
    fun toggleSpeaker() = engine.callEngine.toggleSpeaker()
    fun toggleCamera() = engine.callEngine.toggleCamera()
    fun switchCamera() = engine.callEngine.switchCameraFacing()
    fun endCall() = engine.callEngine.endCall(viewModelScope)
    fun dismissEndedCall() = engine.callEngine.clearEndedCall()

    fun addBootstrapNode(label: String, host: String, portText: String) {
        val port = portText.trim().toIntOrNull()
        if (host.isBlank() || port == null || port !in 1..65535) {
            _snackbarMessage.value = "Enter a valid hostname/IP and port (1–65535)."
            return
        }
        viewModelScope.launch {
            repository.addBootstrapNode(label, host, port)
            _snackbarMessage.value = "Bootstrap discovery node added."
        }
    }

    fun removeBootstrapNode(id: String) {
        viewModelScope.launch {
            repository.removeBootstrapNode(id)
        }
    }

    fun triggerBootstrapQuery() {
        viewModelScope.launch {
            engine.queryBootstrapNodes(bootstrapNodes.value)
        }
    }

    fun updatePrivacySettings(transform: (PrivacySettings) -> PrivacySettings) {
        viewModelScope.launch {
            val prev = privacySettings.value
            repository.updatePrivacySettings(transform)
            val next = transform(prev)
            if (prev.mdnsDiscoveryEnabled != next.mdnsDiscoveryEnabled ||
                prev.dhtDiscoveryEnabled != next.dhtDiscoveryEnabled
            ) {
                engine.restartDiscoveryForSettings(next.mdnsDiscoveryEnabled, next.dhtDiscoveryEnabled)
            }
        }
    }

    fun refreshStorageStats() {
        viewModelScope.launch {
            _storageStats.value = repository.computeStorageStats()
        }
    }

    fun purgeExpiredNow() {
        viewModelScope.launch {
            val count = repository.purgeExpiredMessages()
            refreshStorageStats()
            _snackbarMessage.value = "Purged $count expired local message(s)."
        }
    }

    fun deleteAllMessagesOnly() {
        viewModelScope.launch {
            repository.deleteAllMessagesOnly()
            refreshStorageStats()
            _snackbarMessage.value = "All local encrypted messages permanently deleted."
        }
    }

    fun wipeAllLocalDataAndIdentity(onWiped: () -> Unit) {
        viewModelScope.launch {
            engine.stopAll()
            repository.wipeAllLocalDataAndIdentity()
            _initialHasIdentity.value = false
            _invitationUri.value = null
            refreshStorageStats()
            _snackbarMessage.value = "Local cryptographic identity, keys, and all data destroyed."
            onWiped()
        }
    }

    class Factory(
        private val repository: ZeroTraceRepository,
        private val engine: ZeroTraceEngine
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return ZeroTraceViewModel(repository, engine) as T
        }
    }
}
