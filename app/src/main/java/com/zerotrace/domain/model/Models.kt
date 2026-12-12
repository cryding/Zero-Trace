package com.zerotrace.domain.model

data class LocalIdentity(
    val peerId: String,
    val displayAlias: String,
    val identityPublicKeyBase64: String,
    val ecdhPublicKeyBase64: String,
    val fingerprintHex: String,
    val createdAtMillis: Long,
    val hardwareBackedKeystore: Boolean
)

enum class PeerVerificationState {
    UNVERIFIED,
    VERIFIED,
    KEY_CHANGED_WARNING
}

enum class PeerConnectionState {
    OFFLINE,
    CONNECTING,
    CONNECTED_DIRECT,
    NAT_BLOCKED_UNREACHABLE
}

data class Peer(
    val peerId: String,
    val displayAlias: String,
    val identityPublicKeyBase64: String,
    val ecdhPublicKeyBase64: String,
    val lastKnownHost: String?,
    val lastKnownPort: Int?,
    val verificationState: PeerVerificationState = PeerVerificationState.UNVERIFIED,
    val isBlocked: Boolean = false,
    val safetyNumber: String = "",
    val shortFingerprint: String = "",
    val connectionState: PeerConnectionState = PeerConnectionState.OFFLINE,
    val lastSeenAtMillis: Long = 0L,
    val sessionEpoch: Int = 1,
    val txSequence: Long = 0L,
    val rxSequence: Long = 0L
)

enum class MessageDeliveryStatus {
    PENDING_LOCAL,
    SENT_DIRECT,
    DELIVERED,
    FAILED_UNREACHABLE
}

data class ChatMessage(
    val id: String,
    val conversationId: String,
    val isGroup: Boolean,
    val senderPeerId: String,
    val senderAlias: String,
    val body: String,
    val timestampMillis: Long,
    val isOutgoing: Boolean,
    val deliveryStatus: MessageDeliveryStatus,
    val isEdited: Boolean = false,
    val isDeleted: Boolean = false,
    val expiresAtMillis: Long? = null,
    val sequenceNumber: Long = 0L,
    val encryptionCipher: String = "AES-256-GCM"
)

data class GroupChat(
    val groupId: String,
    val name: String,
    val creatorPeerId: String,
    val memberPeerIds: List<String>,
    val keyEpoch: Int,
    val keyFingerprint: String,
    val createdAtMillis: Long,
    val defaultTtlSeconds: Long = 0L
)

enum class FileTransferDirection {
    OUTGOING,
    INCOMING
}

enum class FileTransferStatus {
    PREPARING,
    OFFERING,
    TRANSFERRING,
    VERIFYING_HASH,
    COMPLETED,
    CANCELLED,
    FAILED_UNREACHABLE,
    REJECTED_UNSAFE
}

data class FileTransferRecord(
    val transferId: String,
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
    val direction: FileTransferDirection,
    val status: FileTransferStatus,
    val errorDetail: String? = null,
    val localPath: String? = null,
    val createdAtMillis: Long = System.currentTimeMillis()
)

enum class CallMediaType {
    VOICE,
    VIDEO
}

enum class CallStatus {
    IDLE,
    OUTGOING_INVITING,
    INCOMING_RINGING,
    CONNECTING_DIRECT,
    ACTIVE_E2EE,
    FAILED_NAT_UNREACHABLE,
    REJECTED,
    ENDED
}

data class ActiveCallSession(
    val callId: String,
    val peerId: String,
    val peerAlias: String,
    val mediaType: CallMediaType,
    val status: CallStatus,
    val isIncoming: Boolean,
    val isMuted: Boolean = false,
    val isSpeakerOn: Boolean = false,
    val isCameraEnabled: Boolean = false,
    val isFrontCamera: Boolean = true,
    val mediaKeyFingerprint: String = "",
    val startedAtMillis: Long? = null,
    val failureReason: String? = null
)

enum class DiscoverySource {
    MDNS_LOCAL_LAN,
    DHT_PEER_EXCHANGE,
    QR_OR_MANUAL_INVITE
}

data class DiscoveredPeer(
    val peerId: String,
    val alias: String,
    val host: String,
    val port: Int,
    val source: DiscoverySource,
    val identityPublicKeyBase64: String? = null,
    val ecdhPublicKeyBase64: String? = null,
    val discoveredAtMillis: Long = System.currentTimeMillis()
)

data class BootstrapNode(
    val id: String,
    val label: String,
    val host: String,
    val port: Int,
    val lastQueryStatus: String = "Not queried"
)

data class PrivacySettings(
    val noHistoryDefault: Boolean = false,
    val defaultTtlSeconds: Long = 0L,
    val screenshotProtectionEnabled: Boolean = false,
    val mdnsDiscoveryEnabled: Boolean = true,
    val dhtDiscoveryEnabled: Boolean = false,
    val strictVerifiedPeersOnly: Boolean = false
)

data class StorageStats(
    val peerCount: Int = 0,
    val messageCount: Int = 0,
    val groupCount: Int = 0,
    val fileTransferCount: Int = 0,
    val estimatedSizeBytes: Long = 0L,
    val expiredMessageCount: Int = 0
)

data class SignedPeerInvitation(
    val version: Int = 1,
    val peerId: String,
    val displayAlias: String,
    val identityPublicKeyBase64: String,
    val ecdhPublicKeyBase64: String,
    val host: String?,
    val port: Int?,
    val timestampMillis: Long,
    val signatureBase64: String
)
