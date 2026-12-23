package com.example.saferide.data.repository

import com.example.saferide.data.model.EndedRideSnapshot
import com.example.saferide.data.model.GpsTrackingStatus
import com.example.saferide.data.model.LocationFilterResult
import com.example.saferide.data.model.LocationRejectionReason
import com.example.saferide.data.model.RawLocationSample
import com.example.saferide.data.model.RideTrackingUiState
import com.example.saferide.data.model.TravelDirectionState
import com.example.saferide.domain.LocationFixEvaluator
import com.example.saferide.domain.TravelDirectionEstimator
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.UUID

/**
 * Single process-scoped holder for active ride tracking state.
 * Keeps raw location data strictly in memory and only while a ride is active.
 */
class RideTrackingManager(
    private val locationFixEvaluator: LocationFixEvaluator = LocationFixEvaluator(),
    private val travelDirectionEstimator: TravelDirectionEstimator = TravelDirectionEstimator(),
    private val nowEpochMillisProvider: () -> Long = { System.currentTimeMillis() },
    private val rideIdGenerator: () -> String = { "ride_${UUID.randomUUID()}" }
) {
    private val _uiState = MutableStateFlow(RideTrackingUiState())
    val uiState: StateFlow<RideTrackingUiState> = _uiState.asStateFlow()

    private val _lastEndedRide = MutableStateFlow<EndedRideSnapshot?>(null)
    val lastEndedRide: StateFlow<EndedRideSnapshot?> = _lastEndedRide.asStateFlow()

    /**
     * Transitions the ride to active searching state.
     * Returns false if a ride is already active so duplicate starts are prevented.
     */
    @Synchronized
    fun beginRideSession(): Boolean {
        if (_uiState.value.isRideActive) {
            return false
        }
        locationFixEvaluator.reset()
        travelDirectionEstimator.reset()
        _lastEndedRide.value = null
        val rideId = rideIdGenerator()
        val startMillis = nowEpochMillisProvider()
        _uiState.value = RideTrackingUiState(
            isRideActive = true,
            activeRideId = rideId,
            gpsStatus = GpsTrackingStatus.SEARCHING,
            statusMessage = "Searching for accurate GPS signal (within 30 m)...",
            latestFix = null,
            startFix = null,
            rideStartTimeMillis = startMillis,
            maxSpeedMetersPerSecond = null,
            travelDirection = TravelDirectionState(),
            elapsedSeconds = 0L,
            distanceMeters = 0f,
            errorMessage = null
        )
        return true
    }

    @Synchronized
    fun onLocationSample(
        sample: RawLocationSample,
        nowElapsedRealtimeNanos: Long,
        nowEpochMillis: Long
    ) {
        val current = _uiState.value
        if (!current.isRideActive) {
            // Privacy guard: never record location updates outside an active ride.
            return
        }

        when (
            val decision = locationFixEvaluator.evaluate(
                sample = sample,
                nowElapsedRealtimeNanos = nowElapsedRealtimeNanos,
                nowEpochMillis = nowEpochMillis
            )
        ) {
            is LocationFilterResult.Accepted -> {
                val directionState = travelDirectionEstimator.update(
                    fix = decision.displayFix,
                    isMeaningfulMovement = decision.isMeaningfulMovement
                )
                _uiState.update { state ->
                    if (!state.isRideActive) return@update state
                    val sampleSpeed = decision.displayFix.speedMetersPerSecond
                        ?.takeIf { it.isFinite() && it >= 0f }
                    val updatedMaxSpeed = when {
                        sampleSpeed == null -> state.maxSpeedMetersPerSecond
                        state.maxSpeedMetersPerSecond == null -> sampleSpeed
                        else -> maxOf(state.maxSpeedMetersPerSecond, sampleSpeed)
                    }
                    state.copy(
                        gpsStatus = GpsTrackingStatus.ACTIVE,
                        statusMessage = if (decision.displayFix.isMoving) {
                            "GPS active • Moving"
                        } else {
                            "GPS active • Stationary"
                        },
                        latestFix = decision.displayFix,
                        startFix = state.startFix ?: decision.displayFix,
                        maxSpeedMetersPerSecond = updatedMaxSpeed,
                        travelDirection = directionState,
                        distanceMeters = state.distanceMeters + decision.distanceDeltaMeters,
                        errorMessage = null
                    )
                }
            }
            is LocationFilterResult.Rejected -> {
                _uiState.update { state ->
                    if (!state.isRideActive) return@update state
                    if (state.latestFix != null) {
                        return@update state
                    }
                    val reasonText = when (decision.reason) {
                        LocationRejectionReason.STALE ->
                            "Searching • Ignoring stale GPS reading..."
                        LocationRejectionReason.INACCURATE_OR_MISSING ->
                            "Searching • Waiting for GPS accuracy within 30 m..."
                    }
                    state.copy(
                        gpsStatus = GpsTrackingStatus.SEARCHING,
                        statusMessage = reasonText
                    )
                }
            }
        }
    }

    @Synchronized
    fun onGpsAvailabilityChanged(isAvailable: Boolean) {
        _uiState.update { state ->
            if (!state.isRideActive) return@update state
            if (!isAvailable) {
                state.copy(
                    gpsStatus = GpsTrackingStatus.UNAVAILABLE,
                    statusMessage = "GPS signal is currently unavailable."
                )
            } else if (state.gpsStatus == GpsTrackingStatus.UNAVAILABLE) {
                state.copy(
                    gpsStatus = if (state.latestFix != null) {
                        GpsTrackingStatus.ACTIVE
                    } else {
                        GpsTrackingStatus.SEARCHING
                    },
                    statusMessage = if (state.latestFix != null) {
                        "GPS signal restored."
                    } else {
                        "Searching for accurate GPS signal (within 30 m)..."
                    }
                )
            } else {
                state
            }
        }
    }

    @Synchronized
    fun onGpsSearchTimedOut() {
        _uiState.update { state ->
            if (!state.isRideActive || state.latestFix != null) return@update state
            state.copy(
                gpsStatus = GpsTrackingStatus.UNAVAILABLE,
                statusMessage = "GPS signal unavailable. Move outdoors for a clearer sky view."
            )
        }
    }

    @Synchronized
    fun updateElapsedSeconds(elapsedSeconds: Long) {
        _uiState.update { state ->
            if (!state.isRideActive) return@update state
            state.copy(elapsedSeconds = elapsedSeconds.coerceAtLeast(0L))
        }
    }

    @Synchronized
    fun onLocationError(message: String) {
        _uiState.update { state ->
            if (!state.isRideActive) return@update state
            state.copy(
                gpsStatus = GpsTrackingStatus.UNAVAILABLE,
                statusMessage = message,
                errorMessage = message
            )
        }
    }

    @Synchronized
    fun endRideSession(
        statusMessage: String = "Ride ended. Location tracking stopped."
    ) {
        val current = _uiState.value
        if (current.isRideActive && current.activeRideId != null) {
            val endMillis = nowEpochMillisProvider()
            val startMillis = current.rideStartTimeMillis ?: endMillis
            val durationMillis = maxOf(
                current.elapsedSeconds * 1_000L,
                (endMillis - startMillis).coerceAtLeast(0L)
            )
            val totalDistanceMeters = current.distanceMeters.toDouble().coerceAtLeast(0.0)
            val avgSpeedMps = if (durationMillis > 0L) {
                totalDistanceMeters / (durationMillis / 1_000.0)
            } else {
                null
            }
            _lastEndedRide.value = EndedRideSnapshot(
                rideId = current.activeRideId,
                startTimeMillis = startMillis,
                endTimeMillis = endMillis,
                durationMillis = durationMillis,
                distanceMeters = totalDistanceMeters,
                averageSpeedMetersPerSecond = avgSpeedMps,
                maxSpeedMetersPerSecond = current.maxSpeedMetersPerSecond?.toDouble(),
                startLatitude = current.startFix?.latitude,
                startLongitude = current.startFix?.longitude,
                endLatitude = current.latestFix?.latitude,
                endLongitude = current.latestFix?.longitude
            )
        }

        locationFixEvaluator.reset()
        travelDirectionEstimator.reset()
        _uiState.value = RideTrackingUiState(
            isRideActive = false,
            activeRideId = null,
            gpsStatus = GpsTrackingStatus.INACTIVE,
            statusMessage = statusMessage,
            latestFix = null,
            startFix = null,
            rideStartTimeMillis = null,
            maxSpeedMetersPerSecond = null,
            travelDirection = TravelDirectionState(),
            elapsedSeconds = 0L,
            distanceMeters = 0f,
            errorMessage = null
        )
    }

    @Synchronized
    fun reportIdleGpsCondition(
        gpsStatus: GpsTrackingStatus,
        message: String
    ) {
        if (_uiState.value.isRideActive) return
        _uiState.update { state ->
            state.copy(
                gpsStatus = gpsStatus,
                statusMessage = message,
                errorMessage = null
            )
        }
    }
}
