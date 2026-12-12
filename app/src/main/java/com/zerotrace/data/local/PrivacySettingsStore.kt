package com.zerotrace.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.zerotrace.domain.model.PrivacySettings
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.zeroTracePrefs: DataStore<Preferences> by preferencesDataStore(name = "zero_trace_privacy_prefs")

class PrivacySettingsStore(private val context: Context) {

    private object Keys {
        val NO_HISTORY_DEFAULT = booleanPreferencesKey("no_history_default")
        val DEFAULT_TTL_SECONDS = longPreferencesKey("default_ttl_seconds")
        val SCREENSHOT_PROTECTION = booleanPreferencesKey("screenshot_protection")
        val MDNS_ENABLED = booleanPreferencesKey("mdns_enabled")
        val DHT_ENABLED = booleanPreferencesKey("dht_enabled")
        val STRICT_VERIFIED_ONLY = booleanPreferencesKey("strict_verified_only")
    }

    val settingsFlow: Flow<PrivacySettings> = context.zeroTracePrefs.data.map { prefs ->
        PrivacySettings(
            noHistoryDefault = prefs[Keys.NO_HISTORY_DEFAULT] ?: false,
            defaultTtlSeconds = prefs[Keys.DEFAULT_TTL_SECONDS] ?: 0L,
            screenshotProtectionEnabled = prefs[Keys.SCREENSHOT_PROTECTION] ?: false,
            mdnsDiscoveryEnabled = prefs[Keys.MDNS_ENABLED] ?: true,
            dhtDiscoveryEnabled = prefs[Keys.DHT_ENABLED] ?: false,
            strictVerifiedPeersOnly = prefs[Keys.STRICT_VERIFIED_ONLY] ?: false
        )
    }

    suspend fun update(transform: (PrivacySettings) -> PrivacySettings) {
        context.zeroTracePrefs.edit { prefs ->
            val current = PrivacySettings(
                noHistoryDefault = prefs[Keys.NO_HISTORY_DEFAULT] ?: false,
                defaultTtlSeconds = prefs[Keys.DEFAULT_TTL_SECONDS] ?: 0L,
                screenshotProtectionEnabled = prefs[Keys.SCREENSHOT_PROTECTION] ?: false,
                mdnsDiscoveryEnabled = prefs[Keys.MDNS_ENABLED] ?: true,
                dhtDiscoveryEnabled = prefs[Keys.DHT_ENABLED] ?: false,
                strictVerifiedPeersOnly = prefs[Keys.STRICT_VERIFIED_ONLY] ?: false
            )
            val next = transform(current)
            prefs[Keys.NO_HISTORY_DEFAULT] = next.noHistoryDefault
            prefs[Keys.DEFAULT_TTL_SECONDS] = next.defaultTtlSeconds
            prefs[Keys.SCREENSHOT_PROTECTION] = next.screenshotProtectionEnabled
            prefs[Keys.MDNS_ENABLED] = next.mdnsDiscoveryEnabled
            prefs[Keys.DHT_ENABLED] = next.dhtDiscoveryEnabled
            prefs[Keys.STRICT_VERIFIED_ONLY] = next.strictVerifiedPeersOnly
        }
    }

    suspend fun clearAll() {
        context.zeroTracePrefs.edit { it.clear() }
    }
}
