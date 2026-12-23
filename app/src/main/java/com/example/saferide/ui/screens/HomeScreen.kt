package com.example.saferide.ui.screens

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.GpsFixed
import androidx.compose.material.icons.rounded.HealthAndSafety
import androidx.compose.material.icons.rounded.LocationOff
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Sensors
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.TwoWheeler
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.saferide.data.model.ForwardHazardDetection
import com.example.saferide.data.model.GpsTrackingStatus
import com.example.saferide.data.model.HazardDatasetState
import com.example.saferide.data.model.HazardDetectionEvaluation
import com.example.saferide.data.model.HazardDetectionPriority
import com.example.saferide.data.model.HazardSeverity
import com.example.saferide.data.model.HazardStatus
import com.example.saferide.data.model.HomeDashboardData
import com.example.saferide.data.model.NearbyHazard
import com.example.saferide.data.model.RideTrackingUiState
import com.example.saferide.data.model.RoadConditionConfidence
import com.example.saferide.data.model.RoadConditionMonitorState
import com.example.saferide.data.model.RoadConditionSeverity
import com.example.saferide.data.model.SpeechEngineStatus
import com.example.saferide.data.model.UserProfile
import com.example.saferide.data.model.VoiceAlertPreferences
import com.example.saferide.data.model.VoiceAlertSnapshot
import kotlin.math.roundToInt
import com.example.saferide.data.repository.LocalSafetyRepository
import com.example.saferide.data.repository.RoadConditionRideSummary
import com.example.saferide.service.RideTrackingService
import com.example.saferide.ui.components.EmptyStateCard
import com.example.saferide.ui.components.NoticeBannerCard
import com.example.saferide.ui.components.SafeRideBrandHeader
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
import com.example.saferide.ui.theme.SafeRideTheme
import com.example.saferide.ui.viewmodel.HomeDialogState
import com.example.saferide.ui.viewmodel.HomeViewModel
import com.example.saferide.ui.viewmodel.SessionMode
import com.example.saferide.ui.viewmodel.SessionUiState
import com.example.saferide.utils.LocationPermissionHelper
import com.example.saferide.utils.LocationPermissionHelper.findActivity
import com.google.android.gms.common.api.ResolvableApiException
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.LocationSettingsRequest
import com.google.android.gms.location.Priority
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Stateful Home route connecting [HomeViewModel], runtime location permissions,
 * GPS settings resolution, and [RideTrackingService].
 */
@Composable
fun HomeRoute(
    sessionState: SessionUiState,
    homeViewModel: HomeViewModel,
    onRetryProfile: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val lifecycleOwner = LocalLifecycleOwner.current

    val rideState by homeViewModel.rideState.collectAsStateWithLifecycle()
    val dialogState by homeViewModel.dialogState.collectAsStateWithLifecycle()
    val hazardDatasetState by homeViewModel.hazardDatasetState.collectAsStateWithLifecycle()
    val detectionEvaluation by homeViewModel.hazardDetectionEvaluation.collectAsStateWithLifecycle()
    val voiceAlertPreferences by homeViewModel.voiceAlertPreferences.collectAsStateWithLifecycle()
    val voiceAlertSnapshot by homeViewModel.voiceAlertSnapshot.collectAsStateWithLifecycle()
    val roadConditionMonitorState by homeViewModel.roadConditionMonitorState.collectAsStateWithLifecycle()
    val roadConditionSummary by homeViewModel.roadConditionSummary.collectAsStateWithLifecycle()

    val notificationLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        LocationPermissionHelper.markNotificationPermissionRequested(context)
        RideTrackingService.start(context)
    }

    fun launchRideServiceWithNotificationCheck() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            !LocationPermissionHelper.hasNotificationPermission(context) &&
            !LocationPermissionHelper.hasRequestedNotificationPermission(context)
        ) {
            notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            RideTrackingService.start(context)
        }
    }

    val gpsResolutionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult()
    ) {
        val hasFine = LocationPermissionHelper.hasFineLocationPermission(context)
        val gpsOn = LocationPermissionHelper.isLocationEnabled(context)
        if (hasFine && gpsOn) {
            val started = homeViewModel.onStartRideRequested(
                isAuthenticated = sessionState.isAuthenticated,
                hasFineLocation = true,
                isLocationEnabled = true,
                shouldShowRationale = LocationPermissionHelper.shouldShowLocationRationale(activity),
                hasRequestedBefore = LocationPermissionHelper.hasRequestedLocationPermission(context)
            )
            if (started) {
                launchRideServiceWithNotificationCheck()
            }
        }
    }

    val locationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        LocationPermissionHelper.markLocationPermissionRequested(context)
        val fineGranted = permissions[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            LocationPermissionHelper.hasFineLocationPermission(context)
        val coarseGranted = permissions[Manifest.permission.ACCESS_COARSE_LOCATION] == true ||
            LocationPermissionHelper.hasAnyLocationPermission(context)

        val started = homeViewModel.onLocationPermissionResult(
            fineGranted = fineGranted,
            coarseGranted = coarseGranted,
            shouldShowRationale = LocationPermissionHelper.shouldShowLocationRationale(activity),
            isLocationEnabled = LocationPermissionHelper.isLocationEnabled(context)
        )
        if (started) {
            launchRideServiceWithNotificationCheck()
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                homeViewModel.onResumeCheck(
                    hasFineLocation = LocationPermissionHelper.hasFineLocationPermission(context),
                    isLocationEnabled = LocationPermissionHelper.isLocationEnabled(context)
                )
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    fun handleStartRideClick() {
        val started = homeViewModel.onStartRideRequested(
            isAuthenticated = sessionState.isAuthenticated,
            hasFineLocation = LocationPermissionHelper.hasFineLocationPermission(context),
            isLocationEnabled = LocationPermissionHelper.isLocationEnabled(context),
            shouldShowRationale = LocationPermissionHelper.shouldShowLocationRationale(activity),
            hasRequestedBefore = LocationPermissionHelper.hasRequestedLocationPermission(context)
        )
        if (started) {
            launchRideServiceWithNotificationCheck()
        }
    }

    fun handleEndRideClick() {
        RideTrackingService.stop(context)
        homeViewModel.onEndRideRequested()
    }

    fun promptEnableGps() {
        homeViewModel.dismissDialog()
        val request = LocationSettingsRequest.Builder()
            .addLocationRequest(
                LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 4_000L).build()
            )
            .setAlwaysShow(true)
            .build()

        LocationServices.getSettingsClient(context)
            .checkLocationSettings(request)
            .addOnFailureListener { exception ->
                if (exception is ResolvableApiException) {
                    try {
                        gpsResolutionLauncher.launch(
                            IntentSenderRequest.Builder(exception.resolution).build()
                        )
                    } catch (_: Exception) {
                        context.startActivity(LocationPermissionHelper.createLocationSettingsIntent())
                    }
                } else {
                    context.startActivity(LocationPermissionHelper.createLocationSettingsIntent())
                }
            }
    }

    HomeScreen(
        sessionState = sessionState,
        dashboard = homeViewModel.dashboardData,
        rideState = rideState,
        dialogState = dialogState,
        hazardDatasetState = hazardDatasetState,
        detectionEvaluation = detectionEvaluation,
        voiceAlertPreferences = voiceAlertPreferences,
        voiceAlertSnapshot = voiceAlertSnapshot,
        roadConditionMonitorState = roadConditionMonitorState,
        roadConditionSummary = roadConditionSummary,
        onRetryProfile = onRetryProfile,
        onStartRideClick = ::handleStartRideClick,
        onEndRideClick = ::handleEndRideClick,
        onRequestLocationPermissions = {
            homeViewModel.dismissDialog()
            locationPermissionLauncher.launch(LocationPermissionHelper.LOCATION_PERMISSIONS)
        },
        onOpenAppSettings = {
            homeViewModel.dismissDialog()
            context.startActivity(LocationPermissionHelper.createAppSettingsIntent(context))
        },
        onEnableGpsClick = ::promptEnableGps,
        onDismissDialog = homeViewModel::dismissDialog,
        modifier = modifier
    )
}

/**
 * Stateless Home dashboard displaying SafeRide branding, authenticated rider info,
 * live GPS ride tracking controls/telemetry, empty nearby hazards state, and road-safety tips.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HomeScreen(
    sessionState: SessionUiState,
    dashboard: HomeDashboardData,
    rideState: RideTrackingUiState,
    dialogState: HomeDialogState,
    hazardDatasetState: HazardDatasetState = HazardDatasetState.NotLoaded,
    detectionEvaluation: HazardDetectionEvaluation = HazardDetectionEvaluation(),
    voiceAlertPreferences: VoiceAlertPreferences = VoiceAlertPreferences(),
    voiceAlertSnapshot: VoiceAlertSnapshot = VoiceAlertSnapshot(),
    roadConditionMonitorState: RoadConditionMonitorState = RoadConditionMonitorState(),
    roadConditionSummary: RoadConditionRideSummary = RoadConditionRideSummary(),
    onRetryProfile: () -> Unit,
    onStartRideClick: () -> Unit,
    onEndRideClick: () -> Unit,
    onRequestLocationPermissions: () -> Unit,
    onOpenAppSettings: () -> Unit,
    onEnableGpsClick: () -> Unit,
    onDismissDialog: () -> Unit,
    modifier: Modifier = Modifier
) {
    val authMode = sessionState.mode as? SessionMode.Authenticated
    val riderDisplayName = when {
        authMode != null && !sessionState.userProfile?.name.isNullOrBlank() ->
            sessionState.userProfile?.name.orEmpty()
        authMode != null && !authMode.email.isNullOrBlank() ->
            authMode.email.substringBefore("@")
        else -> "Rider"
    }

    val welcomeSubtitle = when {
        authMode != null && sessionState.isProfileLoading ->
            "Signed in as ${authMode.email.orEmpty()} • Loading your rider profile..."
        authMode != null ->
            "Signed in as ${sessionState.userProfile?.email?.ifBlank { authMode.email.orEmpty() } ?: authMode.email.orEmpty()}. Press Start Ride to track live GPS updates."
        else ->
            "Preview Mode (not signed in). Sign in with a SafeRide account to start live GPS ride tracking."
    }

    val formattedTime = remember(rideState.latestFix?.timestampMillis) {
        rideState.latestFix?.timestampMillis?.let { millis ->
            SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(millis))
        }
    }

    val gpsDotColor = when (rideState.gpsStatus) {
        GpsTrackingStatus.ACTIVE -> SafeRideSuccess
        GpsTrackingStatus.SEARCHING -> SafeRideGold
        GpsTrackingStatus.UNAVAILABLE,
        GpsTrackingStatus.PERMISSION_DENIED,
        GpsTrackingStatus.PERMISSION_PERMANENTLY_DENIED,
        GpsTrackingStatus.GPS_DISABLED -> SafeRideError
        GpsTrackingStatus.INACTIVE -> SafeRideSecondaryText
    }

    val gpsPillBackground = when (rideState.gpsStatus) {
        GpsTrackingStatus.ACTIVE,
        GpsTrackingStatus.SEARCHING -> SafeRideGoldSoft
        GpsTrackingStatus.UNAVAILABLE,
        GpsTrackingStatus.PERMISSION_DENIED,
        GpsTrackingStatus.PERMISSION_PERMANENTLY_DENIED,
        GpsTrackingStatus.GPS_DISABLED -> SafeRideErrorContainer
        GpsTrackingStatus.INACTIVE -> SafeRideNavyTint
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(SafeRideBackground)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // SafeRide branding and Welcome section
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(22.dp))
                .background(
                    brush = Brush.linearGradient(
                        colors = listOf(SafeRideDarkNavy, SafeRideNavy)
                    )
                )
                .padding(20.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    SafeRideBrandHeader()
                    StatusPill(
                        label = if (sessionState.isAuthenticated) "Signed In" else "Preview Mode",
                        dotColor = if (sessionState.isAuthenticated) SafeRideSuccess else SafeRideGold,
                        backgroundColor = Color.White.copy(alpha = 0.14f),
                        textColor = Color.White
                    )
                }

                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "Welcome, $riderDisplayName",
                        style = MaterialTheme.typography.headlineSmall,
                        color = Color.White
                    )
                    Text(
                        text = welcomeSubtitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color.White.copy(alpha = 0.80f)
                    )
                }
            }
        }

        // Safe handling for missing profile or Firestore read error
        if (sessionState.isAuthenticated && sessionState.isProfileMissing) {
            NoticeBannerCard(
                icon = Icons.Rounded.WarningAmber,
                title = "Firestore Profile Missing",
                message = "Your account is signed in, but no profile document was found at users/${authMode?.uid}.",
                accentColor = SafeRideGold,
                containerColor = SafeRideGoldSoft
            )
            OutlinedButton(
                onClick = onRetryProfile,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp)
            ) {
                Text("Retry Loading Profile")
            }
        } else if (sessionState.isAuthenticated && sessionState.profileError != null) {
            NoticeBannerCard(
                icon = Icons.Rounded.ErrorOutline,
                title = "Unable to Load Profile",
                message = sessionState.profileError,
                accentColor = SafeRideError,
                containerColor = SafeRideErrorContainer
            )
            OutlinedButton(
                onClick = onRetryProfile,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp)
            ) {
                Text("Retry Loading Profile")
            }
        }

        // Current location + GPS status + Ride status
        SafeRideCard {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "Ride & Location Status",
                    style = MaterialTheme.typography.titleMedium,
                    color = SafeRideDarkNavy
                )

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    StatusPill(
                        label = "GPS: ${rideState.gpsStatus.label}",
                        dotColor = gpsDotColor,
                        backgroundColor = gpsPillBackground,
                        textColor = SafeRideDarkNavy
                    )
                    StatusPill(
                        label = if (rideState.isRideActive) {
                            "Ride: Active • ${formatDuration(rideState.elapsedSeconds)}"
                        } else {
                            "Ride: Inactive"
                        },
                        dotColor = if (rideState.isRideActive) SafeRideSuccess else SafeRideGold,
                        backgroundColor = SafeRideGoldSoft,
                        textColor = SafeRideDarkNavy
                    )
                    StatusPill(
                        label = if (voiceAlertPreferences.voiceAlertsEnabled) {
                            "Voice Alerts: ON"
                        } else {
                            "Voice Alerts: OFF"
                        },
                        dotColor = when {
                            !voiceAlertPreferences.voiceAlertsEnabled -> SafeRideSecondaryText
                            voiceAlertSnapshot.speechEngineStatus == SpeechEngineStatus.FAILED -> SafeRideError
                            else -> SafeRideSuccess
                        },
                        backgroundColor = if (voiceAlertPreferences.voiceAlertsEnabled) {
                            SafeRideGoldSoft
                        } else {
                            SafeRideNavyTint
                        },
                        textColor = SafeRideDarkNavy
                    )
                }

                if (rideState.isRideActive &&
                    voiceAlertPreferences.voiceAlertsEnabled &&
                    voiceAlertSnapshot.speechEngineStatus == SpeechEngineStatus.FAILED
                ) {
                    Text(
                        text = "Voice engine unavailable on this device. Visual hazard alerts remain active.",
                        style = MaterialTheme.typography.bodySmall,
                        color = SafeRideError
                    )
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(SafeRideBackground)
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(SafeRideNavyTint),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = when (rideState.gpsStatus) {
                                    GpsTrackingStatus.ACTIVE -> Icons.Rounded.MyLocation
                                    GpsTrackingStatus.SEARCHING -> Icons.Rounded.GpsFixed
                                    else -> Icons.Rounded.LocationOff
                                },
                                contentDescription = "GPS status",
                                tint = SafeRideNavy,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Current Location",
                                style = MaterialTheme.typography.labelLarge,
                                color = SafeRideDarkNavy
                            )
                            Text(
                                text = rideState.statusMessage,
                                style = MaterialTheme.typography.bodySmall,
                                color = SafeRideSecondaryText
                            )
                        }
                    }

                    val latestFix = rideState.latestFix
                    if (rideState.isRideActive && latestFix != null) {
                        HorizontalDivider(color = SafeRideOutline)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            TelemetryCell(
                                label = "Latitude",
                                value = String.format(Locale.US, "%.6f", latestFix.latitude),
                                modifier = Modifier.weight(1f)
                            )
                            TelemetryCell(
                                label = "Longitude",
                                value = String.format(Locale.US, "%.6f", latestFix.longitude),
                                modifier = Modifier.weight(1f)
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            TelemetryCell(
                                label = "GPS Accuracy",
                                value = String.format(Locale.US, "±%.1f m", latestFix.accuracyMeters),
                                modifier = Modifier.weight(1f)
                            )
                            TelemetryCell(
                                label = "Last Update",
                                value = formattedTime ?: "--:--:--",
                                modifier = Modifier.weight(1f)
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            TelemetryCell(
                                label = "Elapsed Time",
                                value = formatDuration(rideState.elapsedSeconds),
                                modifier = Modifier.weight(1f)
                            )
                            TelemetryCell(
                                label = "Distance",
                                value = formatDistance(rideState.distanceMeters),
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }
        }

        // Start Ride / End Ride control card
        SafeRideCard {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(SafeRideGoldSoft),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.TwoWheeler,
                                contentDescription = null,
                                tint = SafeRideDarkNavy
                            )
                        }
                        Column {
                            Text(
                                text = "Ride Tracking",
                                style = MaterialTheme.typography.titleMedium,
                                color = SafeRideDarkNavy
                            )
                            Text(
                                text = if (rideState.isRideActive) {
                                    "Foreground GPS tracking active"
                                } else {
                                    "Press Start Ride for live GPS tracking"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = SafeRideSecondaryText
                            )
                        }
                    }

                    if (rideState.isRideActive) {
                        StatusPill(
                            label = formatDuration(rideState.elapsedSeconds),
                            dotColor = SafeRideSuccess,
                            backgroundColor = SafeRideNavyTint,
                            textColor = SafeRideDarkNavy
                        )
                    }
                }

                if (rideState.isRideActive) {
                    Button(
                        onClick = onEndRideClick,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = SafeRideError,
                            contentColor = Color.White
                        )
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Stop,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "End Ride",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                        )
                    }
                } else {
                    Button(
                        onClick = onStartRideClick,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = SafeRideGold,
                            contentColor = SafeRideDarkNavy
                        )
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PlayArrow,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Start Ride",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                        )
                    }
                }
            }
        }

        // Nearby hazards section powered by the local offline dataset
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                text = "Nearby Hazards",
                style = MaterialTheme.typography.titleLarge,
                color = SafeRideDarkNavy
            )
            when (hazardDatasetState) {
                HazardDatasetState.NotLoaded -> {
                    EmptyStateCard(
                        icon = Icons.Rounded.WarningAmber,
                        title = "No Hazard Data Available",
                        description = dashboard.nearbyHazardsNotice,
                        statusLabel = "Hazard Dataset: Not Loaded"
                    )
                }
                HazardDatasetState.Loading -> {
                    EmptyStateCard(
                        icon = Icons.Rounded.WarningAmber,
                        title = "Loading Local Hazard Dataset",
                        description = "Reading offline road-hazard records into memory once...",
                        statusLabel = "Hazard Dataset: Loading"
                    )
                }
                is HazardDatasetState.Error -> {
                    EmptyStateCard(
                        icon = Icons.Rounded.ErrorOutline,
                        title = "Local Hazard Dataset Error",
                        description = hazardDatasetState.message,
                        statusLabel = "Hazard Dataset: Unavailable"
                    )
                }
                is HazardDatasetState.Loaded -> {
                    val summary = hazardDatasetState.summary
                    val activeFix = rideState.latestFix
                    if (activeFix == null) {
                        EmptyStateCard(
                            icon = Icons.Rounded.WarningAmber,
                            title = "${summary.activeRecordsCount} Active Local Hazards Ready",
                            description = "Loaded ${summary.totalRecordsCount} offline records (${summary.excludedFixedCount} fixed excluded). Start a ride to estimate travel heading and scan 300 m ahead.",
                            statusLabel = "Offline Dataset: Loaded"
                        )
                    } else {
                        DirectionAwareHazardsSection(
                            evaluation = detectionEvaluation,
                            totalRecordsCount = summary.totalRecordsCount,
                            activeRecordsCount = summary.activeRecordsCount
                        )
                    }
                }
            }
        }

        // Road Condition Monitoring section (accelerometer sensor observations — unverified)
        RoadConditionMonitoringSection(
            monitorState = roadConditionMonitorState,
            summary = roadConditionSummary
        )

        // Road safety information section
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                text = "Road Safety Information",
                style = MaterialTheme.typography.titleLarge,
                color = SafeRideDarkNavy
            )
            dashboard.safetyTips.forEach { tip ->
                SafeRideCard {
                    Row(
                        modifier = Modifier.padding(16.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(SafeRideNavyTint),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.HealthAndSafety,
                                contentDescription = null,
                                tint = SafeRideNavy,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = tip.title,
                                style = MaterialTheme.typography.titleSmall.copy(
                                    fontWeight = FontWeight.SemiBold
                                ),
                                color = SafeRideDarkNavy
                            )
                            Text(
                                text = tip.description,
                                style = MaterialTheme.typography.bodySmall,
                                color = SafeRideSecondaryText
                            )
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))
    }

    when (dialogState) {
        HomeDialogState.None -> Unit
        HomeDialogState.SignInRequired -> {
            AlertDialog(
                onDismissRequest = onDismissDialog,
                title = { Text("Sign In Required", color = SafeRideDarkNavy) },
                text = {
                    Text(
                        text = "You are currently browsing in Preview Mode. Sign in with your SafeRide account from Settings to start GPS ride tracking.",
                        color = SafeRideSecondaryText
                    )
                },
                confirmButton = {
                    TextButton(onClick = onDismissDialog) {
                        Text("OK", color = SafeRideNavy, fontWeight = FontWeight.SemiBold)
                    }
                },
                containerColor = Color.White
            )
        }
        HomeDialogState.LocationRationale -> {
            AlertDialog(
                onDismissRequest = onDismissDialog,
                icon = {
                    Icon(
                        imageVector = Icons.Rounded.MyLocation,
                        contentDescription = null,
                        tint = SafeRideNavy
                    )
                },
                title = { Text("Location Access Needed", color = SafeRideDarkNavy) },
                text = {
                    Text(
                        text = "SafeRide needs precise GPS location only while a ride is active to track your trip and prepare upcoming road-hazard warnings. Location is not collected when no ride is active.",
                        color = SafeRideSecondaryText
                    )
                },
                confirmButton = {
                    TextButton(onClick = onRequestLocationPermissions) {
                        Text("Allow Location", color = SafeRideNavy, fontWeight = FontWeight.SemiBold)
                    }
                },
                dismissButton = {
                    TextButton(onClick = onDismissDialog) {
                        Text("Not Now", color = SafeRideSecondaryText)
                    }
                },
                containerColor = Color.White
            )
        }
        is HomeDialogState.PermissionDenied -> {
            AlertDialog(
                onDismissRequest = onDismissDialog,
                title = { Text("Precise Location Required", color = SafeRideDarkNavy) },
                text = {
                    Text(
                        text = if (dialogState.approximateOnlyGranted) {
                            "Only approximate location was granted. Please allow Precise location so SafeRide can filter GPS fixes accurately within 30 metres."
                        } else {
                            "Location permission was denied. Allow precise location access to start ride tracking."
                        },
                        color = SafeRideSecondaryText
                    )
                },
                confirmButton = {
                    TextButton(onClick = onRequestLocationPermissions) {
                        Text("Try Again", color = SafeRideNavy, fontWeight = FontWeight.SemiBold)
                    }
                },
                dismissButton = {
                    TextButton(onClick = onDismissDialog) {
                        Text("Cancel", color = SafeRideSecondaryText)
                    }
                },
                containerColor = Color.White
            )
        }
        HomeDialogState.PermissionPermanentlyDenied -> {
            AlertDialog(
                onDismissRequest = onDismissDialog,
                title = { Text("Enable Location in Settings", color = SafeRideDarkNavy) },
                text = {
                    Text(
                        text = "Location permission is currently blocked for SafeRide. Open App Settings and allow Precise location to start a ride.",
                        color = SafeRideSecondaryText
                    )
                },
                confirmButton = {
                    TextButton(onClick = onOpenAppSettings) {
                        Text("Open App Settings", color = SafeRideNavy, fontWeight = FontWeight.SemiBold)
                    }
                },
                dismissButton = {
                    TextButton(onClick = onDismissDialog) {
                        Text("Cancel", color = SafeRideSecondaryText)
                    }
                },
                containerColor = Color.White
            )
        }
        HomeDialogState.GpsDisabled -> {
            AlertDialog(
                onDismissRequest = onDismissDialog,
                title = { Text("Turn On Device GPS", color = SafeRideDarkNavy) },
                text = {
                    Text(
                        text = "Device Location Services are currently turned off. Turn on GPS so SafeRide can receive live coordinates during your ride.",
                        color = SafeRideSecondaryText
                    )
                },
                confirmButton = {
                    TextButton(onClick = onEnableGpsClick) {
                        Text("Turn On GPS", color = SafeRideNavy, fontWeight = FontWeight.SemiBold)
                    }
                },
                dismissButton = {
                    TextButton(onClick = onDismissDialog) {
                        Text("Cancel", color = SafeRideSecondaryText)
                    }
                },
                containerColor = Color.White
            )
        }
    }
}

@Composable
private fun TelemetryCell(
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = SafeRideSecondaryText
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
            color = SafeRideDarkNavy
        )
    }
}

@Composable
private fun DirectionAwareHazardsSection(
    evaluation: HazardDetectionEvaluation,
    totalRecordsCount: Int,
    activeRecordsCount: Int
) {
    val direction = evaluation.directionState
    val rangeMeters = evaluation.detectionRadiusMeters.roundToInt()
    val halfAngleDeg = evaluation.corridorHalfAngleDegrees.roundToInt()

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        // 1. Travel Direction & Forward Corridor Status Card
        SafeRideCard {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (direction.isReliable && direction.bearingDegrees != null) {
                            "Heading ${direction.bearingDegrees.roundToInt()}° Ahead"
                        } else {
                            "Travel Direction Pending"
                        },
                        style = MaterialTheme.typography.titleMedium,
                        color = SafeRideDarkNavy
                    )
                    StatusPill(
                        label = if (direction.isReliable) {
                            "±$halfAngleDeg° / $rangeMeters m"
                        } else {
                            "Direction Unreliable"
                        },
                        dotColor = if (direction.isReliable) SafeRideSuccess else SafeRideGold,
                        backgroundColor = if (direction.isReliable) SafeRideNavyTint else SafeRideGoldSoft,
                        textColor = SafeRideDarkNavy
                    )
                }
                Text(
                    text = if (direction.isReliable) {
                        "Scanning $activeRecordsCount active offline hazards ($totalRecordsCount total) inside your forward corridor."
                    } else {
                        "${direction.statusMessage} Showing ordinary nearby hazards within $rangeMeters m until direction stabilizes."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = SafeRideSecondaryText
                )
            }
        }

        // 2. Priority Alert for closest HIGH-severity hazard ahead
        val priorityHazard = evaluation.prioritizedHighSeverityHazard
        if (direction.isReliable && priorityHazard != null) {
            NoticeBannerCard(
                icon = Icons.Rounded.WarningAmber,
                title = "High-Severity Hazard Ahead (${formatDistance(priorityHazard.distanceMeters)})",
                message = "${priorityHazard.hazard.area ?: priorityHazard.hazard.city} • ${priorityHazard.hazard.city} • Status: ${hazardStatusLabel(priorityHazard.hazard.status)}",
                accentColor = SafeRideError,
                containerColor = SafeRideErrorContainer
            )
        }

        // 3. Forward Corridor Hazards Card (when direction is reliable)
        if (direction.isReliable) {
            if (evaluation.aheadHazards.isEmpty()) {
                EmptyStateCard(
                    icon = Icons.Rounded.GpsFixed,
                    title = "No Active Hazards Ahead",
                    description = "Clear inside ±$halfAngleDeg° corridor up to $rangeMeters m (${evaluation.nearbyOutsideCorridorHazards.size} outside corridor).",
                    statusLabel = "Forward Corridor: Clear"
                )
            } else {
                ForwardHazardsListCard(
                    aheadHazards = evaluation.aheadHazards.take(MAX_DISPLAYED_HAZARDS),
                    totalAheadCount = evaluation.aheadHazards.size,
                    newCount = evaluation.newlyDetectedAheadHazards.size
                )
            }
        }

        // 4. Ordinary Nearby Hazards (behind rider, outside corridor, or direction pending)
        val outside = evaluation.nearbyOutsideCorridorHazards
        if (outside.isNotEmpty()) {
            OrdinaryNearbyHazardsCard(
                nearbyHazards = outside.take(MAX_DISPLAYED_HAZARDS),
                totalOutsideCount = outside.size,
                isDirectionReliable = direction.isReliable,
                rangeMeters = rangeMeters
            )
        } else if (!direction.isReliable) {
            EmptyStateCard(
                icon = Icons.Rounded.GpsFixed,
                title = "No Active Hazards Within $rangeMeters m",
                description = "Checked $activeRecordsCount active local hazards around your current GPS fix.",
                statusLabel = "Nearby Scan: Clear"
            )
        }
    }
}

@Composable
private fun ForwardHazardsListCard(
    aheadHazards: List<ForwardHazardDetection>,
    totalAheadCount: Int,
    newCount: Int
) {
    SafeRideCard {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "$totalAheadCount Hazard${if (totalAheadCount == 1) "" else "s"} Ahead",
                    style = MaterialTheme.typography.titleMedium,
                    color = SafeRideDarkNavy
                )
                StatusPill(
                    label = if (newCount > 0) "$newCount New Ahead" else "Tracked Ahead",
                    dotColor = if (newCount > 0) SafeRideGold else SafeRideSuccess,
                    backgroundColor = if (newCount > 0) SafeRideGoldSoft else SafeRideNavyTint,
                    textColor = SafeRideDarkNavy
                )
            }
            HorizontalDivider(color = SafeRideOutline)
            aheadHazards.forEachIndexed { index, detection ->
                val hazard = detection.hazard
                val (severityLabel, severityColor) = severityVisuals(hazard.severity)
                val locationTitle = hazard.area ?: hazard.city
                val isHighPriority = detection.priority == HazardDetectionPriority.HIGH
                val detectionTag = if (detection.isNewDetection) "New" else "Tracked"
                HazardItemRow(
                    title = if (isHighPriority) "HIGH PRIORITY • $locationTitle" else locationTitle,
                    subtitle = "${hazard.city} • Severity: $severityLabel • Status: ${hazardStatusLabel(hazard.status)} • $detectionTag (${detection.angularOffsetDegrees.roundToInt()}°)",
                    distanceMeters = detection.distanceMeters,
                    severityColor = severityColor,
                    isHighPriority = isHighPriority
                )
                if (index < aheadHazards.lastIndex) {
                    HorizontalDivider(color = SafeRideOutline.copy(alpha = 0.6f))
                }
            }
        }
    }
}

@Composable
private fun OrdinaryNearbyHazardsCard(
    nearbyHazards: List<NearbyHazard>,
    totalOutsideCount: Int,
    isDirectionReliable: Boolean,
    rangeMeters: Int
) {
    SafeRideCard {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (isDirectionReliable) {
                        "$totalOutsideCount Nearby Outside Corridor"
                    } else {
                        "$totalOutsideCount Nearby Within $rangeMeters m"
                    },
                    style = MaterialTheme.typography.titleMedium,
                    color = SafeRideDarkNavy
                )
                StatusPill(
                    label = if (isDirectionReliable) "Behind / Side" else "All Directions",
                    dotColor = SafeRideSecondaryText,
                    backgroundColor = SafeRideNavyTint,
                    textColor = SafeRideDarkNavy
                )
            }
            HorizontalDivider(color = SafeRideOutline)
            nearbyHazards.forEachIndexed { index, item ->
                val hazard = item.hazard
                val (severityLabel, severityColor) = severityVisuals(hazard.severity)
                HazardItemRow(
                    title = hazard.area ?: hazard.city,
                    subtitle = "${hazard.city} • Severity: $severityLabel • Status: ${hazardStatusLabel(hazard.status)}",
                    distanceMeters = item.distanceMeters,
                    severityColor = severityColor,
                    isHighPriority = false
                )
                if (index < nearbyHazards.lastIndex) {
                    HorizontalDivider(color = SafeRideOutline.copy(alpha = 0.6f))
                }
            }
        }
    }
}

@Composable
private fun HazardItemRow(
    title: String,
    subtitle: String,
    distanceMeters: Float,
    severityColor: Color,
    isHighPriority: Boolean
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = 12.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                color = if (isHighPriority) SafeRideError else SafeRideDarkNavy
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = SafeRideSecondaryText
            )
        }
        StatusPill(
            label = formatDistance(distanceMeters),
            dotColor = severityColor,
            backgroundColor = if (isHighPriority) SafeRideErrorContainer else SafeRideNavyTint,
            textColor = SafeRideDarkNavy
        )
    }
}

private fun severityVisuals(severity: HazardSeverity): Pair<String, Color> {
    return when (severity) {
        HazardSeverity.HIGH -> "High" to SafeRideError
        HazardSeverity.MEDIUM -> "Medium" to SafeRideGold
        HazardSeverity.LOW -> "Low" to SafeRideSuccess
        HazardSeverity.UNKNOWN -> "Unknown" to SafeRideSecondaryText
    }
}

private fun hazardStatusLabel(status: HazardStatus): String {
    return when (status) {
        HazardStatus.OPEN -> "Open"
        HazardStatus.FIXED -> "Fixed"
    }
}

@Composable
private fun RoadConditionMonitoringSection(
    monitorState: RoadConditionMonitorState,
    summary: RoadConditionRideSummary
) {
    val isMonitoringOn = monitorState.isSensorAvailable && monitorState.isPreferenceEnabled && monitorState.isActivelyMonitoring
    val statusLabel = when {
        !monitorState.isSensorAvailable -> "Unsupported"
        isMonitoringOn -> "Monitoring: ON"
        else -> "Monitoring: OFF"
    }
    val statusDotColor = when {
        !monitorState.isSensorAvailable -> SafeRideError
        isMonitoringOn -> SafeRideSuccess
        else -> SafeRideSecondaryText
    }
    val recentEvent = summary.latestEvent

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            text = "Road Condition Monitoring",
            style = MaterialTheme.typography.titleLarge,
            color = SafeRideDarkNavy
        )
        SafeRideCard {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(SafeRideNavyTint),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Sensors,
                                contentDescription = null,
                                tint = SafeRideNavy,
                                modifier = Modifier.size(19.dp)
                            )
                        }
                        Column {
                            Text(
                                text = "Possible Events (Current Ride): ${summary.currentRideEventCount}",
                                style = MaterialTheme.typography.titleSmall,
                                color = SafeRideDarkNavy
                            )
                            Text(
                                text = monitorState.statusMessage,
                                style = MaterialTheme.typography.bodySmall,
                                color = SafeRideSecondaryText
                            )
                        }
                    }
                    StatusPill(
                        label = statusLabel,
                        dotColor = statusDotColor,
                        backgroundColor = if (isMonitoringOn) SafeRideGoldSoft else SafeRideNavyTint,
                        textColor = SafeRideDarkNavy
                    )
                }

                HorizontalDivider(color = SafeRideOutline)

                if (recentEvent == null) {
                    Text(
                        text = "No unusual road conditions detected yet. Any sensor detections are unverified observations, not confirmed hazards.",
                        style = MaterialTheme.typography.bodySmall,
                        color = SafeRideSecondaryText
                    )
                } else {
                    val severityColor = when (recentEvent.severity) {
                        RoadConditionSeverity.HIGH -> SafeRideError
                        RoadConditionSeverity.MEDIUM -> SafeRideGold
                        RoadConditionSeverity.LOW -> SafeRideSuccess
                    }
                    val confidenceBadge = when (recentEvent.confidenceLevel) {
                        RoadConditionConfidence.HIGH -> "High"
                        RoadConditionConfidence.MEDIUM -> "Medium"
                        RoadConditionConfidence.LOW -> "Low"
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = "Recent: ${recentEvent.eventType.label}",
                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = SafeRideDarkNavy
                            )
                            Text(
                                text = "Severity: ${recentEvent.severity.label} • Confidence: $confidenceBadge • ${recentEvent.verificationStatus.label}",
                                style = MaterialTheme.typography.bodySmall,
                                color = SafeRideSecondaryText
                            )
                        }
                        StatusPill(
                            label = String.format(Locale.US, "%.1f m/s²", recentEvent.peakLinearAccelerationMps2),
                            dotColor = severityColor,
                            backgroundColor = SafeRideNavyTint,
                            textColor = SafeRideDarkNavy
                        )
                    }
                }
            }
        }
    }
}

private const val MAX_DISPLAYED_HAZARDS = 5

private fun formatDuration(totalSeconds: Long): String {
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    return if (hours > 0L) {
        String.format(Locale.US, "%02d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format(Locale.US, "%02d:%02d", minutes, seconds)
    }
}

private fun formatDistance(distanceMeters: Float): String {
    return if (distanceMeters >= 1000f) {
        String.format(Locale.US, "%.2f km", distanceMeters / 1000f)
    } else {
        String.format(Locale.US, "%.0f m", distanceMeters)
    }
}

@Preview(showBackground = true)
@Composable
private fun HomeScreenPreview() {
    SafeRideTheme {
        HomeScreen(
            sessionState = SessionUiState(
                mode = SessionMode.Authenticated(uid = "uid-1", email = "alex@saferide.com"),
                userProfile = UserProfile(
                    uid = "uid-1",
                    name = "Alex Rivera",
                    email = "alex@saferide.com"
                )
            ),
            dashboard = LocalSafetyRepository().getHomeDashboardData(),
            rideState = RideTrackingUiState(),
            dialogState = HomeDialogState.None,
            onRetryProfile = {},
            onStartRideClick = {},
            onEndRideClick = {},
            onRequestLocationPermissions = {},
            onOpenAppSettings = {},
            onEnableGpsClick = {},
            onDismissDialog = {}
        )
    }
}
