package com.zerotrace.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.zerotrace.data.local.PrivacySettingsStore
import com.zerotrace.data.local.ZeroTraceDatabase
import com.zerotrace.data.repository.ZeroTraceRepositoryImpl
import com.zerotrace.domain.model.ChatMessage
import com.zerotrace.domain.model.MessageDeliveryStatus
import com.zerotrace.security.CryptoEngine
import com.zerotrace.security.SoftwareMasterKeyProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class EncryptedRepositoryRobolectricTest {

    private lateinit var context: Context
    private lateinit var db: ZeroTraceDatabase
    private lateinit var masterKey: SoftwareMasterKeyProvider
    private lateinit var repository: ZeroTraceRepositoryImpl

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, ZeroTraceDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        masterKey = SoftwareMasterKeyProvider()
        repository = ZeroTraceRepositoryImpl(
            context = context,
            database = db,
            masterKeyProvider = masterKey,
            settingsStore = PrivacySettingsStore(context)
        )
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `messages are encrypted before writing to room and decrypted on read`() = runTest {
        val local = repository.createLocalIdentity("Alice")
        val remoteBundle = CryptoEngine.generateDeviceKeyBundle()
        val invite = CryptoEngine.createSignedInvitation(
            peerId = remoteBundle.peerId,
            displayAlias = "Bob",
            identityPublicKey = remoteBundle.identityPublicKey,
            identityPrivateKey = remoteBundle.identityPrivateKey,
            ecdhPublicKey = remoteBundle.ecdhPublicKey,
            host = "192.168.1.50",
            port = 45000
        )
        val peer = repository.importVerifiedInvitation(invite)

        val secretText = "Top secret decentralized message 12345"
        repository.saveMessage(
            ChatMessage(
                id = "m1",
                conversationId = peer.peerId,
                isGroup = false,
                senderPeerId = local.peerId,
                senderAlias = local.displayAlias,
                body = secretText,
                timestampMillis = 1000L,
                isOutgoing = true,
                deliveryStatus = MessageDeliveryStatus.PENDING_LOCAL
            ),
            persistToDisk = true
        )

        // Verify raw SQLite entity does NOT store plaintext
        val rawEntity = db.messageDao().getById("m1")!!
        assertNotEquals(secretText, rawEntity.bodyEnc)
        assertFalse(rawEntity.bodyEnc.contains("Top secret"))

        // Verify repository decrypts transparently for UI
        val observed = repository.observeMessages(peer.peerId).first()
        assertEquals(1, observed.size)
        assertEquals(secretText, observed.first().body)
    }

    @Test
    fun `group member removal immediately increments epoch and rotates group key`() = runTest {
        repository.createLocalIdentity("Creator")
        val peerBundle = CryptoEngine.generateDeviceKeyBundle()
        val inv = CryptoEngine.createSignedInvitation(
            peerId = peerBundle.peerId,
            displayAlias = "Member1",
            identityPublicKey = peerBundle.identityPublicKey,
            identityPrivateKey = peerBundle.identityPrivateKey,
            ecdhPublicKey = peerBundle.ecdhPublicKey,
            host = "192.168.1.88",
            port = 41000
        )
        val peer = repository.importVerifiedInvitation(inv)

        val group = repository.createGroup("CoreOps", listOf(peer.peerId))
        val (epoch1, key1) = repository.getGroupKeyBytes(group.groupId)!!
        assertEquals(1, epoch1)

        val (updatedGroup, key2) = repository.removeGroupMemberAndRotateKey(group.groupId, peer.peerId)!!
        assertEquals(2, updatedGroup.keyEpoch)
        assertFalse(peer.peerId in updatedGroup.memberPeerIds)
        assertFalse(key1.contentEquals(key2))
        assertNotEquals(group.keyFingerprint, updatedGroup.keyFingerprint)
    }

    @Test
    fun `expired temporary messages purge cleanly and emergency wipe destroys identity and data`() = runTest {
        val local = repository.createLocalIdentity("EphemeralUser")
        repository.saveMessage(
            ChatMessage(
                id = "exp1",
                conversationId = "peer_x",
                isGroup = false,
                senderPeerId = local.peerId,
                senderAlias = local.displayAlias,
                body = "Burn after 5s",
                timestampMillis = 1000L,
                isOutgoing = true,
                deliveryStatus = MessageDeliveryStatus.PENDING_LOCAL,
                expiresAtMillis = 5000L
            ),
            persistToDisk = true
        )
        val purged = repository.purgeExpiredMessages(nowMillis = 6000L)
        assertEquals(1, purged)
        assertTrue(repository.observeMessages("peer_x").first().isEmpty())

        repository.wipeAllLocalDataAndIdentity()
        assertNull(repository.getLocalIdentitySnapshot())
    }
}
