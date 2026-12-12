package com.zerotrace.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface IdentityDao {
    @Query("SELECT * FROM local_identity WHERE id = 1")
    fun observeIdentity(): Flow<IdentityEntity?>

    @Query("SELECT * FROM local_identity WHERE id = 1")
    suspend fun getIdentity(): IdentityEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: IdentityEntity)

    @Query("UPDATE local_identity SET displayAlias = :alias WHERE id = 1")
    suspend fun updateAlias(alias: String)

    @Query("DELETE FROM local_identity")
    suspend fun deleteAll()
}

@Dao
interface PeerDao {
    @Query("SELECT * FROM peers ORDER BY lastSeenAtMillis DESC, displayAlias ASC")
    fun observeAllPeers(): Flow<List<PeerEntity>>

    @Query("SELECT * FROM peers WHERE peerId = :peerId")
    suspend fun getPeer(peerId: String): PeerEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: PeerEntity)

    @Query("UPDATE peers SET verificationState = :state WHERE peerId = :peerId")
    suspend fun updateVerification(peerId: String, state: String)

    @Query("UPDATE peers SET isBlocked = :blocked WHERE peerId = :peerId")
    suspend fun updateBlocked(peerId: String, blocked: Boolean)

    @Query("UPDATE peers SET lastKnownHost = :host, lastKnownPort = :port, lastSeenAtMillis = :seenAt WHERE peerId = :peerId")
    suspend fun updateEndpoint(peerId: String, host: String, port: Int, seenAt: Long)

    @Query("UPDATE peers SET sessionEpoch = :epoch, sendChainKeyEnc = :sendEnc, receiveChainKeyEnc = :recvEnc, txSequence = :txSeq, rxSequence = :rxSeq, rxReplayBitmap = :bitmap WHERE peerId = :peerId")
    suspend fun updateSessionKeys(
        peerId: String,
        epoch: Int,
        sendEnc: String,
        recvEnc: String,
        txSeq: Long,
        rxSeq: Long,
        bitmap: Long
    )

    @Query("DELETE FROM peers WHERE peerId = :peerId")
    suspend fun deletePeer(peerId: String)

    @Query("SELECT COUNT(*) FROM peers")
    suspend fun countPeers(): Int

    @Query("DELETE FROM peers")
    suspend fun deleteAll()
}

@Dao
interface MessageDao {
    @Query("SELECT * FROM messages WHERE conversationId = :conversationId ORDER BY timestampMillis ASC")
    fun observeMessages(conversationId: String): Flow<List<MessageEntity>>

    @Query("SELECT * FROM messages WHERE id = :id")
    suspend fun getById(id: String): MessageEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: MessageEntity)

    @Query("UPDATE messages SET deliveryStatus = :status WHERE id = :id")
    suspend fun updateStatus(id: String, status: String)

    @Query("UPDATE messages SET bodyEnc = :bodyEnc, isEdited = 1 WHERE id = :id")
    suspend fun updateEditedBody(id: String, bodyEnc: String)

    @Query("UPDATE messages SET bodyEnc = :deletedBodyEnc, isDeleted = 1 WHERE id = :id")
    suspend fun markDeleted(id: String, deletedBodyEnc: String)

    @Query("SELECT * FROM messages WHERE conversationId = :peerId AND isOutgoing = 1 AND isGroup = 0 AND (deliveryStatus = 'PENDING_LOCAL' OR deliveryStatus = 'FAILED_UNREACHABLE') ORDER BY timestampMillis ASC")
    suspend fun getPendingOutgoingForPeer(peerId: String): List<MessageEntity>

    @Query("DELETE FROM messages WHERE expiresAtMillis IS NOT NULL AND expiresAtMillis <= :nowMillis")
    suspend fun deleteExpired(nowMillis: Long): Int

    @Query("SELECT COUNT(*) FROM messages WHERE expiresAtMillis IS NOT NULL AND expiresAtMillis <= :nowMillis")
    suspend fun countExpired(nowMillis: Long): Int

    @Query("SELECT COUNT(*) FROM messages")
    suspend fun countAll(): Int

    @Query("DELETE FROM messages WHERE conversationId = :conversationId")
    suspend fun deleteByConversation(conversationId: String)

    @Query("DELETE FROM messages")
    suspend fun deleteAll()
}

@Dao
interface GroupDao {
    @Query("SELECT * FROM groups ORDER BY createdAtMillis DESC")
    fun observeGroups(): Flow<List<GroupEntity>>

    @Query("SELECT * FROM groups WHERE groupId = :groupId")
    suspend fun getGroup(groupId: String): GroupEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: GroupEntity)

    @Query("SELECT COUNT(*) FROM groups")
    suspend fun countGroups(): Int

    @Query("DELETE FROM groups")
    suspend fun deleteAll()
}

@Dao
interface FileTransferDao {
    @Query("SELECT * FROM file_transfers ORDER BY createdAtMillis DESC")
    fun observeAll(): Flow<List<FileTransferEntity>>

    @Query("SELECT * FROM file_transfers WHERE transferId = :transferId")
    suspend fun getById(transferId: String): FileTransferEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: FileTransferEntity)

    @Query("SELECT COUNT(*) FROM file_transfers")
    suspend fun countAll(): Int

    @Query("DELETE FROM file_transfers")
    suspend fun deleteAll()
}

@Dao
interface BootstrapNodeDao {
    @Query("SELECT * FROM bootstrap_nodes ORDER BY label ASC")
    fun observeAll(): Flow<List<BootstrapNodeEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: BootstrapNodeEntity)

    @Query("UPDATE bootstrap_nodes SET lastQueryStatus = :status WHERE id = :id")
    suspend fun updateStatus(id: String, status: String)

    @Query("DELETE FROM bootstrap_nodes WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM bootstrap_nodes")
    suspend fun deleteAll()
}
