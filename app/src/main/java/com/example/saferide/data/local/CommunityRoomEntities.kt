package com.example.saferide.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.example.saferide.data.model.CommunityFeedbackType
import com.example.saferide.data.model.CommunityHazardLifecycleStatus
import com.example.saferide.data.model.HazardSeverity
import com.example.saferide.data.model.ObservationUploadSyncState
import com.example.saferide.data.model.RoadConditionConfidence
import com.example.saferide.data.model.RoadConditionEventType
import com.example.saferide.data.model.RoadConditionSeverity
import com.example.saferide.data.model.RoadConditionSource
import com.example.saferide.data.model.RoadConditionVerificationStatus

/**
 * Offline upload queue entry for eligible road-condition observations (DB v3).
 * Never stores raw accelerometer waveforms or full ride GPS tracks.
 */
@Entity(
    tableName = "pending_community_observations",
    indices = [
        Index(value = ["ownerUid", "syncState"]),
        Index(value = ["timestampMillis"])
    ]
)
data class PendingCommunityObservationEntity(
    @PrimaryKey
    val observationId: String,
    val ownerUid: String,
    val contributorRef: String,
    val rideRef: String,
    val latitude: Double,
    val longitude: Double,
    val gpsAccuracyMeters: Float,
    val speedMetersPerSecond: Float?,
    val travelBearingDegrees: Double?,
    val isDirectionReliable: Boolean,
    val timestampMillis: Long,
    val eventType: RoadConditionEventType,
    val severity: RoadConditionSeverity,
    val confidenceLevel: RoadConditionConfidence,
    val confidenceScore: Float,
    val peakLinearAccelerationMps2: Float,
    val source: RoadConditionSource,
    val verificationStatus: RoadConditionVerificationStatus,
    val syncState: ObservationUploadSyncState,
    val retryCount: Int,
    val lastAttemptMillis: Long?,
    val lastError: String?,
    val createdAtMillis: Long
)

/**
 * Offline local cache of public server-aggregated community hazards (DB v3).
 * Shared across sessions and strictly separate from the immutable CSV dataset.
 */
@Entity(
    tableName = "cached_community_hazards",
    indices = [
        Index(value = ["lifecycleStatus"]),
        Index(value = ["updatedAtMillis"])
    ]
)
data class CachedCommunityHazardEntity(
    @PrimaryKey
    val communityHazardId: String,
    val latitude: Double,
    val longitude: Double,
    val eventCategory: RoadConditionEventType,
    val severity: HazardSeverity,
    val confidenceScore: Double,
    val lifecycleStatus: CommunityHazardLifecycleStatus,
    val independentContributorCount: Int,
    val independentRideCount: Int,
    val observationCount: Int,
    val repairReportCount: Int,
    val falsePositiveReportCount: Int,
    val firstObservedMillis: Long,
    val lastObservedMillis: Long,
    val updatedAtMillis: Long,
    val evidenceSummary: String,
    val matchesCsvHazardId: String?,
    val travelBearingDegrees: Double?,
    val sourceLabel: String
)

/**
 * Offline upload queue entry for rider repair / false-positive evidence (DB v3).
 */
@Entity(
    tableName = "pending_hazard_feedback",
    indices = [
        Index(value = ["ownerUid", "syncState"])
    ]
)
data class PendingHazardFeedbackEntity(
    @PrimaryKey
    val feedbackId: String,
    val communityHazardId: String,
    val ownerUid: String,
    val contributorRef: String,
    val feedbackType: CommunityFeedbackType,
    val note: String?,
    val timestampMillis: Long,
    val syncState: ObservationUploadSyncState,
    val retryCount: Int,
    val lastError: String?
)

/**
 * Incremental synchronization cursor for public community hazards (DB v3).
 */
@Entity(tableName = "community_sync_metadata")
data class CommunitySyncMetadataEntity(
    @PrimaryKey
    val id: String = "community_hazards_sync",
    val lastSyncedUpdatedAtMillis: Long = 0L,
    val lastSyncAttemptMillis: Long = 0L,
    val lastSyncSucceeded: Boolean = false,
    val lastError: String? = null
)
