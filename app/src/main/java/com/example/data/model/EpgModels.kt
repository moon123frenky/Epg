package com.example.data.model

data class DefaultSourceSeed(
    val countryCode: String,
    val name: String,
    val url: String,
)

object DefaultEpgSources {
    val exYuSources = listOf(
        DefaultSourceSeed("HR", "Hrvatska", "https://www.open-epg.com/files/croatia.xml.gz"),
        DefaultSourceSeed("RS", "Srbija", "https://www.open-epg.com/files/serbia.xml.gz"),
        DefaultSourceSeed("BA", "Bosna i Hercegovina", "https://www.open-epg.com/files/bosnia.xml.gz"),
        DefaultSourceSeed("SI", "Slovenija", "https://www.open-epg.com/files/slovenia.xml.gz"),
        DefaultSourceSeed("ME", "Crna Gora", "https://www.open-epg.com/files/montenegro.xml.gz"),
        DefaultSourceSeed("MK", "Sjeverna Makedonija", "https://www.open-epg.com/files/macedonia.xml.gz"),
        DefaultSourceSeed("DE", "Njemačka", "https://www.open-epg.com/files/germany.xml.gz"),
        DefaultSourceSeed("AT", "Austrija", "https://www.open-epg.com/files/austria.xml.gz"),
        DefaultSourceSeed("CH", "Švicarska", "https://www.open-epg.com/files/switzerland.xml.gz"),
        DefaultSourceSeed("RO", "Rumunija", "https://www.open-epg.com/files/romania.xml.gz"),
        DefaultSourceSeed("NL", "Holandija", "https://www.open-epg.com/files/netherlands.xml.gz"),
        DefaultSourceSeed("SK", "Slovačka", "https://www.open-epg.com/files/slovakia.xml.gz"),
        DefaultSourceSeed("CZ", "Češka", "https://www.open-epg.com/files/czech.xml.gz"),
        DefaultSourceSeed("PL", "Poljska", "https://www.open-epg.com/files/poland.xml.gz"),
        DefaultSourceSeed("HU", "Mađarska", "https://www.open-epg.com/files/hungary.xml.gz"),
        DefaultSourceSeed("TR", "Turska", "https://www.open-epg.com/files/turkey.xml.gz"),
        DefaultSourceSeed("AL", "Albanija", "https://www.open-epg.com/files/albania.xml.gz"),
        DefaultSourceSeed("IT", "Italija", "https://www.open-epg.com/files/italy.xml.gz"),
        DefaultSourceSeed("SE", "Švedska", "https://www.open-epg.com/files/sweden.xml.gz"),
        DefaultSourceSeed("DK", "Danska", "https://www.open-epg.com/files/denmark.xml.gz"),
        DefaultSourceSeed("FR", "Francuska", "https://www.open-epg.com/files/france.xml.gz"),
        DefaultSourceSeed("BE", "Belgija", "https://www.open-epg.com/files/belgium.xml.gz"),
        DefaultSourceSeed("GB", "Velika Britanija", "https://www.open-epg.com/files/unitedkingdom.xml.gz"),
        DefaultSourceSeed("LU", "Luksemburg", "https://www.open-epg.com/files/luxembourg.xml.gz"),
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
