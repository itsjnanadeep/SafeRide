package com.example.saferide.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.saferide.data.model.CommunityFeedbackType
import com.example.saferide.data.model.CommunityHazard
import com.example.saferide.data.model.HazardDatasetState
import com.example.saferide.data.model.HazardDetectionEvaluation
import com.example.saferide.data.model.MapLocationPermissionStatus
import com.example.saferide.data.model.MapRecordedRouteState
import com.example.saferide.data.model.MapTileProviderConfig
import com.example.saferide.data.model.MapUiState
import com.example.saferide.data.model.MapViewportRegion
import com.example.saferide.data.model.RideTrackingUiState
import com.example.saferide.data.model.RideUserScope
import com.example.saferide.data.model.RoadConditionEvent
import com.example.saferide.data.model.SelectedMapItem
import com.example.saferide.data.repository.CommunitySyncRepository
import com.example.saferide.data.repository.HazardRepository
import com.example.saferide.data.repository.RideHistoryRepository
import com.example.saferide.data.repository.RideTrackingManager
import com.example.saferide.data.repository.RoadConditionRepository
import com.example.saferide.domain.AppContainer
import com.example.saferide.domain.GeoBoundingBox
import com.example.saferide.domain.LocationFixEvaluator
import com.example.saferide.domain.MapOverlayBuilder
import com.example.saferide.service.ActiveRideAlertController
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
import kotlinx.coroutines.launch

/**
 * Coordinates live map rendering state, viewport-scoped hazard filtering,
 * ActiveRideAlertController forward-corridor highlights, active sensor observations,
 * and user-isolated recorded ride route visualization.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class MapViewModel(
    private val hazardRepository: HazardRepository,
    private val rideTrackingManager: RideTrackingManager,
    private val activeRideAlertController: ActiveRideAlertController,
    private val roadConditionRepository: RoadConditionRepository,
    private val rideHistoryRepository: RideHistoryRepository,
    private val communitySyncRepository: CommunitySyncRepository? = null,
    private val tileProvider: MapTileProviderConfig = MapTileProviderConfig()
) : ViewModel() {

    private data class InternalFlags(
        val locationPermissionStatus: MapLocationPermissionStatus = MapLocationPermissionStatus.GRANTED,
        val isOnline: Boolean = true,
        val mapTileLoadFailed: Boolean = false,
        val isCameraFollowEnabled: Boolean = true,
        val isLegendExpanded: Boolean = false,
        val selectedItem: SelectedMapItem? = null,
        val feedbackStatusMessage: String? = null
    )

    private val flags = MutableStateFlow(InternalFlags())
    private val viewport = MutableStateFlow(MapViewportRegion())
    private val userScope = MutableStateFlow<RideUserScope>(RideUserScope.None)
    private val requestedRouteRideId = MutableStateFlow<String?>(null)

    private val recordedRouteState: StateFlow<MapRecordedRouteState> = combine(
        requestedRouteRideId,
        userScope
    ) { rideId, scope -> rideId to scope }
        .flatMapLatest { (rideId, scope): Pair<String?, RideUserScope> ->
            if (rideId.isNullOrBlank()) {
                flowOf(MapRecordedRouteState())
            } else {
                rideHistoryRepository.observeRideDetail(rideId, scope).map { detail ->
                    if (detail == null) {
                        MapRecordedRouteState(
                            missingOrEmptyMessage = "Recorded ride could not be loaded for the current account."
                        )
                    } else if (detail.routePoints.isEmpty()) {
                        MapRecordedRouteState(
                            ride = detail.ride,
                            routePoints = emptyList(),
                            rideObservations = detail.events,
                            missingOrEmptyMessage = "No GPS route points were recorded for this ride."
                        )
                    } else {
                        MapRecordedRouteState(
                            ride = detail.ride,
                            routePoints = detail.routePoints,
                            rideObservations = detail.events,
                            missingOrEmptyMessage = null
                        )
                    }
                }
            }
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = MapRecordedRouteState()
        )

    private val livePipelineFlow: Flow<Triple<HazardDatasetState, RideTrackingUiState, HazardDetectionEvaluation>> =
        combine(
            hazardRepository.datasetState,
            rideTrackingManager.uiState,
            activeRideAlertController.hazardDetectionEvaluation
        ) { dataset, ride, evaluation ->
            Triple(dataset, ride, evaluation)
        }

    private val communityHazardsFlow: Flow<List<CommunityHazard>> =
        communitySyncRepository?.cachedCommunityHazards ?: flowOf(emptyList())

    val uiState: StateFlow<MapUiState> = combine(
        livePipelineFlow,
        roadConditionRepository.rideSummary,
        recordedRouteState,
        viewport,
        combine(flags, communityHazardsFlow, userScope) { uiFlags, community, scope ->
            Triple(uiFlags, community, scope)
        }
    ) { (dataset, ride, evaluation), sensorSummary, routeState, currentViewport, (uiFlags, communityList, currentScope) ->
        val allHazards = if (dataset is HazardDatasetState.Loaded) {
            dataset.summary.allHazards
        } else {
            emptyList()
        }

        val activeObs = if (ride.isRideActive) sensorSummary.currentRideEvents else emptyList()
        val overlay = MapOverlayBuilder.build(
            allHazardsInDataset = allHazards,
            viewport = currentViewport,
            rideState = ride,
            detectionEvaluation = evaluation,
            activeRideObservations = activeObs,
            recordedRideObservations = routeState.rideObservations,
            allCommunityHazards = communityList
        )

        MapUiState(
            tileProvider = tileProvider,
            datasetState = dataset,
            rideState = ride,
            detectionEvaluation = evaluation,
            locationPermissionStatus = uiFlags.locationPermissionStatus,
            isOnline = uiFlags.isOnline,
            mapTileLoadFailed = uiFlags.mapTileLoadFailed,
            isCameraFollowEnabled = uiFlags.isCameraFollowEnabled,
            hazardMarkers = overlay.hazardMarkers,
            activeAheadCount = overlay.activeAheadCount,
            outsideCorridorCount = overlay.outsideCorridorCount,
            behindCount = overlay.behindCount,
            fixedInViewCount = overlay.fixedInViewCount,
            communityMarkers = overlay.communityMarkers,
            observationMarkers = overlay.observationMarkers,
            recordedRoute = routeState,
            selectedItem = uiFlags.selectedItem,
            canSubmitCommunityFeedback = currentScope is RideUserScope.Authenticated,
            feedbackStatusMessage = uiFlags.feedbackStatusMessage,
            isLegendExpanded = uiFlags.isLegendExpanded
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = MapUiState(tileProvider = tileProvider)
    )

    init {
        viewModelScope.launch {
            hazardRepository.loadDatasetOnce()
        }
    }

    fun onSessionModeChanged(mode: SessionMode) {
        val nextScope = when (mode) {
            is SessionMode.Authenticated -> RideUserScope.Authenticated(mode.uid)
            SessionMode.Preview -> RideUserScope.Preview
            SessionMode.Loading,
            SessionMode.Unauthenticated -> RideUserScope.None
        }
        val previous = userScope.value
        userScope.value = nextScope
        if (previous != nextScope) {
            requestedRouteRideId.value = null
            flags.value = flags.value.copy(selectedItem = null)
        }
    }

    fun onPermissionAndGpsChecked(
        hasFineLocation: Boolean,
        isLocationEnabled: Boolean
    ) {
        val status = when {
            !hasFineLocation -> MapLocationPermissionStatus.DENIED
            !isLocationEnabled -> MapLocationPermissionStatus.GPS_DISABLED
            else -> MapLocationPermissionStatus.GRANTED
        }
        flags.value = flags.value.copy(locationPermissionStatus = status)
    }

    fun onNetworkConnectivityChanged(isOnline: Boolean) {
        flags.value = flags.value.copy(
            isOnline = isOnline,
            mapTileLoadFailed = if (isOnline) false else flags.value.mapTileLoadFailed
        )
    }

    fun onMapTilesFailed() {
        flags.value = flags.value.copy(mapTileLoadFailed = true)
    }

    fun onMapTilesLoaded() {
        if (flags.value.mapTileLoadFailed) {
            flags.value = flags.value.copy(mapTileLoadFailed = false)
        }
    }

    fun onViewportChanged(
        centerLatitude: Double,
        centerLongitude: Double,
        zoomLevel: Double,
        bounds: GeoBoundingBox
    ) {
        val prev = viewport.value
        val shiftedMeters = LocationFixEvaluator.haversineDistanceMeters(
            lat1 = prev.centerLatitude,
            lon1 = prev.centerLongitude,
            lat2 = centerLatitude,
            lon2 = centerLongitude
        )
        // Only recompute viewport CSV markers on noticeable pan or zoom change.
        if (shiftedMeters >= VIEWPORT_REFETCH_THRESHOLD_METERS ||
            kotlin.math.abs(zoomLevel - prev.zoomLevel) >= ZOOM_REFETCH_THRESHOLD
        ) {
            viewport.value = MapViewportRegion(
                centerLatitude = centerLatitude,
                centerLongitude = centerLongitude,
                zoomLevel = zoomLevel,
                bounds = bounds
            )
        }
    }

    fun onRiderMovedManually() {
        if (flags.value.isCameraFollowEnabled) {
            flags.value = flags.value.copy(isCameraFollowEnabled = false)
        }
    }

    fun toggleCameraFollow() {
        flags.value = flags.value.copy(
            isCameraFollowEnabled = !flags.value.isCameraFollowEnabled
        )
    }

    fun recenterOnRider() {
        flags.value = flags.value.copy(isCameraFollowEnabled = true)
    }

    fun toggleLegend() {
        flags.value = flags.value.copy(isLegendExpanded = !flags.value.isLegendExpanded)
    }

    fun selectHazardMarker(hazardId: String) {
        val found = uiState.value.hazardMarkers.firstOrNull { it.hazard.id == hazardId } ?: return
        flags.value = flags.value.copy(
            selectedItem = SelectedMapItem.CsvHazard(found),
            feedbackStatusMessage = null
        )
    }

    fun selectCommunityMarker(communityHazardId: String) {
        val found = uiState.value.communityMarkers.firstOrNull {
            it.hazard.communityHazardId == communityHazardId
        } ?: return
        flags.value = flags.value.copy(
            selectedItem = SelectedMapItem.CommunityHazardItem(found),
            feedbackStatusMessage = null
        )
    }

    fun selectObservationMarker(eventId: String) {
        val found = uiState.value.observationMarkers.firstOrNull { it.id == eventId } ?: return
        flags.value = flags.value.copy(
            selectedItem = SelectedMapItem.SensorObservation(found),
            feedbackStatusMessage = null
        )
    }

    fun submitCommunityFeedback(
        communityHazardId: String,
        feedbackType: CommunityFeedbackType
    ) {
        val syncRepo = communitySyncRepository ?: return
        val uid = (userScope.value as? RideUserScope.Authenticated)?.uid
        if (uid == null) {
            flags.value = flags.value.copy(
                feedbackStatusMessage = "Sign in to submit repair or accuracy evidence."
            )
            return
        }
        viewModelScope.launch {
            val result = syncRepo.submitCommunityFeedback(
                communityHazardId = communityHazardId,
                feedbackType = feedbackType,
                authenticatedUid = uid
            )
            flags.value = flags.value.copy(
                feedbackStatusMessage = if (result.isSuccess) {
                    "Evidence recorded (${feedbackType.label}) and queued for backend re-evaluation."
                } else {
                    result.exceptionOrNull()?.localizedMessage ?: "Unable to queue feedback."
                }
            )
        }
    }

    fun clearSelection() {
        flags.value = flags.value.copy(
            selectedItem = null,
            feedbackStatusMessage = null
        )
    }

    fun showRecordedRideRoute(rideId: String) {
        requestedRouteRideId.value = rideId
        flags.value = flags.value.copy(
            isCameraFollowEnabled = false,
            selectedItem = null
        )
    }

    fun clearRecordedRideRoute() {
        requestedRouteRideId.value = null
        flags.value = flags.value.copy(
            isCameraFollowEnabled = true,
            selectedItem = null
        )
    }

    companion object {
        private const val VIEWPORT_REFETCH_THRESHOLD_METERS = 150f
        private const val ZOOM_REFETCH_THRESHOLD = 0.75

        fun factory(appContainer: AppContainer): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return MapViewModel(
                        hazardRepository = appContainer.hazardRepository,
                        rideTrackingManager = appContainer.rideTrackingManager,
                        activeRideAlertController = appContainer.activeRideAlertController,
                        roadConditionRepository = appContainer.roadConditionRepository,
                        rideHistoryRepository = appContainer.rideHistoryRepository,
                        communitySyncRepository = appContainer.communitySyncRepository
                    ) as T
                }
            }
    }
}
