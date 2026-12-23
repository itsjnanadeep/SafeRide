package com.example.saferide

import com.example.saferide.data.model.AcceptedLocationFix
import com.example.saferide.data.model.HazardDetectionPriority
import com.example.saferide.data.model.HazardSeverity
import com.example.saferide.data.model.HazardStatus
import com.example.saferide.data.model.RawLocationSample
import com.example.saferide.data.model.RoadHazard
import com.example.saferide.data.model.TravelDirectionState
import com.example.saferide.data.repository.LocalHazardRepository
import com.example.saferide.data.repository.LocalSafetyRepository
import com.example.saferide.data.repository.RideTrackingManager
import com.example.saferide.domain.ForwardHazardDetector
import com.example.saferide.domain.GetHomeDashboardUseCase
import com.example.saferide.domain.TravelDirectionEstimator
import com.example.saferide.ui.viewmodel.HomeViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.StringReader

class DirectionHazardDetectionTest {

    private fun testHazard(
        id: String,
        lat: Double,
        lon: Double,
        status: HazardStatus = HazardStatus.OPEN,
        verifiedRepair: Boolean = false,
        severity: HazardSeverity = HazardSeverity.MEDIUM
    ) = RoadHazard(
        id = id,
        city = "Bengaluru",
        latitude = lat,
        longitude = lon,
        status = status,
        verifiedRepair = verifiedRepair,
        severity = severity,
        reportedOn = "2026-01-10",
        repairedOn = null,
        repairAuthority = null,
        area = "Test Stretch",
        source = "UnitTest",
        beforePhotoUrl = null,
        afterPhotoUrl = null,
        repairPage = null
    )

    @Test
    fun `hazard ahead is detected while behind, side, outside-range, and fixed hazards are ignored`() {
        // Rider at (12.9700, 77.5900), heading due North (~0 deg) from (12.9695, 77.5900)
        val estimator = TravelDirectionEstimator()
        val firstState = estimator.update(
            AcceptedLocationFix(12.9695, 77.5900, accuracyMeters = 8f, timestampMillis = 1_000L, isMoving = true)
        )
        assertFalse(firstState.isReliable)

        val headingState = estimator.update(
            AcceptedLocationFix(12.9700, 77.5900, accuracyMeters = 8f, timestampMillis = 5_000L, isMoving = true)
        )
        assertTrue(headingState.isReliable)
        assertNotNull(headingState.bearingDegrees)
        assertTrue(
            TravelDirectionEstimator.angularDifferenceDegrees(headingState.bearingDegrees!!, 0.0) < 2.0
        )

        val hazards = listOf(
            // ~111 m North -> ahead inside +/-45 deg corridor
            testHazard("AHEAD_OPEN", lat = 12.9710, lon = 77.5900, severity = HazardSeverity.MEDIUM),
            // ~200 m slightly NE (~25 deg) + HIGH severity -> ahead inside corridor
            testHazard("AHEAD_HIGH", lat = 12.9716, lon = 77.5908, severity = HazardSeverity.HIGH),
            // ~111 m North, FIXED -> must never be detected
            testHazard("AHEAD_FIXED_YES", lat = 12.9710, lon = 77.5901, status = HazardStatus.FIXED, verifiedRepair = true),
            testHazard("AHEAD_FIXED_NO", lat = 12.9711, lon = 77.5900, status = HazardStatus.FIXED, verifiedRepair = false),
            // ~111 m South -> directly behind rider
            testHazard("BEHIND_SOUTH", lat = 12.9690, lon = 77.5900),
            // ~111 m East (~90 deg) -> outside +/-45 deg corridor
            testHazard("SIDE_EAST", lat = 12.9700, lon = 77.5910),
            // ~140 m ~60 deg NE -> outside +/-45 deg corridor
            testHazard("OUTSIDE_CORRIDOR_60DEG", lat = 12.9706, lon = 77.5911),
            // ~555 m North -> beyond 300 m detection range
            testHazard("TOO_FAR_NORTH", lat = 12.9750, lon = 77.5900)
        )

        val detector = ForwardHazardDetector(
            detectionRadiusMeters = 300.0,
            corridorHalfAngleDegrees = 45.0
        )
        val evaluation = detector.evaluate(
            riderLatitude = 12.9700,
            riderLongitude = 77.5900,
            directionState = headingState,
            allActiveOrMixedHazards = hazards
        )

        // Sorted by distance: closer AHEAD_OPEN first, followed by AHEAD_HIGH; high-severity prioritized cleanly.
        assertEquals(listOf("AHEAD_OPEN", "AHEAD_HIGH"), evaluation.aheadHazards.map { it.hazard.id })
        assertEquals("AHEAD_HIGH", evaluation.prioritizedHighSeverityHazard?.hazard?.id)
        assertEquals(HazardDetectionPriority.HIGH, evaluation.aheadHazards[1].priority)

        // Side & behind active hazards remain distinguishable in outside-corridor list; fixed & too-far are absent.
        val outsideIds = evaluation.nearbyOutsideCorridorHazards.map { it.hazard.id }.toSet()
        assertEquals(setOf("BEHIND_SOUTH", "SIDE_EAST", "OUTSIDE_CORRIDOR_60DEG"), outsideIds)
        assertFalse(outsideIds.contains("AHEAD_FIXED_YES"))
        assertFalse(outsideIds.contains("AHEAD_FIXED_NO"))
    }

    @Test
    fun `bearing wraparound across 359 and 1 degrees works for smoothing and corridor filtering`() {
        assertEquals(
            2.0,
            TravelDirectionEstimator.angularDifferenceDegrees(359.0, 1.0),
            0.001
        )
        assertEquals(
            2.0,
            TravelDirectionEstimator.angularDifferenceDegrees(1.0, 359.0),
            0.001
        )

        val smoothed = TravelDirectionEstimator.smoothBearingDegrees(
            previousBearingDegrees = 359.0,
            newBearingDegrees = 1.0,
            alpha = 0.5
        )
        assertEquals(0.0, smoothed, 0.001)

        // Rider travelling at 359 deg should detect a hazard bearing 15 deg (delta 16 deg <= 45 deg),
        // and vice versa: travelling at 1 deg should detect a hazard bearing 340 deg (delta 21 deg <= 45 deg).
        val detector = ForwardHazardDetector(detectionRadiusMeters = 300.0, corridorHalfAngleDegrees = 45.0)
        val hazardNNE = testHazard("NNE_HAZARD", lat = 12.9715, lon = 77.5904) // ~14 deg bearing from (12.9700, 77.5900)
        val evaluation = detector.evaluate(
            riderLatitude = 12.9700,
            riderLongitude = 77.5900,
            directionState = TravelDirectionState(bearingDegrees = 359.0, isReliable = true),
            allActiveOrMixedHazards = listOf(hazardNNE)
        )

        assertEquals(listOf("NNE_HAZARD"), evaluation.aheadHazards.map { it.hazard.id })
        assertTrue(evaluation.aheadHazards.single().angularOffsetDegrees < 20.0)
    }

    @Test
    fun `stationary or inaccurate gps never produces a false travel direction`() {
        val estimator = TravelDirectionEstimator(minDisplacementMeters = 12f, maxAccuracyMeters = 25f)

        // Initial fix
        assertFalse(
            estimator.update(
                AcceptedLocationFix(12.97000, 77.59000, accuracyMeters = 8f, timestampMillis = 1_000L, isMoving = false),
                isMeaningfulMovement = false
            ).isReliable
        )

        // Sub-threshold 4 m jitter even if flagged moving -> stays unreliable
        assertFalse(
            estimator.update(
                AcceptedLocationFix(12.97003, 77.59001, accuracyMeters = 8f, timestampMillis = 5_000L, isMoving = true),
                isMeaningfulMovement = true
            ).isReliable
        )

        // Large jump with poor accuracy (45 m) -> ignored
        val poorAccuracyState = estimator.update(
            AcceptedLocationFix(12.97050, 77.59000, accuracyMeters = 45f, timestampMillis = 9_000L, isMoving = true),
            isMeaningfulMovement = true
        )
        assertFalse(poorAccuracyState.isReliable)
        assertNull(poorAccuracyState.bearingDegrees)

        // Full RideTrackingManager stationary drift scenario must also remain unreliable
        val manager = RideTrackingManager()
        val baseNanos = 50_000_000_000L
        manager.beginRideSession()
        manager.onLocationSample(
            RawLocationSample(12.97000, 77.59000, accuracyMeters = 8f, speedMetersPerSecond = 0.1f, timestampMillis = 1_000L, elapsedRealtimeNanos = baseNanos),
            nowElapsedRealtimeNanos = baseNanos,
            nowEpochMillis = 1_000L
        )
        manager.onLocationSample(
            RawLocationSample(12.97002, 77.59001, accuracyMeters = 8f, speedMetersPerSecond = 0.2f, timestampMillis = 5_000L, elapsedRealtimeNanos = baseNanos + 4_000_000_000L),
            nowElapsedRealtimeNanos = baseNanos + 4_000_000_000L,
            nowEpochMillis = 5_000L
        )
        assertFalse(manager.uiState.value.travelDirection.isReliable)
        assertNull(manager.uiState.value.travelDirection.bearingDegrees)
    }

    @Test
    fun `duplicate warning suppression prevents repeated new detections until rider moves away and returns`() {
        val hazardNorth = testHazard("POTHOLE_AHEAD", lat = 12.9720, lon = 77.5900) // ~222 m North of 12.9700
        val detector = ForwardHazardDetector(
            detectionRadiusMeters = 300.0,
            corridorHalfAngleDegrees = 45.0,
            rearmDistanceMeters = 450.0
        )
        val headingNorth = TravelDirectionState(bearingDegrees = 0.0, isReliable = true)

        // Tick 1: Rider at ~222 m away inside forward corridor -> NEW detection
        val pass1 = detector.evaluate(12.9700, 77.5900, headingNorth, listOf(hazardNorth))
        assertEquals(listOf("POTHOLE_AHEAD"), pass1.aheadHazards.map { it.hazard.id })
        assertEquals(listOf("POTHOLE_AHEAD"), pass1.newlyDetectedAheadHazards.map { it.hazard.id })
        assertTrue(pass1.aheadHazards.single().isNewDetection)

        // Tick 2: Rider closer (~111 m away) -> still tracked ahead, NOT a duplicate new detection
        val pass2 = detector.evaluate(12.9710, 77.5900, headingNorth, listOf(hazardNorth))
        assertEquals(listOf("POTHOLE_AHEAD"), pass2.aheadHazards.map { it.hazard.id })
        assertTrue(pass2.newlyDetectedAheadHazards.isEmpty())
        assertFalse(pass2.aheadHazards.single().isNewDetection)

        // Tick 3: Rider moves slightly past boundary to ~333 m South -> within 450 m rearm radius, stays suppressed
        val jitterBack = detector.evaluate(12.9690, 77.5900, headingNorth, listOf(hazardNorth))
        assertTrue(jitterBack.aheadHazards.isEmpty())
        assertTrue(detector.isSuppressed("POTHOLE_AHEAD"))

        val reenterWithoutLeaving = detector.evaluate(12.9700, 77.5900, headingNorth, listOf(hazardNorth))
        assertEquals(listOf("POTHOLE_AHEAD"), reenterWithoutLeaving.aheadHazards.map { it.hazard.id })
        assertTrue(reenterWithoutLeaving.newlyDetectedAheadHazards.isEmpty())

        // Tick 4: Rider rides far away (~667 m South of hazard, > 450 m re-arm radius) -> re-armed!
        detector.evaluate(12.9660, 77.5900, headingNorth, listOf(hazardNorth))
        assertFalse(detector.isSuppressed("POTHOLE_AHEAD"))

        // Tick 5: Rider returns inside 300 m heading North -> triggers cleanly as a new detection again
        val returnedPass = detector.evaluate(12.9700, 77.5900, headingNorth, listOf(hazardNorth))
        assertEquals(listOf("POTHOLE_AHEAD"), returnedPass.newlyDetectedAheadHazards.map { it.hazard.id })
        assertTrue(returnedPass.aheadHazards.single().isNewDetection)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `home viewModel updates forward hazards cleanly without duplicating alerts on timer ticks`() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        try {
            val csv = """
                id,city,latitude,longitude,status,verified_repair,severity,reported_on,repaired_on,repair_authority,area,source,before_photo_url,after_photo_url,repair_page
                N1,Bengaluru,12.97150,77.59000,open,no,high,2026-01-01,,,North Ahead,,,,
                S1,Bengaluru,12.96900,77.59000,open,no,low,2026-01-01,,,South Behind,,,,
                F1,Bengaluru,12.97120,77.59000,fixed,no,high,2026-01-01,,,Fixed North,,,,
            """.trimIndent()
            val hazardRepo = LocalHazardRepository(
                readerProvider = { StringReader(csv) },
                ioDispatcher = dispatcher
            )
            val rideManager = RideTrackingManager()
            val viewModel = HomeViewModel(
                getHomeDashboardUseCase = GetHomeDashboardUseCase(LocalSafetyRepository()),
                rideTrackingManager = rideManager,
                hazardRepository = hazardRepo
            )
            advanceUntilIdle()

            rideManager.beginRideSession()
            val baseNanos = 80_000_000_000L

            // First fix: direction not yet reliable -> shows nearby ordinary hazards only
            rideManager.onLocationSample(
                RawLocationSample(12.96960, 77.59000, 8f, 6f, 1_000L, baseNanos),
                baseNanos,
                1_000L
            )
            advanceUntilIdle()
            assertFalse(viewModel.hazardDetectionEvaluation.value.directionState.isReliable)
            assertTrue(viewModel.hazardDetectionEvaluation.value.aheadHazards.isEmpty())
            assertEquals(
                listOf("S1", "N1"),
                viewModel.hazardDetectionEvaluation.value.nearbyOutsideCorridorHazards.map { it.hazard.id }
            )

            // Second fix (~44 m North): heading ~0 deg established -> N1 detected ahead, S1 behind, F1 excluded
            rideManager.onLocationSample(
                RawLocationSample(12.97000, 77.59000, 8f, 7f, 5_000L, baseNanos + 4_000_000_000L),
                baseNanos + 4_000_000_000L,
                5_000L
            )
            advanceUntilIdle()
            val evalAfterMove = viewModel.hazardDetectionEvaluation.value
            assertTrue(evalAfterMove.directionState.isReliable)
            assertEquals(listOf("N1"), evalAfterMove.aheadHazards.map { it.hazard.id })
            assertEquals(listOf("N1"), evalAfterMove.newlyDetectedAheadHazards.map { it.hazard.id })
            assertEquals(listOf("S1"), evalAfterMove.nearbyOutsideCorridorHazards.map { it.hazard.id })

            // Elapsed timer ticks must NOT clear or alter the current detection evaluation
            rideManager.updateElapsedSeconds(6L)
            rideManager.updateElapsedSeconds(7L)
            advanceUntilIdle()
            assertEquals(listOf("N1"), viewModel.hazardDetectionEvaluation.value.newlyDetectedAheadHazards.map { it.hazard.id })
        } finally {
            Dispatchers.resetMain()
        }
    }
}
