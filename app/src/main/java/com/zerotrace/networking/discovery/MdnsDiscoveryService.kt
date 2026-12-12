package com.zerotrace.networking.discovery

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import com.zerotrace.domain.model.DiscoveredPeer
import com.zerotrace.domain.model.DiscoverySource
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Local Wi-Fi / LAN peer discovery using Android NsdManager (mDNS / DNS-SD).
 * Broadcasts local Peer ID and TCP port on _zerotrace._tcp. with zero central infrastructure.
 */
class MdnsDiscoveryService(context: Context) {

    private val nsdManager: NsdManager? =
        runCatching { context.getSystemService(Context.NSD_SERVICE) as? NsdManager }.getOrNull()

    private var registrationListener: NsdManager.RegistrationListener? = null
    private var discoveryListener: NsdManager.DiscoveryListener? = null
    private var localPeerId: String = ""

    private val _discoveredPeers = MutableStateFlow<List<DiscoveredPeer>>(emptyList())
    val discoveredPeers: StateFlow<List<DiscoveredPeer>> = _discoveredPeers.asStateFlow()

    private val _mdnsStatus = MutableStateFlow("mDNS inactive")
    val mdnsStatus: StateFlow<String> = _mdnsStatus.asStateFlow()

    fun start(peerId: String, displayAlias: String, tcpPort: Int) {
        stop()
        val manager = nsdManager
        if (manager == null || tcpPort !in 1..65535) {
            _mdnsStatus.value = "mDNS unavailable on this device"
            return
        }
        localPeerId = peerId

        val serviceInfo = NsdServiceInfo().apply {
            serviceName = "ZT_${peerId.takeLast(8)}"
            serviceType = SERVICE_TYPE
            port = tcpPort
            setAttribute("pid", peerId)
            setAttribute("alias", displayAlias.take(24))
        }

        val regListener = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(info: NsdServiceInfo) {
                _mdnsStatus.value = "LAN mDNS advertising & scanning"
            }

            override fun onRegistrationFailed(info: NsdServiceInfo, errorCode: Int) {
                _mdnsStatus.value = "mDNS advertise failed (code $errorCode)"
            }

            override fun onServiceUnregistered(info: NsdServiceInfo) {
                _mdnsStatus.value = "mDNS stopped"
            }

            override fun onUnregistrationFailed(info: NsdServiceInfo, errorCode: Int) = Unit
        }
        registrationListener = regListener

        val discListener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(regType: String) {
                _mdnsStatus.value = "Scanning local Wi-Fi (mDNS)..."
            }

            override fun onServiceFound(service: NsdServiceInfo) {
                if (service.serviceType != SERVICE_TYPE) return
                runCatching {
                    @Suppress("DEPRECATION")
                    manager.resolveService(service, object : NsdManager.ResolveListener {
                        override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) = Unit
                        override fun onServiceResolved(resolved: NsdServiceInfo) {
                            val pidBytes = resolved.attributes["pid"]
                            val aliasBytes = resolved.attributes["alias"]
                            val remotePeerId = pidBytes?.let { String(it, Charsets.UTF_8) } ?: return
                            if (remotePeerId == localPeerId || !remotePeerId.startsWith("zt1_")) return
                            @Suppress("DEPRECATION")
                            val host = resolved.host?.hostAddress ?: return
                            val port = resolved.port
                            if (port !in 1..65535) return
                            val alias = aliasBytes?.let { String(it, Charsets.UTF_8) }?.ifBlank { "LAN Peer" } ?: "LAN Peer"
                            val peer = DiscoveredPeer(
                                peerId = remotePeerId,
                                alias = alias,
                                host = host,
                                port = port,
                                source = DiscoverySource.MDNS_LOCAL_LAN
                            )
                            _discoveredPeers.update { current ->
                                (current.filterNot { it.peerId == remotePeerId } + peer)
                            }
                        }
                    })
                }
            }

            override fun onServiceLost(service: NsdServiceInfo) {
                val suffix = service.serviceName.removePrefix("ZT_")
                _discoveredPeers.update { current ->
                    current.filterNot { it.peerId.endsWith(suffix) }
                }
            }

            override fun onDiscoveryStopped(serviceType: String) = Unit

            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                _mdnsStatus.value = "mDNS scan failed (code $errorCode)"
            }

            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) = Unit
        }
        discoveryListener = discListener

        runCatching {
            manager.registerService(serviceInfo, NsdManager.PROTOCOL_DNS_SD, regListener)
            manager.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, discListener)
        }.onFailure {
            _mdnsStatus.value = "mDNS error: ${it.message ?: "unavailable"}"
        }
    }

    fun stop() {
        registrationListener?.let { listener ->
            runCatching { nsdManager?.unregisterService(listener) }
        }
        discoveryListener?.let { listener ->
            runCatching { nsdManager?.stopServiceDiscovery(listener) }
        }
        registrationListener = null
        discoveryListener = null
        _discoveredPeers.value = emptyList()
        _mdnsStatus.value = "mDNS inactive"
    }

    companion object {
        const val SERVICE_TYPE = "_zerotrace._tcp."
    }
}
