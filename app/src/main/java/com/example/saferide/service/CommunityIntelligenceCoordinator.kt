package com.example.saferide.service

import com.example.saferide.data.repository.CommunityContributionPreferencesRepository
import com.example.saferide.data.repository.CommunitySyncRepository
import com.example.saferide.data.repository.RideTrackingManager
import com.example.saferide.data.repository.RoadConditionRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Coordinates community road-intelligence lifecycle:
 * - Enqueues eligible discrete road-condition observations during active rides (only when opted in & authenticated).
 * - Triggers deferred upload & incremental community-hazard sync on startup, ride end, opt-in enable, and manual sync.
 * - Immediately stops observation queueing/uploading when user disables contribution or signs out.
 */
class CommunityIntelligenceCoordinator(
    private val rideTrackingManager: RideTrackingManager,
    private val roadConditionRepository: RoadConditionRepository,
    private val preferencesRepository: CommunityContributionPreferencesRepository,
    private val syncRepository: CommunitySyncRepository,
    private val currentUserIdProvider: () -> String?,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
) {
    private val mutex = Mutex()
    private val processedEventIds = HashSet<String>()

    init {
        syncRepository.setAuthenticatedUser(currentUserIdProvider())

        scope.launch {
            syncRepository.synchronize(currentUserIdProvider())
        }

        // Watch discrete sensor observations (never raw accelerometer streams).
        scope.launch {
            roadConditionRepository.rideSummary.collect { summary ->
                val activeSession = summary.activeRideSessionId ?: return@collect
                val direction = rideTrackingManager.uiState.value.travelDirection
                val uid = currentUserIdProvider()
                mutex.withLock {
                    for (event in summary.currentRideEvents) {
                        if (event.rideSessionId != activeSession) continue
                        if (!processedEventIds.add(event.id)) continue
                        syncRepository.enqueueObservationIfEligible(
                            event = event,
                            authenticatedUid = uid,
                            travelDirection = direction
                        )
                    }
                }
            }
        }

        // Sync after ride finishes so active riding avoids unnecessary network bursts.
        scope.launch {
            rideTrackingManager.lastEndedRide.collect { ended ->
                if (ended != null) {
                    syncRepository.synchronize(currentUserIdProvider())
                }
            }
        }

        // Respect opt-in / opt-out changes immediately without deleting unrelated local rides.
        scope.launch {
            preferencesRepository.preferences
                .map { it.contributeAnonymousObservations }
                .distinctUntilChanged()
                .collectLatest { optedIn ->
                    if (optedIn) {
                        syncRepository.synchronize(currentUserIdProvider())
                    }
                }
        }
    }

    fun onAuthenticatedSessionChanged(authenticatedUid: String?) {
        syncRepository.setAuthenticatedUser(authenticatedUid)
        scope.launch {
            syncRepository.synchronize(authenticatedUid)
        }
    }

    fun triggerManualSync() {
        scope.launch {
            syncRepository.synchronize(currentUserIdProvider())
        }
    }
}
