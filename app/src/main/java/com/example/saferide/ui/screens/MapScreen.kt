package com.example.saferide.ui.screens

import android.content.Context
import android.graphics.Color as AndroidColor
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Bundle
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.LocationOff
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.ReportProblem
import androidx.compose.material.icons.rounded.Route
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.saferide.data.model.CommunityFeedbackType
import com.example.saferide.data.model.CommunityHazardLifecycleStatus
import com.example.saferide.data.model.GpsTrackingStatus
import com.example.saferide.data.model.HazardDatasetState
import com.example.saferide.data.model.HazardDirectionRelation
import com.example.saferide.data.model.HazardSeverity
import com.example.saferide.data.model.HazardStatus
import com.example.saferide.data.model.MapCommunityMarker
import com.example.saferide.data.model.MapHazardMarker
import com.example.saferide.data.model.MapLocationPermissionStatus
import com.example.saferide.data.model.MapTileProviderConfig
import com.example.saferide.data.model.MapUiState
import com.example.saferide.data.model.RoadConditionEvent
import com.example.saferide.data.model.SelectedMapItem
import com.example.saferide.domain.GeoBoundingBox
import com.example.saferide.domain.MapGeoJsonSerializer
import com.example.saferide.ui.components.SafeRideCard
import com.example.saferide.ui.components.StatusPill
import com.example.saferide.ui.theme.SafeRideBackground
import com.example.saferide.ui.theme.SafeRideDarkNavy
import com.example.saferide.ui.theme.SafeRideError
import com.example.saferide.ui.theme.SafeRideErrorContainer
import com.example.saferide.ui.theme.SafeRideGold
import com.example.saferide.ui.theme.SafeRideGoldSoft
import com.example.saferide.ui.theme.SafeRideNavy
import com.example.saferide.ui.theme.SafeRideNavyTint
import com.example.saferide.ui.theme.SafeRideOutline
import com.example.saferide.ui.theme.SafeRideSecondaryText
import com.example.saferide.ui.theme.SafeRideSuccess
import com.example.saferide.ui.theme.SafeRideSurface
import com.example.saferide.ui.theme.SafeRideTheme
import com.example.saferide.ui.viewmodel.MapViewModel
import com.example.saferide.utils.LocationPermissionHelper
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonOptions
import org.maplibre.android.style.sources.GeoJsonSource
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Stateful Map tab route integrating [MapViewModel], device connectivity/permission status,
 * and MapLibre rendering.
 */
@Composable
fun MapRoute(
    mapViewModel: MapViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val uiState by mapViewModel.uiState.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) {
        mapViewModel.onPermissionAndGpsChecked(
            hasFineLocation = LocationPermissionHelper.hasFineLocationPermission(context),
            isLocationEnabled = LocationPermissionHelper.isLocationEnabled(context)
        )
        mapViewModel.onNetworkConnectivityChanged(isNetworkCurrentlyOnline(context))
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                mapViewModel.onPermissionAndGpsChecked(
                    hasFineLocation = LocationPermissionHelper.hasFineLocationPermission(context),
                    isLocationEnabled = LocationPermissionHelper.isLocationEnabled(context)
                )
                mapViewModel.onNetworkConnectivityChanged(isNetworkCurrentlyOnline(context))
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    DisposableEffect(context) {
        val connectivityManager =
            context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                mapViewModel.onNetworkConnectivityChanged(true)
            }

            override fun onLost(network: Network) {
                mapViewModel.onNetworkConnectivityChanged(isNetworkCurrentlyOnline(context))
            }
        }
        runCatching { connectivityManager?.registerDefaultNetworkCallback(callback) }
        onDispose {
            runCatching { connectivityManager?.unregisterNetworkCallback(callback) }
        }
    }

    var recenterTrigger by remember { mutableIntStateOf(0) }

    MapScreen(
        uiState = uiState,
        recenterTrigger = recenterTrigger,
        onViewportChanged = mapViewModel::onViewportChanged,
        onManualMapMove = mapViewModel::onRiderMovedManually,
        onToggleCameraFollow = mapViewModel::toggleCameraFollow,
        onRecenterClick = {
            mapViewModel.recenterOnRider()
            recenterTrigger++
        },
        onToggleLegend = mapViewModel::toggleLegend,
        onSelectHazard = mapViewModel::selectHazardMarker,
        onSelectCommunityHazard = mapViewModel::selectCommunityMarker,
        onSelectObservation = mapViewModel::selectObservationMarker,
        onSubmitCommunityFeedback = mapViewModel::submitCommunityFeedback,
        onClearSelection = mapViewModel::clearSelection,
        onClearRecordedRoute = mapViewModel::clearRecordedRideRoute,
        onMapTilesFailed = mapViewModel::onMapTilesFailed,
        onMapTilesLoaded = mapViewModel::onMapTilesLoaded,
        modifier = modifier
    )
}

@Composable
fun MapScreen(
    uiState: MapUiState = MapUiState(),
    recenterTrigger: Int = 0,
    onViewportChanged: (Double, Double, Double, GeoBoundingBox) -> Unit = { _, _, _, _ -> },
    onManualMapMove: () -> Unit = {},
    onToggleCameraFollow: () -> Unit = {},
    onRecenterClick: () -> Unit = {},
    onToggleLegend: () -> Unit = {},
    onSelectHazard: (String) -> Unit = {},
    onSelectCommunityHazard: (String) -> Unit = {},
    onSelectObservation: (String) -> Unit = {},
    onSubmitCommunityFeedback: (String, CommunityFeedbackType) -> Unit = { _, _ -> },
    onClearSelection: () -> Unit = {},
    onClearRecordedRoute: () -> Unit = {},
    onMapTilesFailed: () -> Unit = {},
    onMapTilesLoaded: () -> Unit = {},
    useInteractiveMapView: Boolean = true,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(SafeRideBackground)
    ) {
        if (useInteractiveMapView) {
            SafeRideMapLibreCanvas(
                uiState = uiState,
                recenterTrigger = recenterTrigger,
                onViewportChanged = onViewportChanged,
                onManualMapMove = onManualMapMove,
                onSelectHazard = onSelectHazard,
                onSelectCommunityHazard = onSelectCommunityHazard,
                onSelectObservation = onSelectObservation,
                onClearSelection = onClearSelection,
                onMapTilesFailed = onMapTilesFailed,
                onMapTilesLoaded = onMapTilesLoaded,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(SafeRideBackground),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "SafeRide Map Preview",
                    color = SafeRideSecondaryText,
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        }

        // Top Header & Status Badges
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter)
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = SafeRideSurface.copy(alpha = 0.95f),
                shadowElevation = 3.dp
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Hazard Map",
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                color = SafeRideDarkNavy
                            )
                            Text(
                                text = when {
                                    uiState.rideState.isRideActive && uiState.activeAheadCount > 0 ->
                                        "${uiState.activeAheadCount} ahead (±45°) • ${uiState.outsideCorridorCount + uiState.behindCount} nearby"
                                    uiState.rideState.isRideActive ->
                                        "Active ride • ${uiState.hazardMarkers.size} CSV markers in view"
                                    uiState.recordedRoute.isViewingRecordedRide ->
                                        "Viewing saved ride route"
                                    else ->
                                        "${uiState.hazardMarkers.size} offline CSV hazards in view"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = SafeRideSecondaryText
                            )
                        }
                        StatusPill(
                            label = if (uiState.rideState.isRideActive) {
                                "Ride Active"
                            } else {
                                "GPS: ${uiState.rideState.gpsStatus.label}"
                            },
                            dotColor = when (uiState.rideState.gpsStatus) {
                                GpsTrackingStatus.ACTIVE -> SafeRideSuccess
                                GpsTrackingStatus.SEARCHING -> SafeRideGold
                                GpsTrackingStatus.UNAVAILABLE,
                                GpsTrackingStatus.PERMISSION_DENIED,
                                GpsTrackingStatus.PERMISSION_PERMANENTLY_DENIED,
                                GpsTrackingStatus.GPS_DISABLED -> SafeRideError
                                GpsTrackingStatus.INACTIVE -> SafeRideSecondaryText
                            },
                            backgroundColor = if (uiState.rideState.isRideActive) SafeRideGoldSoft else SafeRideNavyTint,
                            textColor = SafeRideDarkNavy
                        )
                    }

                    // Connectivity / permission / dataset status banners (concise, non-blocking)
                    if (!uiState.isOnline || uiState.mapTileLoadFailed) {
                        MapStatusNoticeRow(
                            icon = Icons.Rounded.WifiOff,
                            text = "Map tiles unavailable offline — offline CSV hazards & GPS overlay stay active.",
                            containerColor = SafeRideGoldSoft,
                            contentColor = SafeRideDarkNavy
                        )
                    }
                    if (uiState.locationPermissionStatus == MapLocationPermissionStatus.DENIED) {
                        MapStatusNoticeRow(
                            icon = Icons.Rounded.LocationOff,
                            text = "Precise location permission denied — grant permission from Home to show live GPS.",
                            containerColor = SafeRideErrorContainer,
                            contentColor = SafeRideDarkNavy
                        )
                    } else if (uiState.locationPermissionStatus == MapLocationPermissionStatus.GPS_DISABLED) {
                        MapStatusNoticeRow(
                            icon = Icons.Rounded.LocationOff,
                            text = "Device GPS is off — enable Location Services to track your position.",
                            containerColor = SafeRideErrorContainer,
                            contentColor = SafeRideDarkNavy
                        )
                    }
                    if (uiState.datasetState is HazardDatasetState.Loading) {
                        MapStatusNoticeRow(
                            icon = Icons.Rounded.Info,
                            text = "Loading offline hazard dataset...",
                            containerColor = SafeRideNavyTint,
                            contentColor = SafeRideDarkNavy
                        )
                    } else if (uiState.datasetState is HazardDatasetState.Error) {
                        MapStatusNoticeRow(
                            icon = Icons.Rounded.Info,
                            text = uiState.datasetState.message,
                            containerColor = SafeRideErrorContainer,
                            contentColor = SafeRideDarkNavy
                        )
                    }
                }
            }

            // Recorded ride route banner
            if (uiState.recordedRoute.isViewingRecordedRide) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = SafeRideDarkNavy.copy(alpha = 0.94f),
                    shadowElevation = 3.dp
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            modifier = Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Route,
                                contentDescription = null,
                                tint = SafeRideGold,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = uiState.recordedRoute.missingOrEmptyMessage
                                    ?: "Saved Ride Route (${uiState.recordedRoute.routePoints.size} pts • ${uiState.recordedRoute.rideObservations.size} obs.)",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color.White
                            )
                        }
                        TextButton(onClick = onClearRecordedRoute) {
                            Text("Exit Route", color = SafeRideGold)
                        }
                    }
                }
            }
        }

        // Right Floating Controls (Legend, Camera Follow, Recenter)
        Column(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(
                    end = 14.dp,
                    bottom = if (uiState.selectedItem != null) 210.dp else 20.dp
                ),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            horizontalAlignment = Alignment.End
        ) {
            if (uiState.isLegendExpanded) {
                HazardLegendCard(onClose = onToggleLegend)
            }

            SmallFloatingActionButton(
                onClick = onToggleLegend,
                containerColor = SafeRideSurface,
                contentColor = SafeRideDarkNavy
            ) {
                Icon(
                    imageVector = Icons.Rounded.Layers,
                    contentDescription = "Toggle hazard legend"
                )
            }

            FilledTonalIconButton(
                onClick = onToggleCameraFollow,
                colors = IconButtonDefaults.filledTonalIconButtonColors(
                    containerColor = if (uiState.isCameraFollowEnabled) SafeRideGold else SafeRideSurface,
                    contentColor = SafeRideDarkNavy
                )
            ) {
                Icon(
                    imageVector = Icons.Rounded.Explore,
                    contentDescription = if (uiState.isCameraFollowEnabled) {
                        "Camera follow ON"
                    } else {
                        "Camera follow OFF"
                    }
                )
            }

            SmallFloatingActionButton(
                onClick = onRecenterClick,
                containerColor = SafeRideNavy,
                contentColor = Color.White
            ) {
                Icon(
                    imageVector = Icons.Rounded.MyLocation,
                    contentDescription = "Center on current location"
                )
            }
        }

        // Bottom Selected Marker Details Sheet
        uiState.selectedItem?.let { selected ->
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(12.dp)
            ) {
                when (selected) {
                    is SelectedMapItem.CsvHazard -> SelectedHazardDetailsCard(
                        marker = selected.marker,
                        onDismiss = onClearSelection
                    )
                    is SelectedMapItem.CommunityHazardItem -> SelectedCommunityHazardDetailsCard(
                        marker = selected.marker,
                        canSubmitFeedback = uiState.canSubmitCommunityFeedback,
                        feedbackStatusMessage = uiState.feedbackStatusMessage,
                        onSubmitFeedback = { type ->
                            onSubmitCommunityFeedback(selected.marker.hazard.communityHazardId, type)
                        },
                        onDismiss = onClearSelection
                    )
                    is SelectedMapItem.SensorObservation -> SelectedObservationDetailsCard(
                        event = selected.event,
                        onDismiss = onClearSelection
                    )
                }
            }
        }
    }
}

@Composable
private fun SafeRideMapLibreCanvas(
    uiState: MapUiState,
    recenterTrigger: Int,
    onViewportChanged: (Double, Double, Double, GeoBoundingBox) -> Unit,
    onManualMapMove: () -> Unit,
    onSelectHazard: (String) -> Unit,
    onSelectCommunityHazard: (String) -> Unit,
    onSelectObservation: (String) -> Unit,
    onClearSelection: () -> Unit,
    onMapTilesFailed: () -> Unit,
    onMapTilesLoaded: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    remember(context) {
        MapLibre.getInstance(context.applicationContext)
    }

    val mapView = remember(context) {
        MapView(context).apply {
            onCreate(Bundle())
        }
    }

    var mapLibreMap by remember { mutableStateOf<MapLibreMap?>(null) }
    var styleReady by remember { mutableStateOf(false) }
    var programmaticMove by remember { mutableStateOf(false) }
    var lastCenteredRouteId by remember { mutableStateOf<String?>(null) }

    DisposableEffect(lifecycleOwner, mapView) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> mapView.onStart()
                Lifecycle.Event.ON_RESUME -> mapView.onResume()
                Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                Lifecycle.Event.ON_STOP -> mapView.onStop()
                Lifecycle.Event.ON_DESTROY -> mapView.onDestroy()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            mapView.onDestroy()
        }
    }

    LaunchedEffect(mapView, uiState.tileProvider.styleUri) {
        mapView.getMapAsync { map ->
            mapLibreMap = map
            map.uiSettings.isCompassEnabled = true
            map.uiSettings.isRotateGesturesEnabled = true
            map.uiSettings.isAttributionEnabled = true
            map.uiSettings.isLogoEnabled = false

            map.cameraPosition = CameraPosition.Builder()
                .target(LatLng(12.9716, 77.5946))
                .zoom(14.5)
                .build()

            mapView.addOnDidFailLoadingMapListener {
                onMapTilesFailed()
            }

            map.addOnCameraMoveStartedListener { reason ->
                if (!programmaticMove &&
                    reason == MapLibreMap.OnCameraMoveStartedListener.REASON_API_GESTURE
                ) {
                    onManualMapMove()
                }
            }

            map.addOnCameraIdleListener {
                emitViewport(map, onViewportChanged)
            }

            map.addOnMapClickListener { point ->
                val screenPoint = map.projection.toScreenLocation(point)
                val obsFeatures = map.queryRenderedFeatures(screenPoint, LAYER_OBSERVATIONS)
                if (obsFeatures.isNotEmpty()) {
                    val eventId = obsFeatures.first().getStringProperty("eventId")
                    if (!eventId.isNullOrBlank()) {
                        onSelectObservation(eventId)
                        return@addOnMapClickListener true
                    }
                }

                val clusterFeatures = map.queryRenderedFeatures(screenPoint, LAYER_HAZARD_CLUSTERS)
                if (clusterFeatures.isNotEmpty()) {
                    val nextZoom = (map.cameraPosition.zoom + 2.0).coerceAtMost(18.0)
                    programmaticMove = true
                    map.animateCamera(
                        CameraUpdateFactory.newLatLngZoom(point, nextZoom),
                        300,
                        object : MapLibreMap.CancelableCallback {
                            override fun onCancel() { programmaticMove = false }
                            override fun onFinish() { programmaticMove = false }
                        }
                    )
                    return@addOnMapClickListener true
                }

                val communityFeatures = map.queryRenderedFeatures(
                    screenPoint,
                    LAYER_COMMUNITY_CONFIRMED,
                    LAYER_COMMUNITY_HIGH_CONF,
                    LAYER_COMMUNITY_CANDIDATE,
                    LAYER_COMMUNITY_INACTIVE
                )
                if (communityFeatures.isNotEmpty()) {
                    val communityId = communityFeatures.first().getStringProperty("communityHazardId")
                    if (!communityId.isNullOrBlank()) {
                        onSelectCommunityHazard(communityId)
                        return@addOnMapClickListener true
                    }
                }

                val hazardFeatures = map.queryRenderedFeatures(
                    screenPoint,
                    LAYER_HAZARD_OPEN,
                    LAYER_HAZARD_FIXED
                )
                if (hazardFeatures.isNotEmpty()) {
                    val hazardId = hazardFeatures.first().getStringProperty("hazardId")
                    if (!hazardId.isNullOrBlank()) {
                        onSelectHazard(hazardId)
                        return@addOnMapClickListener true
                    }
                }

                onClearSelection()
                false
            }

            loadMapStyle(
                map = map,
                tileProvider = uiState.tileProvider,
                onLoaded = {
                    styleReady = true
                    onMapTilesLoaded()
                    emitViewport(map, onViewportChanged)
                },
                onFallbackError = {
                    onMapTilesFailed()
                }
            )
        }
    }

    // Update GeoJSON sources cleanly whenever data changes without re-creating the map style.
    LaunchedEffect(
        styleReady,
        uiState.hazardMarkers,
        uiState.communityMarkers,
        uiState.observationMarkers,
        uiState.rideState.latestFix,
        uiState.rideState.travelDirection,
        uiState.recordedRoute.routePoints
    ) {
        val style = mapLibreMap?.style ?: return@LaunchedEffect
        if (!styleReady || !style.isFullyLoaded) return@LaunchedEffect

        style.getSourceAs<GeoJsonSource>(SRC_HAZARDS)
            ?.setGeoJson(MapGeoJsonSerializer.hazardsToGeoJson(uiState.hazardMarkers))
        style.getSourceAs<GeoJsonSource>(SRC_COMMUNITY_HAZARDS)
            ?.setGeoJson(MapGeoJsonSerializer.communityHazardsToGeoJson(uiState.communityMarkers))
        style.getSourceAs<GeoJsonSource>(SRC_OBSERVATIONS)
            ?.setGeoJson(MapGeoJsonSerializer.observationsToGeoJson(uiState.observationMarkers))
        style.getSourceAs<GeoJsonSource>(SRC_RIDER)
            ?.setGeoJson(MapGeoJsonSerializer.riderLocationToGeoJson(uiState.rideState.latestFix))
        style.getSourceAs<GeoJsonSource>(SRC_RIDER_HEADING)
            ?.setGeoJson(
                MapGeoJsonSerializer.riderHeadingToGeoJson(
                    fix = uiState.rideState.latestFix,
                    directionState = uiState.rideState.travelDirection
                )
            )
        style.getSourceAs<GeoJsonSource>(SRC_ROUTE_LINE)
            ?.setGeoJson(MapGeoJsonSerializer.routeToGeoJson(uiState.recordedRoute.routePoints))
    }

    // Follow active rider location when camera-follow is enabled or recenter button pressed.
    LaunchedEffect(
        mapLibreMap,
        uiState.rideState.latestFix,
        uiState.isCameraFollowEnabled,
        recenterTrigger,
        uiState.recordedRoute.isViewingRecordedRide
    ) {
        val map = mapLibreMap ?: return@LaunchedEffect
        val fix = uiState.rideState.latestFix ?: return@LaunchedEffect
        if (uiState.recordedRoute.isViewingRecordedRide && recenterTrigger == 0) return@LaunchedEffect
        if (!uiState.isCameraFollowEnabled && recenterTrigger == 0) return@LaunchedEffect

        programmaticMove = true
        val targetZoom = maxOf(map.cameraPosition.zoom, 15.5)
        map.animateCamera(
            CameraUpdateFactory.newLatLngZoom(LatLng(fix.latitude, fix.longitude), targetZoom),
            400,
            object : MapLibreMap.CancelableCallback {
                override fun onCancel() { programmaticMove = false }
                override fun onFinish() { programmaticMove = false }
            }
        )
    }

    // Fit camera to recorded ride route once when opening from Ride Detail.
    LaunchedEffect(mapLibreMap, uiState.recordedRoute.ride?.rideId, uiState.recordedRoute.routePoints) {
        val map = mapLibreMap ?: return@LaunchedEffect
        val rideId = uiState.recordedRoute.ride?.rideId ?: return@LaunchedEffect
        val points = uiState.recordedRoute.routePoints
        if (points.isEmpty() || lastCenteredRouteId == rideId) return@LaunchedEffect
        lastCenteredRouteId = rideId
        programmaticMove = true
        if (points.size == 1) {
            val pt = points.single()
            map.animateCamera(
                CameraUpdateFactory.newLatLngZoom(LatLng(pt.latitude, pt.longitude), 15.5),
                450,
                object : MapLibreMap.CancelableCallback {
                    override fun onCancel() { programmaticMove = false }
                    override fun onFinish() { programmaticMove = false }
                }
            )
        } else {
            val boundsBuilder = LatLngBounds.Builder()
            points.forEach { boundsBuilder.include(LatLng(it.latitude, it.longitude)) }
            map.animateCamera(
                CameraUpdateFactory.newLatLngBounds(boundsBuilder.build(), 96),
                450,
                object : MapLibreMap.CancelableCallback {
                    override fun onCancel() { programmaticMove = false }
                    override fun onFinish() { programmaticMove = false }
                }
            )
        }
    }

    AndroidView(
        factory = { mapView },
        modifier = modifier
    )
}

private fun loadMapStyle(
    map: MapLibreMap,
    tileProvider: MapTileProviderConfig,
    onLoaded: (Style) -> Unit,
    onFallbackError: () -> Unit
) {
    try {
        map.setStyle(Style.Builder().fromUri(tileProvider.styleUri)) { style ->
            installSafeRideOverlayLayers(style)
            onLoaded(style)
        }
    } catch (_: Exception) {
        onFallbackError()
    }
}

private fun installSafeRideOverlayLayers(style: Style) {
    if (style.getSource(SRC_ROUTE_LINE) == null) {
        style.addSource(GeoJsonSource(SRC_ROUTE_LINE))
        style.addLayer(
            LineLayer(LAYER_ROUTE_CASING, SRC_ROUTE_LINE).withProperties(
                PropertyFactory.lineColor(AndroidColor.WHITE),
                PropertyFactory.lineWidth(8f),
                PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND)
            )
        )
        style.addLayer(
            LineLayer(LAYER_ROUTE_LINE, SRC_ROUTE_LINE).withProperties(
                PropertyFactory.lineColor(AndroidColor.parseColor("#193655")),
                PropertyFactory.lineWidth(4.5f),
                PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND)
            )
        )
    }

    if (style.getSource(SRC_HAZARDS) == null) {
        val clusterOptions = GeoJsonOptions()
            .withCluster(true)
            .withClusterMaxZoom(14)
            .withClusterRadius(48)
        style.addSource(
            GeoJsonSource(SRC_HAZARDS, MapGeoJsonSerializer.hazardsToGeoJson(emptyList()), clusterOptions)
        )

        // Ahead forward-corridor highlight halo underneath open hazard pin
        style.addLayer(
            CircleLayer(LAYER_HAZARD_AHEAD_RING, SRC_HAZARDS)
                .withFilter(
                    Expression.all(
                        Expression.not(Expression.has("point_count")),
                        Expression.eq(Expression.get("isAhead"), Expression.literal(true))
                    )
                )
                .withProperties(
                    PropertyFactory.circleColor(AndroidColor.parseColor("#FFC94A")),
                    PropertyFactory.circleRadius(13f),
                    PropertyFactory.circleOpacity(0.42f)
                )
        )

        // Fixed hazards: grey & smaller, never styled as active warnings
        style.addLayer(
            CircleLayer(LAYER_HAZARD_FIXED, SRC_HAZARDS)
                .withFilter(
                    Expression.all(
                        Expression.not(Expression.has("point_count")),
                        Expression.eq(Expression.get("isFixed"), Expression.literal(true))
                    )
                )
                .withProperties(
                    PropertyFactory.circleColor(AndroidColor.parseColor("#6B7280")),
                    PropertyFactory.circleRadius(6.5f),
                    PropertyFactory.circleStrokeColor(AndroidColor.WHITE),
                    PropertyFactory.circleStrokeWidth(1.5f),
                    PropertyFactory.circleOpacity(0.85f)
                )
        )

        // Active CSV hazards styled by severity (Red / Orange / Yellow / Soft Gold for unassessed)
        style.addLayer(
            CircleLayer(LAYER_HAZARD_OPEN, SRC_HAZARDS)
                .withFilter(
                    Expression.all(
                        Expression.not(Expression.has("point_count")),
                        Expression.eq(Expression.get("isFixed"), Expression.literal(false))
                    )
                )
                .withProperties(
                    PropertyFactory.circleColor(
                        Expression.match(
                            Expression.get("severityKey"),
                            Expression.literal("#F59E0B"),
                            Expression.stop("HIGH", AndroidColor.parseColor("#D92D20")),
                            Expression.stop("MEDIUM", AndroidColor.parseColor("#F97316")),
                            Expression.stop("LOW", AndroidColor.parseColor("#EAB308")),
                            Expression.stop("UNKNOWN", AndroidColor.parseColor("#F59E0B"))
                        )
                    ),
                    PropertyFactory.circleRadius(
                        Expression.switchCase(
                            Expression.eq(Expression.get("isAhead"), Expression.literal(true)),
                            Expression.literal(9.5f),
                            Expression.literal(7.5f)
                        )
                    ),
                    PropertyFactory.circleStrokeColor(
                        Expression.switchCase(
                            Expression.eq(Expression.get("isAhead"), Expression.literal(true)),
                            Expression.literal("#102840"),
                            Expression.literal("#FFFFFF")
                        )
                    ),
                    PropertyFactory.circleStrokeWidth(2.2f)
                )
        )

        // Hazard clusters when zoomed out or densely packed
        style.addLayer(
            CircleLayer(LAYER_HAZARD_CLUSTERS, SRC_HAZARDS)
                .withFilter(Expression.has("point_count"))
                .withProperties(
                    PropertyFactory.circleColor(AndroidColor.parseColor("#193655")),
                    PropertyFactory.circleRadius(18f),
                    PropertyFactory.circleStrokeColor(AndroidColor.parseColor("#FFC94A")),
                    PropertyFactory.circleStrokeWidth(2.5f)
                )
        )

        style.addLayer(
            SymbolLayer(LAYER_HAZARD_CLUSTER_COUNT, SRC_HAZARDS)
                .withFilter(Expression.has("point_count"))
                .withProperties(
                    PropertyFactory.textField(Expression.toString(Expression.get("point_count"))),
                    PropertyFactory.textSize(12f),
                    PropertyFactory.textColor(AndroidColor.WHITE),
                    PropertyFactory.textIgnorePlacement(true),
                    PropertyFactory.textAllowOverlap(true)
                )
        )
    }

    if (style.getSource(SRC_COMMUNITY_HAZARDS) == null) {
        style.addSource(GeoJsonSource(SRC_COMMUNITY_HAZARDS))

        style.addLayer(
            CircleLayer(LAYER_COMMUNITY_AHEAD_RING, SRC_COMMUNITY_HAZARDS)
                .withFilter(Expression.eq(Expression.get("isAhead"), Expression.literal(true)))
                .withProperties(
                    PropertyFactory.circleColor(AndroidColor.parseColor("#FFC94A")),
                    PropertyFactory.circleRadius(14.5f),
                    PropertyFactory.circleOpacity(0.45f)
                )
        )

        // Inactive / Repair Reported community records
        style.addLayer(
            CircleLayer(LAYER_COMMUNITY_INACTIVE, SRC_COMMUNITY_HAZARDS)
                .withFilter(Expression.eq(Expression.get("isHistorical"), Expression.literal(true)))
                .withProperties(
                    PropertyFactory.circleColor(AndroidColor.parseColor("#64748B")),
                    PropertyFactory.circleRadius(6.5f),
                    PropertyFactory.circleStrokeColor(AndroidColor.WHITE),
                    PropertyFactory.circleStrokeWidth(1.5f),
                    PropertyFactory.circleOpacity(0.8f)
                )
        )

        // Informational Observed / Candidate community clusters (never active confirmed warnings)
        style.addLayer(
            CircleLayer(LAYER_COMMUNITY_CANDIDATE, SRC_COMMUNITY_HAZARDS)
                .withFilter(
                    Expression.any(
                        Expression.eq(Expression.get("lifecycleStatus"), Expression.literal("OBSERVED")),
                        Expression.eq(Expression.get("lifecycleStatus"), Expression.literal("CANDIDATE"))
                    )
                )
                .withProperties(
                    PropertyFactory.circleColor(AndroidColor.parseColor("#38BDF8")),
                    PropertyFactory.circleRadius(6.5f),
                    PropertyFactory.circleStrokeColor(AndroidColor.parseColor("#193655")),
                    PropertyFactory.circleStrokeWidth(1.8f),
                    PropertyFactory.circleOpacity(0.88f)
                )
        )

        // High Confidence (approaching confirmation, not yet promoted)
        style.addLayer(
            CircleLayer(LAYER_COMMUNITY_HIGH_CONF, SRC_COMMUNITY_HAZARDS)
                .withFilter(Expression.eq(Expression.get("lifecycleStatus"), Expression.literal("HIGH_CONFIDENCE")))
                .withProperties(
                    PropertyFactory.circleColor(AndroidColor.parseColor("#0891B2")),
                    PropertyFactory.circleRadius(8.0f),
                    PropertyFactory.circleStrokeColor(AndroidColor.WHITE),
                    PropertyFactory.circleStrokeWidth(2.0f)
                )
        )

        // Community Confirmed active hazard markers
        style.addLayer(
            CircleLayer(LAYER_COMMUNITY_CONFIRMED, SRC_COMMUNITY_HAZARDS)
                .withFilter(Expression.eq(Expression.get("lifecycleStatus"), Expression.literal("COMMUNITY_CONFIRMED")))
                .withProperties(
                    PropertyFactory.circleColor(AndroidColor.parseColor("#E11D48")),
                    PropertyFactory.circleRadius(9.5f),
                    PropertyFactory.circleStrokeColor(AndroidColor.parseColor("#102840")),
                    PropertyFactory.circleStrokeWidth(2.6f)
                )
        )
    }

    if (style.getSource(SRC_OBSERVATIONS) == null) {
        style.addSource(GeoJsonSource(SRC_OBSERVATIONS))
        // Accelerometer unverified observations: distinct purple circle with gold border
        style.addLayer(
            CircleLayer(LAYER_OBSERVATIONS, SRC_OBSERVATIONS).withProperties(
                PropertyFactory.circleColor(AndroidColor.parseColor("#7C3AED")),
                PropertyFactory.circleRadius(8f),
                PropertyFactory.circleStrokeColor(AndroidColor.parseColor("#FFC94A")),
                PropertyFactory.circleStrokeWidth(2.5f)
            )
        )
    }

    if (style.getSource(SRC_RIDER_HEADING) == null) {
        style.addSource(GeoJsonSource(SRC_RIDER_HEADING))
        style.addLayer(
            LineLayer(LAYER_RIDER_HEADING, SRC_RIDER_HEADING).withProperties(
                PropertyFactory.lineColor(AndroidColor.parseColor("#2563EB")),
                PropertyFactory.lineWidth(4f),
                PropertyFactory.lineCap(Property.LINE_CAP_ROUND)
            )
        )
    }

    if (style.getSource(SRC_RIDER) == null) {
        style.addSource(GeoJsonSource(SRC_RIDER))
        style.addLayer(
            CircleLayer(LAYER_RIDER_HALO, SRC_RIDER).withProperties(
                PropertyFactory.circleColor(AndroidColor.parseColor("#2563EB")),
                PropertyFactory.circleRadius(16f),
                PropertyFactory.circleOpacity(0.22f)
            )
        )
        style.addLayer(
            CircleLayer(LAYER_RIDER_DOT, SRC_RIDER).withProperties(
                PropertyFactory.circleColor(AndroidColor.parseColor("#2563EB")),
                PropertyFactory.circleRadius(8.5f),
                PropertyFactory.circleStrokeColor(AndroidColor.WHITE),
                PropertyFactory.circleStrokeWidth(3f)
            )
        )
    }
}

private fun emitViewport(
    map: MapLibreMap,
    onViewportChanged: (Double, Double, Double, GeoBoundingBox) -> Unit
) {
    val target = map.cameraPosition.target ?: return
    val visibleRegion = map.projection.visibleRegion
    val bounds = visibleRegion.latLngBounds
    val geoBox = GeoBoundingBox(
        minLat = bounds.latitudeSouth,
        maxLat = bounds.latitudeNorth,
        minLon = bounds.longitudeWest,
        maxLon = bounds.longitudeEast,
        wrapsAntimeridian = bounds.longitudeWest > bounds.longitudeEast
    )
    onViewportChanged(
        target.latitude,
        target.longitude,
        map.cameraPosition.zoom,
        geoBox
    )
}

@Composable
private fun MapStatusNoticeRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    text: String,
    containerColor: Color,
    contentColor: Color
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(containerColor)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = contentColor,
            modifier = Modifier.size(16.dp)
        )
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = contentColor
        )
    }
}

@Composable
private fun HazardLegendCard(onClose: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = SafeRideSurface.copy(alpha = 0.96f),
        shadowElevation = 4.dp
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.width(210.dp)
            ) {
                Text(
                    text = "Map Legend",
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                    color = SafeRideDarkNavy
                )
                IconButton(onClick = onClose, modifier = Modifier.size(24.dp)) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Close legend",
                        tint = SafeRideSecondaryText,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
            LegendDotRow(Color(0xFF2563EB), "Rider Location / Heading")
            LegendDotRow(Color(0xFFD92D20), "High Severity CSV Hazard")
            LegendDotRow(Color(0xFFF97316), "Medium Severity CSV Hazard")
            LegendDotRow(Color(0xFFEAB308), "Low Severity CSV Hazard")
            LegendDotRow(Color(0xFF6B7280), "Fixed CSV Hazard (Inactive)")
            LegendDotRow(Color(0xFFE11D48), "Community Confirmed Hazard")
            LegendDotRow(Color(0xFF0891B2), "Community High Confidence")
            LegendDotRow(Color(0xFF38BDF8), "Community Candidate (Info)")
            LegendDotRow(Color(0xFF64748B), "Community Repair/Inactive")
            LegendDotRow(Color(0xFFFFC94A), "Gold Halo: Ahead (±45°)")
            LegendDotRow(Color(0xFF7C3AED), "Personal Sensor Obs. (UNVERIFIED)")
            LegendDotRow(SafeRideNavy, "Recorded Ride Route Line")
        }
    }
}

@Composable
private fun LegendDotRow(color: Color, label: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(
            modifier = Modifier
                .size(10.dp)
                .clip(CircleShape)
                .background(color)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = SafeRideDarkNavy
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SelectedHazardDetailsCard(
    marker: MapHazardMarker,
    onDismiss: () -> Unit
) {
    val h = marker.hazard
    val severityColor = when {
        !h.isActiveForDetection -> SafeRideSecondaryText
        h.severity == HazardSeverity.HIGH -> SafeRideError
        h.severity == HazardSeverity.MEDIUM -> Color(0xFFF97316)
        h.severity == HazardSeverity.LOW -> Color(0xFFEAB308)
        else -> SafeRideGold
    }
    val relationLabel = when (marker.directionRelation) {
        HazardDirectionRelation.AHEAD ->
            marker.distanceMeters?.let { "Ahead • ${it.roundToInt()} m" } ?: "Ahead"
        HazardDirectionRelation.OUTSIDE_CORRIDOR -> "Outside Corridor"
        HazardDirectionRelation.BEHIND -> "Behind Rider"
        HazardDirectionRelation.FIXED_HISTORICAL -> "Fixed (Not Active)"
        HazardDirectionRelation.NEARBY_AREA -> "Dataset Hazard"
    }

    SafeRideCard {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                    Text(
                        text = h.area ?: h.city,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = SafeRideDarkNavy
                    )
                    Text(
                        text = "${h.city} • Reported: ${h.reportedOn ?: "Unknown"}",
                        style = MaterialTheme.typography.bodySmall,
                        color = SafeRideSecondaryText
                    )
                }
                IconButton(onClick = onDismiss, modifier = Modifier.size(28.dp)) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Close details",
                        tint = SafeRideSecondaryText
                    )
                }
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                StatusPill(
                    label = "Severity: ${h.severity.name.lowercase().replaceFirstChar { it.uppercase() }}",
                    dotColor = severityColor,
                    backgroundColor = SafeRideNavyTint,
                    textColor = SafeRideDarkNavy
                )
                StatusPill(
                    label = if (h.status == HazardStatus.FIXED) "Status: Fixed" else "Status: Open",
                    dotColor = if (h.status == HazardStatus.FIXED) SafeRideSecondaryText else SafeRideSuccess,
                    backgroundColor = SafeRideGoldSoft,
                    textColor = SafeRideDarkNavy
                )
                StatusPill(
                    label = relationLabel,
                    dotColor = if (marker.isActiveWarningAhead) SafeRideGold else SafeRideSecondaryText,
                    backgroundColor = if (marker.isActiveWarningAhead) SafeRideGoldSoft else SafeRideNavyTint,
                    textColor = SafeRideDarkNavy
                )
            }

            if (h.status == HazardStatus.FIXED || h.repairedOn != null || h.repairAuthority != null) {
                HorizontalDivider(color = SafeRideOutline)
                Text(
                    text = "Repair: ${h.repairedOn ?: "Recorded"} • Authority: ${h.repairAuthority ?: "Unspecified"} • Verified: ${if (h.verifiedRepair) "Yes" else "No"}",
                    style = MaterialTheme.typography.bodySmall,
                    color = SafeRideSecondaryText
                )
            }
        }
    }
}

@Composable
private fun SelectedObservationDetailsCard(
    event: RoadConditionEvent,
    onDismiss: () -> Unit
) {
    val coords = if (event.latitude != null && event.longitude != null) {
        String.format(Locale.US, "%.5f, %.5f", event.latitude, event.longitude)
    } else {
        "Coordinates unavailable"
    }

    SafeRideCard {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                    Text(
                        text = event.eventType.label,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = SafeRideDarkNavy
                    )
                    Text(
                        text = "${formatRideDate(event.timestampMillis)} • ${formatRideTime(event.timestampMillis)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = SafeRideSecondaryText
                    )
                }
                IconButton(onClick = onDismiss, modifier = Modifier.size(28.dp)) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Close details",
                        tint = SafeRideSecondaryText
                    )
                }
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                StatusPill(
                    label = event.severity.label,
                    dotColor = Color(0xFF7C3AED),
                    backgroundColor = SafeRideNavyTint,
                    textColor = SafeRideDarkNavy
                )
                StatusPill(
                    label = event.confidenceLevel.label,
                    dotColor = SafeRideGold,
                    backgroundColor = SafeRideGoldSoft,
                    textColor = SafeRideDarkNavy
                )
                StatusPill(
                    label = "UNVERIFIED",
                    dotColor = SafeRideSecondaryText,
                    backgroundColor = SafeRideNavyTint,
                    textColor = SafeRideDarkNavy
                )
            }

            HorizontalDivider(color = SafeRideOutline)
            Text(
                text = "GPS: $coords • Sensor observation only (not a confirmed pothole).",
                style = MaterialTheme.typography.bodySmall,
                color = SafeRideSecondaryText
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SelectedCommunityHazardDetailsCard(
    marker: MapCommunityMarker,
    canSubmitFeedback: Boolean,
    feedbackStatusMessage: String?,
    onSubmitFeedback: (CommunityFeedbackType) -> Unit,
    onDismiss: () -> Unit
) {
    val h = marker.hazard
    val statusColor = when (h.lifecycleStatus) {
        CommunityHazardLifecycleStatus.COMMUNITY_CONFIRMED -> Color(0xFFE11D48)
        CommunityHazardLifecycleStatus.HIGH_CONFIDENCE -> Color(0xFF0891B2)
        CommunityHazardLifecycleStatus.CANDIDATE,
        CommunityHazardLifecycleStatus.OBSERVED -> Color(0xFF38BDF8)
        CommunityHazardLifecycleStatus.REPAIR_REPORTED -> SafeRideGold
        CommunityHazardLifecycleStatus.INACTIVE -> SafeRideSecondaryText
    }
    val distanceBadge = marker.distanceMeters?.let { dist ->
        if (marker.isActiveWarningAhead) "Ahead • ${dist.roundToInt()} m" else "${dist.roundToInt()} m away"
    } ?: h.lifecycleStatus.label

    SafeRideCard {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                    Text(
                        text = h.eventCategory.label,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = SafeRideDarkNavy
                    )
                    Text(
                        text = "Last observed: ${formatRideDate(h.lastObservedMillis)} • Source: ${h.sourceLabel}",
                        style = MaterialTheme.typography.bodySmall,
                        color = SafeRideSecondaryText
                    )
                }
                IconButton(onClick = onDismiss, modifier = Modifier.size(28.dp)) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Close details",
                        tint = SafeRideSecondaryText
                    )
                }
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                StatusPill(
                    label = h.lifecycleStatus.label,
                    dotColor = statusColor,
                    backgroundColor = if (h.lifecycleStatus == CommunityHazardLifecycleStatus.COMMUNITY_CONFIRMED) {
                        SafeRideGoldSoft
                    } else {
                        SafeRideNavyTint
                    },
                    textColor = SafeRideDarkNavy
                )
                StatusPill(
                    label = "Severity: ${h.severity.name.lowercase().replaceFirstChar { it.uppercase() }}",
                    dotColor = statusColor,
                    backgroundColor = SafeRideNavyTint,
                    textColor = SafeRideDarkNavy
                )
                StatusPill(
                    label = "Confidence ${(h.confidenceScore * 100).roundToInt()}%",
                    dotColor = SafeRideGold,
                    backgroundColor = SafeRideGoldSoft,
                    textColor = SafeRideDarkNavy
                )
                StatusPill(
                    label = "${h.independentContributorCount} riders • ${h.independentRideCount} rides",
                    dotColor = SafeRideNavy,
                    backgroundColor = SafeRideNavyTint,
                    textColor = SafeRideDarkNavy
                )
                StatusPill(
                    label = distanceBadge,
                    dotColor = if (marker.isActiveWarningAhead) SafeRideGold else SafeRideSecondaryText,
                    backgroundColor = if (marker.isActiveWarningAhead) SafeRideGoldSoft else SafeRideNavyTint,
                    textColor = SafeRideDarkNavy
                )
            }

            Text(
                text = h.evidenceSummary,
                style = MaterialTheme.typography.bodySmall,
                color = SafeRideSecondaryText
            )

            if (feedbackStatusMessage != null) {
                Text(
                    text = feedbackStatusMessage,
                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                    color = SafeRideNavy
                )
            }

            if (canSubmitFeedback && !h.lifecycleStatus.isHistoricalOrInactive) {
                HorizontalDivider(color = SafeRideOutline)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = { onSubmitFeedback(CommunityFeedbackType.REPAIR_EVIDENCE) },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = SafeRideNavy)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Build,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Repaired", style = MaterialTheme.typography.labelMedium)
                    }
                    OutlinedButton(
                        onClick = { onSubmitFeedback(CommunityFeedbackType.FALSE_POSITIVE) },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = SafeRideError)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ReportProblem,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Incorrect", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }
    }
}

private fun isNetworkCurrentlyOnline(context: Context): Boolean {
    val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        ?: return false
    val network = cm.activeNetwork ?: return false
    val caps = cm.getNetworkCapabilities(network) ?: return false
    return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
}

private const val SRC_ROUTE_LINE = "saferide-route-line-src"
private const val LAYER_ROUTE_CASING = "saferide-route-casing-layer"
private const val LAYER_ROUTE_LINE = "saferide-route-line-layer"

private const val SRC_HAZARDS = "saferide-hazards-src"
private const val LAYER_HAZARD_AHEAD_RING = "saferide-hazard-ahead-ring"
private const val LAYER_HAZARD_FIXED = "saferide-hazard-fixed-layer"
private const val LAYER_HAZARD_OPEN = "saferide-hazard-open-layer"
private const val LAYER_HAZARD_CLUSTERS = "saferide-hazard-clusters"
private const val LAYER_HAZARD_CLUSTER_COUNT = "saferide-hazard-cluster-count"

private const val SRC_COMMUNITY_HAZARDS = "saferide-community-hazards-src"
private const val LAYER_COMMUNITY_AHEAD_RING = "saferide-community-ahead-ring"
private const val LAYER_COMMUNITY_INACTIVE = "saferide-community-inactive-layer"
private const val LAYER_COMMUNITY_CANDIDATE = "saferide-community-candidate-layer"
private const val LAYER_COMMUNITY_HIGH_CONF = "saferide-community-high-conf-layer"
private const val LAYER_COMMUNITY_CONFIRMED = "saferide-community-confirmed-layer"

private const val SRC_OBSERVATIONS = "saferide-observations-src"
private const val LAYER_OBSERVATIONS = "saferide-observations-layer"

private const val SRC_RIDER = "saferide-rider-src"
private const val SRC_RIDER_HEADING = "saferide-rider-heading-src"
private const val LAYER_RIDER_HEADING = "saferide-rider-heading-layer"
private const val LAYER_RIDER_HALO = "saferide-rider-halo-layer"
private const val LAYER_RIDER_DOT = "saferide-rider-dot-layer"

@Preview(showBackground = true)
@Composable
private fun MapScreenPreview() {
    SafeRideTheme {
        MapScreen(useInteractiveMapView = false)
    }
}
