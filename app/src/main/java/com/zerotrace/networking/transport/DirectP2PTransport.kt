package com.zerotrace.networking.transport

import com.zerotrace.domain.model.LocalIdentity
import com.zerotrace.domain.model.Peer
import com.zerotrace.security.CryptoEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap

data class InboundWireFrame(
    val senderPeerId: String,
    val remoteHost: String,
    val type: String,
    val payload: JSONObject
)

/**
 * Direct peer-to-peer encrypted TCP transport.
 *
 * Security design:
 * - Zero central relay, zero TURN/SFU fallback.
 * - Every TCP connection performs a mutually authenticated ephemeral ECDH + ECDSA handshake
 *   deriving unique per-connection AES-256-GCM transport keys via HKDF-SHA256.
 * - Strict 128 KB frame cap prevents memory-exhaustion DoS attacks.
 * - Blocked peers are rejected immediately before session establishment.
 */
class DirectP2PTransport(
    private val lookupLocalIdentity: suspend () -> LocalIdentity?,
    private val lookupLocalPrivateKeys: suspend () -> Pair<ByteArray, ByteArray>?,
    private val buildLocalSignedInvitationUri: suspend () -> String?,
    private val lookupPeer: suspend (String) -> Peer?,
    private val onPeerConnected: suspend (peerId: String, host: String) -> Unit,
    private val onPeerDisconnected: suspend (peerId: String) -> Unit,
    private val onInboundFrame: suspend (InboundWireFrame) -> Unit
) {

    private var serverSocket: ServerSocket? = null
    private var acceptJob: Job? = null
    private val activeConnections = ConcurrentHashMap<String, PeerChannel>()

    private val _listeningPort = MutableStateFlow<Int?>(null)
    val listeningPort: StateFlow<Int?> = _listeningPort.asStateFlow()

    private val _localLanAddress = MutableStateFlow<String?>(null)
    val localLanAddress: StateFlow<String?> = _localLanAddress.asStateFlow()

    private val _activePeerCount = MutableStateFlow(0)
    val activePeerCount: StateFlow<Int> = _activePeerCount.asStateFlow()

    private class PeerChannel(
        val peerId: String,
        val socket: Socket,
        val output: DataOutputStream,
        val sendKey: ByteArray,
        val recvKey: ByteArray,
        var txCounter: Long = 0L
    ) {
        @Synchronized
        fun sendEncryptedFrame(localPeerId: String, type: String, payload: JSONObject) {
            txCounter += 1L
            val wrapper = JSONObject().apply {
                put("type", type)
                put("payload", payload)
            }.toString().toByteArray(Charsets.UTF_8)
            val aad = CryptoEngine.buildMessageAad(localPeerId, peerId, "wire", txCounter, 1)
            val (iv, ct) = CryptoEngine.encryptAesGcm(sendKey, wrapper, aad)
            val frameJson = JSONObject().apply {
                put("seq", txCounter)
                put("iv", CryptoEngine.encodeBase64(iv))
                put("ct", CryptoEngine.encodeBase64(ct))
            }.toString().toByteArray(Charsets.UTF_8)
            require(frameJson.size <= MAX_FRAME_BYTES) { "Wire frame exceeds safety limit" }
            output.writeInt(frameJson.size)
            output.write(frameJson)
            output.flush()
        }

        fun closeQuietly() {
            CryptoEngine.wipeBytes(sendKey, recvKey)
            runCatching { socket.close() }
        }
    }

    fun startServer(scope: CoroutineScope) {
        stopServer()
        _localLanAddress.value = detectLocalLanIpv4()
        acceptJob = scope.launch(Dispatchers.IO) {
            val server = runCatching { ServerSocket(0) }.getOrNull() ?: return@launch
            serverSocket = server
            _listeningPort.value = server.localPort
            while (isActive && !server.isClosed) {
                val client = runCatching { server.accept() }.getOrNull() ?: break
                launch(Dispatchers.IO) {
                    handleIncomingSocket(client, scope)
                }
            }
        }
    }

    fun stopServer() {
        acceptJob?.cancel()
        acceptJob = null
        runCatching { serverSocket?.close() }
        serverSocket = null
        activeConnections.values.forEach { it.closeQuietly() }
        activeConnections.clear()
        _listeningPort.value = null
        _activePeerCount.value = 0
    }

    fun isPeerConnected(peerId: String): Boolean = activeConnections.containsKey(peerId)

    suspend fun connectDirect(scope: CoroutineScope, peer: Peer): Result<Unit> = withContext(Dispatchers.IO) {
        if (peer.isBlocked) {
            return@withContext Result.failure(IllegalStateException("Peer is blocked."))
        }
        if (activeConnections.containsKey(peer.peerId)) {
            return@withContext Result.success(Unit)
        }
        val host = peer.lastKnownHost?.takeIf { it.isNotBlank() }
            ?: return@withContext Result.failure(
                IllegalStateException("No direct IP/host known for ${peer.displayAlias}. Share a fresh QR invitation or discover on LAN.")
            )
        val port = peer.lastKnownPort?.takeIf { it in 1..65535 }
            ?: return@withContext Result.failure(
                IllegalStateException("No direct TCP port known for ${peer.displayAlias}.")
            )

        val local = lookupLocalIdentity()
            ?: return@withContext Result.failure(IllegalStateException("Local identity missing"))
        val (idPriv, _) = lookupLocalPrivateKeys()
            ?: return@withContext Result.failure(IllegalStateException("Local private key unavailable"))

        var socket: Socket? = null
        try {
            socket = Socket()
            socket.connect(InetSocketAddress(host, port), CONNECT_TIMEOUT_MS)
            socket.soTimeout = HANDSHAKE_TIMEOUT_MS

            val input = DataInputStream(socket.getInputStream())
            val output = DataOutputStream(socket.getOutputStream())

            // Ephemeral ECDH handshake signed with long-term ECDSA identity key
            val ephemeralPair = CryptoEngine.generateEcKeyPair()
            val ephPubB64 = CryptoEngine.encodeBase64(ephemeralPair.public.encoded)
            val ts = System.currentTimeMillis()
            val transcript = "HELLO|${local.peerId}|${peer.peerId}|$ephPubB64|$ts"
            val sigB64 = CryptoEngine.encodeBase64(
                CryptoEngine.signBytes(transcript.toByteArray(Charsets.UTF_8), idPriv)
            )
            writeRawFrame(
                output,
                JSONObject().apply {
                    put("type", "HELLO")
                    put("peerId", local.peerId)
                    put("targetPeerId", peer.peerId)
                    put("ephPub", ephPubB64)
                    put("ts", ts)
                    put("sig", sigB64)
                }
            )

            val ack = readRawFrame(input)
            require(ack.optString("type") == "HELLO_ACK") { "Handshake rejected by remote peer" }
            val remotePeerId = ack.optString("peerId")
            require(remotePeerId == peer.peerId) { "Remote Peer ID mismatch during handshake" }
            val remoteEphB64 = ack.optString("ephPub")
            val remoteTs = ack.optLong("ts")
            val remoteSigB64 = ack.optString("sig")
            val remoteTranscript = "HELLO_ACK|$remotePeerId|${local.peerId}|$remoteEphB64|$remoteTs"
            val valid = CryptoEngine.verifySignature(
                remoteTranscript.toByteArray(Charsets.UTF_8),
                CryptoEngine.decodeBase64(remoteSigB64),
                CryptoEngine.decodeBase64(peer.identityPublicKeyBase64)
            )
            require(valid) { "Cryptographic identity verification failed during handshake" }

            val shared = CryptoEngine.computeEcdhSharedSecret(
                ephemeralPair.private.encoded,
                CryptoEngine.decodeBase64(remoteEphB64)
            )
            val keys = CryptoEngine.deriveSessionKeys(shared, local.peerId, peer.peerId, 1)
            CryptoEngine.wipeBytes(shared, keys.rootKey)

            socket.soTimeout = 0
            val channel = PeerChannel(
                peerId = peer.peerId,
                socket = socket,
                output = output,
                sendKey = keys.sendChainKey,
                recvKey = keys.receiveChainKey
            )
            activeConnections[peer.peerId]?.closeQuietly()
            activeConnections[peer.peerId] = channel
            _activePeerCount.value = activeConnections.size
            onPeerConnected(peer.peerId, host)

            scope.launch(Dispatchers.IO) {
                readLoop(channel, input, local.peerId, host)
            }
            Result.success(Unit)
        } catch (e: Exception) {
            runCatching { socket?.close() }
            Result.failure(
                IllegalStateException(
                    "Direct P2P connection to $host:$port failed (${e.message ?: "timeout/NAT blocked"}). No central relay fallback is used."
                )
            )
        } finally {
            CryptoEngine.wipeBytes(idPriv)
        }
    }

    suspend fun sendFrame(
        scope: CoroutineScope,
        peer: Peer,
        type: String,
        payload: JSONObject
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val local = lookupLocalIdentity()
            ?: return@withContext Result.failure(IllegalStateException("Local identity not ready"))
        if (!activeConnections.containsKey(peer.peerId)) {
            val connResult = connectDirect(scope, peer)
            if (connResult.isFailure) return@withContext connResult
        }
        val channel = activeConnections[peer.peerId]
            ?: return@withContext Result.failure(IllegalStateException("Peer channel closed"))
        runCatching {
            channel.sendEncryptedFrame(local.peerId, type, payload)
        }.onFailure {
            disconnectPeer(peer.peerId)
        }
    }

    fun disconnectPeer(peerId: String) {
        activeConnections.remove(peerId)?.closeQuietly()
        _activePeerCount.value = activeConnections.size
    }

    /**
     * Connects directly to a discovered or manually entered host:port and requests that peer's
     * ECDSA-signed invitation URI so identity keys can be cryptographically verified before chatting.
     */
    suspend fun fetchSignedInvitationFromEndpoint(host: String, port: Int): Result<String> =
        withContext(Dispatchers.IO) {
            var socket: Socket? = null
            try {
                socket = Socket()
                socket.connect(InetSocketAddress(host, port), CONNECT_TIMEOUT_MS)
                socket.soTimeout = HANDSHAKE_TIMEOUT_MS
                val input = DataInputStream(socket.getInputStream())
                val output = DataOutputStream(socket.getOutputStream())
                writeRawFrame(output, JSONObject().put("type", "INVITE_REQUEST"))
                val response = readRawFrame(input)
                require(response.optString("type") == "INVITE_RESPONSE") {
                    "Remote host did not return a Zero Trace signed invitation."
                }
                val inviteUri = response.optString("inviteUri")
                require(inviteUri.startsWith("zerotrace://invite?")) {
                    "Malformed invitation received from $host:$port"
                }
                Result.success(inviteUri)
            } catch (e: Exception) {
                Result.failure(
                    IllegalStateException(
                        "Unable to reach peer directly at $host:$port (${e.message ?: "timeout/NAT blocked"}). No central relay fallback is used."
                    )
                )
            } finally {
                runCatching { socket?.close() }
            }
        }

    private suspend fun handleIncomingSocket(socket: Socket, scope: CoroutineScope) {
        val local = lookupLocalIdentity()
        val privKeys = lookupLocalPrivateKeys()
        if (local == null || privKeys == null) {
            runCatching { socket.close() }
            return
        }
        val (idPriv, _) = privKeys
        try {
            socket.soTimeout = HANDSHAKE_TIMEOUT_MS
            val input = DataInputStream(socket.getInputStream())
            val output = DataOutputStream(socket.getOutputStream())
            val hello = readRawFrame(input)
            if (hello.optString("type") == "INVITE_REQUEST") {
                val signedUri = buildLocalSignedInvitationUri()
                if (!signedUri.isNullOrBlank()) {
                    writeRawFrame(
                        output,
                        JSONObject().put("type", "INVITE_RESPONSE").put("inviteUri", signedUri)
                    )
                }
                socket.close()
                return
            }
            if (hello.optString("type") != "HELLO") {
                socket.close()
                return
            }
            val remotePeerId = hello.optString("peerId")
            val remotePeer = lookupPeer(remotePeerId)
            if (remotePeer == null || remotePeer.isBlocked) {
                socket.close()
                return
            }
            val remoteEphB64 = hello.optString("ephPub")
            val remoteTs = hello.optLong("ts")
            val remoteSigB64 = hello.optString("sig")
            val transcript = "HELLO|$remotePeerId|${local.peerId}|$remoteEphB64|$remoteTs"
            val valid = CryptoEngine.verifySignature(
                transcript.toByteArray(Charsets.UTF_8),
                CryptoEngine.decodeBase64(remoteSigB64),
                CryptoEngine.decodeBase64(remotePeer.identityPublicKeyBase64)
            )
            if (!valid) {
                socket.close()
                return
            }

            val ephemeralPair = CryptoEngine.generateEcKeyPair()
            val ephPubB64 = CryptoEngine.encodeBase64(ephemeralPair.public.encoded)
            val ts = System.currentTimeMillis()
            val ackTranscript = "HELLO_ACK|${local.peerId}|$remotePeerId|$ephPubB64|$ts"
            val ackSig = CryptoEngine.encodeBase64(
                CryptoEngine.signBytes(ackTranscript.toByteArray(Charsets.UTF_8), idPriv)
            )
            writeRawFrame(
                output,
                JSONObject().apply {
                    put("type", "HELLO_ACK")
                    put("peerId", local.peerId)
                    put("ephPub", ephPubB64)
                    put("ts", ts)
                    put("sig", ackSig)
                }
            )

            val shared = CryptoEngine.computeEcdhSharedSecret(
                ephemeralPair.private.encoded,
                CryptoEngine.decodeBase64(remoteEphB64)
            )
            val keys = CryptoEngine.deriveSessionKeys(shared, local.peerId, remotePeerId, 1)
            CryptoEngine.wipeBytes(shared, keys.rootKey)

            socket.soTimeout = 0
            val remoteHost = socket.inetAddress?.hostAddress.orEmpty()
            val channel = PeerChannel(
                peerId = remotePeerId,
                socket = socket,
                output = output,
                sendKey = keys.sendChainKey,
                recvKey = keys.receiveChainKey
            )
            activeConnections[remotePeerId]?.closeQuietly()
            activeConnections[remotePeerId] = channel
            _activePeerCount.value = activeConnections.size
            onPeerConnected(remotePeerId, remoteHost)

            scope.launch(Dispatchers.IO) {
                readLoop(channel, input, local.peerId, remoteHost)
            }
        } catch (_: Exception) {
            runCatching { socket.close() }
        } finally {
            CryptoEngine.wipeBytes(idPriv)
        }
    }

    private suspend fun readLoop(
        channel: PeerChannel,
        input: DataInputStream,
        localPeerId: String,
        remoteHost: String
    ) {
        var lastSeq = 0L
        try {
            while (!channel.socket.isClosed) {
                val raw = readRawFrame(input)
                val seq = raw.optLong("seq", -1L)
                if (seq <= lastSeq) continue // Reject replayed transport frames
                lastSeq = seq
                val iv = CryptoEngine.decodeBase64(raw.optString("iv"))
                val ct = CryptoEngine.decodeBase64(raw.optString("ct"))
                val aad = CryptoEngine.buildMessageAad(channel.peerId, localPeerId, "wire", seq, 1)
                val plainBytes = CryptoEngine.decryptAesGcm(channel.recvKey, iv, ct, aad)
                val wrapper = JSONObject(String(plainBytes, Charsets.UTF_8))
                onInboundFrame(
                    InboundWireFrame(
                        senderPeerId = channel.peerId,
                        remoteHost = remoteHost,
                        type = wrapper.optString("type"),
                        payload = wrapper.optJSONObject("payload") ?: JSONObject()
                    )
                )
            }
        } catch (_: Exception) {
            // Peer closed or network interrupted
        } finally {
            activeConnections.remove(channel.peerId)
            channel.closeQuietly()
            _activePeerCount.value = activeConnections.size
            onPeerDisconnected(channel.peerId)
        }
    }

    private fun writeRawFrame(output: DataOutputStream, json: JSONObject) {
        val bytes = json.toString().toByteArray(Charsets.UTF_8)
        require(bytes.size <= MAX_FRAME_BYTES) { "Outbound frame too large" }
        output.writeInt(bytes.size)
        output.write(bytes)
        output.flush()
    }

    private fun readRawFrame(input: DataInputStream): JSONObject {
        val len = input.readInt()
        require(len in 1..MAX_FRAME_BYTES) { "Invalid incoming frame size: $len" }
        val buf = ByteArray(len)
        input.readFully(buf)
        return JSONObject(String(buf, Charsets.UTF_8))
    }

    fun refreshLocalLanAddress(): String? {
        val ip = detectLocalLanIpv4()
        _localLanAddress.value = ip
        return ip
    }

    private fun detectLocalLanIpv4(): String? {
        return runCatching {
            val interfaces = NetworkInterface.getNetworkInterfaces() ?: return@runCatching null
            while (interfaces.hasMoreElements()) {
                val iface = interfaces.nextElement()
                if (!iface.isUp || iface.isLoopback) continue
                val addrs = iface.inetAddresses
                while (addrs.hasMoreElements()) {
                    val addr = addrs.nextElement()
                    if (addr is Inet4Address && !addr.isLoopbackAddress) {
                        return@runCatching addr.hostAddress
                    }
                }
            }
            null
        }.getOrNull()
    }

    companion object {
        const val MAX_FRAME_BYTES = 128 * 1024 // 128 KB frame cap
        private const val CONNECT_TIMEOUT_MS = 5_000
        private const val HANDSHAKE_TIMEOUT_MS = 5_000
    }
}
