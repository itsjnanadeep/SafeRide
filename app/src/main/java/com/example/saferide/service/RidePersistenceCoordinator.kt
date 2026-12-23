package com.example.saferide.service

import com.example.saferide.data.model.EndedRideSnapshot
import com.example.saferide.data.model.RideTrackingUiState
import com.example.saferide.data.repository.RideHistoryRepository
import com.example.saferide.data.repository.RideTrackingManager
import com.example.saferide.data.repository.RoadConditionRepository
import com.example.saferide.domain.RideRouteSampler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Coordinates lifecycle-safe Room persistence for active rides, throttled progress checkpoints,
 * discrete unverified road-condition events, clean completions, and startup recovery of interrupted rides.
 */
class RidePersistenceCoordinator(
    private val rideTrackingManager: RideTrackingManager,
    private val roadConditionRepository: RoadConditionRepository,
    private val rideHistoryRepository: RideHistoryRepository,
    private val currentUserIdProvider: () -> String?,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    private val nowMillisProvider: () -> Long = { System.currentTimeMillis() },
    private val checkpointIntervalMillis: Long = DEFAULT_CHECKPOINT_INTERVAL_MS,
    private val routeSampler: RideRouteSampler = RideRouteSampler()
) {
    private val dbMutex = Mutex()
    private val startedRideIds = HashSet<String>()
    private val completedRideIds = HashSet<String>()
    private val persistedEventIds = HashSet<String>()
    private var startCoordsSavedForRideId: String? = null
    private var lastCheckpointAtMillis = 0L

    init {
        scope.launch {
            recoverInterruptedRidesIfNeeded()
        }

        scope.launch {
            rideTrackingManager.uiState
                .distinctUntilChangedBy { state ->
                    ActiveSyncKey(
                        isRideActive = state.isRideActive,
                        activeRideId = state.activeRideId,
                        elapsedSeconds = state.elapsedSeconds,
                        distanceMeters = state.distanceMeters,
                        latestFixTimestamp = state.latestFix?.timestampMillis,
                        hasStartFix = state.startFix != null
                    )
                }
                .collectLatest { state ->
                    handleActiveRideState(state)
                }
        }

        scope.launch {
            rideTrackingManager.lastEndedRide.collect { endedSnapshot ->
                if (endedSnapshot != null) {
                    finalizeEndedRide(endedSnapshot)
                }
            }
        }

        scope.launch {
            roadConditionRepository.rideSummary.collect { summary ->
                val sessionId = summary.activeRideSessionId ?: return@collect
                val events = summary.currentRideEvents
                if (events.isEmpty()) return@collect
                persistNewEventsForRide(sessionId, events)
            }
        }
    }

    suspend fun recoverInterruptedRidesIfNeeded(): Int {
        return dbMutex.withLock {
            val activeInMemoryId = rideTrackingManager.uiState.value.activeRideId
            rideHistoryRepository.recoverInterruptedRides(activeInMemoryRideId = activeInMemoryId)
                .getOrDefault(0)
        }
    }

    /**
     * Explicitly completes the ended ride and flushes any remaining road-condition events synchronously
     * under coroutine execution (useful for deterministic verification and immediate flush).
     */
    suspend fun flushCompletedRide(endedSnapshot: EndedRideSnapshot) {
        finalizeEndedRide(endedSnapshot)
    }

    /**
     * Completes any active ride synchronously before clearing transient in-memory sensor UI state
     * on logout/preview exit without deleting any persisted SQLite ride history.
     */
    fun onSessionExited(endedSnapshot: EndedRideSnapshot?) {
        scope.launch {
            if (endedSnapshot != null) {
                finalizeEndedRide(endedSnapshot)
            }
            roadConditionRepository.clearAll()
        }
    }

    private suspend fun handleActiveRideState(state: RideTrackingUiState) {
        val rideId = state.activeRideId
        if (!state.isRideActive || rideId.isNullOrBlank()) {
            return
        }

        dbMutex.withLock {
            val startMillis = state.rideStartTimeMillis ?: nowMillisProvider()
            if (rideId !in startedRideIds) {
                val created = rideHistoryRepository.startRide(
                    rideId = rideId,
                    userId = currentUserIdProvider(),
                    startTimeMillis = startMillis,
                    startLatitude = state.startFix?.latitude,
                    startLongitude = state.startFix?.longitude
                ).getOrDefault(false)
                if (created) {
                    startedRideIds.add(rideId)
                    startCoordsSavedForRideId = if (state.startFix != null) rideId else null
                    lastCheckpointAtMillis = nowMillisProvider()
                    state.latestFix?.let { initialFix ->
                        routeSampler.considerFix(rideId, initialFix)?.let { point ->
                            rideHistoryRepository.persistRoutePoints(listOf(point))
                        }
                    }
                }
                return@withLock
            }

            if (rideId in completedRideIds) return@withLock

            state.latestFix?.let { currentFix ->
                routeSampler.considerFix(rideId, currentFix)?.let { point ->
                    rideHistoryRepository.persistRoutePoints(listOf(point))
                }
            }

            val now = nowMillisProvider()
            val needsInitialStartCoords = state.startFix != null && startCoordsSavedForRideId != rideId
            val checkpointDue = now - lastCheckpointAtMillis >= checkpointIntervalMillis
            if (!needsInitialStartCoords && !checkpointDue) {
                return@withLock
            }

            val durationMillis = maxOf(
                state.elapsedSeconds * 1_000L,
                (now - startMillis).coerceAtLeast(0L)
            )
            val distance = state.distanceMeters.toDouble().coerceAtLeast(0.0)
            val avgSpeed = if (durationMillis > 0L) distance / (durationMillis / 1_000.0) else null

            rideHistoryRepository.updateActiveRideProgress(
                rideId = rideId,
                durationMillis = durationMillis,
                distanceMeters = distance,
                averageSpeedMetersPerSecond = avgSpeed,
                maxSpeedMetersPerSecond = state.maxSpeedMetersPerSecond?.toDouble(),
                startLatitude = state.startFix?.latitude,
                startLongitude = state.startFix?.longitude,
                endLatitude = state.latestFix?.latitude,
                endLongitude = state.latestFix?.longitude
            )

            if (state.startFix != null) {
                startCoordsSavedForRideId = rideId
            }
            lastCheckpointAtMillis = now
        }
    }

    private suspend fun persistNewEventsForRide(
        rideId: String,
        events: List<com.example.saferide.data.model.RoadConditionEvent>
    ) {
        dbMutex.withLock {
            if (rideId !in startedRideIds) {
                val activeState = rideTrackingManager.uiState.value
                val startMillis = activeState.rideStartTimeMillis ?: nowMillisProvider()
                val created = rideHistoryRepository.startRide(
                    rideId = rideId,
                    userId = currentUserIdProvider(),
                    startTimeMillis = startMillis,
                    startLatitude = activeState.startFix?.latitude,
                    startLongitude = activeState.startFix?.longitude
                ).getOrDefault(false)
                if (created) {
                    startedRideIds.add(rideId)
                }
            }

            val unseen = events.filter { it.rideSessionId == rideId && it.id !in persistedEventIds }
            if (unseen.isEmpty()) return@withLock

            val result = rideHistoryRepository.persistRoadConditionEvents(unseen)
            if (result.isSuccess) {
                unseen.forEach { persistedEventIds.add(it.id) }
            }
        }
    }

    private suspend fun finalizeEndedRide(snapshot: EndedRideSnapshot) {
        dbMutex.withLock {
            val rideId = snapshot.rideId
            if (rideId in completedRideIds) return@withLock

            if (rideId !in startedRideIds) {
                rideHistoryRepository.startRide(
                    rideId = rideId,
                    userId = currentUserIdProvider(),
                    startTimeMillis = snapshot.startTimeMillis,
                    startLatitude = snapshot.startLatitude,
                    startLongitude = snapshot.startLongitude
                )
                startedRideIds.add(rideId)
            }

            // Flush any events recorded right before endRideSession cleared activeRideSessionId.
            val currentEvents = roadConditionRepository.getEventsForCurrentRide()
                .filter { it.rideSessionId == rideId && it.id !in persistedEventIds }
            if (currentEvents.isNotEmpty()) {
                val inserted = rideHistoryRepository.persistRoadConditionEvents(currentEvents)
                if (inserted.isSuccess) {
                    currentEvents.forEach { persistedEventIds.add(it.id) }
                }
            }

            // Capture final end fix as route endpoint if distinct from last sampled point.
            if (snapshot.endLatitude != null && snapshot.endLongitude != null) {
                val finalFix = com.example.saferide.data.model.AcceptedLocationFix(
                    latitude = snapshot.endLatitude,
                    longitude = snapshot.endLongitude,
                    accuracyMeters = 10f,
                    timestampMillis = snapshot.endTimeMillis,
                    isMoving = false,
                    speedMetersPerSecond = null
                )
                routeSampler.considerFix(rideId, finalFix)?.let { point ->
                    rideHistoryRepository.persistRoutePoints(listOf(point))
                }
            }
            routeSampler.reset()

            rideHistoryRepository.completeRide(
                rideId = rideId,
                endTimeMillis = snapshot.endTimeMillis,
                durationMillis = snapshot.durationMillis,
                distanceMeters = snapshot.distanceMeters,
                averageSpeedMetersPerSecond = snapshot.averageSpeedMetersPerSecond,
                maxSpeedMetersPerSecond = snapshot.maxSpeedMetersPerSecond,
                startLatitude = snapshot.startLatitude,
                startLongitude = snapshot.startLongitude,
                endLatitude = snapshot.endLatitude,
                endLongitude = snapshot.endLongitude
            )
            completedRideIds.add(rideId)
        }
    }

    private data class ActiveSyncKey(
        val isRideActive: Boolean,
        val activeRideId: String?,
        val elapsedSeconds: Long,
        val distanceMeters: Float,
        val latestFixTimestamp: Long?,
        val hasStartFix: Boolean
    )

    companion object {
        const val DEFAULT_CHECKPOINT_INTERVAL_MS = 15_000L
    }
}
