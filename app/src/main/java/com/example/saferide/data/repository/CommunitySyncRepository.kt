package com.example.saferide.data.repository

import com.example.saferide.data.local.CachedCommunityHazardDao
import com.example.saferide.data.local.CachedCommunityHazardEntity
import com.example.saferide.data.local.CommunitySyncMetadataDao
import com.example.saferide.data.local.CommunitySyncMetadataEntity
import com.example.saferide.data.local.PendingCommunityObservationDao
import com.example.saferide.data.local.PendingCommunityObservationEntity
import com.example.saferide.data.local.PendingHazardFeedbackDao
import com.example.saferide.data.local.PendingHazardFeedbackEntity
import com.example.saferide.data.model.CommunityAggregationConfig
import com.example.saferide.data.model.CommunityFeedbackSubmission
import com.example.saferide.data.model.CommunityFeedbackType
import com.example.saferide.data.model.CommunityHazard
import com.example.saferide.data.model.CommunityHazardLifecycleStatus
import com.example.saferide.data.model.CommunityIntelligenceStatus
import com.example.saferide.data.model.CommunityObservationSubmission
import com.example.saferide.data.model.CommunitySyncResult
import com.example.saferide.data.model.ObservationCollectOutcome
import com.example.saferide.data.model.ObservationUploadSyncState
import com.example.saferide.data.model.RoadConditionEvent
import com.example.saferide.data.model.TravelDirectionState
import com.example.saferide.domain.CommunityObservationCollector
import com.example.saferide.domain.ContributorPseudonymGenerator
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Coordinates offline queueing of eligible road-condition observations, user-scoped repair feedback,
 * incremental synchronization of server-approved community hazards, and offline Room caching.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class CommunitySyncRepository(
    private val preferencesRepository: CommunityContributionPreferencesRepository,
    private val observationDao: PendingCommunityObservationDao?,
    private val cachedHazardDao: CachedCommunityHazardDao?,
    private val feedbackDao: PendingHazardFeedbackDao?,
    private val syncMetadataDao: CommunitySyncMetadataDao?,
    private val remoteDataSource: CommunityRemoteDataSource,
    private val collector: CommunityObservationCollector = CommunityObservationCollector(),
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val nowMillisProvider: () -> Long = { System.currentTimeMillis() },
    scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
) {
    private val syncMutex = Mutex()
    private val currentOwnerUid = MutableStateFlow<String?>(null)
    private val isSyncing = MutableStateFlow(false)
    private val lastSyncMessage = MutableStateFlow("Community hazard cache ready.")

    // In-memory fallback cache when Room is absent (e.g. contextless unit tests).
    private val inMemoryCache = MutableStateFlow<List<CommunityHazard>>(emptyList())

    val cachedCommunityHazards: StateFlow<List<CommunityHazard>> = (
        cachedHazardDao?.observeAll()?.map { list -> list.map { it.toDomain() } }
            ?: inMemoryCache
        )
        .stateIn(
            scope = scope,
            started = SharingStarted.Eagerly,
            initialValue = emptyList()
        )

    private val pendingObsCountFlow: Flow<Int> = currentOwnerUid.flatMapLatest { uid ->
        val dao = observationDao
        if (uid.isNullOrBlank() || dao == null) flowOf(0) else dao.observePendingCountForUser(uid)
    }

    private val failedObsCountFlow: Flow<Int> = currentOwnerUid.flatMapLatest { uid ->
        val dao = observationDao
        if (uid.isNullOrBlank() || dao == null) flowOf(0) else dao.observeFailedCountForUser(uid)
    }

    private val metadataFlow: Flow<CommunitySyncMetadataEntity?> =
        syncMetadataDao?.observe() ?: flowOf(null)

    val intelligenceStatus: StateFlow<CommunityIntelligenceStatus> = combine(
        preferencesRepository.preferences,
        pendingObsCountFlow,
        failedObsCountFlow,
        cachedCommunityHazards,
        combine(metadataFlow, isSyncing, lastSyncMessage) { meta, syncing, msg -> Triple(meta, syncing, msg) }
    ) { prefs, pending, failed, cached, (meta, syncing, msg) ->
        CommunityIntelligenceStatus(
            isContributionOptedIn = prefs.contributeAnonymousObservations,
            queuedObservationCount = pending,
            failedObservationCount = failed,
            syncedCommunityHazardCount = cached.size,
            confirmedCommunityHazardCount = cached.count {
                it.lifecycleStatus == CommunityHazardLifecycleStatus.COMMUNITY_CONFIRMED
            },
            lastSyncedAtMillis = meta?.lastSyncAttemptMillis?.takeIf { it > 0L },
            isSyncing = syncing,
            lastSyncMessage = msg
        )
    }.stateIn(
        scope = scope,
        started = SharingStarted.Eagerly,
        initialValue = CommunityIntelligenceStatus(
            isContributionOptedIn = preferencesRepository.preferences.value.contributeAnonymousObservations
        )
    )

    fun setAuthenticatedUser(uid: String?) {
        currentOwnerUid.value = uid
    }

    suspend fun enqueueObservationIfEligible(
        event: RoadConditionEvent,
        authenticatedUid: String?,
        travelDirection: TravelDirectionState
    ): ObservationCollectOutcome {
        val dao = observationDao
            ?: return ObservationCollectOutcome.Skipped("Local observation queue unavailable.")
        val isOptedIn = preferencesRepository.preferences.value.contributeAnonymousObservations

        return when (
            val buildResult = collector.prepareSubmission(
                event = event,
                isOptedIn = isOptedIn,
                authenticatedUid = authenticatedUid,
                travelDirection = travelDirection
            )
        ) {
            is CommunityObservationCollector.BuildResult.Rejected -> {
                ObservationCollectOutcome.Skipped(buildResult.reason)
            }
            is CommunityObservationCollector.BuildResult.Ready -> {
                withContext(ioDispatcher) {
                    dao.insertIfAbsent(buildResult.submission.toEntity())
                }
                ObservationCollectOutcome.Enqueued(buildResult.submission.observationId)
            }
        }
    }

    suspend fun submitCommunityFeedback(
        communityHazardId: String,
        feedbackType: CommunityFeedbackType,
        authenticatedUid: String?,
        note: String? = null
    ): Result<String> {
        if (authenticatedUid.isNullOrBlank()) {
            return Result.failure(IllegalStateException("Sign in to submit hazard repair or accuracy feedback."))
        }
        val dao = feedbackDao
            ?: return Result.failure(IllegalStateException("Local feedback queue unavailable."))
        val now = nowMillisProvider()
        val windowBucket = now / (6L * 60L * 60L * 1000L) // One feedback type per hazard per 6h window
        val feedbackId = ContributorPseudonymGenerator.deterministicFeedbackId(
            uid = authenticatedUid,
            communityHazardId = communityHazardId,
            feedbackTypeName = feedbackType.name,
            bucketWindowKey = windowBucket
        )
        val contributorRef = ContributorPseudonymGenerator.pseudonymousContributorRef(authenticatedUid)
        val entity = PendingHazardFeedbackEntity(
            feedbackId = feedbackId,
            communityHazardId = communityHazardId,
            ownerUid = authenticatedUid,
            contributorRef = contributorRef,
            feedbackType = feedbackType,
            note = note?.trim()?.take(240)?.ifBlank { null },
            timestampMillis = now,
            syncState = ObservationUploadSyncState.QUEUED,
            retryCount = 0,
            lastError = null
        )
        withContext(ioDispatcher) {
            dao.insertIfAbsent(entity)
        }
        // Best-effort immediate push; stays queued in Room if offline.
        flushPendingFeedback(authenticatedUid)
        return Result.success(feedbackId)
    }

    suspend fun synchronize(authenticatedUid: String? = currentOwnerUid.value): CommunitySyncResult {
        return syncMutex.withLock {
            isSyncing.value = true
            try {
                var uploadedObs = 0
                var uploadedFeedback = 0
                var skippedOptOut = false
                var errorMsg: String? = null

                if (!preferencesRepository.preferences.value.contributeAnonymousObservations) {
                    skippedOptOut = true
                } else if (!authenticatedUid.isNullOrBlank()) {
                    val obsResult = uploadPendingObservationsInternal(authenticatedUid)
                    uploadedObs = obsResult.first
                    errorMsg = obsResult.second
                }

                if (!authenticatedUid.isNullOrBlank()) {
                    val fbResult = flushPendingFeedbackInternal(authenticatedUid)
                    uploadedFeedback = fbResult.first
                    if (errorMsg == null) errorMsg = fbResult.second
                }

                val downloadResult = syncCommunityHazardsIncrementalInternal()
                val downloaded = downloadResult.first
                if (errorMsg == null) errorMsg = downloadResult.second

                lastSyncMessage.value = when {
                    errorMsg != null -> "Sync deferred ($errorMsg). Offline cache active."
                    skippedOptOut && downloaded == 0 ->
                        "Contribution OFF • Cached community hazards up to date."
                    else ->
                        "Synced: $uploadedObs obs uploaded, $downloaded hazards updated."
                }

                CommunitySyncResult(
                    uploadedObservations = uploadedObs,
                    uploadedFeedbacks = uploadedFeedback,
                    downloadedHazards = downloaded,
                    skippedUploadDueToOptOut = skippedOptOut,
                    errorMessage = errorMsg
                )
            } finally {
                isSyncing.value = false
            }
        }
    }

    suspend fun uploadPendingObservationsOnly(authenticatedUid: String): Int {
        return syncMutex.withLock {
            uploadPendingObservationsInternal(authenticatedUid).first
        }
    }

    private suspend fun uploadPendingObservationsInternal(authenticatedUid: String): Pair<Int, String?> {
        val dao = observationDao ?: return 0 to null
        if (!preferencesRepository.preferences.value.contributeAnonymousObservations) {
            return 0 to null
        }
        val queued = withContext(ioDispatcher) {
            dao.getUploadableForUser(authenticatedUid)
        }
        var uploadedCount = 0
        var lastErr: String? = null

        for (item in queued) {
            // Re-verify opt-in before each upload so toggling OFF halts uploads immediately.
            if (!preferencesRepository.preferences.value.contributeAnonymousObservations) {
                break
            }
            val attemptNow = nowMillisProvider()
            if (attemptNow - item.timestampMillis > MAX_SUBMISSION_AGE_MILLIS) {
                withContext(ioDispatcher) {
                    dao.updateSyncState(
                        observationId = item.observationId,
                        syncState = ObservationUploadSyncState.REJECTED_INVALID,
                        retryCount = item.retryCount,
                        attemptMillis = attemptNow,
                        lastError = "Observation expired past 7-day upload freshness window."
                    )
                }
                continue
            }
            withContext(ioDispatcher) {
                dao.updateSyncState(
                    observationId = item.observationId,
                    syncState = ObservationUploadSyncState.UPLOADING,
                    retryCount = item.retryCount,
                    attemptMillis = attemptNow,
                    lastError = null
                )
            }
            val result = remoteDataSource.uploadObservation(item.toDomain())
            if (result.isSuccess) {
                uploadedCount++
                withContext(ioDispatcher) {
                    dao.updateSyncState(
                        observationId = item.observationId,
                        syncState = ObservationUploadSyncState.UPLOADED,
                        retryCount = item.retryCount,
                        attemptMillis = attemptNow,
                        lastError = null
                    )
                }
            } else {
                val err = result.exceptionOrNull()
                val msg = err?.localizedMessage ?: "Upload deferred"
                lastErr = msg
                val nextState = if (err is IllegalArgumentException) {
                    ObservationUploadSyncState.REJECTED_INVALID
                } else {
                    ObservationUploadSyncState.FAILED_RETRY
                }
                withContext(ioDispatcher) {
                    dao.updateSyncState(
                        observationId = item.observationId,
                        syncState = nextState,
                        retryCount = item.retryCount + 1,
                        attemptMillis = attemptNow,
                        lastError = msg
                    )
                }
            }
        }
        return uploadedCount to lastErr
    }

    private suspend fun flushPendingFeedback(authenticatedUid: String): Pair<Int, String?> {
        return syncMutex.withLock {
            flushPendingFeedbackInternal(authenticatedUid)
        }
    }

    private suspend fun flushPendingFeedbackInternal(authenticatedUid: String): Pair<Int, String?> {
        val dao = feedbackDao ?: return 0 to null
        val pending = withContext(ioDispatcher) {
            dao.getUploadableForUser(authenticatedUid)
        }
        var count = 0
        var lastErr: String? = null
        for (item in pending) {
            val result = remoteDataSource.uploadFeedback(item.toDomain())
            if (result.isSuccess) {
                count++
                withContext(ioDispatcher) {
                    dao.updateSyncState(
                        feedbackId = item.feedbackId,
                        syncState = ObservationUploadSyncState.UPLOADED,
                        retryCount = item.retryCount,
                        lastError = null
                    )
                }
            } else {
                val err = result.exceptionOrNull()
                val msg = err?.localizedMessage ?: "Feedback sync deferred"
                lastErr = msg
                val nextState = if (err is IllegalArgumentException) {
                    ObservationUploadSyncState.REJECTED_INVALID
                } else {
                    ObservationUploadSyncState.FAILED_RETRY
                }
                withContext(ioDispatcher) {
                    dao.updateSyncState(
                        feedbackId = item.feedbackId,
                        syncState = nextState,
                        retryCount = item.retryCount + 1,
                        lastError = msg
                    )
                }
            }
        }
        return count to lastErr
    }

    private suspend fun syncCommunityHazardsIncrementalInternal(): Pair<Int, String?> {
        val metaDao = syncMetadataDao
        val currentCursor = withContext(ioDispatcher) {
            metaDao?.get()?.lastSyncedUpdatedAtMillis ?: 0L
        }
        val attemptMillis = nowMillisProvider()
        val remoteResult = remoteDataSource.fetchHazardsUpdatedAfter(currentCursor)
        if (remoteResult.isFailure) {
            val err = remoteResult.exceptionOrNull()?.localizedMessage ?: "Offline or unavailable"
            withContext(ioDispatcher) {
                metaDao?.upsert(
                    CommunitySyncMetadataEntity(
                        lastSyncedUpdatedAtMillis = currentCursor,
                        lastSyncAttemptMillis = attemptMillis,
                        lastSyncSucceeded = false,
                        lastError = err
                    )
                )
            }
            return 0 to err
        }

        val updates = remoteResult.getOrDefault(emptyList())
        if (updates.isNotEmpty()) {
            withContext(ioDispatcher) {
                cachedHazardDao?.upsertAll(updates.map { it.toEntity() })
            }
            if (cachedHazardDao == null) {
                val merged = inMemoryCache.value.associateBy { it.communityHazardId }.toMutableMap()
                updates.forEach { merged[it.communityHazardId] = it }
                inMemoryCache.value = merged.values.sortedByDescending { it.updatedAtMillis }
            }
        }
        val nextCursor = maxOf(
            currentCursor,
            updates.maxOfOrNull { it.updatedAtMillis } ?: currentCursor
        )
        withContext(ioDispatcher) {
            metaDao?.upsert(
                CommunitySyncMetadataEntity(
                    lastSyncedUpdatedAtMillis = nextCursor,
                    lastSyncAttemptMillis = attemptMillis,
                    lastSyncSucceeded = true,
                    lastError = null
                )
            )
        }
        return updates.size to null
    }

    companion object {
        private val MAX_SUBMISSION_AGE_MILLIS = CommunityAggregationConfig().maxSubmissionAgeMillis
    }
}

private fun CommunityObservationSubmission.toEntity(): PendingCommunityObservationEntity {
    return PendingCommunityObservationEntity(
        observationId = observationId,
        ownerUid = ownerUid,
        contributorRef = contributorRef,
        rideRef = rideRef,
        latitude = latitude,
        longitude = longitude,
        gpsAccuracyMeters = gpsAccuracyMeters,
        speedMetersPerSecond = speedMetersPerSecond,
        travelBearingDegrees = travelBearingDegrees,
        isDirectionReliable = isDirectionReliable,
        timestampMillis = timestampMillis,
        eventType = eventType,
        severity = severity,
        confidenceLevel = confidenceLevel,
        confidenceScore = confidenceScore,
        peakLinearAccelerationMps2 = peakLinearAccelerationMps2,
        source = source,
        verificationStatus = verificationStatus,
        syncState = syncState,
        retryCount = retryCount,
        lastAttemptMillis = lastAttemptMillis,
        lastError = lastError,
        createdAtMillis = createdAtMillis
    )
}

private fun PendingCommunityObservationEntity.toDomain(): CommunityObservationSubmission {
    return CommunityObservationSubmission(
        observationId = observationId,
        ownerUid = ownerUid,
        contributorRef = contributorRef,
        rideRef = rideRef,
        latitude = latitude,
        longitude = longitude,
        gpsAccuracyMeters = gpsAccuracyMeters,
        speedMetersPerSecond = speedMetersPerSecond,
        travelBearingDegrees = travelBearingDegrees,
        isDirectionReliable = isDirectionReliable,
        timestampMillis = timestampMillis,
        eventType = eventType,
        severity = severity,
        confidenceLevel = confidenceLevel,
        confidenceScore = confidenceScore,
        peakLinearAccelerationMps2 = peakLinearAccelerationMps2,
        source = source,
        verificationStatus = verificationStatus,
        syncState = syncState,
        retryCount = retryCount,
        lastAttemptMillis = lastAttemptMillis,
        lastError = lastError,
        createdAtMillis = createdAtMillis
    )
}

private fun PendingHazardFeedbackEntity.toDomain(): CommunityFeedbackSubmission {
    return CommunityFeedbackSubmission(
        feedbackId = feedbackId,
        communityHazardId = communityHazardId,
        ownerUid = ownerUid,
        contributorRef = contributorRef,
        feedbackType = feedbackType,
        note = note,
        timestampMillis = timestampMillis,
        syncState = syncState,
        retryCount = retryCount,
        lastError = lastError
    )
}

private fun CommunityHazard.toEntity(): CachedCommunityHazardEntity {
    return CachedCommunityHazardEntity(
        communityHazardId = communityHazardId,
        latitude = latitude,
        longitude = longitude,
        eventCategory = eventCategory,
        severity = severity,
        confidenceScore = confidenceScore,
        lifecycleStatus = lifecycleStatus,
        independentContributorCount = independentContributorCount,
        independentRideCount = independentRideCount,
        observationCount = observationCount,
        repairReportCount = repairReportCount,
        falsePositiveReportCount = falsePositiveReportCount,
        firstObservedMillis = firstObservedMillis,
        lastObservedMillis = lastObservedMillis,
        updatedAtMillis = updatedAtMillis,
        evidenceSummary = evidenceSummary,
        matchesCsvHazardId = matchesCsvHazardId,
        travelBearingDegrees = travelBearingDegrees,
        sourceLabel = sourceLabel
    )
}

private fun CachedCommunityHazardEntity.toDomain(): CommunityHazard {
    return CommunityHazard(
        communityHazardId = communityHazardId,
        latitude = latitude,
        longitude = longitude,
        eventCategory = eventCategory,
        severity = severity,
        confidenceScore = confidenceScore,
        lifecycleStatus = lifecycleStatus,
        independentContributorCount = independentContributorCount,
        independentRideCount = independentRideCount,
        observationCount = observationCount,
        repairReportCount = repairReportCount,
        falsePositiveReportCount = falsePositiveReportCount,
        firstObservedMillis = firstObservedMillis,
        lastObservedMillis = lastObservedMillis,
        updatedAtMillis = updatedAtMillis,
        evidenceSummary = evidenceSummary,
        matchesCsvHazardId = matchesCsvHazardId,
        travelBearingDegrees = travelBearingDegrees,
        sourceLabel = sourceLabel
    )
}
