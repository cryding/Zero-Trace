package com.zerotrace.di

import android.content.Context
import com.zerotrace.data.local.PrivacySettingsStore
import com.zerotrace.data.local.ZeroTraceDatabase
import com.zerotrace.data.repository.ZeroTraceRepositoryImpl
import com.zerotrace.domain.repository.ZeroTraceRepository
import com.zerotrace.networking.discovery.KademliaDhtEngine
import com.zerotrace.networking.discovery.MdnsDiscoveryService
import com.zerotrace.networking.peers.ZeroTraceEngine
import com.zerotrace.security.LocalMasterKeyProvider
import com.zerotrace.security.ResilientMasterKeyProvider

/**
 * Compile-time constructor-injection container for Zero Trace.
 * Keeps dependency wiring deterministic, lightweight, and directly injectable in JVM/Robolectric tests.
 */
class ZeroTraceContainer(context: Context) {

    private val appContext = context.applicationContext

    val masterKeyProvider: LocalMasterKeyProvider by lazy {
        ResilientMasterKeyProvider()
    }

    val database: ZeroTraceDatabase by lazy {
        ZeroTraceDatabase.create(appContext)
    }

    val settingsStore: PrivacySettingsStore by lazy {
        PrivacySettingsStore(appContext)
    }

    val repository: ZeroTraceRepository by lazy {
        ZeroTraceRepositoryImpl(
            context = appContext,
            database = database,
            masterKeyProvider = masterKeyProvider,
            settingsStore = settingsStore
        )
    }

    val mdnsDiscovery: MdnsDiscoveryService by lazy {
        MdnsDiscoveryService(appContext)
    }

    val dhtEngine: KademliaDhtEngine by lazy {
        KademliaDhtEngine()
    }

    val engine: ZeroTraceEngine by lazy {
        ZeroTraceEngine(
            context = appContext,
            repository = repository,
            mdnsDiscovery = mdnsDiscovery,
            dhtEngine = dhtEngine
        )
    }

    companion object {
        @Volatile
        private var instance: ZeroTraceContainer? = null

        fun getInstance(context: Context): ZeroTraceContainer {
            return instance ?: synchronized(this) {
                instance ?: ZeroTraceContainer(context).also { instance = it }
            }
        }
    }
}
