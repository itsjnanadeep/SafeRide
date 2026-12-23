package com.example.saferide.data.model

/**
 * Explicit lifecycle for crowdsourced community road hazards.
 *
 * Only backend-controlled [COMMUNITY_CONFIRMED] hazards are promoted to trigger active forward
 * warnings; weak candidates remain informational only.
 */
enum class CommunityHazardLifecycleStatus(val label: String) {
    OBSERVED("Observed"),
    CANDIDATE("Candidate"),
    HIGH_CONFIDENCE("High Confidence"),
    COMMUNITY_CONFIRMED("Community Confirmed"),
    REPAIR_REPORTED("Repair Reported"),
    INACTIVE("Inactive");

    val isEligibleForActiveWarning: Boolean
        get() = this == COMMUNITY_CONFIRMED

    val isHistoricalOrInactive: Boolean
        get() = this == REPAIR_REPORTED || this == INACTIVE
}

enum class ObservationUploadSyncState {
    QUEUED,
    UPLOADING,
    UPLOADED,
    FAILED_RETRY,
    REJECTED_INVALID
}

enum class CommunityFeedbackType(val label: String) {
    REPAIR_EVIDENCE("Likely Repaired"),
    FALSE_POSITIVE("False Positive / Wrong Classification"),
    STILL_PRESENT("Hazard Still Present")
}

/**
 * Centralized, configurable heuristics for spatial clustering, independent contributor
 * counting, confidence scoring, parallel-road separation, and repair lifecycle transitions.
 *
 * NOTE: These values are conservative starting heuristics and require tuning against real
 * multi-rider field telemetry and Firestore production volumes.
 */
data class CommunityAggregationConfig(
    val spatialClusterRadiusMeters: Double = 20.0,
    val parallelRoadMaxHeadingDiffDegrees: Double = 45.0,
    val parallelRoadLateralSeparationMeters: Double = 10.0,
    val minObservationsForCandidate: Int = 2,
    val minIndependentContributorsForPromotion: Int = 3,
    val minIndependentRidesForPromotion: Int = 3,
    val evidenceWindowMillis: Long = 30L * 24L * 60L * 60L * 1000L,
    val minConfidenceForCandidate: Double = 0.25,
    val minConfidenceForHighConfidence: Double = 0.60,
    val minConfidenceForConfirmed: Double = 0.75,
    val csvDeduplicationRadiusMeters: Double = 25.0,
    val maxReliableGpsAccuracyMeters: Float = 30f,
    val maxSubmissionAgeMillis: Long = 7L * 24L * 60L * 60L * 1000L,
    val futureTimestampToleranceMillis: Long = 5L * 60L * 1000L,
    val maxHourlySubmissionsPerUser: Int = 30,
    val repairReportsToFlagRepairReported: Int = 2,
    val repairReportsToInactivate: Int = 4,
    val contradictoryFalsePositivePenaltyRatio: Double = 0.40,
    val cellDegreesApprox: Double = 0.00018
)

/**
 * Privacy consent preference for crowdsourced hazard intelligence.
 * Always defaults to OFF (`false`) until the rider explicitly opts in.
 */
data class CommunityContributionPreferences(
    val contributeAnonymousObservations: Boolean = false
)

/**
 * Live queue and synchronization status shown in Settings and Report tabs.
 */
data class CommunityIntelligenceStatus(
    val isContributionOptedIn: Boolean = false,
    val queuedObservationCount: Int = 0,
    val failedObservationCount: Int = 0,
    val syncedCommunityHazardCount: Int = 0,
    val confirmedCommunityHazardCount: Int = 0,
    val lastSyncedAtMillis: Long? = null,
    val isSyncing: Boolean = false,
    val lastSyncMessage: String = "Community hazard cache ready."
)

/**
 * Minimum privacy-safe road-condition observation queued for backend aggregation.
 * Never includes user email, phone number, display name, raw GPS track, or continuous sensor streams.
 */
data class CommunityObservationSubmission(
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
    val source: RoadConditionSource = RoadConditionSource.ACCELEROMETER,
    val verificationStatus: RoadConditionVerificationStatus = RoadConditionVerificationStatus.UNVERIFIED,
    val syncState: ObservationUploadSyncState = ObservationUploadSyncState.QUEUED,
    val retryCount: Int = 0,
    val lastAttemptMillis: Long? = null,
    val lastError: String? = null,
    val createdAtMillis: Long = timestampMillis
)

/**
 * Separate evidence item submitted by riders for hazard repairs or false positives.
 * Original observations are preserved; feedback re-evaluates cluster confidence server-side.
 */
data class CommunityFeedbackSubmission(
    val feedbackId: String,
    val communityHazardId: String,
    val ownerUid: String,
    val contributorRef: String,
    val feedbackType: CommunityFeedbackType,
    val note: String? = null,
    val timestampMillis: Long,
    val syncState: ObservationUploadSyncState = ObservationUploadSyncState.QUEUED,
    val retryCount: Int = 0,
    val lastError: String? = null
)

/**
 * Server-controlled shared community hazard record cached locally in Room.
 * Kept strictly separate from the immutable local CSV hazard dataset.
 */
data class CommunityHazard(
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
    val repairReportCount: Int = 0,
    val falsePositiveReportCount: Int = 0,
    val firstObservedMillis: Long,
    val lastObservedMillis: Long,
    val updatedAtMillis: Long,
    val evidenceSummary: String,
    val matchesCsvHazardId: String? = null,
    val travelBearingDegrees: Double? = null,
    val sourceLabel: String = "COMMUNITY"
) {
    val isEligibleForActiveDetection: Boolean
        get() = lifecycleStatus.isEligibleForActiveWarning && matchesCsvHazardId == null
}

/**
 * Explainable output from the deterministic confidence calculation.
 */
data class CommunityConfidenceBreakdown(
    val score: Double,
    val contributorFactor: Double,
    val rideFactor: Double,
    val qualityFactor: Double,
    val spatialFactor: Double,
    val freshnessFactor: Double,
    val contradictionPenalty: Double,
    val summary: String
)

sealed interface ObservationCollectOutcome {
    data class Enqueued(val observationId: String) : ObservationCollectOutcome
    data class Skipped(val reason: String) : ObservationCollectOutcome
}

data class CommunitySyncResult(
    val uploadedObservations: Int = 0,
    val uploadedFeedbacks: Int = 0,
    val downloadedHazards: Int = 0,
    val skippedUploadDueToOptOut: Boolean = false,
    val errorMessage: String? = null
)
