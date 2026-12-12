package com.zerotrace.data.repository

import android.content.Context
import com.zerotrace.data.local.BootstrapNodeEntity
import com.zerotrace.data.local.FileTransferEntity
import com.zerotrace.data.local.GroupEntity
import com.zerotrace.data.local.IdentityEntity
import com.zerotrace.data.local.MessageEntity
import com.zerotrace.data.local.PeerEntity
import com.zerotrace.data.local.PrivacySettingsStore
import com.zerotrace.data.local.ZeroTraceDatabase
import com.zerotrace.domain.model.BootstrapNode
import com.zerotrace.domain.model.ChatMessage
import com.zerotrace.domain.model.FileTransferDirection
import com.zerotrace.domain.model.FileTransferRecord
import com.zerotrace.domain.model.FileTransferStatus
import com.zerotrace.domain.model.GroupChat
import com.zerotrace.domain.model.LocalIdentity
import com.zerotrace.domain.model.MessageDeliveryStatus
import com.zerotrace.domain.model.Peer
import com.zerotrace.domain.model.PeerConnectionState
import com.zerotrace.domain.model.PeerVerificationState
import com.zerotrace.domain.model.PrivacySettings
import com.zerotrace.domain.model.SignedPeerInvitation
import com.zerotrace.domain.model.StorageStats
import com.zerotrace.domain.repository.ZeroTraceRepository
import com.zerotrace.security.CryptoEngine
import com.zerotrace.security.LocalMasterKeyProvider
import com.zerotrace.security.ReplayWindow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

class ZeroTraceRepositoryImpl(
    private val context: Context,
    private val database: ZeroTraceDatabase,
    private val masterKeyProvider: LocalMasterKeyProvider,
    private val settingsStore: PrivacySettingsStore
) : ZeroTraceRepository {

    private val connectionStates = MutableStateFlow<Map<String, PeerConnectionState>>(emptyMap())

    // Volatile RAM-only storage for No-History Mode conversations
    private val ephemeralMessages = MutableStateFlow<Map<String, List<ChatMessage>>>(emptyMap())

    override val localIdentity: Flow<LocalIdentity?> =
        database.identityDao().observeIdentity().map { it?.toDomain() }

    override val peers: Flow<List<Peer>> =
        combine(database.peerDao().observeAllPeers(), connectionStates) { entities, connMap ->
            entities.map { entity ->
                entity.toDomain(connMap[entity.peerId] ?: PeerConnectionState.OFFLINE)
            }
        }

    override val groups: Flow<List<GroupChat>> =
        database.groupDao().observeGroups().map { list -> list.map { it.toDomain() } }

    override val fileTransfers: Flow<List<FileTransferRecord>> =
        database.fileTransferDao().observeAll().map { list -> list.map { it.toDomain() } }

    override val bootstrapNodes: Flow<List<BootstrapNode>> =
        database.bootstrapNodeDao().observeAll().map { list -> list.map { it.toDomain() } }

    override val privacySettings: Flow<PrivacySettings> = settingsStore.settingsFlow

    override suspend fun getLocalIdentitySnapshot(): LocalIdentity? = withContext(Dispatchers.IO) {
        database.identityDao().getIdentity()?.toDomain()
    }

    override suspend fun getLocalPrivateKeys(): Pair<ByteArray, ByteArray>? = withContext(Dispatchers.IO) {
        val entity = database.identityDao().getIdentity() ?: return@withContext null
        val idPriv = CryptoEngine.decodeBase64(
            masterKeyProvider.decryptString(entity.identityPrivateKeyEnc, "id_priv:${entity.peerId}")
        )
        val ecdhPriv = CryptoEngine.decodeBase64(
            masterKeyProvider.decryptString(entity.ecdhPrivateKeyEnc, "ecdh_priv:${entity.peerId}")
        )
        idPriv to ecdhPriv
    }

    override suspend fun createLocalIdentity(
        displayAlias: String,
        preGeneratedBundle: com.zerotrace.security.DeviceKeyBundle?
    ): LocalIdentity = withContext(Dispatchers.IO) {
        val sanitizedAlias = displayAlias.trim().take(36).ifBlank { "Node-${UUID.randomUUID().toString().take(4)}" }
        val bundle = preGeneratedBundle ?: CryptoEngine.generateDeviceKeyBundle()
        val idPubB64 = CryptoEngine.encodeBase64(bundle.identityPublicKey)
        val ecdhPubB64 = CryptoEngine.encodeBase64(bundle.ecdhPublicKey)

        val idPrivEnc = masterKeyProvider.encryptString(
            CryptoEngine.encodeBase64(bundle.identityPrivateKey),
            "id_priv:${bundle.peerId}"
        )
        val ecdhPrivEnc = masterKeyProvider.encryptString(
            CryptoEngine.encodeBase64(bundle.ecdhPrivateKey),
            "ecdh_priv:${bundle.peerId}"
        )
        CryptoEngine.wipeBytes(bundle.identityPrivateKey, bundle.ecdhPrivateKey)

        val entity = IdentityEntity(
            id = 1,
            peerId = bundle.peerId,
            displayAlias = sanitizedAlias,
            identityPublicKeyBase64 = idPubB64,
            identityPrivateKeyEnc = idPrivEnc,
            ecdhPublicKeyBase64 = ecdhPubB64,
            ecdhPrivateKeyEnc = ecdhPrivEnc,
            fingerprintHex = bundle.fingerprintHex,
            createdAtMillis = System.currentTimeMillis(),
            hardwareBackedKeystore = masterKeyProvider.isHardwareBacked
        )
        database.identityDao().upsert(entity)
        entity.toDomain()
    }

    override suspend fun updateDisplayAlias(newAlias: String) = withContext(Dispatchers.IO) {
        val clean = newAlias.trim().take(36)
        if (clean.isNotBlank()) {
            database.identityDao().updateAlias(clean)
        }
    }

    override suspend fun createSignedInvitation(host: String?, port: Int?): SignedPeerInvitation =
        withContext(Dispatchers.IO) {
            val entity = database.identityDao().getIdentity()
                ?: error("Local cryptographic identity has not been initialized yet.")
            val idPub = CryptoEngine.decodeBase64(entity.identityPublicKeyBase64)
            val ecdhPub = CryptoEngine.decodeBase64(entity.ecdhPublicKeyBase64)
            val idPriv = CryptoEngine.decodeBase64(
                masterKeyProvider.decryptString(entity.identityPrivateKeyEnc, "id_priv:${entity.peerId}")
            )
            try {
                CryptoEngine.createSignedInvitation(
                    peerId = entity.peerId,
                    displayAlias = entity.displayAlias,
                    identityPublicKey = idPub,
                    identityPrivateKey = idPriv,
                    ecdhPublicKey = ecdhPub,
                    host = host,
                    port = port
                )
            } finally {
                CryptoEngine.wipeBytes(idPriv)
            }
        }

    override suspend fun importVerifiedInvitation(invitation: SignedPeerInvitation): Peer =
        withContext(Dispatchers.IO) {
            val localEntity = database.identityDao().getIdentity()
                ?: error("Create a local identity before importing peers.")
            require(invitation.peerId != localEntity.peerId) {
                "Cannot add your own device identity as a remote peer."
            }

            val existing = database.peerDao().getPeer(invitation.peerId)
            val localIdPub = CryptoEngine.decodeBase64(localEntity.identityPublicKeyBase64)
            val remoteIdPub = CryptoEngine.decodeBase64(invitation.identityPublicKeyBase64)
            val remoteEcdhPub = CryptoEngine.decodeBase64(invitation.ecdhPublicKeyBase64)
            val localEcdhPriv = CryptoEngine.decodeBase64(
                masterKeyProvider.decryptString(localEntity.ecdhPrivateKeyEnc, "ecdh_priv:${localEntity.peerId}")
            )

            val safetyNumber = CryptoEngine.computeSafetyNumber(localIdPub, remoteIdPub)
            val shortFp = CryptoEngine.shortFingerprint(remoteIdPub)

            val keyChanged = existing != null && existing.identityPublicKeyBase64 != invitation.identityPublicKeyBase64
            val verificationState = when {
                keyChanged -> PeerVerificationState.KEY_CHANGED_WARNING
                existing != null -> runCatching {
                    PeerVerificationState.valueOf(existing.verificationState)
                }.getOrDefault(PeerVerificationState.UNVERIFIED)
                else -> PeerVerificationState.UNVERIFIED
            }

            val sharedSecret = CryptoEngine.computeEcdhSharedSecret(localEcdhPriv, remoteEcdhPub)
            val epoch = existing?.sessionEpoch ?: 1
            val session = CryptoEngine.deriveSessionKeys(sharedSecret, localEntity.peerId, invitation.peerId, epoch)
            CryptoEngine.wipeBytes(localEcdhPriv, sharedSecret)

            val sendKeyEnc = masterKeyProvider.encryptString(
                CryptoEngine.encodeBase64(session.sendChainKey),
                "send_key:${invitation.peerId}"
            )
            val recvKeyEnc = masterKeyProvider.encryptString(
                CryptoEngine.encodeBase64(session.receiveChainKey),
                "recv_key:${invitation.peerId}"
            )
            CryptoEngine.wipeBytes(session.sendChainKey, session.receiveChainKey, session.rootKey)

            val peerEntity = PeerEntity(
                peerId = invitation.peerId,
                displayAlias = invitation.displayAlias,
                identityPublicKeyBase64 = invitation.identityPublicKeyBase64,
                ecdhPublicKeyBase64 = invitation.ecdhPublicKeyBase64,
                lastKnownHost = invitation.host ?: existing?.lastKnownHost,
                lastKnownPort = invitation.port ?: existing?.lastKnownPort,
                verificationState = verificationState.name,
                isBlocked = existing?.isBlocked ?: false,
                safetyNumber = safetyNumber,
                shortFingerprint = shortFp,
                lastSeenAtMillis = System.currentTimeMillis(),
                sessionEpoch = epoch,
                sendChainKeyEnc = sendKeyEnc,
                receiveChainKeyEnc = recvKeyEnc,
                txSequence = if (existing == null || keyChanged) 0L else existing.txSequence,
                rxSequence = if (existing == null || keyChanged) 0L else existing.rxSequence,
                rxReplayBitmap = if (existing == null || keyChanged) 0L else existing.rxReplayBitmap
            )
            database.peerDao().upsert(peerEntity)
            peerEntity.toDomain(connectionStates.value[peerEntity.peerId] ?: PeerConnectionState.OFFLINE)
        }

    override suspend fun upsertPeerEndpoint(peerId: String, host: String, port: Int) =
        withContext(Dispatchers.IO) {
            database.peerDao().updateEndpoint(peerId, host, port, System.currentTimeMillis())
        }

    override suspend fun getPeer(peerId: String): Peer? = withContext(Dispatchers.IO) {
        database.peerDao().getPeer(peerId)?.toDomain(
            connectionStates.value[peerId] ?: PeerConnectionState.OFFLINE
        )
    }

    override suspend fun updatePeerVerification(peerId: String, state: PeerVerificationState) =
        withContext(Dispatchers.IO) {
            database.peerDao().updateVerification(peerId, state.name)
        }

    override suspend fun setPeerBlocked(peerId: String, blocked: Boolean) = withContext(Dispatchers.IO) {
        database.peerDao().updateBlocked(peerId, blocked)
        if (blocked) {
            updatePeerConnectionState(peerId, PeerConnectionState.OFFLINE)
        }
    }

    override suspend fun removePeer(peerId: String) = withContext(Dispatchers.IO) {
        database.peerDao().deletePeer(peerId)
        database.messageDao().deleteByConversation(peerId)
        ephemeralMessages.update { it - peerId }
        connectionStates.update { it - peerId }
    }

    override suspend fun updatePeerConnectionState(peerId: String, state: PeerConnectionState) {
        connectionStates.update { it + (peerId to state) }
    }

    override suspend fun rotatePeerSessionKeys(peerId: String): Int = withContext(Dispatchers.IO) {
        val local = database.identityDao().getIdentity() ?: return@withContext 1
        val peer = database.peerDao().getPeer(peerId) ?: return@withContext 1
        val localEcdhPriv = CryptoEngine.decodeBase64(
            masterKeyProvider.decryptString(local.ecdhPrivateKeyEnc, "ecdh_priv:${local.peerId}")
        )
        val remoteEcdhPub = CryptoEngine.decodeBase64(peer.ecdhPublicKeyBase64)
        val nextEpoch = peer.sessionEpoch + 1
        val shared = CryptoEngine.computeEcdhSharedSecret(localEcdhPriv, remoteEcdhPub)
        val session = CryptoEngine.deriveSessionKeys(shared, local.peerId, peer.peerId, nextEpoch)
        CryptoEngine.wipeBytes(localEcdhPriv, shared)

        val sendEnc = masterKeyProvider.encryptString(
            CryptoEngine.encodeBase64(session.sendChainKey),
            "send_key:$peerId"
        )
        val recvEnc = masterKeyProvider.encryptString(
            CryptoEngine.encodeBase64(session.receiveChainKey),
            "recv_key:$peerId"
        )
        CryptoEngine.wipeBytes(session.sendChainKey, session.receiveChainKey, session.rootKey)

        database.peerDao().updateSessionKeys(
            peerId = peerId,
            epoch = nextEpoch,
            sendEnc = sendEnc,
            recvEnc = recvEnc,
            txSeq = 0L,
            rxSeq = 0L,
            bitmap = 0L
        )
        nextEpoch
    }

    override suspend fun syncPeerSessionEpoch(peerId: String, targetEpoch: Int): Boolean =
        withContext(Dispatchers.IO) {
            val local = database.identityDao().getIdentity() ?: return@withContext false
            val peer = database.peerDao().getPeer(peerId) ?: return@withContext false
            if (targetEpoch <= peer.sessionEpoch) return@withContext false
            val localEcdhPriv = CryptoEngine.decodeBase64(
                masterKeyProvider.decryptString(local.ecdhPrivateKeyEnc, "ecdh_priv:${local.peerId}")
            )
            val remoteEcdhPub = CryptoEngine.decodeBase64(peer.ecdhPublicKeyBase64)
            val shared = CryptoEngine.computeEcdhSharedSecret(localEcdhPriv, remoteEcdhPub)
            val session = CryptoEngine.deriveSessionKeys(shared, local.peerId, peer.peerId, targetEpoch)
            CryptoEngine.wipeBytes(localEcdhPriv, shared)

            val sendEnc = masterKeyProvider.encryptString(
                CryptoEngine.encodeBase64(session.sendChainKey),
                "send_key:$peerId"
            )
            val recvEnc = masterKeyProvider.encryptString(
                CryptoEngine.encodeBase64(session.receiveChainKey),
                "recv_key:$peerId"
            )
            CryptoEngine.wipeBytes(session.sendChainKey, session.receiveChainKey, session.rootKey)

            database.peerDao().updateSessionKeys(
                peerId = peerId,
                epoch = targetEpoch,
                sendEnc = sendEnc,
                recvEnc = recvEnc,
                txSeq = 0L,
                rxSeq = 0L,
                bitmap = 0L
            )
            true
        }

    override fun observeMessages(conversationId: String): Flow<List<ChatMessage>> {
        return combine(
            database.messageDao().observeMessages(conversationId),
            ephemeralMessages
        ) { persisted, ephemeralMap ->
            val decryptedPersisted = persisted.mapNotNull { entity ->
                runCatching { entity.toDomain(masterKeyProvider) }.getOrNull()
            }
            val inMemory = ephemeralMap[conversationId].orEmpty()
            (decryptedPersisted + inMemory)
                .distinctBy { it.id }
                .sortedBy { it.timestampMillis }
        }
    }

    override suspend fun saveMessage(message: ChatMessage, persistToDisk: Boolean) =
        withContext(Dispatchers.IO) {
            if (!persistToDisk) {
                ephemeralMessages.update { map ->
                    val current = map[message.conversationId].orEmpty().filterNot { it.id == message.id }
                    map + (message.conversationId to (current + message))
                }
                return@withContext
            }

            val bodyEnc = masterKeyProvider.encryptString(
                message.body,
                "msg:${message.id}:${message.conversationId}"
            )
            database.messageDao().upsert(
                MessageEntity(
                    id = message.id,
                    conversationId = message.conversationId,
                    isGroup = message.isGroup,
                    senderPeerId = message.senderPeerId,
                    senderAlias = message.senderAlias,
                    bodyEnc = bodyEnc,
                    timestampMillis = message.timestampMillis,
                    isOutgoing = message.isOutgoing,
                    deliveryStatus = message.deliveryStatus.name,
                    isEdited = message.isEdited,
                    isDeleted = message.isDeleted,
                    expiresAtMillis = message.expiresAtMillis,
                    sequenceNumber = message.sequenceNumber,
                    encryptionCipher = message.encryptionCipher
                )
            )
        }

    override suspend fun updateMessageStatus(messageId: String, status: MessageDeliveryStatus) =
        withContext(Dispatchers.IO) {
            database.messageDao().updateStatus(messageId, status.name)
            ephemeralMessages.update { map ->
                map.mapValues { (_, list) ->
                    list.map { if (it.id == messageId) it.copy(deliveryStatus = status) else it }
                }
            }
        }

    override suspend fun editMessage(messageId: String, newBody: String) = withContext(Dispatchers.IO) {
        val existing = database.messageDao().getById(messageId)
        if (existing != null) {
            val enc = masterKeyProvider.encryptString(newBody, "msg:${existing.id}:${existing.conversationId}")
            database.messageDao().updateEditedBody(messageId, enc)
        }
        ephemeralMessages.update { map ->
            map.mapValues { (_, list) ->
                list.map { if (it.id == messageId) it.copy(body = newBody, isEdited = true) else it }
            }
        }
    }

    override suspend fun markMessageDeleted(messageId: String) = withContext(Dispatchers.IO) {
        val existing = database.messageDao().getById(messageId)
        if (existing != null) {
            val enc = masterKeyProvider.encryptString(
                "[Message deleted]",
                "msg:${existing.id}:${existing.conversationId}"
            )
            database.messageDao().markDeleted(messageId, enc)
        }
        ephemeralMessages.update { map ->
            map.mapValues { (_, list) ->
                list.map {
                    if (it.id == messageId) it.copy(body = "[Message deleted]", isDeleted = true) else it
                }
            }
        }
    }

    override suspend fun getPendingOutgoingMessages(peerId: String): List<ChatMessage> =
        withContext(Dispatchers.IO) {
            database.messageDao().getPendingOutgoingForPeer(peerId).mapNotNull {
                runCatching { it.toDomain(masterKeyProvider) }.getOrNull()
            }
        }

    override suspend fun purgeExpiredMessages(nowMillis: Long): Int = withContext(Dispatchers.IO) {
        val deletedDisk = database.messageDao().deleteExpired(nowMillis)
        var deletedRam = 0
        ephemeralMessages.update { map ->
            map.mapValues { (_, list) ->
                val kept = list.filter { it.expiresAtMillis == null || it.expiresAtMillis > nowMillis }
                deletedRam += (list.size - kept.size)
                kept
            }
        }
        deletedDisk + deletedRam
    }

    override suspend fun createGroup(
        name: String,
        memberPeerIds: List<String>,
        ttlSeconds: Long
    ): GroupChat = withContext(Dispatchers.IO) {
        val local = database.identityDao().getIdentity()
            ?: error("Create local identity before creating a group.")
        val cleanName = name.trim().take(48).ifBlank { "Encrypted Group" }
        val groupId = "grp_${UUID.randomUUID().toString().replace("-", "").take(16)}"
        val keyBytes = CryptoEngine.generateRandomKey32()
        val keyFp = CryptoEngine.shortFingerprint(keyBytes)
        val groupKeyEnc = masterKeyProvider.encryptString(
            CryptoEngine.encodeBase64(keyBytes),
            "grp_key:$groupId:1"
        )
        CryptoEngine.wipeBytes(keyBytes)

        val uniqueMembers = (listOf(local.peerId) + memberPeerIds).distinct()
        val entity = GroupEntity(
            groupId = groupId,
            name = cleanName,
            creatorPeerId = local.peerId,
            memberPeerIdsCsv = uniqueMembers.joinToString(","),
            keyEpoch = 1,
            groupKeyEnc = groupKeyEnc,
            keyFingerprint = keyFp,
            createdAtMillis = System.currentTimeMillis(),
            defaultTtlSeconds = ttlSeconds
        )
        database.groupDao().upsert(entity)
        entity.toDomain()
    }

    override suspend fun getGroup(groupId: String): GroupChat? = withContext(Dispatchers.IO) {
        database.groupDao().getGroup(groupId)?.toDomain()
    }

    override suspend fun getGroupKeyBytes(groupId: String): Pair<Int, ByteArray>? =
        withContext(Dispatchers.IO) {
            val entity = database.groupDao().getGroup(groupId) ?: return@withContext null
            val key = CryptoEngine.decodeBase64(
                masterKeyProvider.decryptString(entity.groupKeyEnc, "grp_key:${entity.groupId}:${entity.keyEpoch}")
            )
            entity.keyEpoch to key
        }

    override suspend fun applyRemoteGroupKey(
        groupId: String,
        groupName: String,
        creatorPeerId: String,
        memberPeerIds: List<String>,
        epoch: Int,
        keyBytes: ByteArray
    ) = withContext(Dispatchers.IO) {
        val existing = database.groupDao().getGroup(groupId)
        if (existing != null && epoch < existing.keyEpoch) return@withContext
        val keyFp = CryptoEngine.shortFingerprint(keyBytes)
        val enc = masterKeyProvider.encryptString(
            CryptoEngine.encodeBase64(keyBytes),
            "grp_key:$groupId:$epoch"
        )
        val entity = GroupEntity(
            groupId = groupId,
            name = groupName.trim().take(48).ifBlank { "Encrypted Group" },
            creatorPeerId = creatorPeerId,
            memberPeerIdsCsv = memberPeerIds.distinct().joinToString(","),
            keyEpoch = epoch,
            groupKeyEnc = enc,
            keyFingerprint = keyFp,
            createdAtMillis = existing?.createdAtMillis ?: System.currentTimeMillis(),
            defaultTtlSeconds = existing?.defaultTtlSeconds ?: 0L
        )
        database.groupDao().upsert(entity)
    }

    override suspend fun addGroupMember(groupId: String, peerId: String): GroupChat? =
        withContext(Dispatchers.IO) {
            val existing = database.groupDao().getGroup(groupId) ?: return@withContext null
            val members = existing.memberPeerIdsCsv.split(",").filter { it.isNotBlank() }
            if (peerId in members) return@withContext existing.toDomain()
            val updated = existing.copy(memberPeerIdsCsv = (members + peerId).joinToString(","))
            database.groupDao().upsert(updated)
            updated.toDomain()
        }

    override suspend fun removeGroupMemberAndRotateKey(
        groupId: String,
        peerId: String
    ): Pair<GroupChat, ByteArray>? = withContext(Dispatchers.IO) {
        val existing = database.groupDao().getGroup(groupId) ?: return@withContext null
        val remaining = existing.memberPeerIdsCsv.split(",")
            .filter { it.isNotBlank() && it != peerId }
        val nextEpoch = existing.keyEpoch + 1
        val newGroupKey = CryptoEngine.generateRandomKey32()
        val keyFp = CryptoEngine.shortFingerprint(newGroupKey)
        val enc = masterKeyProvider.encryptString(
            CryptoEngine.encodeBase64(newGroupKey),
            "grp_key:$groupId:$nextEpoch"
        )
        val updated = existing.copy(
            memberPeerIdsCsv = remaining.joinToString(","),
            keyEpoch = nextEpoch,
            groupKeyEnc = enc,
            keyFingerprint = keyFp
        )
        database.groupDao().upsert(updated)
        updated.toDomain() to newGroupKey
    }

    override suspend fun getOrInitSessionKeys(peerId: String): Triple<Int, ByteArray, ByteArray>? =
        withContext(Dispatchers.IO) {
            val peer = database.peerDao().getPeer(peerId) ?: return@withContext null
            val sendKey = CryptoEngine.decodeBase64(
                masterKeyProvider.decryptString(peer.sendChainKeyEnc, "send_key:$peerId")
            )
            val recvKey = CryptoEngine.decodeBase64(
                masterKeyProvider.decryptString(peer.receiveChainKeyEnc, "recv_key:$peerId")
            )
            Triple(peer.sessionEpoch, sendKey, recvKey)
        }

    override suspend fun advanceSendRatchet(peerId: String): Triple<Int, Long, ByteArray>? =
        withContext(Dispatchers.IO) {
            val peer = database.peerDao().getPeer(peerId) ?: return@withContext null
            val currentChain = CryptoEngine.decodeBase64(
                masterKeyProvider.decryptString(peer.sendChainKeyEnc, "send_key:$peerId")
            )
            val (messageKey, nextChain) = CryptoEngine.ratchetStep(currentChain)
            val nextSeq = peer.txSequence + 1L
            val nextChainEnc = masterKeyProvider.encryptString(
                CryptoEngine.encodeBase64(nextChain),
                "send_key:$peerId"
            )
            CryptoEngine.wipeBytes(currentChain, nextChain)
            database.peerDao().updateSessionKeys(
                peerId = peerId,
                epoch = peer.sessionEpoch,
                sendEnc = nextChainEnc,
                recvEnc = peer.receiveChainKeyEnc,
                txSeq = nextSeq,
                rxSeq = peer.rxSequence,
                bitmap = peer.rxReplayBitmap
            )
            Triple(peer.sessionEpoch, nextSeq, messageKey)
        }

    override suspend fun advanceReceiveRatchet(peerId: String, seq: Long): ByteArray? =
        withContext(Dispatchers.IO) {
            val peer = database.peerDao().getPeer(peerId) ?: return@withContext null
            val window = ReplayWindow(peer.rxSequence, peer.rxReplayBitmap)
            if (!window.checkAndAccept(seq)) return@withContext null

            var chain = CryptoEngine.decodeBase64(
                masterKeyProvider.decryptString(peer.receiveChainKeyEnc, "recv_key:$peerId")
            )
            val steps = (seq - peer.rxSequence).coerceIn(1L, 64L)
            var messageKey = ByteArray(32)
            repeat(steps.toInt()) {
                val (mk, nextChain) = CryptoEngine.ratchetStep(chain)
                CryptoEngine.wipeBytes(chain)
                messageKey = mk
                chain = nextChain
            }
            val nextRecvEnc = masterKeyProvider.encryptString(
                CryptoEngine.encodeBase64(chain),
                "recv_key:$peerId"
            )
            CryptoEngine.wipeBytes(chain)
            database.peerDao().updateSessionKeys(
                peerId = peerId,
                epoch = peer.sessionEpoch,
                sendEnc = peer.sendChainKeyEnc,
                recvEnc = nextRecvEnc,
                txSeq = peer.txSequence,
                rxSeq = window.highestSeq,
                bitmap = window.bitmap
            )
            messageKey
        }

    override suspend fun upsertFileTransfer(record: FileTransferRecord) = withContext(Dispatchers.IO) {
        database.fileTransferDao().upsert(
            FileTransferEntity(
                transferId = record.transferId,
                peerId = record.peerId,
                peerAlias = record.peerAlias,
                fileName = record.fileName,
                mimeType = record.mimeType,
                totalBytes = record.totalBytes,
                transferredBytes = record.transferredBytes,
                totalChunks = record.totalChunks,
                completedChunks = record.completedChunks,
                sha256Hex = record.sha256Hex,
                hashVerified = record.hashVerified,
                direction = record.direction.name,
                status = record.status.name,
                errorDetail = record.errorDetail,
                localPath = record.localPath,
                createdAtMillis = record.createdAtMillis
            )
        )
    }

    override suspend fun getFileTransfer(transferId: String): FileTransferRecord? =
        withContext(Dispatchers.IO) {
            database.fileTransferDao().getById(transferId)?.toDomain()
        }

    override suspend fun addBootstrapNode(label: String, host: String, port: Int) =
        withContext(Dispatchers.IO) {
            val cleanHost = host.trim().take(253)
            require(cleanHost.isNotBlank() && port in 1..65535) { "Valid host and port required" }
            database.bootstrapNodeDao().upsert(
                BootstrapNodeEntity(
                    id = UUID.randomUUID().toString(),
                    label = label.trim().take(40).ifBlank { cleanHost },
                    host = cleanHost,
                    port = port,
                    lastQueryStatus = "Configured (not queried)"
                )
            )
        }

    override suspend fun removeBootstrapNode(id: String) = withContext(Dispatchers.IO) {
        database.bootstrapNodeDao().deleteById(id)
    }

    override suspend fun updateBootstrapNodeStatus(id: String, status: String) =
        withContext(Dispatchers.IO) {
            database.bootstrapNodeDao().updateStatus(id, status)
        }

    override suspend fun updatePrivacySettings(transform: (PrivacySettings) -> PrivacySettings) {
        settingsStore.update(transform)
    }

    override suspend fun computeStorageStats(): StorageStats = withContext(Dispatchers.IO) {
        val dbFile = context.getDatabasePath(ZeroTraceDatabase.DB_NAME)
        val receivedDir = File(context.filesDir, "received_files")
        val receivedSize = receivedDir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
        val dbSize = if (dbFile.exists()) dbFile.length() else 0L
        StorageStats(
            peerCount = database.peerDao().countPeers(),
            messageCount = database.messageDao().countAll(),
            groupCount = database.groupDao().countGroups(),
            fileTransferCount = database.fileTransferDao().countAll(),
            estimatedSizeBytes = dbSize + receivedSize,
            expiredMessageCount = database.messageDao().countExpired(System.currentTimeMillis())
        )
    }

    override suspend fun deleteAllMessagesOnly() = withContext(Dispatchers.IO) {
        database.messageDao().deleteAll()
        ephemeralMessages.value = emptyMap()
    }

    override suspend fun wipeAllLocalDataAndIdentity() = withContext(Dispatchers.IO) {
        database.messageDao().deleteAll()
        database.fileTransferDao().deleteAll()
        database.groupDao().deleteAll()
        database.peerDao().deleteAll()
        database.bootstrapNodeDao().deleteAll()
        database.identityDao().deleteAll()
        ephemeralMessages.value = emptyMap()
        connectionStates.value = emptyMap()
        settingsStore.clearAll()

        // Best-effort overwrite & removal of received local files
        val receivedDir = File(context.filesDir, "received_files")
        if (receivedDir.exists()) {
            receivedDir.walkBottomUp().forEach { file ->
                if (file.isFile) {
                    runCatching {
                        val size = file.length().coerceAtMost(4L * 1024L * 1024L).toInt()
                        if (size > 0) file.writeBytes(ByteArray(size))
                    }
                }
                runCatching { file.delete() }
            }
        }
        masterKeyProvider.destroyMasterKey()
    }

    private fun IdentityEntity.toDomain() = LocalIdentity(
        peerId = peerId,
        displayAlias = displayAlias,
        identityPublicKeyBase64 = identityPublicKeyBase64,
        ecdhPublicKeyBase64 = ecdhPublicKeyBase64,
        fingerprintHex = fingerprintHex,
        createdAtMillis = createdAtMillis,
        hardwareBackedKeystore = hardwareBackedKeystore
    )

    private fun PeerEntity.toDomain(connState: PeerConnectionState) = Peer(
        peerId = peerId,
        displayAlias = displayAlias,
        identityPublicKeyBase64 = identityPublicKeyBase64,
        ecdhPublicKeyBase64 = ecdhPublicKeyBase64,
        lastKnownHost = lastKnownHost,
        lastKnownPort = lastKnownPort,
        verificationState = runCatching {
            PeerVerificationState.valueOf(verificationState)
        }.getOrDefault(PeerVerificationState.UNVERIFIED),
        isBlocked = isBlocked,
        safetyNumber = safetyNumber,
        shortFingerprint = shortFingerprint,
        connectionState = connState,
        lastSeenAtMillis = lastSeenAtMillis,
        sessionEpoch = sessionEpoch,
        txSequence = txSequence,
        rxSequence = rxSequence
    )

    private fun MessageEntity.toDomain(keyProvider: LocalMasterKeyProvider): ChatMessage {
        val plainBody = keyProvider.decryptString(bodyEnc, "msg:$id:$conversationId")
        return ChatMessage(
            id = id,
            conversationId = conversationId,
            isGroup = isGroup,
            senderPeerId = senderPeerId,
            senderAlias = senderAlias,
            body = plainBody,
            timestampMillis = timestampMillis,
            isOutgoing = isOutgoing,
            deliveryStatus = runCatching {
                MessageDeliveryStatus.valueOf(deliveryStatus)
            }.getOrDefault(MessageDeliveryStatus.PENDING_LOCAL),
            isEdited = isEdited,
            isDeleted = isDeleted,
            expiresAtMillis = expiresAtMillis,
            sequenceNumber = sequenceNumber,
            encryptionCipher = encryptionCipher
        )
    }

    private fun GroupEntity.toDomain() = GroupChat(
        groupId = groupId,
        name = name,
        creatorPeerId = creatorPeerId,
        memberPeerIds = memberPeerIdsCsv.split(",").filter { it.isNotBlank() },
        keyEpoch = keyEpoch,
        keyFingerprint = keyFingerprint,
        createdAtMillis = createdAtMillis,
        defaultTtlSeconds = defaultTtlSeconds
    )

    private fun FileTransferEntity.toDomain() = FileTransferRecord(
        transferId = transferId,
        peerId = peerId,
        peerAlias = peerAlias,
        fileName = fileName,
        mimeType = mimeType,
        totalBytes = totalBytes,
        transferredBytes = transferredBytes,
        totalChunks = totalChunks,
        completedChunks = completedChunks,
        sha256Hex = sha256Hex,
        hashVerified = hashVerified,
        direction = runCatching { FileTransferDirection.valueOf(direction) }
            .getOrDefault(FileTransferDirection.OUTGOING),
        status = runCatching { FileTransferStatus.valueOf(status) }
            .getOrDefault(FileTransferStatus.FAILED_UNREACHABLE),
        errorDetail = errorDetail,
        localPath = localPath,
        createdAtMillis = createdAtMillis
    )

    private fun BootstrapNodeEntity.toDomain() = BootstrapNode(
        id = id,
        label = label,
        host = host,
        port = port,
        lastQueryStatus = lastQueryStatus
    )
}
