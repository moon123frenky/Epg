package com.example.data

import com.example.cloud.CloudDeployResult
import com.example.cloud.GitHubCloudPublisher
import com.example.data.local.EpgDao
import com.example.data.local.SettingsStore
import com.example.data.model.AppSettings
import com.example.data.model.CloudConfig
import com.example.data.model.CloudDeployState
import com.example.data.model.DefaultEpgSources
import com.example.data.model.EpgChannelEntity
import com.example.data.model.EpgProgrammeEntity
import com.example.data.model.EpgSourceEntity
import com.example.data.model.MergedEpgStats
import com.example.data.model.SourceSyncStatus
import com.example.data.model.SyncState
import com.example.engine.FullMergeResult
import com.example.engine.XmltvMergerEngine
import com.example.sync.EpgSyncScheduler
import java.io.File
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject

class EpgRepository(
    private val dao: EpgDao,
    private val settingsStore: SettingsStore,
    private val mergerEngine: XmltvMergerEngine,
    private val cloudPublisher: GitHubCloudPublisher,
    private val scheduler: EpgSyncScheduler,
) {
    private val syncMutex = Mutex()
    private val cloudMutex = Mutex()

    private val _syncState = MutableStateFlow<SyncState>(SyncState.Idle)
    val syncState: StateFlow<SyncState> = _syncState.asStateFlow()

    private val _cloudDeployState = MutableStateFlow<CloudDeployState>(CloudDeployState.Idle)
    val cloudDeployState: StateFlow<CloudDeployState> = _cloudDeployState.asStateFlow()

    val sourcesFlow: Flow<List<EpgSourceEntity>> = dao.observeSources()
    val channelsFlow: Flow<List<EpgChannelEntity>> = dao.observeChannels()
    val appSettingsFlow: Flow<AppSettings> = settingsStore.appSettings
    val mergedStatsFlow: Flow<MergedEpgStats> = settingsStore.mergedStats
    val cloudConfigFlow: Flow<CloudConfig> = settingsStore.cloudConfig

    fun observeUpcomingProgrammes(minTimeMillis: Long): Flow<List<EpgProgrammeEntity>> =
        dao.observeUpcomingProgrammes(minTimeMillis)

    suspend fun getProgrammesForChannel(channelId: String): List<EpgProgrammeEntity> =
        dao.getProgrammesForChannel(channelId)

    fun mergedGzipFile(): File = mergerEngine.mergedGzipFile()
    fun mergedXmlFile(): File = mergerEngine.mergedXmlFile()

    suspend fun ensureDefaultSourcesSeeded() {
        if (dao.countSources() == 0) {
            val seeds = DefaultEpgSources.exYuSources.map { seed ->
                EpgSourceEntity(
                    countryCode = seed.countryCode,
                    name = seed.name,
                    url = seed.url,
                    isEnabled = true,
                )
            }
            dao.insertSources(seeds)
        }
        val settings = settingsStore.getAppSettingsOnce()
        scheduler.updateSchedule(
            enabled = settings.dailyAutoSyncEnabled,
            targetHourLocal = settings.syncHourLocal,
            wifiOnly = settings.wifiOnlySync,
        )
    }

    suspend fun resetToDefaultExYuSources() {
        dao.deleteAllSources()
        val seeds = DefaultEpgSources.exYuSources.map { seed ->
            EpgSourceEntity(
                countryCode = seed.countryCode,
                name = seed.name,
                url = seed.url,
                isEnabled = true,
            )
        }
        dao.insertSources(seeds)
    }

    suspend fun addSource(name: String, countryCode: String, url: String) {
        val cleanCode = countryCode.trim().uppercase().take(3).ifBlank { "TV" }
        dao.insertSource(
            EpgSourceEntity(
                countryCode = cleanCode,
                name = name.trim(),
                url = url.trim(),
                isEnabled = true,
            )
        )
    }

    suspend fun setSourceEnabled(id: Long, enabled: Boolean) {
        dao.setSourceEnabled(id, enabled)
    }

    suspend fun deleteSource(id: Long) {
        dao.deleteSourceById(id)
    }

    suspend fun updateAppSettings(transform: (AppSettings) -> AppSettings) {
        settingsStore.updateAppSettings(transform)
        val updated = settingsStore.getAppSettingsOnce()
        scheduler.updateSchedule(
            enabled = updated.dailyAutoSyncEnabled,
            targetHourLocal = updated.syncHourLocal,
            wifiOnly = updated.wifiOnlySync,
        )
    }

    suspend fun saveCloudConfig(config: CloudConfig) {
        settingsStore.saveCloudConfig(config)
    }

    suspend fun getAppSettingsOnce(): AppSettings = settingsStore.getAppSettingsOnce()

    suspend fun buildStatusJson(): String {
        val stats = settingsStore.getMergedStatsOnce()
        val cloud = settingsStore.getCloudConfigOnce()
        val gz = mergedGzipFile()
        return JSONObject().apply {
            put("app", "EPG Cloud")
            put("ready", gz.exists() && gz.length() > 0L)
            put("channels", stats.totalChannels)
            put("programmes", stats.totalProgrammes)
            put("gzipSizeBytes", gz.length())
            put("lastSyncedAt", stats.lastSyncedAt ?: 0L)
            put("cloudUrl", cloud.lastCloudUrl.ifBlank { cloud.computedRawUrl })
        }.toString()
    }

    suspend fun syncAllEnabledSources(pushToCloudIfConfigured: Boolean = false): FullMergeResult {
        return syncMutex.withLock {
            val enabled = dao.getEnabledSources()
            if (enabled.isEmpty()) {
                val msg = "Nema aktivnih EPG izvora. Uključite barem jedan izvor."
                _syncState.value = SyncState.Error(msg)
                throw IllegalStateException(msg)
            }

            enabled.forEach { src ->
                dao.updateSourceSyncResult(
                    id = src.id,
                    status = SourceSyncStatus.SYNCING.name,
                    syncedAt = src.lastSyncedAt,
                    channelCount = src.channelCount,
                    programmeCount = src.programmeCount,
                    error = null,
                )
            }

            try {
                val mergeResult = mergerEngine.mergeSources(enabled) { sourceName, index, total, statusText ->
                    _syncState.value = SyncState.Running(
                        currentSourceName = sourceName,
                        currentIndex = index,
                        totalSources = total,
                        statusText = statusText,
                    )
                }

                mergeResult.sourceResults.forEach { res ->
                    dao.updateSourceSyncResult(
                        id = res.sourceId,
                        status = if (res.success) SourceSyncStatus.SUCCESS.name else SourceSyncStatus.ERROR.name,
                        syncedAt = if (res.success) mergeResult.completedAt else null,
                        channelCount = res.channelsAdded,
                        programmeCount = res.programmesAdded,
                        error = res.errorMessage,
                    )
                }

                if (mergeResult.succeededCount > 0) {
                    dao.replaceMergedIndex(
                        channels = mergeResult.channelsIndex,
                        programmes = mergeResult.programmesIndex,
                    )

                    settingsStore.saveMergedStats(
                        MergedEpgStats(
                            lastSyncedAt = mergeResult.completedAt,
                            totalChannels = mergeResult.totalChannels,
                            totalProgrammes = mergeResult.totalProgrammes,
                            gzipFileSizeBytes = mergeResult.gzipFileSizeBytes,
                            xmlFileSizeBytes = mergeResult.xmlFileSizeBytes,
                            activeSourceCount = enabled.size,
                            succeededSourceCount = mergeResult.succeededCount,
                        )
                    )

                    _syncState.value = SyncState.Completed(
                        channelsMerged = mergeResult.totalChannels,
                        programmesMerged = mergeResult.totalProgrammes,
                        succeededSources = mergeResult.succeededCount,
                        totalSources = enabled.size,
                        gzipSizeBytes = mergeResult.gzipFileSizeBytes,
                    )

                    val settings = settingsStore.getAppSettingsOnce()
                    val cloudConfig = settingsStore.getCloudConfigOnce()
                    if (pushToCloudIfConfigured && settings.autoPushToCloudAfterSync && cloudConfig.isConfigured) {
                        runCatching {
                            val res = cloudPublisher.uploadMergedGzipOnly(cloudConfig, mergedGzipFile())
                            settingsStore.saveCloudConfig(
                                cloudConfig.copy(
                                    lastDeployedAt = res.deployedAt,
                                    lastCloudUrl = res.rawUrl,
                                    lastDeployMessage = res.message,
                                )
                            )
                        }
                    }
                } else {
                    val firstError = mergeResult.sourceResults.firstOrNull { !it.success }?.errorMessage
                        ?: "Provjerite internetsku vezu."
                    _syncState.value = SyncState.Error("Niti jedan izvor nije preuzet: $firstError")
                }

                mergeResult
            } catch (e: Exception) {
                _syncState.value = SyncState.Error(e.localizedMessage ?: "Greška pri spajanju EPG-a")
                throw e
            }
        }
    }

    suspend fun deployToCloud(config: CloudConfig): CloudDeployResult {
        return cloudMutex.withLock {
            settingsStore.saveCloudConfig(config)
            _cloudDeployState.value = CloudDeployState.Working("Priprema objave na GitHub Cloud…")
            try {
                val sources = dao.getAllSources()
                val localGz = mergedGzipFile().takeIf { it.exists() && it.length() > 0L }
                val result = cloudPublisher.deployToGitHubCloud(
                    config = config,
                    sources = sources,
                    localGzipFile = localGz,
                    onStep = { step ->
                        _cloudDeployState.value = CloudDeployState.Working(step)
                    },
                )
                settingsStore.saveCloudConfig(
                    config.copy(
                        lastDeployedAt = result.deployedAt,
                        lastCloudUrl = result.rawUrl,
                        lastDeployMessage = result.message,
                    )
                )
                _cloudDeployState.value = CloudDeployState.Success(result.rawUrl, result.message)
                result
            } catch (e: Exception) {
                val msg = e.localizedMessage ?: "Greška pri objavi na Cloud."
                _cloudDeployState.value = CloudDeployState.Error(msg)
                throw e
            }
        }
    }

    suspend fun triggerCloudRebuildNow(config: CloudConfig): String {
        return cloudMutex.withLock {
            settingsStore.saveCloudConfig(config)
            _cloudDeployState.value = CloudDeployState.Working("Slanje zahtjeva za Cloud ažuriranje…")
            try {
                val msg = cloudPublisher.triggerCloudRebuild(config)
                val url = config.computedRawUrl
                settingsStore.saveCloudConfig(
                    config.copy(
                        lastDeployedAt = System.currentTimeMillis(),
                        lastCloudUrl = url,
                        lastDeployMessage = msg,
                    )
                )
                _cloudDeployState.value = CloudDeployState.Success(url, msg)
                msg
            } catch (e: Exception) {
                val msg = e.localizedMessage ?: "Nije moguće pokrenuti Cloud ažuriranje."
                _cloudDeployState.value = CloudDeployState.Error(msg)
                throw e
            }
        }
    }

    fun clearSyncBanner() {
        if (_syncState.value !is SyncState.Running) {
            _syncState.value = SyncState.Idle
        }
    }

    fun clearCloudBanner() {
        if (_cloudDeployState.value !is CloudDeployState.Working) {
            _cloudDeployState.value = CloudDeployState.Idle
        }
    }
}
