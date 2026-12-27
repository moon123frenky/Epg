package com.example.data.model

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "epg_sources")
data class EpgSourceEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val countryCode: String,
    val name: String,
    val url: String,
    val isEnabled: Boolean = true,
    val lastSyncedAt: Long? = null,
    val channelCount: Int = 0,
    val programmeCount: Int = 0,
    val lastStatus: String = SourceSyncStatus.IDLE.name,
    val lastError: String? = null,
)

enum class SourceSyncStatus {
    IDLE,
    SYNCING,
    SUCCESS,
    ERROR,
}

@Entity(tableName = "epg_channels")
data class EpgChannelEntity(
    @PrimaryKey val channelId: String,
    val displayName: String,
    val countryCode: String,
    val iconUrl: String? = null,
    val programmeCount: Int = 0,
)

@Entity(tableName = "epg_programmes")
data class EpgProgrammeEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val channelId: String,
    val title: String,
    val description: String? = null,
    val startUtcMillis: Long,
    val stopUtcMillis: Long,
)
