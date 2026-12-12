package com.zerotrace.security

import com.zerotrace.domain.model.SignedPeerInvitation
import java.nio.ByteBuffer
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.PublicKey
import java.security.SecureRandom
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec
import java.util.Arrays
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

data class DeviceKeyBundle(
    val peerId: String,
    val identityPublicKey: ByteArray,
    val identityPrivateKey: ByteArray,
    val ecdhPublicKey: ByteArray,
    val ecdhPrivateKey: ByteArray,
    val fingerprintHex: String
)

data class SessionKeys(
    val sendChainKey: ByteArray,
    val receiveChainKey: ByteArray,
    val rootKey: ByteArray
)

data class EncryptedEnvelope(
    val ivBase64: String,
    val ciphertextBase64: String,
    val sequenceNumber: Long,
    val epoch: Int
)

/**
 * Sliding 64-packet replay protection window rejecting duplicate or stale out-of-window sequence numbers.
 */
class ReplayWindow(
    initialHighestSeq: Long = 0L,
    initialBitmap: Long = 0L
) {
    var highestSeq: Long = initialHighestSeq
        private set
    var bitmap: Long = initialBitmap
        private set

    @Synchronized
    fun checkAndAccept(seq: Long): Boolean {
        if (seq <= 0L) return false
        if (seq > highestSeq) {
            val shift = seq - highestSeq
            bitmap = if (shift >= 64L) 1L else (bitmap shl shift.toInt()) or 1L
            highestSeq = seq
            return true
        }
        val diff = highestSeq - seq
        if (diff >= 64L) return false
        val mask = 1L shl diff.toInt()
        if ((bitmap and mask) != 0L) return false
        bitmap = bitmap or mask
        return true
    }
}

/**
 * Standard JCA cryptographic engine implementing:
 * - ECDSA P-256 identity signatures
 * - ECDH P-256 key agreement + ephemeral forward secrecy
 * - RFC 5869 HKDF-SHA256 key derivation
 * - AES-256-GCM authenticated encryption with AAD
 * - Symmetric HMAC-SHA256 message ratchet
 * - Signal-style 60-digit Safety Numbers
 * - Epoch-based Group AES-256-GCM keys
 *
 * Uses only standard, independently reviewed JCA primitives (no custom crypto algorithms).
 */
object CryptoEngine {

    private const val EC_CURVE = "secp256r1"
    private const val SIGNATURE_ALG = "SHA256withECDSA"
    private const val AEAD_ALG = "AES/GCM/NoPadding"
    private const val HMAC_ALG = "HmacSHA256"
    private const val GCM_IV_BYTES = 12
    private const val GCM_TAG_BITS = 128

    private val secureRandom = SecureRandom()

    fun generateEcKeyPair(): KeyPair {
        val generator = KeyPairGenerator.getInstance("EC")
        generator.initialize(ECGenParameterSpec(EC_CURVE), secureRandom)
        return generator.generateKeyPair()
    }

    fun generateDeviceKeyBundle(): DeviceKeyBundle {
        val idPair = generateEcKeyPair()
        val ecdhPair = generateEcKeyPair()
        val idPub = idPair.public.encoded
        val peerId = derivePeerId(idPub)
        val fingerprint = sha256Hex(idPub).uppercase().chunked(4).take(8).joinToString(" ")
        return DeviceKeyBundle(
            peerId = peerId,
            identityPublicKey = idPub,
            identityPrivateKey = idPair.private.encoded,
            ecdhPublicKey = ecdhPair.public.encoded,
            ecdhPrivateKey = ecdhPair.private.encoded,
            fingerprintHex = fingerprint
        )
    }

    fun derivePeerId(identityPublicKeyBytes: ByteArray): String {
        val digest = sha256(identityPublicKeyBytes)
        val hexPrefix = digest.take(16).joinToString("") { "%02x".format(it) }
        return "zt1_$hexPrefix"
    }

    fun shortFingerprint(publicKeyBytes: ByteArray): String {
        return sha256Hex(publicKeyBytes).uppercase().take(16).chunked(4).joinToString(":")
    }

    /**
     * Generates a deterministic 60-digit Safety Number (12 groups of 5 digits) from both
     * peers' identity public keys using iterated SHA-256 over canonically sorted keys.
     */
    fun computeSafetyNumber(localIdentityPub: ByteArray, remoteIdentityPub: ByteArray): String {
        val localB64 = encodeBase64(localIdentityPub)
        val remoteB64 = encodeBase64(remoteIdentityPub)
        val first = if (localB64 <= remoteB64) localIdentityPub else remoteIdentityPub
        val second = if (localB64 <= remoteB64) remoteIdentityPub else localIdentityPub

        val combined = ByteArray(first.size + second.size).apply {
            System.arraycopy(first, 0, this, 0, first.size)
            System.arraycopy(second, 0, this, first.size, second.size)
        }

        val partA = iterativeFingerprintDigits(combined, 0x01.toByte(), 6)
        val partB = iterativeFingerprintDigits(combined, 0x02.toByte(), 6)
        return (partA + partB).joinToString(" ")
    }

    private fun iterativeFingerprintDigits(seed: ByteArray, domain: Byte, groups: Int): List<String> {
        val md = MessageDigest.getInstance("SHA-256")
        var state = ByteArray(seed.size + 1).apply {
            this[0] = domain
            System.arraycopy(seed, 0, this, 1, seed.size)
        }
        repeat(5200) {
            md.reset()
            md.update(state)
            md.update(seed)
            state = md.digest()
        }
        val result = mutableListOf<String>()
        for (i in 0 until groups) {
            val offset = (i * 5) % (state.size - 4)
            val raw = ((state[offset].toLong() and 0xFF) shl 32) or
                ((state[offset + 1].toLong() and 0xFF) shl 24) or
                ((state[offset + 2].toLong() and 0xFF) shl 16) or
                ((state[offset + 3].toLong() and 0xFF) shl 8) or
                (state[offset + 4].toLong() and 0xFF)
            val fiveDigit = (raw % 100_000L).toInt()
            result.add("%05d".format(fiveDigit))
        }
        return result
    }

    fun signBytes(data: ByteArray, privateKeyBytes: ByteArray): ByteArray {
        val keySpec = PKCS8EncodedKeySpec(privateKeyBytes)
        val privateKey: PrivateKey = KeyFactory.getInstance("EC").generatePrivate(keySpec)
        val signature = Signature.getInstance(SIGNATURE_ALG)
        signature.initSign(privateKey, secureRandom)
        signature.update(data)
        return signature.sign()
    }

    fun verifySignature(data: ByteArray, signatureBytes: ByteArray, publicKeyBytes: ByteArray): Boolean {
        return runCatching {
            val keySpec = X509EncodedKeySpec(publicKeyBytes)
            val publicKey: PublicKey = KeyFactory.getInstance("EC").generatePublic(keySpec)
            val signature = Signature.getInstance(SIGNATURE_ALG)
            signature.initVerify(publicKey)
            signature.update(data)
            signature.verify(signatureBytes)
        }.getOrDefault(false)
    }

    fun computeEcdhSharedSecret(localPrivateKeyBytes: ByteArray, remotePublicKeyBytes: ByteArray): ByteArray {
        val keyFactory = KeyFactory.getInstance("EC")
        val privateKey = keyFactory.generatePrivate(PKCS8EncodedKeySpec(localPrivateKeyBytes))
        val publicKey = keyFactory.generatePublic(X509EncodedKeySpec(remotePublicKeyBytes))
        val agreement = KeyAgreement.getInstance("ECDH")
        agreement.init(privateKey)
        agreement.doPhase(publicKey, true)
        return agreement.generateSecret()
    }

    /**
     * RFC 5869 HKDF-SHA256 implementation using standard JCA HmacSHA256.
     */
    fun hkdfSha256(ikm: ByteArray, salt: ByteArray, info: ByteArray, length: Int): ByteArray {
        val effectiveSalt = if (salt.isEmpty()) ByteArray(32) else salt
        val prk = hmacSha256(effectiveSalt, ikm)
        val result = ByteArray(length)
        var t = ByteArray(0)
        var offset = 0
        var counter = 1
        while (offset < length) {
            val mac = Mac.getInstance(HMAC_ALG)
            mac.init(SecretKeySpec(prk, HMAC_ALG))
            mac.update(t)
            mac.update(info)
            mac.update(counter.toByte())
            t = mac.doFinal()
            val toCopy = minOf(t.size, length - offset)
            System.arraycopy(t, 0, result, offset, toCopy)
            offset += toCopy
            counter++
        }
        Arrays.fill(prk, 0)
        return result
    }

    fun deriveSessionKeys(
        sharedSecret: ByteArray,
        localPeerId: String,
        remotePeerId: String,
        epoch: Int
    ): SessionKeys {
        val orderedIds = if (localPeerId <= remotePeerId) {
            "$localPeerId|$remotePeerId"
        } else {
            "$remotePeerId|$localPeerId"
        }
        val salt = sha256("zt-session-salt-v1|$orderedIds|$epoch".toByteArray(Charsets.UTF_8))
        val keyMaterial = hkdfSha256(
            ikm = sharedSecret,
            salt = salt,
            info = "zero-trace-v1-session-keys".toByteArray(Charsets.UTF_8),
            length = 96
        )
        val keyA = keyMaterial.copyOfRange(0, 32)
        val keyB = keyMaterial.copyOfRange(32, 64)
        val root = keyMaterial.copyOfRange(64, 96)
        Arrays.fill(keyMaterial, 0)

        return if (localPeerId <= remotePeerId) {
            SessionKeys(sendChainKey = keyA, receiveChainKey = keyB, rootKey = root)
        } else {
            SessionKeys(sendChainKey = keyB, receiveChainKey = keyA, rootKey = root)
        }
    }

    /**
     * Advances symmetric ratchet chain: returns Pair(messageKey, nextChainKey).
     */
    fun ratchetStep(chainKey: ByteArray): Pair<ByteArray, ByteArray> {
        val messageKey = hmacSha256(chainKey, byteArrayOf(0x01))
        val nextChainKey = hmacSha256(chainKey, byteArrayOf(0x02))
        return messageKey to nextChainKey
    }

    /**
     * Derives a dedicated per-call 256-bit E2EE media key so voice/video encryption does not rely
     * solely on transport-layer DTLS.
     */
    fun deriveMediaCallKey(sharedSecret: ByteArray, callId: String): ByteArray {
        return hkdfSha256(
            ikm = sharedSecret,
            salt = sha256("zt-media-call-$callId".toByteArray(Charsets.UTF_8)),
            info = "zero-trace-v1-media-e2ee".toByteArray(Charsets.UTF_8),
            length = 32
        )
    }

    fun generateRandomKey32(): ByteArray = ByteArray(32).also { secureRandom.nextBytes(it) }

    fun encryptAesGcm(
        key32: ByteArray,
        plaintext: ByteArray,
        aad: ByteArray
    ): Pair<ByteArray, ByteArray> {
        require(key32.size == 32) { "AES-256 key must be 32 bytes" }
        val iv = ByteArray(GCM_IV_BYTES).also { secureRandom.nextBytes(it) }
        val cipher = Cipher.getInstance(AEAD_ALG)
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key32, "AES"), GCMParameterSpec(GCM_TAG_BITS, iv))
        if (aad.isNotEmpty()) {
            cipher.updateAAD(aad)
        }
        val ciphertext = cipher.doFinal(plaintext)
        return iv to ciphertext
    }

    fun decryptAesGcm(
        key32: ByteArray,
        iv: ByteArray,
        ciphertext: ByteArray,
        aad: ByteArray
    ): ByteArray {
        require(key32.size == 32) { "AES-256 key must be 32 bytes" }
        require(iv.size == GCM_IV_BYTES) { "Invalid GCM IV size" }
        val cipher = Cipher.getInstance(AEAD_ALG)
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key32, "AES"), GCMParameterSpec(GCM_TAG_BITS, iv))
        if (aad.isNotEmpty()) {
            cipher.updateAAD(aad)
        }
        return cipher.doFinal(ciphertext)
    }

    fun buildMessageAad(
        senderPeerId: String,
        recipientOrGroupId: String,
        messageType: String,
        sequenceNumber: Long,
        epoch: Int
    ): ByteArray {
        val text = "zt1|$senderPeerId|$recipientOrGroupId|$messageType|$sequenceNumber|$epoch"
        return text.toByteArray(Charsets.UTF_8)
    }

    fun createSignedInvitation(
        peerId: String,
        displayAlias: String,
        identityPublicKey: ByteArray,
        identityPrivateKey: ByteArray,
        ecdhPublicKey: ByteArray,
        host: String?,
        port: Int?,
        timestampMillis: Long = System.currentTimeMillis()
    ): SignedPeerInvitation {
        val ikB64 = encodeBase64(identityPublicKey)
        val ekB64 = encodeBase64(ecdhPublicKey)
        val canonical = canonicalInviteString(1, peerId, displayAlias, ikB64, ekB64, host, port, timestampMillis)
        val sig = signBytes(canonical.toByteArray(Charsets.UTF_8), identityPrivateKey)
        return SignedPeerInvitation(
            version = 1,
            peerId = peerId,
            displayAlias = displayAlias,
            identityPublicKeyBase64 = ikB64,
            ecdhPublicKeyBase64 = ekB64,
            host = host,
            port = port,
            timestampMillis = timestampMillis,
            signatureBase64 = encodeBase64(sig)
        )
    }

    fun encodeInvitationUri(inv: SignedPeerInvitation): String {
        val builder = StringBuilder("zerotrace://invite?v=${inv.version}")
            .append("&pid=").append(urlEncode(inv.peerId))
            .append("&alias=").append(urlEncode(inv.displayAlias))
            .append("&ik=").append(urlEncode(inv.identityPublicKeyBase64))
            .append("&ek=").append(urlEncode(inv.ecdhPublicKeyBase64))
            .append("&ts=").append(inv.timestampMillis)
            .append("&sig=").append(urlEncode(inv.signatureBase64))
        if (!inv.host.isNullOrBlank() && inv.port != null && inv.port in 1..65535) {
            builder.append("&host=").append(urlEncode(inv.host))
            builder.append("&port=").append(inv.port)
        }
        return builder.toString()
    }

    fun parseAndVerifyInvitation(rawUri: String): Result<SignedPeerInvitation> {
        return runCatching {
            val trimmed = rawUri.trim()
            require(trimmed.startsWith("zerotrace://invite?")) {
                "Invalid invitation link scheme. Expected zerotrace://invite"
            }
            val query = trimmed.substringAfter("?")
            val params = query.split("&").mapNotNull { part ->
                val idx = part.indexOf('=')
                if (idx <= 0) null
                else urlDecode(part.substring(0, idx)) to urlDecode(part.substring(idx + 1))
            }.toMap()

            val version = params["v"]?.toIntOrNull() ?: error("Missing protocol version")
            require(version == 1) { "Unsupported invitation version: $version" }
            val peerId = params["pid"]?.takeIf { it.startsWith("zt1_") && it.length == 36 }
                ?: error("Malformed Peer ID")
            val alias = params["alias"]?.trim()?.take(48)?.ifBlank { "Peer" } ?: "Peer"
            val ikB64 = params["ik"] ?: error("Missing identity public key")
            val ekB64 = params["ek"] ?: error("Missing ECDH public key")
            val ts = params["ts"]?.toLongOrNull() ?: error("Missing timestamp")
            val sigB64 = params["sig"] ?: error("Missing cryptographic signature")
            val host = params["host"]?.takeIf { it.isNotBlank() && it.length <= 253 }
            val port = params["port"]?.toIntOrNull()?.takeIf { it in 1..65535 }

            val ikBytes = decodeBase64(ikB64)
            val ekBytes = decodeBase64(ekB64)
            require(ekBytes.isNotEmpty()) { "Invalid ECDH key" }

            val expectedPeerId = derivePeerId(ikBytes)
            require(expectedPeerId == peerId) {
                "Cryptographic Peer ID mismatch: public key does not match claimed Peer ID"
            }

            val canonical = canonicalInviteString(version, peerId, alias, ikB64, ekB64, host, port, ts)
            val sigBytes = decodeBase64(sigB64)
            require(verifySignature(canonical.toByteArray(Charsets.UTF_8), sigBytes, ikBytes)) {
                "Invalid invitation signature: invitation may have been tampered with"
            }

            SignedPeerInvitation(
                version = version,
                peerId = peerId,
                displayAlias = alias,
                identityPublicKeyBase64 = ikB64,
                ecdhPublicKeyBase64 = ekB64,
                host = host,
                port = port,
                timestampMillis = ts,
                signatureBase64 = sigB64
            )
        }
    }

    private fun canonicalInviteString(
        version: Int,
        peerId: String,
        alias: String,
        ikB64: String,
        ekB64: String,
        host: String?,
        port: Int?,
        ts: Long
    ): String = "v=$version|pid=$peerId|alias=$alias|ik=$ikB64|ek=$ekB64|host=${host.orEmpty()}|port=${port ?: 0}|ts=$ts"

    fun hmacSha256(key: ByteArray, data: ByteArray): ByteArray {
        val mac = Mac.getInstance(HMAC_ALG)
        mac.init(SecretKeySpec(key, HMAC_ALG))
        return mac.doFinal(data)
    }

    fun sha256(data: ByteArray): ByteArray {
        return MessageDigest.getInstance("SHA-256").digest(data)
    }

    fun sha256Hex(data: ByteArray): String {
        return sha256(data).joinToString("") { "%02x".format(it) }
    }

    private const val BASE64_ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"
    private val base64DecodeTable = IntArray(128) { -1 }.apply {
        for (i in BASE64_ALPHABET.indices) {
            this[BASE64_ALPHABET[i].code] = i
        }
    }

    fun encodeBase64(bytes: ByteArray): String {
        if (bytes.isEmpty()) return ""
        val out = StringBuilder(((bytes.size + 2) / 3) * 4)
        var i = 0
        while (i < bytes.size) {
            val b0 = bytes[i].toInt() and 0xFF
            val hasB1 = i + 1 < bytes.size
            val hasB2 = i + 2 < bytes.size
            val b1 = if (hasB1) bytes[i + 1].toInt() and 0xFF else 0
            val b2 = if (hasB2) bytes[i + 2].toInt() and 0xFF else 0

            val triple = (b0 shl 16) or (b1 shl 8) or b2
            out.append(BASE64_ALPHABET[(triple ushr 18) and 0x3F])
            out.append(BASE64_ALPHABET[(triple ushr 12) and 0x3F])
            out.append(if (hasB1) BASE64_ALPHABET[(triple ushr 6) and 0x3F] else '=')
            out.append(if (hasB2) BASE64_ALPHABET[triple and 0x3F] else '=')
            i += 3
        }
        return out.toString()
    }

    fun decodeBase64(str: String): ByteArray {
        val clean = str.filterNot { it.isWhitespace() }
        if (clean.isEmpty()) return ByteArray(0)
        require(clean.length % 4 == 0) { "Invalid Base64 length" }
        var padding = 0
        if (clean.endsWith("==")) padding = 2
        else if (clean.endsWith("=")) padding = 1

        val outLen = (clean.length / 4) * 3 - padding
        val out = ByteArray(outLen)
        var outIdx = 0
        var i = 0
        while (i < clean.length) {
            val c0 = decodeBase64Char(clean[i])
            val c1 = decodeBase64Char(clean[i + 1])
            val c2 = if (clean[i + 2] == '=') 0 else decodeBase64Char(clean[i + 2])
            val c3 = if (clean[i + 3] == '=') 0 else decodeBase64Char(clean[i + 3])
            val triple = (c0 shl 18) or (c1 shl 12) or (c2 shl 6) or c3
            if (outIdx < outLen) out[outIdx++] = ((triple ushr 16) and 0xFF).toByte()
            if (outIdx < outLen) out[outIdx++] = ((triple ushr 8) and 0xFF).toByte()
            if (outIdx < outLen) out[outIdx++] = (triple and 0xFF).toByte()
            i += 4
        }
        return out
    }

    private fun decodeBase64Char(ch: Char): Int {
        val code = ch.code
        if (code >= 128) throw IllegalArgumentException("Invalid Base64 character")
        val value = base64DecodeTable[code]
        if (value < 0) throw IllegalArgumentException("Invalid Base64 character")
        return value
    }

    fun wipeBytes(vararg arrays: ByteArray) {
        arrays.forEach { Arrays.fill(it, 0.toByte()) }
    }

    fun intToBytes(value: Int): ByteArray = ByteBuffer.allocate(4).putInt(value).array()

    private fun urlEncode(value: String): String = java.net.URLEncoder.encode(value, "UTF-8")

    private fun urlDecode(value: String): String = java.net.URLDecoder.decode(value, "UTF-8")
}
