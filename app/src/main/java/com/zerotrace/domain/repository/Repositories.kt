package com.zerotrace.domain.repository

import com.zerotrace.domain.model.BootstrapNode
import com.zerotrace.domain.model.ChatMessage
import com.zerotrace.domain.model.FileTransferRecord
import com.zerotrace.domain.model.GroupChat
import com.zerotrace.domain.model.LocalIdentity
import com.zerotrace.domain.model.MessageDeliveryStatus
import com.zerotrace.domain.model.Peer
import com.zerotrace.domain.model.PeerConnectionState
import com.zerotrace.domain.model.PeerVerificationState
import com.zerotrace.domain.model.PrivacySettings
import com.zerotrace.domain.model.SignedPeerInvitation
import com.zerotrace.domain.model.StorageStats
import kotlinx.coroutines.flow.Flow

interface ZeroTraceRepository {
    val localIdentity: Flow<LocalIdentity?>
    val peers: Flow<List<Peer>>
    val groups: Flow<List<GroupChat>>
    val fileTransfers: Flow<List<FileTransferRecord>>
    val bootstrapNodes: Flow<List<BootstrapNode>>
    val privacySettings: Flow<PrivacySettings>

    suspend fun getLocalIdentitySnapshot(): LocalIdentity?
    suspend fun getLocalPrivateKeys(): Pair<ByteArray, ByteArray>?
    suspend fun createLocalIdentity(
        displayAlias: String,
        preGeneratedBundle: com.zerotrace.security.DeviceKeyBundle? = null
    ): LocalIdentity
    suspend fun updateDisplayAlias(newAlias: String)
    suspend fun createSignedInvitation(host: String?, port: Int?): SignedPeerInvitation

    suspend fun importVerifiedInvitation(invitation: SignedPeerInvitation): Peer
    suspend fun upsertPeerEndpoint(peerId: String, host: String, port: Int)
    suspend fun getPeer(peerId: String): Peer?
    suspend fun updatePeerVerification(peerId: String, state: PeerVerificationState)
    suspend fun setPeerBlocked(peerId: String, blocked: Boolean)
    suspend fun removePeer(peerId: String)
    suspend fun updatePeerConnectionState(peerId: String, state: PeerConnectionState)
    suspend fun rotatePeerSessionKeys(peerId: String): Int
    suspend fun syncPeerSessionEpoch(peerId: String, targetEpoch: Int): Boolean

    fun observeMessages(conversationId: String): Flow<List<ChatMessage>>
    suspend fun saveMessage(message: ChatMessage, persistToDisk: Boolean = true)
    suspend fun updateMessageStatus(messageId: String, status: MessageDeliveryStatus)
    suspend fun editMessage(messageId: String, newBody: String)
    suspend fun markMessageDeleted(messageId: String)
    suspend fun getPendingOutgoingMessages(peerId: String): List<ChatMessage>
    suspend fun purgeExpiredMessages(nowMillis: Long = System.currentTimeMillis()): Int

    suspend fun createGroup(name: String, memberPeerIds: List<String>, ttlSeconds: Long = 0L): GroupChat
    suspend fun getGroup(groupId: String): GroupChat?
    suspend fun getGroupKeyBytes(groupId: String): Pair<Int, ByteArray>?
    suspend fun applyRemoteGroupKey(
        groupId: String,
        groupName: String,
        creatorPeerId: String,
        memberPeerIds: List<String>,
        epoch: Int,
        keyBytes: ByteArray
    )
    suspend fun addGroupMember(groupId: String, peerId: String): GroupChat?
    suspend fun removeGroupMemberAndRotateKey(groupId: String, peerId: String): Pair<GroupChat, ByteArray>?

    suspend fun getOrInitSessionKeys(peerId: String): Triple<Int, ByteArray, ByteArray>?
    suspend fun advanceSendRatchet(peerId: String): Triple<Int, Long, ByteArray>?
    suspend fun advanceReceiveRatchet(peerId: String, seq: Long): ByteArray?

    suspend fun upsertFileTransfer(record: FileTransferRecord)
    suspend fun getFileTransfer(transferId: String): FileTransferRecord?

    suspend fun addBootstrapNode(label: String, host: String, port: Int)
    suspend fun removeBootstrapNode(id: String)
    suspend fun updateBootstrapNodeStatus(id: String, status: String)

    suspend fun updatePrivacySettings(transform: (PrivacySettings) -> PrivacySettings)
    suspend fun computeStorageStats(): StorageStats
    suspend fun deleteAllMessagesOnly()
    suspend fun wipeAllLocalDataAndIdentity()
}
