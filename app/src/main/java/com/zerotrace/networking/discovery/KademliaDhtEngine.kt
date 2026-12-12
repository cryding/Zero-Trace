package com.zerotrace.networking.discovery

import com.zerotrace.domain.model.BootstrapNode
import com.zerotrace.domain.model.DiscoveredPeer
import com.zerotrace.domain.model.DiscoverySource
import com.zerotrace.security.CryptoEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.math.BigInteger
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.SocketTimeoutException

/**
 * Kademlia-inspired XOR-distance routing table for decentralized peer discovery.
 * Stores peerId -> endpoint routing entries only; never stores messages or accounts.
 */
class KademliaRoutingTable(
    private val localPeerId: String,
    private val maxEntries: Int = 64
) {
    private val localKey = peerIdToBigInt(localPeerId)
    private val entries = LinkedHashMap<String, DiscoveredPeer>()

    @Synchronized
    fun upsert(peer: DiscoveredPeer) {
        if (peer.peerId == localPeerId || peer.peerId.isBlank()) return
        entries[peer.peerId] = peer
        if (entries.size > maxEntries) {
            val farthest = entries.values.maxByOrNull { xorDistance(localKey, peerIdToBigInt(it.peerId)) }
            if (farthest != null) entries.remove(farthest.peerId)
        }
    }

    @Synchronized
    fun findClosest(targetPeerId: String, count: Int = 8): List<DiscoveredPeer> {
        val target = peerIdToBigInt(targetPeerId)
        return entries.values
            .sortedBy { xorDistance(target, peerIdToBigInt(it.peerId)) }
            .take(count)
    }

    @Synchronized
    fun allPeers(): List<DiscoveredPeer> = entries.values.toList()

    @Synchronized
    fun clear() = entries.clear()

    companion object {
        fun peerIdToBigInt(peerId: String): BigInteger {
            val hash = CryptoEngine.sha256(peerId.toByteArray(Charsets.UTF_8))
            return BigInteger(1, hash)
        }

        fun xorDistance(a: BigInteger, b: BigInteger): BigInteger = a.xor(b)
    }
}

/**
 * UDP Kademlia-style DHT + Peer Exchange (PEX) discovery engine.
 * Communicates strictly for peer discovery with user-configured bootstrap nodes.
 * Zero message relay, zero account storage.
 */
class KademliaDhtEngine {

    private var socket: DatagramSocket? = null
    private var listenJob: Job? = null
    private var routingTable: KademliaRoutingTable? = null
    private var localPeerId: String = ""
    private var localAlias: String = ""
    private var localTcpPort: Int = 0

    private val _discoveredPeers = MutableStateFlow<List<DiscoveredPeer>>(emptyList())
    val discoveredPeers: StateFlow<List<DiscoveredPeer>> = _discoveredPeers.asStateFlow()

    private val _dhtStatus = MutableStateFlow("Idle (DHT disabled)")
    val dhtStatus: StateFlow<String> = _dhtStatus.asStateFlow()

    fun start(scope: CoroutineScope, peerId: String, alias: String, tcpPort: Int) {
        stop()
        localPeerId = peerId
        localAlias = alias
        localTcpPort = tcpPort
        routingTable = KademliaRoutingTable(peerId)

        listenJob = scope.launch(Dispatchers.IO) {
            try {
                val udp = DatagramSocket(0).apply { soTimeout = 2000 }
                socket = udp
                _dhtStatus.value = "DHT UDP active on port ${udp.localPort}"
                val buffer = ByteArray(8192)
                while (isActive && !udp.isClosed) {
                    try {
                        val packet = DatagramPacket(buffer, buffer.size)
                        udp.receive(packet)
                        val payload = String(packet.data, 0, packet.length, Charsets.UTF_8)
                        handleDatagram(udp, packet.address, packet.port, payload)
                    } catch (_: SocketTimeoutException) {
                        // Normal poll timeout so coroutine stays cancellable
                    } catch (_: Exception) {
                        if (!isActive || udp.isClosed) break
                    }
                }
            } catch (e: Exception) {
                _dhtStatus.value = "DHT unavailable: ${e.message ?: "UDP socket error"}"
            }
        }
    }

    suspend fun queryBootstrapNode(node: BootstrapNode): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            val udp = socket ?: DatagramSocket(0).also {
                it.soTimeout = 2500
                socket = it
            }
            val address = InetAddress.getByName(node.host)
            val findMsg = JSONObject().apply {
                put("type", "FIND_NODE")
                put("peerId", localPeerId)
                put("alias", localAlias)
                put("tcpPort", localTcpPort)
                put("target", localPeerId)
            }.toString().toByteArray(Charsets.UTF_8)

            udp.send(DatagramPacket(findMsg, findMsg.size, address, node.port))
            _dhtStatus.value = "Queried bootstrap ${node.host}:${node.port}"
            routingTable?.allPeers()?.size ?: 0
        }
    }

    private fun handleDatagram(
        udp: DatagramSocket,
        remoteAddr: InetAddress,
        remotePort: Int,
        rawJson: String
    ) {
        val json = runCatching { JSONObject(rawJson) }.getOrNull() ?: return
        val type = json.optString("type")
        val senderId = json.optString("peerId")
        val senderAlias = json.optString("alias", "Peer").take(36)
        val senderTcpPort = json.optInt("tcpPort", 0)

        if (senderId.startsWith("zt1_") && senderTcpPort in 1..65535) {
            val peer = DiscoveredPeer(
                peerId = senderId,
                alias = senderAlias,
                host = remoteAddr.hostAddress ?: return,
                port = senderTcpPort,
                source = DiscoverySource.DHT_PEER_EXCHANGE
            )
            routingTable?.upsert(peer)
            _discoveredPeers.value = routingTable?.allPeers().orEmpty()
        }

        when (type) {
            "PING" -> {
                val pong = JSONObject().apply {
                    put("type", "PONG")
                    put("peerId", localPeerId)
                    put("alias", localAlias)
                    put("tcpPort", localTcpPort)
                }.toString().toByteArray(Charsets.UTF_8)
                udp.send(DatagramPacket(pong, pong.size, remoteAddr, remotePort))
            }
            "FIND_NODE" -> {
                val target = json.optString("target", senderId)
                val closest = routingTable?.findClosest(target, 8).orEmpty()
                val peersArray = JSONArray()
                closest.forEach { p ->
                    peersArray.put(JSONObject().apply {
                        put("peerId", p.peerId)
                        put("alias", p.alias)
                        put("host", p.host)
                        put("port", p.port)
                    })
                }
                val reply = JSONObject().apply {
                    put("type", "PEER_EXCHANGE")
                    put("peerId", localPeerId)
                    put("alias", localAlias)
                    put("tcpPort", localTcpPort)
                    put("peers", peersArray)
                }.toString().toByteArray(Charsets.UTF_8)
                udp.send(DatagramPacket(reply, reply.size, remoteAddr, remotePort))
            }
            "PEER_EXCHANGE" -> {
                val arr = json.optJSONArray("peers") ?: return
                for (i in 0 until minOf(arr.length(), 32)) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val pid = obj.optString("peerId")
                    val host = obj.optString("host")
                    val port = obj.optInt("port", 0)
                    if (pid.startsWith("zt1_") && host.isNotBlank() && port in 1..65535) {
                        routingTable?.upsert(
                            DiscoveredPeer(
                                peerId = pid,
                                alias = obj.optString("alias", "Peer").take(36),
                                host = host,
                                port = port,
                                source = DiscoverySource.DHT_PEER_EXCHANGE
                            )
                        )
                    }
                }
                _discoveredPeers.value = routingTable?.allPeers().orEmpty()
            }
        }
    }

    fun stop() {
        listenJob?.cancel()
        listenJob = null
        runCatching { socket?.close() }
        socket = null
        routingTable?.clear()
        _discoveredPeers.update { emptyList() }
        _dhtStatus.value = "Idle"
    }
}
