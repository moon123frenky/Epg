package com.example.data.model

data class DefaultSourceSeed(
    val countryCode: String,
    val name: String,
    val url: String,
)

object DefaultEpgSources {
    val exYuSources = listOf(
        DefaultSourceSeed(
            countryCode = "HR",
            name = "Hrvatska",
            url = "https://www.open-epg.com/files/croatia.xml.gz",
        ),
        DefaultSourceSeed(
            countryCode = "RS",
            name = "Srbija",
            url = "https://www.open-epg.com/files/serbia.xml.gz",
        ),
        DefaultSourceSeed(
            countryCode = "BA",
            name = "Bosna i Hercegovina",
            url = "https://www.open-epg.com/files/bosnia.xml.gz",
        ),
        DefaultSourceSeed(
            countryCode = "SI",
            name = "Slovenija",
            url = "https://www.open-epg.com/files/slovenia.xml.gz",
        ),
        DefaultSourceSeed(
            countryCode = "ME",
            name = "Crna Gora",
            url = "https://www.open-epg.com/files/montenegro.xml.gz",
        ),
        DefaultSourceSeed(
            countryCode = "MK",
            name = "Sjeverna Makedonija",
            url = "https://www.open-epg.com/files/macedonia.xml.gz",
        ),
    )
}

data class MergedEpgStats(
    val lastSyncedAt: Long? = null,
    val totalChannels: Int = 0,
    val totalProgrammes: Int = 0,
    val gzipFileSizeBytes: Long = 0L,
    val xmlFileSizeBytes: Long = 0L,
    val activeSourceCount: Int = 0,
    val succeededSourceCount: Int = 0,
)

data class AppSettings(
    val dailyAutoSyncEnabled: Boolean = true,
    val syncHourLocal: Int = 4,
    val wifiOnlySync: Boolean = false,
    val autoRefreshOnPlayerRequest: Boolean = true,
    val autoPushToCloudAfterSync: Boolean = true,
    val serverPort: Int = 8787,
    val autoStartLocalServer: Boolean = true,
)

data class CloudConfig(
    val githubOwner: String = "moon123frenky",
    val githubRepo: String = "Epg",
    val githubBranch: String = "main",
    val githubToken: String = "",
    val cloudCronHourUtc: Int = 3,
    val lastDeployedAt: Long? = null,
    val lastCloudUrl: String = "https://raw.githubusercontent.com/moon123frenky/Epg/main/epg.xml.gz",
    val lastDeployMessage: String = "GitHub Actions aktivan (dnevno ažuriranje u 03:15 UTC)",
) {
    val isConfigured: Boolean
        get() = githubOwner.isNotBlank() && githubRepo.isNotBlank() && githubToken.isNotBlank()

    val computedRawUrl: String
        get() = if (githubOwner.isNotBlank() && githubRepo.isNotBlank()) {
            "https://raw.githubusercontent.com/${githubOwner.trim()}/${githubRepo.trim()}/${githubBranch.trim().ifBlank { "main" }}/epg.xml.gz"
        } else {
            ""
        }

    val computedActionsUrl: String
        get() = if (githubOwner.isNotBlank() && githubRepo.isNotBlank()) {
            "https://github.com/${githubOwner.trim()}/${githubRepo.trim()}/actions"
        } else {
            ""
        }
}

sealed interface SyncState {
    data object Idle : SyncState
    data class Running(
        val currentSourceName: String,
        val currentIndex: Int,
        val totalSources: Int,
        val statusText: String,
    ) : SyncState
    data class Completed(
        val channelsMerged: Int,
        val programmesMerged: Int,
        val succeededSources: Int,
        val totalSources: Int,
        val gzipSizeBytes: Long,
    ) : SyncState
    data class Error(val message: String) : SyncState
}

sealed interface CloudDeployState {
    data object Idle : CloudDeployState
    data class Working(val stepMessage: String) : CloudDeployState
    data class Success(val rawUrl: String, val message: String) : CloudDeployState
    data class Error(val message: String) : CloudDeployState
}

data class LocalServerStatus(
    val isRunning: Boolean = false,
    val port: Int = 8787,
    val localUrl: String = "http://127.0.0.1:8787/epg.xml.gz",
    val lanUrl: String? = null,
    val requestsServed: Int = 0,
    val errorMessage: String? = null,
)

data class ChannelWithSchedule(
    val channel: EpgChannelEntity,
    val currentProgramme: EpgProgrammeEntity?,
    val nextProgramme: EpgProgrammeEntity?,
)
