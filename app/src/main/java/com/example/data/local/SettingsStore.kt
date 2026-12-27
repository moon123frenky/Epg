package com.example.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.data.model.AppSettings
import com.example.data.model.CloudConfig
import com.example.data.model.MergedEpgStats
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.epgDataStore: DataStore<Preferences> by preferencesDataStore(name = "epg_cloud_prefs")

class SettingsStore(private val context: Context) {

    private object Keys {
        val DAILY_AUTO_SYNC = booleanPreferencesKey("daily_auto_sync")
        val SYNC_HOUR_LOCAL = intPreferencesKey("sync_hour_local")
        val WIFI_ONLY_SYNC = booleanPreferencesKey("wifi_only_sync")
        val AUTO_REFRESH_ON_PLAYER_REQUEST = booleanPreferencesKey("auto_refresh_on_player_request")
        val AUTO_PUSH_CLOUD_AFTER_SYNC = booleanPreferencesKey("auto_push_cloud_after_sync")
        val SERVER_PORT = intPreferencesKey("server_port")
        val AUTO_START_LOCAL_SERVER = booleanPreferencesKey("auto_start_local_server")

        val LAST_SYNCED_AT = longPreferencesKey("last_synced_at")
        val TOTAL_CHANNELS = intPreferencesKey("total_channels")
        val TOTAL_PROGRAMMES = intPreferencesKey("total_programmes")
        val GZIP_SIZE_BYTES = longPreferencesKey("gzip_size_bytes")
        val XML_SIZE_BYTES = longPreferencesKey("xml_size_bytes")
        val ACTIVE_SOURCES = intPreferencesKey("active_sources")
        val SUCCEEDED_SOURCES = intPreferencesKey("succeeded_sources")

        val GH_OWNER = stringPreferencesKey("gh_owner")
        val GH_REPO = stringPreferencesKey("gh_repo")
        val GH_BRANCH = stringPreferencesKey("gh_branch")
        val GH_TOKEN = stringPreferencesKey("gh_token")
        val GH_CRON_HOUR_UTC = intPreferencesKey("gh_cron_hour_utc")
        val GH_LAST_DEPLOYED_AT = longPreferencesKey("gh_last_deployed_at")
        val GH_LAST_CLOUD_URL = stringPreferencesKey("gh_last_cloud_url")
        val GH_LAST_DEPLOY_MESSAGE = stringPreferencesKey("gh_last_deploy_message")
    }

    val appSettings: Flow<AppSettings> = context.epgDataStore.data.map { prefs ->
        AppSettings(
            dailyAutoSyncEnabled = prefs[Keys.DAILY_AUTO_SYNC] ?: true,
            syncHourLocal = prefs[Keys.SYNC_HOUR_LOCAL] ?: 4,
            wifiOnlySync = prefs[Keys.WIFI_ONLY_SYNC] ?: false,
            autoRefreshOnPlayerRequest = prefs[Keys.AUTO_REFRESH_ON_PLAYER_REQUEST] ?: true,
            autoPushToCloudAfterSync = prefs[Keys.AUTO_PUSH_CLOUD_AFTER_SYNC] ?: true,
            serverPort = prefs[Keys.SERVER_PORT] ?: 8787,
            autoStartLocalServer = prefs[Keys.AUTO_START_LOCAL_SERVER] ?: true,
        )
    }

    val mergedStats: Flow<MergedEpgStats> = context.epgDataStore.data.map { prefs ->
        MergedEpgStats(
            lastSyncedAt = prefs[Keys.LAST_SYNCED_AT],
            totalChannels = prefs[Keys.TOTAL_CHANNELS] ?: 0,
            totalProgrammes = prefs[Keys.TOTAL_PROGRAMMES] ?: 0,
            gzipFileSizeBytes = prefs[Keys.GZIP_SIZE_BYTES] ?: 0L,
            xmlFileSizeBytes = prefs[Keys.XML_SIZE_BYTES] ?: 0L,
            activeSourceCount = prefs[Keys.ACTIVE_SOURCES] ?: 0,
            succeededSourceCount = prefs[Keys.SUCCEEDED_SOURCES] ?: 0,
        )
    }

    val cloudConfig: Flow<CloudConfig> = context.epgDataStore.data.map { prefs ->
        CloudConfig(
            githubOwner = prefs[Keys.GH_OWNER] ?: "moon123frenky",
            githubRepo = prefs[Keys.GH_REPO] ?: "Epg",
            githubBranch = prefs[Keys.GH_BRANCH] ?: "main",
            githubToken = prefs[Keys.GH_TOKEN] ?: "",
            cloudCronHourUtc = prefs[Keys.GH_CRON_HOUR_UTC] ?: 3,
            lastDeployedAt = prefs[Keys.GH_LAST_DEPLOYED_AT],
            lastCloudUrl = prefs[Keys.GH_LAST_CLOUD_URL]
                ?: "https://raw.githubusercontent.com/moon123frenky/Epg/main/epg.xml.gz",
            lastDeployMessage = prefs[Keys.GH_LAST_DEPLOY_MESSAGE]
                ?: "GitHub Actions aktivan (dnevno ažuriranje u 03:15 UTC)",
        )
    }

    suspend fun getAppSettingsOnce(): AppSettings = appSettings.first()
    suspend fun getMergedStatsOnce(): MergedEpgStats = mergedStats.first()
    suspend fun getCloudConfigOnce(): CloudConfig = cloudConfig.first()

    suspend fun updateAppSettings(transform: (AppSettings) -> AppSettings) {
        val current = getAppSettingsOnce()
        val updated = transform(current)
        context.epgDataStore.edit { prefs ->
            prefs[Keys.DAILY_AUTO_SYNC] = updated.dailyAutoSyncEnabled
            prefs[Keys.SYNC_HOUR_LOCAL] = updated.syncHourLocal.coerceIn(0, 23)
            prefs[Keys.WIFI_ONLY_SYNC] = updated.wifiOnlySync
            prefs[Keys.AUTO_REFRESH_ON_PLAYER_REQUEST] = updated.autoRefreshOnPlayerRequest
            prefs[Keys.AUTO_PUSH_CLOUD_AFTER_SYNC] = updated.autoPushToCloudAfterSync
            prefs[Keys.SERVER_PORT] = updated.serverPort.coerceIn(1024, 65535)
            prefs[Keys.AUTO_START_LOCAL_SERVER] = updated.autoStartLocalServer
        }
    }

    suspend fun saveMergedStats(stats: MergedEpgStats) {
        context.epgDataStore.edit { prefs ->
            if (stats.lastSyncedAt != null) {
                prefs[Keys.LAST_SYNCED_AT] = stats.lastSyncedAt
            }
            prefs[Keys.TOTAL_CHANNELS] = stats.totalChannels
            prefs[Keys.TOTAL_PROGRAMMES] = stats.totalProgrammes
            prefs[Keys.GZIP_SIZE_BYTES] = stats.gzipFileSizeBytes
            prefs[Keys.XML_SIZE_BYTES] = stats.xmlFileSizeBytes
            prefs[Keys.ACTIVE_SOURCES] = stats.activeSourceCount
            prefs[Keys.SUCCEEDED_SOURCES] = stats.succeededSourceCount
        }
    }

    suspend fun saveCloudConfig(config: CloudConfig) {
        context.epgDataStore.edit { prefs ->
            prefs[Keys.GH_OWNER] = config.githubOwner.trim().ifBlank { "moon123frenky" }
            prefs[Keys.GH_REPO] = config.githubRepo.trim().ifBlank { "Epg" }
            prefs[Keys.GH_BRANCH] = config.githubBranch.trim().ifBlank { "main" }
            prefs[Keys.GH_TOKEN] = config.githubToken.trim()
            prefs[Keys.GH_CRON_HOUR_UTC] = config.cloudCronHourUtc.coerceIn(0, 23)
            if (config.lastDeployedAt != null) {
                prefs[Keys.GH_LAST_DEPLOYED_AT] = config.lastDeployedAt
            }
            prefs[Keys.GH_LAST_CLOUD_URL] = config.lastCloudUrl
            prefs[Keys.GH_LAST_DEPLOY_MESSAGE] = config.lastDeployMessage
        }
    }
}
