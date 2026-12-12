package com.zerotrace.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "local_identity")
data class IdentityEntity(
    @PrimaryKey val id: Int = 1,
    val peerId: String,
    val displayAlias: String,
    val identityPublicKeyBase64: String,
    val identityPrivateKeyEnc: String,
    val ecdhPublicKeyBase64: String,
    val ecdhPrivateKeyEnc: String,
    val fingerprintHex: String,
    val createdAtMillis: Long,
    val hardwareBackedKeystore: Boolean
)

@Entity(tableName = "peers")
data class PeerEntity(
    @PrimaryKey val peerId: String,
    val displayAlias: String,
    val identityPublicKeyBase64: String,
    val ecdhPublicKeyBase64: String,
    val lastKnownHost: String?,
    val lastKnownPort: Int?,
    val verificationState: String,
    val isBlocked: Boolean,
    val safetyNumber: String,
    val shortFingerprint: String,
    val lastSeenAtMillis: Long,
    val sessionEpoch: Int,
    val sendChainKeyEnc: String,
    val receiveChainKeyEnc: String,
    val txSequence: Long,
    val rxSequence: Long,
    val rxReplayBitmap: Long
)

@Entity(
    tableName = "messages",
    indices = [
        Index(value = ["conversationId", "timestampMillis"]),
        Index(value = ["expiresAtMillis"])
    ]
)
data class MessageEntity(
    @PrimaryKey val id: String,
    val conversationId: String,
    val isGroup: Boolean,
    val senderPeerId: String,
    val senderAlias: String,
    val bodyEnc: String,
    val timestampMillis: Long,
    val isOutgoing: Boolean,
    val deliveryStatus: String,
    val isEdited: Boolean,
    val isDeleted: Boolean,
    val expiresAtMillis: Long?,
    val sequenceNumber: Long,
    val encryptionCipher: String
)

@Entity(tableName = "groups")
data class GroupEntity(
    @PrimaryKey val groupId: String,
    val name: String,
    val creatorPeerId: String,
    val memberPeerIdsCsv: String,
    val keyEpoch: Int,
    val groupKeyEnc: String,
    val keyFingerprint: String,
    val createdAtMillis: Long,
    val defaultTtlSeconds: Long
)

@Entity(tableName = "file_transfers")
data class FileTransferEntity(
    @PrimaryKey val transferId: String,
    val peerId: String,
    val peerAlias: String,
    val fileName: String,
    val mimeType: String,
    val totalBytes: Long,
    val transferredBytes: Long,
    val totalChunks: Int,
    val completedChunks: Int,
    val sha256Hex: String,
    val hashVerified: Boolean,
    val direction: String,
    val status: String,
    val errorDetail: String?,
    val localPath: String?,
    val createdAtMillis: Long
)

@Entity(tableName = "bootstrap_nodes")
data class BootstrapNodeEntity(
    @PrimaryKey val id: String,
    val label: String,
    val host: String,
    val port: Int,
    val lastQueryStatus: String
)
