package com.zerotrace.networking.peers

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import com.zerotrace.domain.model.BootstrapNode
import com.zerotrace.domain.model.CallMediaType
import com.zerotrace.domain.model.ChatMessage
import com.zerotrace.domain.model.DiscoveredPeer
import com.zerotrace.domain.model.FileTransferDirection
import com.zerotrace.domain.model.FileTransferRecord
import com.zerotrace.domain.model.FileTransferStatus
import com.zerotrace.domain.model.GroupChat
import com.zerotrace.domain.model.MessageDeliveryStatus
import com.zerotrace.domain.model.Peer
import com.zerotrace.domain.model.PeerConnectionState
import com.zerotrace.domain.model.PeerVerificationState
import com.zerotrace.domain.repository.ZeroTraceRepository
import com.zerotrace.media.DirectCallEngine
import com.zerotrace.networking.discovery.KademliaDhtEngine
import com.zerotrace.networking.discovery.MdnsDiscoveryService
import com.zerotrace.networking.transport.DirectP2PTransport
import com.zerotrace.networking.transport.InboundWireFrame
import com.zerotrace.security.CryptoEngine
import com.zerotrace.security.SafeFileValidator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Coordinates decentralized discovery, direct P2P encrypted messaging, group key distribution,
 * chunked P2P file transfer, disappearing message expiration, and direct P2P calls.
 */
class ZeroTraceEngine(
    private val context: Context,
    private val repository: ZeroTraceRepository,
    private val mdnsDiscovery: MdnsDiscoveryService,
    private val dhtEngine: KademliaDhtEngine
) {

    private val engineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var expiryJob: Job? = null
    private val cancelledTransfers = ConcurrentHashMap.newKeySet<String>()
    private val incomingFileBuffers = ConcurrentHashMap<String, IncomingFileAssembly>()

    private val _lastNetworkNotice = MutableStateFlow<String?>(null)
    val lastNetworkNotice: StateFlow<String?> = _lastNetworkNotice.asStateFlow()

    private class IncomingFileAssembly(
        val record: FileTransferRecord,
        val targetFile: File,
        val outputStream: FileOutputStream,
        var receivedChunks: Int = 0
    )

    val transport: DirectP2PTransport = DirectP2PTransport(
        lookupLocalIdentity = { repository.getLocalIdentitySnapshot() },
        lookupLocalPrivateKeys = { repository.getLocalPrivateKeys() },
        buildLocalSignedInvitationUri = {
            runCatching {
                val host = transport.localLanAddress.value ?: transport.refreshLocalLanAddress()
                val port = transport.listeningPort.value
                val inv = repository.createSignedInvitation(host, port)
                CryptoEngine.encodeInvitationUri(inv)
            }.getOrNull()
        },
        lookupPeer = { repository.getPeer(it) },
        onPeerConnected = { peerId, host ->
            repository.updatePeerConnectionState(peerId, PeerConnectionState.CONNECTED_DIRECT)
            val peer = repository.getPeer(peerId)
            if (peer != null && host.isNotBlank() && peer.lastKnownPort != null) {
                repository.upsertPeerEndpoint(peerId, host, peer.lastKnownPort)
            }
            flushPendingMessages(peerId)
        },
        onPeerDisconnected = { peerId ->
            repository.updatePeerConnectionState(peerId, PeerConnectionState.OFFLINE)
        },
        onInboundFrame = { frame -> handleInboundFrame(frame) }
    )

    val callEngine: DirectCallEngine = DirectCallEngine(
        context = context,
        sendCallControlFrame = { peer, type, payload ->
            transport.sendFrame(engineScope, peer, type, payload)
        },
        deriveSharedSecretForPeer = { peer ->
            val keys = repository.getLocalPrivateKeys() ?: return@DirectCallEngine null
            val (_, ecdhPriv) = keys
            try {
                CryptoEngine.computeEcdhSharedSecret(
                    ecdhPriv,
                    CryptoEngine.decodeBase64(peer.ecdhPublicKeyBase64)
                )
            } finally {
                CryptoEngine.wipeBytes(ecdhPriv, keys.first)
            }
        }
    )

    val discoveredPeers: Flow<List<DiscoveredPeer>> =
        combine(mdnsDiscovery.discoveredPeers, dhtEngine.discoveredPeers) { lan, dht ->
            (lan + dht).distinctBy { it.peerId }
        }

    val mdnsStatus: StateFlow<String> = mdnsDiscovery.mdnsStatus
    val dhtStatus: StateFlow<String> = dhtEngine.dhtStatus
    val listeningPort: StateFlow<Int?> = transport.listeningPort
    val localLanAddress: StateFlow<String?> = transport.localLanAddress
    val activePeerCount: StateFlow<Int> = transport.activePeerCount

    fun startNodeIfIdentityExists() {
        engineScope.launch {
            val identity = repository.getLocalIdentitySnapshot() ?: return@launch
            val settings = repository.privacySettings.first()
            transport.startServer(engineScope)
            // Wait briefly for ServerSocket to bind an ephemeral port
            var attempts = 0
            while (transport.listeningPort.value == null && attempts < 20) {
                delay(50)
                attempts++
            }
            val port = transport.listeningPort.value ?: return@launch
            if (settings.mdnsDiscoveryEnabled) {
                mdnsDiscovery.start(identity.peerId, identity.displayAlias, port)
            }
            if (settings.dhtDiscoveryEnabled) {
                dhtEngine.start(engineScope, identity.peerId, identity.displayAlias, port)
            }
            startExpirySweepLoop()
        }
    }

    fun restartDiscoveryForSettings(mdnsEnabled: Boolean, dhtEnabled: Boolean) {
        engineScope.launch {
            val identity = repository.getLocalIdentitySnapshot() ?: return@launch
            val port = transport.listeningPort.value ?: return@launch
            if (mdnsEnabled) {
                mdnsDiscovery.start(identity.peerId, identity.displayAlias, port)
            } else {
                mdnsDiscovery.stop()
            }
            if (dhtEnabled) {
                dhtEngine.start(engineScope, identity.peerId, identity.displayAlias, port)
            } else {
                dhtEngine.stop()
            }
        }
    }

    fun stopAll() {
        expiryJob?.cancel()
        mdnsDiscovery.stop()
        dhtEngine.stop()
        callEngine.clearEndedCall()
        transport.stopServer()
    }

    fun clearNotice() {
        _lastNetworkNotice.value = null
    }

    suspend fun testDirectConnection(peerId: String): Result<Unit> {
        val peer = repository.getPeer(peerId)
            ?: return Result.failure(IllegalStateException("Peer not found"))
        repository.updatePeerConnectionState(peerId, PeerConnectionState.CONNECTING)
        val result = transport.connectDirect(engineScope, peer)
        if (result.isSuccess) {
            repository.updatePeerConnectionState(peerId, PeerConnectionState.CONNECTED_DIRECT)
            flushPendingMessages(peerId)
        } else {
            repository.updatePeerConnectionState(peerId, PeerConnectionState.NAT_BLOCKED_UNREACHABLE)
            _lastNetworkNotice.value = result.exceptionOrNull()?.message
        }
        return result
    }

    /**
     * Connects directly to a peer's IP/host & port (from mDNS, DHT, or manual entry), fetches their
     * ECDSA-signed invitation, verifies signature & Peer ID hash, imports them, and connects E2EE.
     */
    suspend fun connectAndImportByEndpoint(host: String, port: Int): Result<Peer> {
        val cleanHost = host.trim()
        if (cleanHost.isBlank() || port !in 1..65535) {
            return Result.failure(IllegalArgumentException("Enter a valid host/IP and port (1–65535)."))
        }
        val uriResult = transport.fetchSignedInvitationFromEndpoint(cleanHost, port)
        if (uriResult.isFailure) return Result.failure(uriResult.exceptionOrNull()!!)

        val parsed = CryptoEngine.parseAndVerifyInvitation(uriResult.getOrThrow())
        if (parsed.isFailure) return Result.failure(parsed.exceptionOrNull()!!)

        val verifiedInvite = parsed.getOrThrow().copy(host = cleanHost, port = port)
        return runCatching {
            val peer = repository.importVerifiedInvitation(verifiedInvite)
            testDirectConnection(peer.peerId)
            peer
        }
    }

    suspend fun rotatePeerSessionAndNotify(peerId: String): Int {
        val nextEpoch = repository.rotatePeerSessionKeys(peerId)
        val peer = repository.getPeer(peerId)
        if (peer != null && transport.isPeerConnected(peerId)) {
            transport.sendFrame(
                engineScope,
                peer,
                "SESSION_REKEY",
                JSONObject().put("epoch", nextEpoch)
            )
        }
        return nextEpoch
    }

    suspend fun deleteGroupMessage(groupId: String, messageId: String) {
        repository.markMessageDeleted(messageId)
        val local = repository.getLocalIdentitySnapshot() ?: return
        val group = repository.getGroup(groupId) ?: return
        group.memberPeerIds.filter { it != local.peerId }.forEach { memberId ->
            val peer = repository.getPeer(memberId) ?: return@forEach
            if (!peer.isBlocked && transport.isPeerConnected(memberId)) {
                transport.sendFrame(
                    engineScope,
                    peer,
                    "MESSAGE_DELETE",
                    JSONObject().put("msgId", messageId)
                )
            }
        }
    }

    suspend fun queryBootstrapNodes(nodes: List<BootstrapNode>) {
        if (nodes.isEmpty()) {
            _lastNetworkNotice.value = "No community bootstrap peers configured. Add a bootstrap host:port or use local mDNS / QR invitations."
            return
        }
        nodes.forEach { node ->
            val result = dhtEngine.queryBootstrapNode(node)
            val statusText = if (result.isSuccess) {
                "Queried (${result.getOrDefault(0)} peers known)"
            } else {
                "Unreachable: ${result.exceptionOrNull()?.message ?: "timeout"}"
            }
            repository.updateBootstrapNodeStatus(node.id, statusText)
        }
    }

    suspend fun sendDirectMessage(
        peerId: String,
        body: String,
        ttlSeconds: Long,
        noHistoryMode: Boolean
    ): Result<ChatMessage> {
        val cleanBody = body.trim()
        if (cleanBody.isBlank()) return Result.failure(IllegalArgumentException("Message is empty"))
        val local = repository.getLocalIdentitySnapshot()
            ?: return Result.failure(IllegalStateException("Local identity not initialized"))
        val peer = repository.getPeer(peerId)
            ?: return Result.failure(IllegalStateException("Peer not found"))
        if (peer.isBlocked) {
            return Result.failure(IllegalStateException("Unblock ${peer.displayAlias} before sending messages."))
        }
        val settings = repository.privacySettings.first()
        if (settings.strictVerifiedPeersOnly && peer.verificationState != PeerVerificationState.VERIFIED) {
            return Result.failure(
                IllegalStateException("Strict verified-peers-only mode is enabled. Verify ${peer.displayAlias}'s Safety Number first.")
            )
        }

        val now = System.currentTimeMillis()
        val expiresAt = if (ttlSeconds > 0L) now + ttlSeconds * 1000L else null
        val msgId = UUID.randomUUID().toString()
        val ratchet = repository.advanceSendRatchet(peerId)
            ?: return Result.failure(IllegalStateException("Session keys unavailable"))
        val (epoch, seq, msgKey) = ratchet

        val initialMessage = ChatMessage(
            id = msgId,
            conversationId = peerId,
            isGroup = false,
            senderPeerId = local.peerId,
            senderAlias = local.displayAlias,
            body = cleanBody,
            timestampMillis = now,
            isOutgoing = true,
            deliveryStatus = MessageDeliveryStatus.PENDING_LOCAL,
            expiresAtMillis = expiresAt,
            sequenceNumber = seq,
            encryptionCipher = "AES-256-GCM (Epoch $epoch)"
        )
        repository.saveMessage(initialMessage, persistToDisk = !noHistoryMode)

        return try {
            val aad = CryptoEngine.buildMessageAad(local.peerId, peerId, "TEXT_MESSAGE", seq, epoch)
            val (iv, ct) = CryptoEngine.encryptAesGcm(msgKey, cleanBody.toByteArray(Charsets.UTF_8), aad)
            val wirePayload = JSONObject().apply {
                put("msgId", msgId)
                put("epoch", epoch)
                put("seq", seq)
                put("ts", now)
                put("ttlSec", ttlSeconds)
                put("iv", CryptoEngine.encodeBase64(iv))
                put("ct", CryptoEngine.encodeBase64(ct))
            }
            val sendRes = transport.sendFrame(engineScope, peer, "TEXT_MESSAGE", wirePayload)
            if (sendRes.isSuccess) {
                repository.updateMessageStatus(msgId, MessageDeliveryStatus.SENT_DIRECT)
                Result.success(initialMessage.copy(deliveryStatus = MessageDeliveryStatus.SENT_DIRECT))
            } else {
                repository.updatePeerConnectionState(peerId, PeerConnectionState.OFFLINE)
                repository.updateMessageStatus(msgId, MessageDeliveryStatus.PENDING_LOCAL)
                Result.success(initialMessage.copy(deliveryStatus = MessageDeliveryStatus.PENDING_LOCAL))
            }
        } finally {
            CryptoEngine.wipeBytes(msgKey)
        }
    }

    suspend fun editDirectMessage(peerId: String, messageId: String, newBody: String) {
        val clean = newBody.trim()
        if (clean.isBlank()) return
        repository.editMessage(messageId, clean)
        val peer = repository.getPeer(peerId) ?: return
        if (transport.isPeerConnected(peerId)) {
            transport.sendFrame(
                engineScope,
                peer,
                "MESSAGE_EDIT",
                JSONObject().put("msgId", messageId).put("body", clean)
            )
        }
    }

    suspend fun deleteDirectMessage(peerId: String, messageId: String) {
        repository.markMessageDeleted(messageId)
        val peer = repository.getPeer(peerId) ?: return
        if (transport.isPeerConnected(peerId)) {
            transport.sendFrame(
                engineScope,
                peer,
                "MESSAGE_DELETE",
                JSONObject().put("msgId", messageId)
            )
        }
    }

    suspend fun retryPendingMessages(peerId: String): Result<Int> {
        val peer = repository.getPeer(peerId)
            ?: return Result.failure(IllegalStateException("Peer not found"))
        val connectRes = testDirectConnection(peerId)
        if (connectRes.isFailure) return Result.failure(connectRes.exceptionOrNull()!!)
        val delivered = flushPendingMessages(peer.peerId)
        return Result.success(delivered)
    }

    private suspend fun flushPendingMessages(peerId: String): Int {
        val local = repository.getLocalIdentitySnapshot() ?: return 0
        val peer = repository.getPeer(peerId) ?: return 0
        val pending = repository.getPendingOutgoingMessages(peerId)
        var sentCount = 0
        for (msg in pending) {
            val ratchet = repository.advanceSendRatchet(peerId) ?: break
            val (epoch, seq, msgKey) = ratchet
            try {
                val aad = CryptoEngine.buildMessageAad(local.peerId, peerId, "TEXT_MESSAGE", seq, epoch)
                val (iv, ct) = CryptoEngine.encryptAesGcm(msgKey, msg.body.toByteArray(Charsets.UTF_8), aad)
                val payload = JSONObject().apply {
                    put("msgId", msg.id)
                    put("epoch", epoch)
                    put("seq", seq)
                    put("ts", msg.timestampMillis)
                    put("ttlSec", msg.expiresAtMillis?.let { ((it - msg.timestampMillis) / 1000L).coerceAtLeast(0L) } ?: 0L)
                    put("iv", CryptoEngine.encodeBase64(iv))
                    put("ct", CryptoEngine.encodeBase64(ct))
                }
                val res = transport.sendFrame(engineScope, peer, "TEXT_MESSAGE", payload)
                if (res.isSuccess) {
                    repository.updateMessageStatus(msg.id, MessageDeliveryStatus.SENT_DIRECT)
                    sentCount++
                } else {
                    break
                }
            } finally {
                CryptoEngine.wipeBytes(msgKey)
            }
        }
        return sentCount
    }

    suspend fun createGroupAndDistributeKeys(
        name: String,
        memberPeerIds: List<String>,
        ttlSeconds: Long = 0L
    ): GroupChat {
        val group = repository.createGroup(name, memberPeerIds, ttlSeconds)
        val keyPair = repository.getGroupKeyBytes(group.groupId)
        if (keyPair != null) {
            val (epoch, keyBytes) = keyPair
            try {
                distributeGroupKeyToMembers(group, epoch, keyBytes)
            } finally {
                CryptoEngine.wipeBytes(keyBytes)
            }
        }
        return group
    }

    suspend fun removeGroupMemberAndRekey(groupId: String, peerIdToRemove: String): GroupChat? {
        val result = repository.removeGroupMemberAndRotateKey(groupId, peerIdToRemove) ?: return null
        val (updatedGroup, newKeyBytes) = result
        try {
            distributeGroupKeyToMembers(updatedGroup, updatedGroup.keyEpoch, newKeyBytes)
        } finally {
            CryptoEngine.wipeBytes(newKeyBytes)
        }
        return updatedGroup
    }

    suspend fun addGroupMemberAndShareKey(groupId: String, peerIdToAdd: String): GroupChat? {
        val updated = repository.addGroupMember(groupId, peerIdToAdd) ?: return null
        val keyPair = repository.getGroupKeyBytes(groupId) ?: return updated
        val (epoch, keyBytes) = keyPair
        try {
            distributeGroupKeyToMembers(updated, epoch, keyBytes)
        } finally {
            CryptoEngine.wipeBytes(keyBytes)
        }
        return updated
    }

    private suspend fun distributeGroupKeyToMembers(
        group: GroupChat,
        epoch: Int,
        groupKeyBytes: ByteArray
    ) {
        val local = repository.getLocalIdentitySnapshot() ?: return
        val membersJson = JSONArray().apply { group.memberPeerIds.forEach { put(it) } }
        val payload = JSONObject().apply {
            put("groupId", group.groupId)
            put("name", group.name)
            put("creatorPeerId", group.creatorPeerId)
            put("epoch", epoch)
            put("members", membersJson)
            put("groupKeyB64", CryptoEngine.encodeBase64(groupKeyBytes))
        }
        group.memberPeerIds.filter { it != local.peerId }.forEach { memberId ->
            val peer = repository.getPeer(memberId) ?: return@forEach
            if (!peer.isBlocked) {
                transport.sendFrame(engineScope, peer, "GROUP_KEY_DIST", payload)
            }
        }
    }

    suspend fun sendGroupMessage(
        groupId: String,
        body: String,
        ttlSeconds: Long,
        noHistoryMode: Boolean
    ): Result<ChatMessage> {
        val clean = body.trim()
        if (clean.isBlank()) return Result.failure(IllegalArgumentException("Message is empty"))
        val local = repository.getLocalIdentitySnapshot()
            ?: return Result.failure(IllegalStateException("Local identity not initialized"))
        val group = repository.getGroup(groupId)
            ?: return Result.failure(IllegalStateException("Group not found"))
        val keyPair = repository.getGroupKeyBytes(groupId)
            ?: return Result.failure(IllegalStateException("Group key unavailable"))

        val (epoch, groupKeyBytes) = keyPair
        val now = System.currentTimeMillis()
        val msgId = UUID.randomUUID().toString()
        val expiresAt = if (ttlSeconds > 0L) now + ttlSeconds * 1000L else null

        return try {
            val aad = CryptoEngine.buildMessageAad(local.peerId, groupId, "GROUP_MESSAGE", now, epoch)
            val (iv, ct) = CryptoEngine.encryptAesGcm(groupKeyBytes, clean.toByteArray(Charsets.UTF_8), aad)
            val payload = JSONObject().apply {
                put("msgId", msgId)
                put("groupId", groupId)
                put("epoch", epoch)
                put("ts", now)
                put("ttlSec", ttlSeconds)
                put("senderAlias", local.displayAlias)
                put("iv", CryptoEngine.encodeBase64(iv))
                put("ct", CryptoEngine.encodeBase64(ct))
            }

            var sentToAny = false
            group.memberPeerIds.filter { it != local.peerId }.forEach { memberId ->
                val peer = repository.getPeer(memberId) ?: return@forEach
                if (!peer.isBlocked) {
                    val res = transport.sendFrame(engineScope, peer, "GROUP_MESSAGE", payload)
                    if (res.isSuccess) sentToAny = true
                }
            }

            val status = if (sentToAny) MessageDeliveryStatus.SENT_DIRECT else MessageDeliveryStatus.PENDING_LOCAL
            val msg = ChatMessage(
                id = msgId,
                conversationId = groupId,
                isGroup = true,
                senderPeerId = local.peerId,
                senderAlias = local.displayAlias,
                body = clean,
                timestampMillis = now,
                isOutgoing = true,
                deliveryStatus = status,
                expiresAtMillis = expiresAt,
                sequenceNumber = epoch.toLong(),
                encryptionCipher = "Group AES-256-GCM (Epoch $epoch)"
            )
            repository.saveMessage(msg, persistToDisk = !noHistoryMode)
            Result.success(msg)
        } finally {
            CryptoEngine.wipeBytes(groupKeyBytes)
        }
    }

    fun sendFileDirect(peerId: String, uri: Uri) {
        engineScope.launch(Dispatchers.IO) {
            val peer = repository.getPeer(peerId) ?: return@launch
            val resolver = context.contentResolver
            var displayName = "shared_file"
            var fileSize = -1L
            runCatching {
                resolver.query(uri, null, null, null, null)?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                        if (nameIdx >= 0 && !cursor.isNull(nameIdx)) {
                            displayName = cursor.getString(nameIdx) ?: displayName
                        }
                        if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) {
                            fileSize = cursor.getLong(sizeIdx)
                        }
                    }
                }
            }
            val mimeType = resolver.getType(uri) ?: "application/octet-stream"
            // If Photo Picker / SAF omitted file extension, infer safe extension from MIME type
            if (!displayName.contains('.')) {
                val inferredExt = MimeTypeMap.getSingleton().getExtensionFromMimeType(mimeType)
                if (!inferredExt.isNullOrBlank()) {
                    displayName = "$displayName.$inferredExt"
                }
            }
            // Fallback file size calculation when ContentProvider reports SIZE = null / -1
            if (fileSize <= 0L) {
                fileSize = runCatching {
                    resolver.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: -1L
                }.getOrDefault(-1L)
            }
            if (fileSize <= 0L) {
                fileSize = runCatching {
                    resolver.openInputStream(uri)?.use { stream ->
                        var total = 0L
                        val buf = ByteArray(8192)
                        while (total <= SafeFileValidator.MAX_FILE_SIZE_BYTES) {
                            val r = stream.read(buf)
                            if (r <= 0) break
                            total += r
                        }
                        total
                    } ?: 0L
                }.getOrDefault(0L)
            }
            val validation = SafeFileValidator.validateOutgoingOrIncomingFile(displayName, mimeType, fileSize)
            val transferId = "ft_${UUID.randomUUID().toString().replace("-", "").take(12)}"

            if (!validation.isAllowed) {
                repository.upsertFileTransfer(
                    FileTransferRecord(
                        transferId = transferId,
                        peerId = peer.peerId,
                        peerAlias = peer.displayAlias,
                        fileName = validation.sanitizedName,
                        mimeType = mimeType,
                        totalBytes = fileSize.coerceAtLeast(0L),
                        transferredBytes = 0L,
                        totalChunks = 0,
                        completedChunks = 0,
                        sha256Hex = "",
                        hashVerified = false,
                        direction = FileTransferDirection.OUTGOING,
                        status = FileTransferStatus.REJECTED_UNSAFE,
                        errorDetail = validation.reason
                    )
                )
                return@launch
            }

            val sha256 = resolver.openInputStream(uri)?.use { SafeFileValidator.computeSha256Hex(it) }
                ?: return@launch
            val totalChunks = ((fileSize + SafeFileValidator.CHUNK_SIZE_BYTES - 1) / SafeFileValidator.CHUNK_SIZE_BYTES).toInt()

            var record = FileTransferRecord(
                transferId = transferId,
                peerId = peer.peerId,
                peerAlias = peer.displayAlias,
                fileName = validation.sanitizedName,
                mimeType = mimeType,
                totalBytes = fileSize,
                transferredBytes = 0L,
                totalChunks = totalChunks,
                completedChunks = 0,
                sha256Hex = sha256,
                hashVerified = false,
                direction = FileTransferDirection.OUTGOING,
                status = FileTransferStatus.OFFERING
            )
            repository.upsertFileTransfer(record)

            val offerPayload = JSONObject().apply {
                put("transferId", transferId)
                put("fileName", validation.sanitizedName)
                put("mimeType", mimeType)
                put("totalBytes", fileSize)
                put("totalChunks", totalChunks)
                put("sha256", sha256)
            }
            val offerRes = transport.sendFrame(engineScope, peer, "FILE_OFFER", offerPayload)
            if (offerRes.isFailure) {
                repository.upsertFileTransfer(
                    record.copy(
                        status = FileTransferStatus.FAILED_UNREACHABLE,
                        errorDetail = offerRes.exceptionOrNull()?.message
                            ?: "Peer unreachable for direct file transfer. Zero Trace never uploads files to a server."
                    )
                )
                return@launch
            }

            record = record.copy(status = FileTransferStatus.TRANSFERRING)
            repository.upsertFileTransfer(record)

            resolver.openInputStream(uri)?.use { input ->
                val chunkBuf = ByteArray(SafeFileValidator.CHUNK_SIZE_BYTES)
                var chunkIndex = 0
                var sentBytes = 0L
                while (true) {
                    if (cancelledTransfers.remove(transferId)) {
                        transport.sendFrame(
                            engineScope,
                            peer,
                            "FILE_CANCEL",
                            JSONObject().put("transferId", transferId)
                        )
                        repository.upsertFileTransfer(
                            record.copy(
                                status = FileTransferStatus.CANCELLED,
                                errorDetail = "Cancelled by sender"
                            )
                        )
                        return@launch
                    }
                    val read = input.read(chunkBuf)
                    if (read <= 0) break
                    val chunkBytes = if (read == chunkBuf.size) chunkBuf else chunkBuf.copyOf(read)
                    val chunkPayload = JSONObject().apply {
                        put("transferId", transferId)
                        put("index", chunkIndex)
                        put("dataB64", CryptoEngine.encodeBase64(chunkBytes))
                    }
                    val chunkRes = transport.sendFrame(engineScope, peer, "FILE_CHUNK", chunkPayload)
                    if (chunkRes.isFailure) {
                        repository.upsertFileTransfer(
                            record.copy(
                                transferredBytes = sentBytes,
                                completedChunks = chunkIndex,
                                status = FileTransferStatus.FAILED_UNREACHABLE,
                                errorDetail = "Direct connection lost during chunk ${chunkIndex + 1}/$totalChunks"
                            )
                        )
                        return@launch
                    }
                    chunkIndex++
                    sentBytes += read
                    record = record.copy(transferredBytes = sentBytes, completedChunks = chunkIndex)
                    repository.upsertFileTransfer(record)
                }
            }

            repository.upsertFileTransfer(
                record.copy(
                    transferredBytes = fileSize,
                    completedChunks = totalChunks,
                    hashVerified = true,
                    status = FileTransferStatus.COMPLETED
                )
            )
        }
    }

    fun cancelFileTransfer(transferId: String) {
        cancelledTransfers.add(transferId)
        engineScope.launch {
            val current = repository.getFileTransfer(transferId) ?: return@launch
            if (current.status == FileTransferStatus.TRANSFERRING || current.status == FileTransferStatus.OFFERING) {
                repository.upsertFileTransfer(
                    current.copy(status = FileTransferStatus.CANCELLED, errorDetail = "Cancelled locally")
                )
            }
        }
    }

    private suspend fun handleInboundFrame(frame: InboundWireFrame) {
        val local = repository.getLocalIdentitySnapshot() ?: return
        val peer = repository.getPeer(frame.senderPeerId) ?: return
        if (peer.isBlocked) return

        when (frame.type) {
            "SESSION_REKEY" -> {
                val targetEpoch = frame.payload.optInt("epoch", 0)
                if (targetEpoch > peer.sessionEpoch) {
                    repository.syncPeerSessionEpoch(peer.peerId, targetEpoch)
                }
            }

            "TEXT_MESSAGE" -> {
                val msgId = frame.payload.optString("msgId").ifBlank { UUID.randomUUID().toString() }
                val epoch = frame.payload.optInt("epoch", 1)
                if (epoch > peer.sessionEpoch) {
                    repository.syncPeerSessionEpoch(peer.peerId, epoch)
                }
                val seq = frame.payload.optLong("seq", 0L)
                val ts = frame.payload.optLong("ts", System.currentTimeMillis())
                val ttlSec = frame.payload.optLong("ttlSec", 0L)
                val iv = runCatching { CryptoEngine.decodeBase64(frame.payload.optString("iv")) }.getOrNull() ?: return
                val ct = runCatching { CryptoEngine.decodeBase64(frame.payload.optString("ct")) }.getOrNull() ?: return

                val msgKey = repository.advanceReceiveRatchet(peer.peerId, seq) ?: return
                try {
                    val aad = CryptoEngine.buildMessageAad(peer.peerId, local.peerId, "TEXT_MESSAGE", seq, epoch)
                    val plain = String(CryptoEngine.decryptAesGcm(msgKey, iv, ct, aad), Charsets.UTF_8)
                    val settings = repository.privacySettings.first()
                    val expiresAt = if (ttlSec > 0L) System.currentTimeMillis() + ttlSec * 1000L else null
                    repository.saveMessage(
                        ChatMessage(
                            id = msgId,
                            conversationId = peer.peerId,
                            isGroup = false,
                            senderPeerId = peer.peerId,
                            senderAlias = peer.displayAlias,
                            body = plain,
                            timestampMillis = ts,
                            isOutgoing = false,
                            deliveryStatus = MessageDeliveryStatus.DELIVERED,
                            expiresAtMillis = expiresAt,
                            sequenceNumber = seq,
                            encryptionCipher = "AES-256-GCM (Epoch $epoch)"
                        ),
                        persistToDisk = !settings.noHistoryDefault
                    )
                    transport.sendFrame(engineScope, peer, "MESSAGE_ACK", JSONObject().put("msgId", msgId))
                } finally {
                    CryptoEngine.wipeBytes(msgKey)
                }
            }

            "MESSAGE_ACK" -> {
                val msgId = frame.payload.optString("msgId")
                if (msgId.isNotBlank()) {
                    repository.updateMessageStatus(msgId, MessageDeliveryStatus.DELIVERED)
                }
            }

            "MESSAGE_EDIT" -> {
                val msgId = frame.payload.optString("msgId")
                val newBody = frame.payload.optString("body")
                if (msgId.isNotBlank() && newBody.isNotBlank()) {
                    repository.editMessage(msgId, newBody)
                }
            }

            "MESSAGE_DELETE" -> {
                val msgId = frame.payload.optString("msgId")
                if (msgId.isNotBlank()) {
                    repository.markMessageDeleted(msgId)
                }
            }

            "GROUP_KEY_DIST" -> {
                val groupId = frame.payload.optString("groupId")
                val name = frame.payload.optString("name", "Encrypted Group")
                val creator = frame.payload.optString("creatorPeerId", peer.peerId)
                val epoch = frame.payload.optInt("epoch", 1)
                val keyB64 = frame.payload.optString("groupKeyB64")
                val membersArr = frame.payload.optJSONArray("members") ?: JSONArray()
                val members = (0 until membersArr.length()).mapNotNull { membersArr.optString(it).takeIf { s -> s.isNotBlank() } }
                val keyBytes = runCatching { CryptoEngine.decodeBase64(keyB64) }.getOrNull() ?: return
                if (groupId.isNotBlank() && keyBytes.size == 32) {
                    repository.applyRemoteGroupKey(groupId, name, creator, members, epoch, keyBytes)
                    CryptoEngine.wipeBytes(keyBytes)
                }
            }

            "GROUP_MESSAGE" -> {
                val msgId = frame.payload.optString("msgId").ifBlank { UUID.randomUUID().toString() }
                val groupId = frame.payload.optString("groupId")
                val epoch = frame.payload.optInt("epoch", 1)
                val ts = frame.payload.optLong("ts", System.currentTimeMillis())
                val ttlSec = frame.payload.optLong("ttlSec", 0L)
                val iv = runCatching { CryptoEngine.decodeBase64(frame.payload.optString("iv")) }.getOrNull() ?: return
                val ct = runCatching { CryptoEngine.decodeBase64(frame.payload.optString("ct")) }.getOrNull() ?: return
                val (localEpoch, groupKey) = repository.getGroupKeyBytes(groupId) ?: return
                if (epoch != localEpoch) {
                    CryptoEngine.wipeBytes(groupKey)
                    return
                }
                try {
                    val aad = CryptoEngine.buildMessageAad(peer.peerId, groupId, "GROUP_MESSAGE", ts, epoch)
                    val plain = String(CryptoEngine.decryptAesGcm(groupKey, iv, ct, aad), Charsets.UTF_8)
                    val settings = repository.privacySettings.first()
                    val expiresAt = if (ttlSec > 0L) System.currentTimeMillis() + ttlSec * 1000L else null
                    repository.saveMessage(
                        ChatMessage(
                            id = msgId,
                            conversationId = groupId,
                            isGroup = true,
                            senderPeerId = peer.peerId,
                            senderAlias = peer.displayAlias,
                            body = plain,
                            timestampMillis = ts,
                            isOutgoing = false,
                            deliveryStatus = MessageDeliveryStatus.DELIVERED,
                            expiresAtMillis = expiresAt,
                            sequenceNumber = epoch.toLong(),
                            encryptionCipher = "Group AES-256-GCM (Epoch $epoch)"
                        ),
                        persistToDisk = !settings.noHistoryDefault
                    )
                } finally {
                    CryptoEngine.wipeBytes(groupKey)
                }
            }

            "FILE_OFFER" -> {
                val transferId = frame.payload.optString("transferId")
                val fileName = frame.payload.optString("fileName")
                val mimeType = frame.payload.optString("mimeType", "application/octet-stream")
                val totalBytes = frame.payload.optLong("totalBytes", 0L)
                val totalChunks = frame.payload.optInt("totalChunks", 0)
                val sha256 = frame.payload.optString("sha256")
                val validation = SafeFileValidator.validateOutgoingOrIncomingFile(fileName, mimeType, totalBytes)
                if (!validation.isAllowed) {
                    repository.upsertFileTransfer(
                        FileTransferRecord(
                            transferId = transferId,
                            peerId = peer.peerId,
                            peerAlias = peer.displayAlias,
                            fileName = validation.sanitizedName,
                            mimeType = mimeType,
                            totalBytes = totalBytes,
                            transferredBytes = 0L,
                            totalChunks = totalChunks,
                            completedChunks = 0,
                            sha256Hex = sha256,
                            hashVerified = false,
                            direction = FileTransferDirection.INCOMING,
                            status = FileTransferStatus.REJECTED_UNSAFE,
                            errorDetail = validation.reason
                        )
                    )
                    return
                }
                val baseDir = File(context.filesDir, "received_files")
                val targetFile = SafeFileValidator.resolveConfinedFile(baseDir, transferId, validation.sanitizedName)
                val record = FileTransferRecord(
                    transferId = transferId,
                    peerId = peer.peerId,
                    peerAlias = peer.displayAlias,
                    fileName = validation.sanitizedName,
                    mimeType = mimeType,
                    totalBytes = totalBytes,
                    transferredBytes = 0L,
                    totalChunks = totalChunks,
                    completedChunks = 0,
                    sha256Hex = sha256,
                    hashVerified = false,
                    direction = FileTransferDirection.INCOMING,
                    status = FileTransferStatus.TRANSFERRING,
                    localPath = targetFile.absolutePath
                )
                incomingFileBuffers[transferId] = IncomingFileAssembly(
                    record = record,
                    targetFile = targetFile,
                    outputStream = FileOutputStream(targetFile)
                )
                repository.upsertFileTransfer(record)
            }

            "FILE_CHUNK" -> {
                val transferId = frame.payload.optString("transferId")
                val assembly = incomingFileBuffers[transferId] ?: return
                val chunkBytes = runCatching { CryptoEngine.decodeBase64(frame.payload.optString("dataB64")) }.getOrNull() ?: return
                assembly.outputStream.write(chunkBytes)
                assembly.receivedChunks += 1
                val written = assembly.targetFile.length()
                if (assembly.receivedChunks >= assembly.record.totalChunks) {
                    assembly.outputStream.flush()
                    assembly.outputStream.close()
                    incomingFileBuffers.remove(transferId)
                    val computedHash = assembly.targetFile.inputStream().use { SafeFileValidator.computeSha256Hex(it) }
                    val matches = computedHash.equals(assembly.record.sha256Hex, ignoreCase = true)
                    if (!matches) {
                        runCatching { assembly.targetFile.delete() }
                    }
                    repository.upsertFileTransfer(
                        assembly.record.copy(
                            transferredBytes = written,
                            completedChunks = assembly.receivedChunks,
                            hashVerified = matches,
                            status = if (matches) FileTransferStatus.COMPLETED else FileTransferStatus.REJECTED_UNSAFE,
                            errorDetail = if (matches) null else "SHA-256 integrity mismatch; file discarded."
                        )
                    )
                } else {
                    repository.upsertFileTransfer(
                        assembly.record.copy(
                            transferredBytes = written,
                            completedChunks = assembly.receivedChunks
                        )
                    )
                }
            }

            "FILE_CANCEL" -> {
                val transferId = frame.payload.optString("transferId")
                incomingFileBuffers.remove(transferId)?.let { assembly ->
                    runCatching { assembly.outputStream.close() }
                    runCatching { assembly.targetFile.delete() }
                    repository.upsertFileTransfer(
                        assembly.record.copy(status = FileTransferStatus.CANCELLED, errorDetail = "Cancelled by sender")
                    )
                }
            }

            "CALL_INVITE" -> {
                val callId = frame.payload.optString("callId")
                val mediaType = runCatching {
                    CallMediaType.valueOf(frame.payload.optString("mediaType", CallMediaType.VOICE.name))
                }.getOrDefault(CallMediaType.VOICE)
                callEngine.onIncomingCallInvite(peer, callId, mediaType, engineScope)
            }

            "CALL_ACCEPT" -> {
                val callId = frame.payload.optString("callId")
                callEngine.onRemoteCallAccepted(callId, engineScope)
            }

            "CALL_REJECT" -> {
                callEngine.onRemoteCallRejected(frame.payload.optString("callId"))
            }

            "CALL_END" -> {
                callEngine.onRemoteCallEnded(frame.payload.optString("callId"))
            }

            "CALL_MEDIA_FRAME" -> {
                callEngine.onInboundEncryptedAudioFrame(frame.payload)
            }
        }
    }

    private fun startExpirySweepLoop() {
        expiryJob?.cancel()
        expiryJob = engineScope.launch {
            while (isActive) {
                repository.purgeExpiredMessages(System.currentTimeMillis())
                delay(5_000L)
            }
        }
    }
}
