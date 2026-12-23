package com.example.saferide.service

import com.example.saferide.data.model.AcceptedLocationFix
import com.example.saferide.data.model.GpsTrackingStatus
import com.example.saferide.data.model.HazardDatasetState
import com.example.saferide.data.model.HazardDetectionEvaluation
import com.example.saferide.data.model.TravelDirectionState
import com.example.saferide.data.model.VoiceAlertPreferences
import com.example.saferide.data.model.VoiceAlertSnapshot
import com.example.saferide.data.repository.HazardRepository
import com.example.saferide.data.repository.RideTrackingManager
import com.example.saferide.data.repository.VoiceAlertPreferencesRepository
import com.example.saferide.domain.ForwardHazardDetector
import com.example.saferide.domain.HazardVoiceAlertCoordinator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.launch

/**
 * Process-scoped coordinator connecting live GPS ride updates, offline hazard detection,
 * and staged Text-to-Speech announcements so alerts work both on HomeScreen and while backgrounded.
 */
class ActiveRideAlertController(
    private val rideTrackingManager: RideTrackingManager,
    private val hazardRepository: HazardRepository,
    private val preferencesRepository: VoiceAlertPreferencesRepository,
    private val speechEngine: SpeechEngine,
    private val forwardHazardDetector: ForwardHazardDetector = ForwardHazardDetector(),
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
) {
    private val voiceAlertCoordinator = HazardVoiceAlertCoordinator(
        speechEngine = speechEngine,
        preferencesRepository = preferencesRepository,
        coroutineScope = scope
    )

    private val _hazardDetectionEvaluation = MutableStateFlow(
        HazardDetectionEvaluation(
            detectionRadiusMeters = forwardHazardDetector.detectionRadiusMeters,
            corridorHalfAngleDegrees = forwardHazardDetector.corridorHalfAngleDegrees
        )
    )
    val hazardDetectionEvaluation: StateFlow<HazardDetectionEvaluation> =
        _hazardDetectionEvaluation.asStateFlow()

    val voiceAlertSnapshot: StateFlow<VoiceAlertSnapshot> = voiceAlertCoordinator.snapshot
    val voiceAlertPreferences: StateFlow<VoiceAlertPreferences> = preferencesRepository.preferences

    private data class MonitoringKey(
        val isRideActive: Boolean,
        val gpsStatus: GpsTrackingStatus,
        val latestFix: AcceptedLocationFix?,
        val travelDirection: TravelDirectionState,
        val isDatasetLoaded: Boolean
    )

    init {
        scope.launch {
            hazardRepository.loadDatasetOnce()
        }

        scope.launch {
            combine(
                rideTrackingManager.uiState,
                hazardRepository.datasetState
            ) { rideState, datasetState ->
                rideState to datasetState
            }
                .distinctUntilChangedBy { (rideState, datasetState) ->
                    MonitoringKey(
                        isRideActive = rideState.isRideActive,
                        gpsStatus = rideState.gpsStatus,
                        latestFix = rideState.latestFix,
                        travelDirection = rideState.travelDirection,
                        isDatasetLoaded = datasetState is HazardDatasetState.Loaded
                    )
                }
                .collectLatest { (rideState, datasetState) ->
                    if (!rideState.isRideActive) {
                        onRideStopped()
                        return@collectLatest
                    }

                    voiceAlertCoordinator.onRideStarted()
                    val fix = rideState.latestFix
                    if (fix == null || datasetState !is HazardDatasetState.Loaded) {
                        val emptyEval = HazardDetectionEvaluation(
                            directionState = rideState.travelDirection,
                            detectionRadiusMeters = forwardHazardDetector.detectionRadiusMeters,
                            corridorHalfAngleDegrees = forwardHazardDetector.corridorHalfAngleDegrees
                        )
                        _hazardDetectionEvaluation.value = emptyEval
                        voiceAlertCoordinator.onDetectionUpdate(rideState, emptyEval)
                        return@collectLatest
                    }

                    val nearbyWithinRange = hazardRepository.findNearbyActiveHazards(
                        latitude = fix.latitude,
                        longitude = fix.longitude,
                        radiusMeters = forwardHazardDetector.detectionRadiusMeters
                    )
                    val evaluation = forwardHazardDetector.evaluateNearbyActive(
                        riderLatitude = fix.latitude,
                        riderLongitude = fix.longitude,
                        directionState = rideState.travelDirection,
                        nearbyActiveHazards = nearbyWithinRange
                    )
                    _hazardDetectionEvaluation.value = evaluation
                    voiceAlertCoordinator.onDetectionUpdate(rideState, evaluation)
                }
        }
    }

    fun onRideStarted() {
        scope.launch {
            hazardRepository.loadDatasetOnce()
        }
        voiceAlertCoordinator.onRideStarted()
    }

    fun onRideStopped() {
        forwardHazardDetector.reset()
        voiceAlertCoordinator.onRideEnded()
        _hazardDetectionEvaluation.value = HazardDetectionEvaluation(
            detectionRadiusMeters = forwardHazardDetector.detectionRadiusMeters,
            corridorHalfAngleDegrees = forwardHazardDetector.corridorHalfAngleDegrees
        )
    }

    fun preloadDataset() {
        scope.launch {
            hazardRepository.loadDatasetOnce()
        }
    }
}
