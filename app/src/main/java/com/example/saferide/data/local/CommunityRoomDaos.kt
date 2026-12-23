package com.example.saferide.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.example.saferide.data.model.ObservationUploadSyncState
import kotlinx.coroutines.flow.Flow

@Dao
interface PendingCommunityObservationDao {

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIfAbsent(entity: PendingCommunityObservationEntity): Long

    @Query(
        """
        SELECT * FROM pending_community_observations
        WHERE ownerUid = :ownerUid AND syncState IN ('QUEUED', 'FAILED_RETRY')
        ORDER BY createdAtMillis ASC
        LIMIT :limit
        """
    )
    suspend fun getUploadableForUser(
        ownerUid: String,
        limit: Int = 50
    ): List<PendingCommunityObservationEntity>

    @Query(
        "SELECT COUNT(*) FROM pending_community_observations WHERE ownerUid = :ownerUid AND syncState IN ('QUEUED', 'FAILED_RETRY', 'UPLOADING')"
    )
    fun observePendingCountForUser(ownerUid: String): Flow<Int>

    @Query(
        "SELECT COUNT(*) FROM pending_community_observations WHERE ownerUid = :ownerUid AND syncState = 'FAILED_RETRY'"
    )
    fun observeFailedCountForUser(ownerUid: String): Flow<Int>

    @Query(
        "UPDATE pending_community_observations SET syncState = :syncState, retryCount = :retryCount, lastAttemptMillis = :attemptMillis, lastError = :lastError WHERE observationId = :observationId"
    )
    suspend fun updateSyncState(
        observationId: String,
        syncState: ObservationUploadSyncState,
        retryCount: Int,
        attemptMillis: Long,
        lastError: String?
    )

    @Query("SELECT * FROM pending_community_observations WHERE observationId = :observationId LIMIT 1")
    suspend fun getById(observationId: String): PendingCommunityObservationEntity?
}

@Dao
interface CachedCommunityHazardDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(hazards: List<CachedCommunityHazardEntity>)

    @Query("SELECT * FROM cached_community_hazards ORDER BY updatedAtMillis DESC")
    fun observeAll(): Flow<List<CachedCommunityHazardEntity>>

    @Query("SELECT * FROM cached_community_hazards ORDER BY updatedAtMillis DESC")
    suspend fun getAll(): List<CachedCommunityHazardEntity>

    @Query("SELECT * FROM cached_community_hazards WHERE communityHazardId = :hazardId LIMIT 1")
    suspend fun getById(hazardId: String): CachedCommunityHazardEntity?
}

@Dao
interface PendingHazardFeedbackDao {

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIfAbsent(entity: PendingHazardFeedbackEntity): Long

    @Query(
        """
        SELECT * FROM pending_hazard_feedback
        WHERE ownerUid = :ownerUid AND syncState IN ('QUEUED', 'FAILED_RETRY')
        ORDER BY timestampMillis ASC
        LIMIT :limit
        """
    )
    suspend fun getUploadableForUser(
        ownerUid: String,
        limit: Int = 50
    ): List<PendingHazardFeedbackEntity>

    @Query(
        "UPDATE pending_hazard_feedback SET syncState = :syncState, retryCount = :retryCount, lastError = :lastError WHERE feedbackId = :feedbackId"
    )
    suspend fun updateSyncState(
        feedbackId: String,
        syncState: ObservationUploadSyncState,
        retryCount: Int,
        lastError: String?
    )

    @Query("SELECT COUNT(*) FROM pending_hazard_feedback WHERE ownerUid = :ownerUid AND syncState IN ('QUEUED', 'FAILED_RETRY', 'UPLOADING')")
    fun observePendingCountForUser(ownerUid: String): Flow<Int>
}

@Dao
interface CommunitySyncMetadataDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(metadata: CommunitySyncMetadataEntity)

    @Query("SELECT * FROM community_sync_metadata WHERE id = :id LIMIT 1")
    suspend fun get(id: String = "community_hazards_sync"): CommunitySyncMetadataEntity?

    @Query("SELECT * FROM community_sync_metadata WHERE id = :id LIMIT 1")
    fun observe(id: String = "community_hazards_sync"): Flow<CommunitySyncMetadataEntity?>
}
