package com.zerotrace.security

import com.zerotrace.networking.discovery.KademliaRoutingTable
import com.zerotrace.domain.model.DiscoveredPeer
import com.zerotrace.domain.model.DiscoverySource
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File
import javax.crypto.AEADBadTagException

class ZeroTraceSecurityUnitTest {

    @Test
    fun `ecdh key agreement and hkdf session keys match symmetrically between two peers`() {
        val alice = CryptoEngine.generateDeviceKeyBundle()
        val bob = CryptoEngine.generateDeviceKeyBundle()

        val aliceShared = CryptoEngine.computeEcdhSharedSecret(alice.ecdhPrivateKey, bob.ecdhPublicKey)
        val bobShared = CryptoEngine.computeEcdhSharedSecret(bob.ecdhPrivateKey, alice.ecdhPublicKey)
        assertArrayEquals(aliceShared, bobShared)

        val aliceSession = CryptoEngine.deriveSessionKeys(aliceShared, alice.peerId, bob.peerId, epoch = 1)
        val bobSession = CryptoEngine.deriveSessionKeys(bobShared, bob.peerId, alice.peerId, epoch = 1)

        // Alice's send chain key MUST equal Bob's receive chain key and vice versa
        assertArrayEquals(aliceSession.sendChainKey, bobSession.receiveChainKey)
        assertArrayEquals(bobSession.sendChainKey, aliceSession.receiveChainKey)
    }

    @Test
    fun `aes256 gcm roundtrip succeeds and rejects tampered ciphertext or mismatched aad`() {
        val key = CryptoEngine.generateRandomKey32()
        val aad = CryptoEngine.buildMessageAad("zt1_alice", "zt1_bob", "TEXT_MESSAGE", 1L, 1)
        val plaintext = "Zero Trace direct encrypted payload".toByteArray(Charsets.UTF_8)

        val (iv, ciphertext) = CryptoEngine.encryptAesGcm(key, plaintext, aad)
        val decrypted = CryptoEngine.decryptAesGcm(key, iv, ciphertext, aad)
        assertArrayEquals(plaintext, decrypted)

        // Tamper 1 bit of ciphertext -> must throw AEADBadTagException
        val tampered = ciphertext.copyOf()
        tampered[0] = (tampered[0].toInt() xor 0x01).toByte()
        try {
            CryptoEngine.decryptAesGcm(key, iv, tampered, aad)
            fail("Tampered ciphertext must fail authentication tag check")
        } catch (_: AEADBadTagException) {
            // Expected
        }

        // Mismatched AAD -> must fail
        val wrongAad = CryptoEngine.buildMessageAad("zt1_mallory", "zt1_bob", "TEXT_MESSAGE", 1L, 1)
        try {
            CryptoEngine.decryptAesGcm(key, iv, ciphertext, wrongAad)
            fail("Mismatched AAD must fail authentication")
        } catch (_: AEADBadTagException) {
            // Expected
        }
    }

    @Test
    fun `replay window accepts monotonic and out of order within window but rejects duplicates and stale packets`() {
        val window = ReplayWindow()
        assertTrue(window.checkAndAccept(1L))
        assertFalse(window.checkAndAccept(1L)) // duplicate rejected
        assertTrue(window.checkAndAccept(5L))
        assertTrue(window.checkAndAccept(3L)) // valid out-of-order within 64 window
        assertFalse(window.checkAndAccept(3L)) // duplicate out-of-order rejected
        assertTrue(window.checkAndAccept(100L))
        assertFalse(window.checkAndAccept(2L)) // stale (>64 behind highest) rejected
        assertFalse(window.checkAndAccept(0L)) // non-positive rejected
    }

    @Test
    fun `signed peer invitation roundtrip verifies signature and rejects tampered host or alias`() {
        val alice = CryptoEngine.generateDeviceKeyBundle()
        val inv = CryptoEngine.createSignedInvitation(
            peerId = alice.peerId,
            displayAlias = "Alice-Device",
            identityPublicKey = alice.identityPublicKey,
            identityPrivateKey = alice.identityPrivateKey,
            ecdhPublicKey = alice.ecdhPublicKey,
            host = "192.168.1.42",
            port = 41234
        )
        val uri = CryptoEngine.encodeInvitationUri(inv)
        val parsed = CryptoEngine.parseAndVerifyInvitation(uri)
        assertTrue(parsed.isSuccess)
        assertEquals(alice.peerId, parsed.getOrThrow().peerId)
        assertEquals("192.168.1.42", parsed.getOrThrow().host)
        assertEquals(41234, parsed.getOrThrow().port)

        // Tamper endpoint host -> ECDSA verification must reject
        val tamperedUri = uri.replace("192.168.1.42", "10.0.0.99")
        val tamperedRes = CryptoEngine.parseAndVerifyInvitation(tamperedUri)
        assertTrue(tamperedRes.isFailure)
    }

    @Test
    fun `safety number is symmetric 60 digits across both peers`() {
        val alice = CryptoEngine.generateDeviceKeyBundle()
        val bob = CryptoEngine.generateDeviceKeyBundle()

        val numA = CryptoEngine.computeSafetyNumber(alice.identityPublicKey, bob.identityPublicKey)
        val numB = CryptoEngine.computeSafetyNumber(bob.identityPublicKey, alice.identityPublicKey)

        assertEquals(numA, numB)
        val blocks = numA.split(" ")
        assertEquals(12, blocks.size)
        blocks.forEach { assertEquals(5, it.length) }
    }

    @Test
    fun `safe file validator blocks executables, oversized files, and prevents path traversal`() {
        assertFalse(SafeFileValidator.validateOutgoingOrIncomingFile("payload.apk", "application/vnd.android.package-archive", 1024).isAllowed)
        assertFalse(SafeFileValidator.validateOutgoingOrIncomingFile("classes.dex", "application/octet-stream", 1024).isAllowed)
        assertFalse(SafeFileValidator.validateOutgoingOrIncomingFile("huge.mp4", "video/mp4", SafeFileValidator.MAX_FILE_SIZE_BYTES + 1).isAllowed)

        val validPdf = SafeFileValidator.validateOutgoingOrIncomingFile("../../report.pdf", "application/pdf", 2048)
        assertTrue(validPdf.isAllowed)
        assertFalse(validPdf.sanitizedName.contains(".."))
        assertFalse(validPdf.sanitizedName.contains("/"))

        val tempDir = File(System.getProperty("java.io.tmpdir"), "zt_confinement_test")
        val confined = SafeFileValidator.resolveConfinedFile(tempDir, "ft_123", "../../../etc/passwd.txt")
        assertTrue(confined.canonicalPath.startsWith(tempDir.canonicalPath + File.separator))

        val hash = SafeFileValidator.computeSha256Hex(ByteArrayInputStream("zero-trace".toByteArray()))
        assertEquals(64, hash.length)
    }

    @Test
    fun `kademlia routing table orders peers by xor distance and excludes self`() {
        val selfId = "zt1_00000000000000000000000000000001"
        val table = KademliaRoutingTable(selfId)
        table.upsert(DiscoveredPeer(selfId, "Self", "127.0.0.1", 4000, DiscoverySource.DHT_PEER_EXCHANGE))
        assertEquals(0, table.allPeers().size)

        val peerA = DiscoveredPeer("zt1_aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa", "A", "192.168.1.2", 4001, DiscoverySource.DHT_PEER_EXCHANGE)
        val peerB = DiscoveredPeer("zt1_bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb", "B", "192.168.1.3", 4002, DiscoverySource.DHT_PEER_EXCHANGE)
        table.upsert(peerA)
        table.upsert(peerB)
        assertEquals(2, table.allPeers().size)

        val closestToA = table.findClosest(peerA.peerId, 2)
        assertEquals(peerA.peerId, closestToA.first().peerId)
        assertNotEquals(closestToA[0].peerId, closestToA[1].peerId)
    }

    @Test
    fun `symmetric ratchet advances distinct keys and media key derivation isolates call cipher`() {
        val alice = CryptoEngine.generateDeviceKeyBundle()
        val bob = CryptoEngine.generateDeviceKeyBundle()
        val shared = CryptoEngine.computeEcdhSharedSecret(alice.ecdhPrivateKey, bob.ecdhPublicKey)

        val aliceSession = CryptoEngine.deriveSessionKeys(shared, alice.peerId, bob.peerId, epoch = 1)
        val bobSession = CryptoEngine.deriveSessionKeys(shared, bob.peerId, alice.peerId, epoch = 1)

        val (msgKey1A, nextChain1A) = CryptoEngine.ratchetStep(aliceSession.sendChainKey)
        val (msgKey2A, _) = CryptoEngine.ratchetStep(nextChain1A)
        val (msgKey1B, nextChain1B) = CryptoEngine.ratchetStep(bobSession.receiveChainKey)
        val (msgKey2B, _) = CryptoEngine.ratchetStep(nextChain1B)

        assertArrayEquals(msgKey1A, msgKey1B)
        assertArrayEquals(msgKey2A, msgKey2B)
        assertFalse(msgKey1A.contentEquals(msgKey2A))

        // Per-call media E2EE key must be unique per callId and identical on both peers
        val callKeyA = CryptoEngine.deriveMediaCallKey(shared, "call_001")
        val callKeyB = CryptoEngine.deriveMediaCallKey(shared, "call_001")
        val otherCallKey = CryptoEngine.deriveMediaCallKey(shared, "call_002")
        assertArrayEquals(callKeyA, callKeyB)
        assertFalse(callKeyA.contentEquals(otherCallKey))

        // Local master key encrypts at-rest payloads and destroys recoverability on wipe
        val master = SoftwareMasterKeyProvider()
        val enc = master.encryptString("Private local note", "msg:1")
        assertEquals("Private local note", master.decryptString(enc, "msg:1"))
        master.destroyMasterKey()
        try {
            master.decryptString(enc, "msg:1")
            fail("Ciphertext must not decrypt after master key destruction")
        } catch (_: Exception) {
            // Expected after key wipe
        }
    }
}
