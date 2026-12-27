package com.example.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.cloud.CloudWorkflowGenerator
import com.example.data.EpgRepository
import com.example.data.model.AppSettings
import com.example.data.model.ChannelWithSchedule
import com.example.data.model.CloudConfig
import com.example.data.model.CloudDeployState
import com.example.data.model.EpgChannelEntity
import com.example.data.model.EpgProgrammeEntity
import com.example.data.model.EpgSourceEntity
import com.example.data.model.LocalServerStatus
import com.example.data.model.MergedEpgStats
import com.example.data.model.SyncState
import com.example.server.LocalEpgHttpServer
import java.io.File
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class ChannelDetailUi(
    val channel: EpgChannelEntity,
    val programmes: List<EpgProgrammeEntity>,
)

data class EpgUiState(
    val sources: List<EpgSourceEntity> = emptyList(),
    val stats: MergedEpgStats = MergedEpgStats(),
    val settings: AppSettings = AppSettings(),
    val cloudConfig: CloudConfig = CloudConfig(),
    val syncState: SyncState = SyncState.Idle,
    val cloudDeployState: CloudDeployState = CloudDeployState.Idle,
    val serverStatus: LocalServerStatus = LocalServerStatus(),
    val isLocalFileReady: Boolean = false,
)

class EpgViewModel(
    private val repository: EpgRepository,
    private val localServer: LocalEpgHttpServer,
) : ViewModel() {

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _selectedCountry = MutableStateFlow("ALL")
    val selectedCountry: StateFlow<String> = _selectedCountry.asStateFlow()

    private val _selectedChannelDetail = MutableStateFlow<ChannelDetailUi?>(null)
    val selectedChannelDetail: StateFlow<ChannelDetailUi?> = _selectedChannelDetail.asStateFlow()

    private val _snackbarEvents = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val snackbarEvents: SharedFlow<String> = _snackbarEvents.asSharedFlow()

    private val coreBundleFlow = combine(
        repository.sourcesFlow,
        repository.mergedStatsFlow,
        repository.appSettingsFlow,
        repository.cloudConfigFlow,
    ) { sources, stats, settings, cloud ->
        CoreBundle(sources, stats, settings, cloud)
    }

    val uiState: StateFlow<EpgUiState> = combine(
        coreBundleFlow,
        repository.syncState,
        repository.cloudDeployState,
        localServer.status,
    ) { bundle, syncState, cloudState, serverStatus ->
        val gzFile = repository.mergedGzipFile()
        EpgUiState(
            sources = bundle.sources,
            stats = bundle.stats,
            settings = bundle.settings,
            cloudConfig = bundle.cloud,
            syncState = syncState,
            cloudDeployState = cloudState,
            serverStatus = serverStatus,
            isLocalFileReady = gzFile.exists() && gzFile.length() > 0L,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = EpgUiState(),
    )

    val filteredChannels: StateFlow<List<ChannelWithSchedule>> = combine(
        repository.channelsFlow,
        repository.observeUpcomingProgrammes(System.currentTimeMillis() - 3_600_000L),
        _searchQuery,
        _selectedCountry,
    ) { channels, programmes, query, country ->
        val now = System.currentTimeMillis()
        val programmesByChannel = programmes.groupBy { it.channelId }
        val normalizedQuery = query.trim().lowercase()

        channels.asSequence()
            .filter { ch ->
                (country == "ALL" || ch.countryCode.equals(country, ignoreCase = true)) &&
                    (normalizedQuery.isEmpty() ||
                        ch.displayName.lowercase().contains(normalizedQuery) ||
                        ch.channelId.lowercase().contains(normalizedQuery))
            }
            .map { ch ->
                val list = programmesByChannel[ch.channelId].orEmpty()
                val current = list.firstOrNull { it.startUtcMillis <= now && it.stopUtcMillis > now }
                val next = list.firstOrNull { it.startUtcMillis > now }
                ChannelWithSchedule(
                    channel = ch,
                    currentProgramme = current,
                    nextProgramme = next,
                )
            }
            .toList()
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = emptyList(),
    )

    init {
        viewModelScope.launch {
            repository.ensureDefaultSourcesSeeded()
            localServer.refreshNetworkAddresses()
        }
    }

    fun syncNow() {
        viewModelScope.launch {
            try {
                val res = repository.syncAllEnabledSources(pushToCloudIfConfigured = true)
                if (res.succeededCount > 0) {
                    _snackbarEvents.tryEmit(
                        "Spojeno ${res.totalChannels} kanala iz ${res.succeededCount} izvora."
                    )
                }
            } catch (_: Exception) {
                // Error already reflected in SyncState.Error
            }
        }
    }

    fun toggleLocalServer(enable: Boolean) {
        viewModelScope.launch {
            val port = uiState.value.settings.serverPort
            repository.updateAppSettings { it.copy(autoStartLocalServer = enable) }
            if (enable) {
                localServer.start(port)
                _snackbarEvents.tryEmit("Lokalni EPG server pokrenut na portu $port.")
            } else {
                localServer.stop()
                _snackbarEvents.tryEmit("Lokalni EPG server zaustavljen.")
            }
        }
    }

    fun toggleDailyAutoSync(enabled: Boolean) {
        viewModelScope.launch {
            repository.updateAppSettings { it.copy(dailyAutoSyncEnabled = enabled) }
        }
    }

    fun updateSyncHour(hour: Int) {
        viewModelScope.launch {
            repository.updateAppSettings { it.copy(syncHourLocal = hour) }
        }
    }

    fun toggleWifiOnly(wifiOnly: Boolean) {
        viewModelScope.launch {
            repository.updateAppSettings { it.copy(wifiOnlySync = wifiOnly) }
        }
    }

    fun toggleAutoRefreshOnPlayerRequest(enabled: Boolean) {
        viewModelScope.launch {
            repository.updateAppSettings { it.copy(autoRefreshOnPlayerRequest = enabled) }
        }
    }

    fun toggleAutoPushCloud(enabled: Boolean) {
        viewModelScope.launch {
            repository.updateAppSettings { it.copy(autoPushToCloudAfterSync = enabled) }
        }
    }

    fun toggleSourceEnabled(sourceId: Long, enabled: Boolean) {
        viewModelScope.launch {
            repository.setSourceEnabled(sourceId, enabled)
        }
    }

    fun addCustomSource(name: String, countryCode: String, url: String) {
        val cleanUrl = url.trim()
        if (!cleanUrl.startsWith("http://") && !cleanUrl.startsWith("https://")) {
            _snackbarEvents.tryEmit("URL mora počinjati s https:// ili http://")
            return
        }
        viewModelScope.launch {
            repository.addSource(
                name = name.trim().ifBlank { "Prilagođeni EPG" },
                countryCode = countryCode.trim().ifBlank { "TV" },
                url = cleanUrl,
            )
            _snackbarEvents.tryEmit("Dodan novi EPG izvor.")
        }
    }

    fun deleteSource(sourceId: Long) {
        viewModelScope.launch {
            repository.deleteSource(sourceId)
            _snackbarEvents.tryEmit("Izvor uklonjen.")
        }
    }

    fun resetDefaultSources() {
        viewModelScope.launch {
            repository.resetToDefaultExYuSources()
            _snackbarEvents.tryEmit("Vraćeno 6 zadanih Ex-YU izvora.")
        }
    }

    fun saveCloudConfig(config: CloudConfig) {
        viewModelScope.launch {
            repository.saveCloudConfig(config)
            _snackbarEvents.tryEmit("Cloud postavke spremljene.")
        }
    }

    fun deployToCloud(config: CloudConfig) {
        viewModelScope.launch {
            try {
                val result = repository.deployToCloud(config)
                _snackbarEvents.tryEmit(result.message)
            } catch (_: Exception) {
                // Error already shown via CloudDeployState.Error
            }
        }
    }

    fun triggerCloudRebuild(config: CloudConfig) {
        viewModelScope.launch {
            try {
                val msg = repository.triggerCloudRebuildNow(config)
                _snackbarEvents.tryEmit(msg)
            } catch (_: Exception) {
                // Error already shown via CloudDeployState.Error
            }
        }
    }

    fun clearSyncBanner() = repository.clearSyncBanner()
    fun clearCloudBanner() = repository.clearCloudBanner()

    fun updateSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun selectCountryFilter(code: String) {
        _selectedCountry.value = code
    }

    fun openChannelDetail(channel: EpgChannelEntity) {
        viewModelScope.launch {
            val programmes = repository.getProgrammesForChannel(channel.channelId)
            _selectedChannelDetail.value = ChannelDetailUi(channel, programmes)
        }
    }

    fun closeChannelDetail() {
        _selectedChannelDetail.value = null
    }

    fun mergedGzipFile(): File = repository.mergedGzipFile()

    fun generateWorkflowYaml(branch: String, cronHourUtc: Int): String =
        CloudWorkflowGenerator.generateGitHubWorkflowYaml(branch, cronHourUtc)

    fun generatePythonScript(): String =
        CloudWorkflowGenerator.generatePythonMergerScript(uiState.value.sources)

    fun notifyMessage(message: String) {
        _snackbarEvents.tryEmit(message)
    }

    private data class CoreBundle(
        val sources: List<EpgSourceEntity>,
        val stats: MergedEpgStats,
        val settings: AppSettings,
        val cloud: CloudConfig,
    )

    class Factory(
        private val repository: EpgRepository,
        private val localServer: LocalEpgHttpServer,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return EpgViewModel(repository, localServer) as T
        }
    }
}
