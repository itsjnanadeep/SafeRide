package com.example.saferide.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.saferide.data.model.AcceptedLocationFix
import com.example.saferide.data.model.GpsTrackingStatus
import com.example.saferide.data.model.HazardDatasetState
import com.example.saferide.data.model.HazardDetectionEvaluation
import com.example.saferide.data.model.HomeDashboardData
import com.example.saferide.data.model.RideTrackingUiState
import com.example.saferide.data.model.RoadConditionMonitorState
import com.example.saferide.data.model.TravelDirectionState
import com.example.saferide.data.model.VoiceAlertPreferences
import com.example.saferide.data.model.VoiceAlertSnapshot
import com.example.saferide.data.repository.HazardRepository
import com.example.saferide.data.repository.RideTrackingManager
import com.example.saferide.data.repository.RoadConditionRepository
import com.example.saferide.data.repository.RoadConditionRideSummary
import com.example.saferide.domain.AppContainer
import com.example.saferide.domain.ForwardHazardDetector
import com.example.saferide.domain.GetHomeDashboardUseCase
import com.example.saferide.service.ActiveRideAlertController
import com.example.saferide.service.RoadConditionMonitor
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.launch

/**
 * Dialogs presented on HomeScreen during Start Ride pre-checks.
 */
sealed interface HomeDialogState {
    data object None : HomeDialogState
    data object SignInRequired : HomeDialogState
    data object LocationRationale : HomeDialogState
    data class PermissionDenied(val approximateOnlyGranted: Boolean) : HomeDialogState
    data object PermissionPermanentlyDenied : HomeDialogState
    data object GpsDisabled : HomeDialogState
}

/**
 * Coordinates Home dashboard info, live ride tracking state, offline hazard dataset loading,
 * and Start Ride permission flow.
 */
class HomeViewModel(
    getHomeDashboardUseCase: GetHomeDashboardUseCase,
    private val rideTrackingManager: RideTrackingManager,
    private val hazardRepository: HazardRepository? = null,
    private val forwardHazardDetector: ForwardHazardDetector = ForwardHazardDetector(),
    private val activeRideAlertController: ActiveRideAlertController? = null,
    private val roadConditionMonitor: RoadConditionMonitor? = null,
    roadConditionRepository: RoadConditionRepository? = null
) : ViewModel() {

    val dashboardData: HomeDashboardData = getHomeDashboardUseCase()
    val rideState: StateFlow<RideTrackingUiState> = rideTrackingManager.uiState

    val hazardDatasetState: StateFlow<HazardDatasetState> =
        hazardRepository?.datasetState
            ?: MutableStateFlow(HazardDatasetState.NotLoaded).asStateFlow()

    val voiceAlertPreferences: StateFlow<VoiceAlertPreferences> =
        activeRideAlertController?.voiceAlertPreferences
            ?: MutableStateFlow(VoiceAlertPreferences()).asStateFlow()

    val voiceAlertSnapshot: StateFlow<VoiceAlertSnapshot> =
        activeRideAlertController?.voiceAlertSnapshot
            ?: MutableStateFlow(VoiceAlertSnapshot()).asStateFlow()

    val roadConditionMonitorState: StateFlow<RoadConditionMonitorState> =
        roadConditionMonitor?.monitorState
            ?: MutableStateFlow(RoadConditionMonitorState()).asStateFlow()

    val roadConditionSummary: StateFlow<RoadConditionRideSummary> =
        roadConditionRepository?.rideSummary
            ?: MutableStateFlow(RoadConditionRideSummary()).asStateFlow()

    private val _hazardDetectionEvaluation = MutableStateFlow(
        HazardDetectionEvaluation(
            detectionRadiusMeters = forwardHazardDetector.detectionRadiusMeters,
            corridorHalfAngleDegrees = forwardHazardDetector.corridorHalfAngleDegrees
        )
    )
    val hazardDetectionEvaluation: StateFlow<HazardDetectionEvaluation> =
        activeRideAlertController?.hazardDetectionEvaluation ?: _hazardDetectionEvaluation.asStateFlow()

    private val _dialogState = MutableStateFlow<HomeDialogState>(HomeDialogState.None)
    val dialogState: StateFlow<HomeDialogState> = _dialogState.asStateFlow()

    init {
        if (activeRideAlertController != null) {
            activeRideAlertController.preloadDataset()
        } else if (hazardRepository != null) {
            viewModelScope.launch {
                hazardRepository.loadDatasetOnce()
            }
            viewModelScope.launch {
                combine(rideState, hazardDatasetState) { ride, dataset -> ride to dataset }
                    .distinctUntilChangedBy { (ride, dataset) ->
                        DetectionInputKey(
                            isRideActive = ride.isRideActive,
                            fix = ride.latestFix,
                            travelDirection = ride.travelDirection,
                            isDatasetLoaded = dataset is HazardDatasetState.Loaded
                        )
                    }
                    .collectLatest { (ride, dataset) ->
                        if (!ride.isRideActive) {
                            forwardHazardDetector.reset()
                        }
                        val fix = ride.latestFix
                        if (!ride.isRideActive || fix == null || dataset !is HazardDatasetState.Loaded) {
                            _hazardDetectionEvaluation.value = HazardDetectionEvaluation(
                                directionState = ride.travelDirection,
                                detectionRadiusMeters = forwardHazardDetector.detectionRadiusMeters,
                                corridorHalfAngleDegrees = forwardHazardDetector.corridorHalfAngleDegrees
                            )
                            return@collectLatest
                        }

                        val nearbyWithinRange = hazardRepository.findNearbyActiveHazards(
                            latitude = fix.latitude,
                            longitude = fix.longitude,
                            radiusMeters = forwardHazardDetector.detectionRadiusMeters
                        )
                        _hazardDetectionEvaluation.value = forwardHazardDetector.evaluateNearbyActive(
                            riderLatitude = fix.latitude,
                            riderLongitude = fix.longitude,
                            directionState = ride.travelDirection,
                            nearbyActiveHazards = nearbyWithinRange
                        )
                    }
            }
        }
    }

    private data class DetectionInputKey(
        val isRideActive: Boolean,
        val fix: AcceptedLocationFix?,
        val travelDirection: TravelDirectionState,
        val isDatasetLoaded: Boolean
    )

    fun onStartRideRequested(
        isAuthenticated: Boolean,
        hasFineLocation: Boolean,
        isLocationEnabled: Boolean,
        shouldShowRationale: Boolean,
        hasRequestedBefore: Boolean
    ): Boolean {
        if (rideState.value.isRideActive) {
            return false
        }

        if (!isAuthenticated) {
            _dialogState.value = HomeDialogState.SignInRequired
            return false
        }

        if (!hasFineLocation) {
            if (!hasRequestedBefore || shouldShowRationale) {
                _dialogState.value = HomeDialogState.LocationRationale
            } else {
                rideTrackingManager.reportIdleGpsCondition(
                    gpsStatus = GpsTrackingStatus.PERMISSION_PERMANENTLY_DENIED,
                    message = "Location permission is blocked. Enable precise location in App Settings."
                )
                _dialogState.value = HomeDialogState.PermissionPermanentlyDenied
            }
            return false
        }

        if (!isLocationEnabled) {
            rideTrackingManager.reportIdleGpsCondition(
                gpsStatus = GpsTrackingStatus.GPS_DISABLED,
                message = "Device GPS is turned off. Enable Location Services to start tracking."
            )
            _dialogState.value = HomeDialogState.GpsDisabled
            return false
        }

        val started = rideTrackingManager.beginRideSession()
        if (started) {
            activeRideAlertController?.onRideStarted()
            roadConditionMonitor?.onRideStarted()
        }
        return started
    }

    fun onLocationPermissionResult(
        fineGranted: Boolean,
        coarseGranted: Boolean,
        shouldShowRationale: Boolean,
        isLocationEnabled: Boolean
    ): Boolean {
        if (fineGranted) {
            if (!isLocationEnabled) {
                rideTrackingManager.reportIdleGpsCondition(
                    gpsStatus = GpsTrackingStatus.GPS_DISABLED,
                    message = "Device GPS is turned off. Enable Location Services to start tracking."
                )
                _dialogState.value = HomeDialogState.GpsDisabled
                return false
            }
            _dialogState.value = HomeDialogState.None
            val started = rideTrackingManager.beginRideSession()
            if (started) {
                activeRideAlertController?.onRideStarted()
                roadConditionMonitor?.onRideStarted()
            }
            return started
        }

        if (shouldShowRationale) {
            val msg = if (coarseGranted) {
                "Precise GPS permission is required. Approximate location alone is not accurate enough for motorcycle hazard tracking."
            } else {
                "Location permission was denied. SafeRide needs GPS access while a ride is active."
            }
            rideTrackingManager.reportIdleGpsCondition(
                gpsStatus = GpsTrackingStatus.PERMISSION_DENIED,
                message = msg
            )
            _dialogState.value = HomeDialogState.PermissionDenied(approximateOnlyGranted = coarseGranted)
        } else {
            rideTrackingManager.reportIdleGpsCondition(
                gpsStatus = GpsTrackingStatus.PERMISSION_PERMANENTLY_DENIED,
                message = "Location permission is permanently denied. Enable precise location in App Settings."
            )
            _dialogState.value = HomeDialogState.PermissionPermanentlyDenied
        }
        return false
    }

    fun onResumeCheck(
        hasFineLocation: Boolean,
        isLocationEnabled: Boolean
    ) {
        val current = rideState.value
        if (current.isRideActive) return

        if ((current.gpsStatus == GpsTrackingStatus.PERMISSION_DENIED ||
                current.gpsStatus == GpsTrackingStatus.PERMISSION_PERMANENTLY_DENIED) &&
            hasFineLocation
        ) {
            rideTrackingManager.endRideSession("Location permission granted. Ready to start ride.")
        } else if (current.gpsStatus == GpsTrackingStatus.GPS_DISABLED && isLocationEnabled) {
            rideTrackingManager.endRideSession("GPS enabled. Ready to start ride.")
        }
    }

    fun onEndRideRequested() {
        roadConditionMonitor?.onRideStopped()
        activeRideAlertController?.onRideStopped()
        rideTrackingManager.endRideSession("Ride ended. Location tracking stopped.")
    }

    fun dismissDialog() {
        _dialogState.value = HomeDialogState.None
    }

    companion object {
        fun factory(appContainer: AppContainer): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return HomeViewModel(
                        getHomeDashboardUseCase = appContainer.getHomeDashboardUseCase,
                        rideTrackingManager = appContainer.rideTrackingManager,
                        hazardRepository = appContainer.hazardRepository,
                        activeRideAlertController = appContainer.activeRideAlertController,
                        roadConditionMonitor = appContainer.roadConditionMonitor,
                        roadConditionRepository = appContainer.roadConditionRepository
                    ) as T
                }
            }
    }
}
