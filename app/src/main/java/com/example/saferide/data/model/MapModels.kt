package com.example.saferide.data.model

import com.example.saferide.domain.GeoBoundingBox

/**
 * Replaceable tile/style provider descriptor for MapLibre rendering.
 * Vector tiles require network connectivity and are not claimed to be cached offline.
 */
data class MapTileProviderConfig(
    val id: String = "openfreemap_liberty",
    val displayName: String = "OpenFreeMap (OSM)",
    val styleUri: String = "https://tiles.openfreemap.org/styles/liberty",
    val attribution: String = "© OpenFreeMap • © OpenStreetMap contributors",
    val requiresInternet: Boolean = true
)

enum class HazardDirectionRelation(val label: String) {
    AHEAD("Ahead in Forward Corridor"),
    OUTSIDE_CORRIDOR("Nearby Outside Corridor"),
    BEHIND("Behind Rider"),
    FIXED_HISTORICAL("Marked Fixed (Inactive)"),
    NEARBY_AREA("In Map Area")
}

/**
 * Map marker item derived from the offline CSV [RoadHazard] model without mutating the dataset.
 */
data class MapHazardMarker(
    val hazard: RoadHazard,
    val directionRelation: HazardDirectionRelation,
    val distanceMeters: Float? = null,
    val angularOffsetDegrees: Double? = null
) {
    val isActiveWarningAhead: Boolean
        get() = hazard.isActiveForDetection && directionRelation == HazardDirectionRelation.AHEAD
}

/**
 * Crowd-sourced community hazard item projected for MapLibre rendering and details inspection.
 */
data class MapCommunityMarker(
    val hazard: CommunityHazard,
    val directionRelation: HazardDirectionRelation,
    val distanceMeters: Float? = null,
    val angularOffsetDegrees: Double? = null
) {
    val isActiveWarningAhead: Boolean
        get() = hazard.lifecycleStatus.isEligibleForActiveWarning &&
            directionRelation == HazardDirectionRelation.AHEAD
}

/**
 * Interactive selection displayed in the bottom details card on MapScreen.
 */
sealed interface SelectedMapItem {
    data class CsvHazard(val marker: MapHazardMarker) : SelectedMapItem
    data class CommunityHazardItem(val marker: MapCommunityMarker) : SelectedMapItem
    data class SensorObservation(val event: RoadConditionEvent) : SelectedMapItem
}

/**
 * Recorded ride route overlay loaded from Room route points & sensor observations.
 */
data class MapRecordedRouteState(
    val ride: RideHistorySummary? = null,
    val routePoints: List<RideRoutePoint> = emptyList(),
    val rideObservations: List<RoadConditionEvent> = emptyList(),
    val isLoading: Boolean = false,
    val missingOrEmptyMessage: String? = null
) {
    val isViewingRecordedRide: Boolean
        get() = ride != null || isLoading || missingOrEmptyMessage != null
}

enum class MapLocationPermissionStatus {
    GRANTED,
    DENIED,
    GPS_DISABLED
}

data class MapViewportRegion(
    val centerLatitude: Double = DEFAULT_CENTER_LAT,
    val centerLongitude: Double = DEFAULT_CENTER_LON,
    val zoomLevel: Double = DEFAULT_ZOOM_LEVEL,
    val bounds: GeoBoundingBox = GeoBoundingBox.fromCenterAndRadius(
        centerLatitude = DEFAULT_CENTER_LAT,
        centerLongitude = DEFAULT_CENTER_LON,
        radiusMeters = DEFAULT_VIEWPORT_RADIUS_METERS
    )
) {
    companion object {
        // Default initial map center (Bengaluru) when no rider fix or recorded ride is loaded yet.
        const val DEFAULT_CENTER_LAT = 12.9716
        const val DEFAULT_CENTER_LON = 77.5946
        const val DEFAULT_ZOOM_LEVEL = 14.5
        const val DEFAULT_VIEWPORT_RADIUS_METERS = 3_000.0
    }
}

data class MapUiState(
    val tileProvider: MapTileProviderConfig = MapTileProviderConfig(),
    val datasetState: HazardDatasetState = HazardDatasetState.NotLoaded,
    val rideState: RideTrackingUiState = RideTrackingUiState(),
    val detectionEvaluation: HazardDetectionEvaluation = HazardDetectionEvaluation(),
    val locationPermissionStatus: MapLocationPermissionStatus = MapLocationPermissionStatus.GRANTED,
    val isOnline: Boolean = true,
    val mapTileLoadFailed: Boolean = false,
    val isCameraFollowEnabled: Boolean = true,
    val hazardMarkers: List<MapHazardMarker> = emptyList(),
    val activeAheadCount: Int = 0,
    val outsideCorridorCount: Int = 0,
    val behindCount: Int = 0,
    val fixedInViewCount: Int = 0,
    val communityMarkers: List<MapCommunityMarker> = emptyList(),
    val observationMarkers: List<RoadConditionEvent> = emptyList(),
    val recordedRoute: MapRecordedRouteState = MapRecordedRouteState(),
    val selectedItem: SelectedMapItem? = null,
    val canSubmitCommunityFeedback: Boolean = false,
    val feedbackStatusMessage: String? = null,
    val isLegendExpanded: Boolean = false
)
