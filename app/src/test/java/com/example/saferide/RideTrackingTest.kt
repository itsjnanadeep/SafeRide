package com.example.saferide

import com.example.saferide.data.model.GpsTrackingStatus
import com.example.saferide.data.model.LocationFilterResult
import com.example.saferide.data.model.LocationRejectionReason
import com.example.saferide.data.model.RawLocationSample
import com.example.saferide.data.repository.LocalSafetyRepository
import com.example.saferide.data.repository.RideTrackingManager
import com.example.saferide.domain.GetHomeDashboardUseCase
import com.example.saferide.domain.LocationFixEvaluator
import com.example.saferide.ui.viewmodel.HomeDialogState
import com.example.saferide.ui.viewmodel.HomeViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RideTrackingTest {

    @Test
    fun `location evaluator rejects stale fixes`() {
        val evaluator = LocationFixEvaluator()
        val nowNanos = 100_000_000_000L
        val staleSample = RawLocationSample(
            latitude = 12.9716,
            longitude = 77.5946,
            accuracyMeters = 10f,
            speedMetersPerSecond = 0f,
            timestampMillis = 1_000L,
            elapsedRealtimeNanos = nowNanos - 20_000_000_000L // 20s old (> 15s threshold)
        )

        val result = evaluator.evaluate(
            sample = staleSample,
            nowElapsedRealtimeNanos = nowNanos,
            nowEpochMillis = 21_000L
        )
        assertEquals(LocationFilterResult.Rejected(LocationRejectionReason.STALE), result)
    }

    @Test
    fun `location evaluator rejects inaccurate or missing accuracy fixes`() {
        val evaluator = LocationFixEvaluator()
        val nowNanos = 100_000_000_000L

        val poorSample = RawLocationSample(
            latitude = 12.9716,
            longitude = 77.5946,
            accuracyMeters = 45f, // > 30m threshold
            speedMetersPerSecond = 5f,
            timestampMillis = 10_000L,
            elapsedRealtimeNanos = nowNanos - 1_000_000_000L
        )
        val missingAccuracySample = poorSample.copy(accuracyMeters = null)

        assertEquals(
            LocationFilterResult.Rejected(LocationRejectionReason.INACCURATE_OR_MISSING),
            evaluator.evaluate(poorSample, nowNanos, 11_000L)
        )
        assertEquals(
            LocationFilterResult.Rejected(LocationRejectionReason.INACCURATE_OR_MISSING),
            evaluator.evaluate(missingAccuracySample, nowNanos, 11_000L)
        )
    }

    @Test
    fun `location evaluator suppresses stationary drift and accepts meaningful movement`() {
        val evaluator = LocationFixEvaluator()
        val baseNanos = 100_000_000_000L

        // Initial valid fix establishes anchor
        val initial = RawLocationSample(
            latitude = 12.971600,
            longitude = 77.594600,
            accuracyMeters = 8f,
            speedMetersPerSecond = 0.1f,
            timestampMillis = 10_000L,
            elapsedRealtimeNanos = baseNanos
        )
        val firstResult = evaluator.evaluate(initial, baseNanos, 10_000L)
        assertTrue(firstResult is LocationFilterResult.Accepted)

        // ~3.5m drift while stationary -> should NOT advance coordinates or distance
        val drift = RawLocationSample(
            latitude = 12.971630,
            longitude = 77.594610,
            accuracyMeters = 7f,
            speedMetersPerSecond = 0.2f,
            timestampMillis = 14_000L,
            elapsedRealtimeNanos = baseNanos + 4_000_000_000L
        )
        val driftResult = evaluator.evaluate(
            drift,
            baseNanos + 4_000_000_000L,
            14_000L
        ) as LocationFilterResult.Accepted

        assertFalse(driftResult.isMeaningfulMovement)
        assertFalse(driftResult.displayFix.isMoving)
        assertEquals(0f, driftResult.distanceDeltaMeters, 0.001f)
        assertEquals(12.971600, driftResult.displayFix.latitude, 0.000001)

        // ~22m movement with riding speed -> should update coordinates and add distance
        val moved = RawLocationSample(
            latitude = 12.971800,
            longitude = 77.594600,
            accuracyMeters = 8f,
            speedMetersPerSecond = 6.5f,
            timestampMillis = 18_000L,
            elapsedRealtimeNanos = baseNanos + 8_000_000_000L
        )
        val moveResult = evaluator.evaluate(
            moved,
            baseNanos + 8_000_000_000L,
            18_000L
        ) as LocationFilterResult.Accepted

        assertTrue(moveResult.isMeaningfulMovement)
        assertTrue(moveResult.displayFix.isMoving)
        assertTrue(moveResult.distanceDeltaMeters >= 15f)
        assertEquals(12.971800, moveResult.displayFix.latitude, 0.000001)
    }

    @Test
    fun `ride tracking manager prevents duplicate starts ignores idle samples and clears on end`() {
        val manager = RideTrackingManager()
        val nowNanos = 200_000_000_000L

        val sample = RawLocationSample(
            latitude = 12.9716,
            longitude = 77.5946,
            accuracyMeters = 10f,
            speedMetersPerSecond = 3f,
            timestampMillis = 20_000L,
            elapsedRealtimeNanos = nowNanos
        )

        // Privacy: samples outside an active ride must be ignored
        manager.onLocationSample(sample, nowNanos, 20_000L)
        assertFalse(manager.uiState.value.isRideActive)
        assertNull(manager.uiState.value.latestFix)

        // Start ride once -> Searching; duplicate start returns false
        assertTrue(manager.beginRideSession())
        assertFalse(manager.beginRideSession())
        assertTrue(manager.uiState.value.isRideActive)
        assertEquals(GpsTrackingStatus.SEARCHING, manager.uiState.value.gpsStatus)

        // Valid location sample transitions to ACTIVE
        manager.onLocationSample(sample, nowNanos, 20_000L)
        assertEquals(GpsTrackingStatus.ACTIVE, manager.uiState.value.gpsStatus)
        assertNotNull(manager.uiState.value.latestFix)

        // Availability loss -> UNAVAILABLE, restoration -> ACTIVE
        manager.onGpsAvailabilityChanged(false)
        assertEquals(GpsTrackingStatus.UNAVAILABLE, manager.uiState.value.gpsStatus)
        manager.onGpsAvailabilityChanged(true)
        assertEquals(GpsTrackingStatus.ACTIVE, manager.uiState.value.gpsStatus)

        // Ending ride stops tracking and wipes in-memory location
        manager.updateElapsedSeconds(42L)
        manager.endRideSession()
        assertFalse(manager.uiState.value.isRideActive)
        assertEquals(GpsTrackingStatus.INACTIVE, manager.uiState.value.gpsStatus)
        assertNull(manager.uiState.value.latestFix)
        assertEquals(0L, manager.uiState.value.elapsedSeconds)
        assertEquals(0f, manager.uiState.value.distanceMeters, 0.001f)
    }

    @Test
    fun `home viewModel handles auth, permissions, gps disabled, and start ride transitions`() {
        val manager = RideTrackingManager()
        val viewModel = HomeViewModel(
            getHomeDashboardUseCase = GetHomeDashboardUseCase(LocalSafetyRepository()),
            rideTrackingManager = manager
        )

        // Preview mode cannot start GPS ride
        assertFalse(
            viewModel.onStartRideRequested(
                isAuthenticated = false,
                hasFineLocation = true,
                isLocationEnabled = true,
                shouldShowRationale = false,
                hasRequestedBefore = false
            )
        )
        assertEquals(HomeDialogState.SignInRequired, viewModel.dialogState.value)

        // First-time permission request shows rationale before launching system prompt
        assertFalse(
            viewModel.onStartRideRequested(
                isAuthenticated = true,
                hasFineLocation = false,
                isLocationEnabled = true,
                shouldShowRationale = false,
                hasRequestedBefore = false
            )
        )
        assertEquals(HomeDialogState.LocationRationale, viewModel.dialogState.value)

        // Permanently denied opens App Settings prompt
        assertFalse(
            viewModel.onStartRideRequested(
                isAuthenticated = true,
                hasFineLocation = false,
                isLocationEnabled = true,
                shouldShowRationale = false,
                hasRequestedBefore = true
            )
        )
        assertEquals(HomeDialogState.PermissionPermanentlyDenied, viewModel.dialogState.value)
        assertEquals(GpsTrackingStatus.PERMISSION_PERMANENTLY_DENIED, manager.uiState.value.gpsStatus)

        // Permission granted but GPS off prompts GPS disabled dialog
        assertFalse(
            viewModel.onLocationPermissionResult(
                fineGranted = true,
                coarseGranted = true,
                shouldShowRationale = false,
                isLocationEnabled = false
            )
        )
        assertEquals(HomeDialogState.GpsDisabled, viewModel.dialogState.value)
        assertEquals(GpsTrackingStatus.GPS_DISABLED, manager.uiState.value.gpsStatus)

        // Resuming after turning GPS on clears idle warning
        viewModel.onResumeCheck(hasFineLocation = true, isLocationEnabled = true)
        assertEquals(GpsTrackingStatus.INACTIVE, manager.uiState.value.gpsStatus)

        // Valid start succeeds and blocks duplicate start
        assertTrue(
            viewModel.onStartRideRequested(
                isAuthenticated = true,
                hasFineLocation = true,
                isLocationEnabled = true,
                shouldShowRationale = false,
                hasRequestedBefore = true
            )
        )
        assertTrue(manager.uiState.value.isRideActive)
        assertFalse(
            viewModel.onStartRideRequested(
                isAuthenticated = true,
                hasFineLocation = true,
                isLocationEnabled = true,
                shouldShowRationale = false,
                hasRequestedBefore = true
            )
        )

        viewModel.onEndRideRequested()
        assertFalse(manager.uiState.value.isRideActive)
    }
}
