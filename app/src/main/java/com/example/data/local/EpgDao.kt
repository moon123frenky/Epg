package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import com.example.data.model.EpgChannelEntity
import com.example.data.model.EpgProgrammeEntity
import com.example.data.model.EpgSourceEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface EpgDao {
    // Sources
    @Query("SELECT * FROM epg_sources ORDER BY id ASC")
    fun observeSources(): Flow<List<EpgSourceEntity>>

    @Query("SELECT * FROM epg_sources ORDER BY id ASC")
    suspend fun getAllSources(): List<EpgSourceEntity>

    @Query("SELECT * FROM epg_sources WHERE isEnabled = 1 ORDER BY id ASC")
    suspend fun getEnabledSources(): List<EpgSourceEntity>

    @Query("SELECT COUNT(*) FROM epg_sources")
    suspend fun countSources(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSource(source: EpgSourceEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSources(sources: List<EpgSourceEntity>)

    @Update
    suspend fun updateSource(source: EpgSourceEntity)

    @Query("UPDATE epg_sources SET isEnabled = :enabled WHERE id = :id")
    suspend fun setSourceEnabled(id: Long, enabled: Boolean)

    @Query(
        "UPDATE epg_sources SET lastStatus = :status, lastSyncedAt = :syncedAt, " +
            "channelCount = :channelCount, programmeCount = :programmeCount, lastError = :error " +
            "WHERE id = :id"
    )
    suspend fun updateSourceSyncResult(
        id: Long,
        status: String,
        syncedAt: Long?,
        channelCount: Int,
        programmeCount: Int,
        error: String?,
    )

    @Query("DELETE FROM epg_sources WHERE id = :id")
    suspend fun deleteSourceById(id: Long)

    @Query("DELETE FROM epg_sources")
    suspend fun deleteAllSources()

    // Channels & Programmes
    @Query("SELECT * FROM epg_channels ORDER BY displayName COLLATE NOCASE ASC")
    fun observeChannels(): Flow<List<EpgChannelEntity>>

    @Query("SELECT * FROM epg_programmes WHERE stopUtcMillis >= :minTimeMillis ORDER BY startUtcMillis ASC")
    fun observeUpcomingProgrammes(minTimeMillis: Long): Flow<List<EpgProgrammeEntity>>

    @Query("SELECT * FROM epg_programmes WHERE channelId = :channelId ORDER BY startUtcMillis ASC")
    suspend fun getProgrammesForChannel(channelId: String): List<EpgProgrammeEntity>

    @Query("DELETE FROM epg_channels")
    suspend fun clearChannels()

    @Query("DELETE FROM epg_programmes")
    suspend fun clearProgrammes()

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertChannels(channels: List<EpgChannelEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertProgrammes(programmes: List<EpgProgrammeEntity>)

    @Transaction
    suspend fun replaceMergedIndex(
        channels: List<EpgChannelEntity>,
        programmes: List<EpgProgrammeEntity>,
    ) {
        clearProgrammes()
        clearChannels()
        channels.chunked(400).forEach { insertChannels(it) }
        programmes.chunked(400).forEach { insertProgrammes(it) }
    }
}
