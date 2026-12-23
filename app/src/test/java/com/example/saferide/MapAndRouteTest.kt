package com.example.saferide

import android.content.Context
import android.content.ContextWrapper
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import com.example.saferide.data.local.SafeRideDatabase
import com.example.saferide.data.local.SafeRideMigrations
import com.example.saferide.data.model.AcceptedLocationFix
import com.example.saferide.data.model.GpsTrackingStatus
import com.example.saferide.data.model.HazardDirectionRelation
import com.example.saferide.data.model.HazardSeverity
import com.example.saferide.data.model.HazardStatus
import com.example.saferide.data.model.MapLocationPermissionStatus
import com.example.saferide.data.model.MapViewportRegion
import com.example.saferide.data.model.RawLocationSample
import com.example.saferide.data.model.RideRoutePoint
import com.example.saferide.data.model.RideTrackingUiState
import com.example.saferide.data.model.RideUserScope
import com.example.saferide.data.model.RoadConditionConfidence
import com.example.saferide.data.model.RoadConditionEvent
import com.example.saferide.data.model.RoadConditionEventType
import com.example.saferide.data.model.RoadConditionSeverity
import com.example.saferide.data.model.RoadConditionVerificationStatus
import com.example.saferide.data.model.RoadHazard
import com.example.saferide.data.model.SpeechEngineStatus
import com.example.saferide.data.model.SpeechRequest
import com.example.saferide.data.model.TravelDirectionState
import com.example.saferide.data.repository.InMemoryVoiceAlertPreferencesRepository
import com.example.saferide.data.repository.LocalHazardRepository
import com.example.saferide.data.repository.LocalRoadConditionRepository
import com.example.saferide.data.repository.RideTrackingManager
import com.example.saferide.data.repository.RoomRideHistoryRepository
import com.example.saferide.domain.ForwardHazardDetector
import com.example.saferide.domain.GeoBoundingBox
import com.example.saferide.domain.HazardSpatialSearch
import com.example.saferide.domain.MapGeoJsonSerializer
import com.example.saferide.domain.MapOverlayBuilder
import com.example.saferide.domain.RideRouteSampler
import com.example.saferide.service.ActiveRideAlertController
import com.example.saferide.service.SpeechEngine
import com.example.saferide.ui.viewmodel.MapViewModel
import com.example.saferide.ui.viewmodel.SessionMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.io.StringReader

@OptIn(ExperimentalCoroutinesApi::class)
class MapAndRouteTest {

    private lateinit var db: SafeRideDatabase
    private lateinit var rideHistoryRepository: RoomRideHistoryRepository

    private class SilentSpeechEngine : SpeechEngine {
        override val status: StateFlow<SpeechEngineStatus> =
            MutableStateFlow(SpeechEngineStatus.UNINITIALIZED)
        override fun initialize() = Unit
        override fun speak(request: SpeechRequest, onDone: (String) -> Unit, onError: (String) -> Unit) = false
        override fun stopAndClear() = Unit
        override fun shutdown() = Unit
    }

    private fun testContext(): Context = object : ContextWrapper(null) {
        override fun getApplicationContext(): Context = this
        override fun getSystemService(name: String): Any? = null
        override fun getDatabasePath(name: String): File = File(name)
        override fun getFilesDir(): File = File(System.getProperty("java.io.tmpdir") ?: ".")
    }

    private fun csvHazard(
        id: String,
        lat: Double,
        lon: Double,
        status: HazardStatus = HazardStatus.OPEN,
        severity: HazardSeverity = HazardSeverity.MEDIUM
    ) = RoadHazard(
        id = id,
        city = "Bengaluru",
        latitude = lat,
        longitude = lon,
        status = status,
        verifiedRepair = status == HazardStatus.FIXED,
        severity = severity,
        reportedOn = "2026-01-10",
        repairedOn = if (status == HazardStatus.FIXED) "2026-01-20" else null,
        repairAuthority = if (status == HazardStatus.FIXED) "BBMP" else null,
        area = "MG Road",
        source = "UnitTest",
        beforePhotoUrl = null,
        afterPhotoUrl = null,
        repairPage = null
    )

    private fun sensorObs(
        id: String,
        rideId: String,
        lat: Double?,
        lon: Double?
    ) = RoadConditionEvent(
        id = id,
        rideSessionId = rideId,
        timestampMillis = 25_000L,
        latitude = lat,
        longitude = lon,
        eventType = RoadConditionEventType.POSSIBLE_IMPACT,
        peakLinearAccelerationMps2 = 16.5f,
        severity = RoadConditionSeverity.MEDIUM,
        confidenceLevel = RoadConditionConfidence.HIGH,
        confidenceScore = 0.85f,
        gpsAccuracyMeters = 8f,
        speedMetersPerSecond = 8.0f,
        verificationStatus = RoadConditionVerificationStatus.UNVERIFIED
    )

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(
            testContext(),
            SafeRideDatabase::class.java
        )
            .setDriver(BundledSQLiteDriver())
            .setJournalMode(RoomDatabase.JournalMode.TRUNCATE)
            .setQueryCoroutineContext(Dispatchers.IO)
            .build()
        rideHistoryRepository = RoomRideHistoryRepository(
            rideDao = db.rideDao(),
            eventDao = db.roadConditionEventDao(),
            routePointDao = db.rideRoutePointDao(),
            ioDispatcher = Dispatchers.IO
        )
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `1 hazard marker filtering restricts results to bounding box and preserves fixed hazards in view`() {
        val hazards = listOf(
            csvHazard("OPEN_IN", lat = 12.9716, lon = 77.5946, severity = HazardSeverity.HIGH),
            csvHazard("FIXED_IN", lat = 12.9720, lon = 77.5950, status = HazardStatus.FIXED),
            csvHazard("FAR_MUMBAI", lat = 19.0760, lon = 72.8777, severity = HazardSeverity.HIGH)
        )
        val viewportBox = GeoBoundingBox.fromCenterAndRadius(12.9716, 77.5946, 2_000.0)

        val filtered = HazardSpatialSearch.findHazardsInBoundingBox(
            hazards = hazards,
            boundingBox = viewportBox,
            centerLatitude = 12.9716,
            centerLongitude = 77.5946,
            includeFixed = true
        )

        assertEquals(listOf("OPEN_IN", "FIXED_IN"), filtered.map { it.id })
        assertFalse(filtered.any { it.id == "FAR_MUMBAI" })
    }

    @Test
    fun `2 fixed hazards are never treated as active forward warnings even when directly ahead`() {
        val fixedAhead = csvHazard("FIXED_NORTH", lat = 12.9710, lon = 77.5900, status = HazardStatus.FIXED)
        val openAhead = csvHazard("OPEN_NORTH", lat = 12.9715, lon = 77.5900, status = HazardStatus.OPEN, severity = HazardSeverity.HIGH)
        val riderFix = AcceptedLocationFix(12.9700, 77.5900, 6f, 10_000L, isMoving = true, speedMetersPerSecond = 8f)
        val direction = TravelDirectionState(bearingDegrees = 0.0, isReliable = true)

        val detector = ForwardHazardDetector()
        val evaluation = detector.evaluate(riderFix.latitude, riderFix.longitude, direction, listOf(fixedAhead, openAhead))
        val overlay = MapOverlayBuilder.build(
            allHazardsInDataset = listOf(fixedAhead, openAhead),
            viewport = MapViewportRegion(centerLatitude = 12.9700, centerLongitude = 77.5900),
            rideState = RideTrackingUiState(
                isRideActive = true,
                gpsStatus = GpsTrackingStatus.ACTIVE,
                latestFix = riderFix,
                travelDirection = direction
            ),
            detectionEvaluation = evaluation,
            activeRideObservations = emptyList(),
            recordedRideObservations = emptyList()
        )

        val fixedMarker = overlay.hazardMarkers.first { it.hazard.id == "FIXED_NORTH" }
        val openMarker = overlay.hazardMarkers.first { it.hazard.id == "OPEN_NORTH" }

        assertEquals(HazardDirectionRelation.FIXED_HISTORICAL, fixedMarker.directionRelation)
        assertFalse(fixedMarker.isActiveWarningAhead)
        assertEquals(HazardDirectionRelation.AHEAD, openMarker.directionRelation)
        assertTrue(openMarker.isActiveWarningAhead)
        assertEquals(1, overlay.activeAheadCount)
        assertEquals(1, overlay.fixedInViewCount)
    }

    @Test
    fun `3 forward hazard highlighting distinguishes ahead, outside corridor, and behind hazards using detector`() {
        val openAhead = csvHazard("AHEAD", lat = 12.9712, lon = 77.5900, severity = HazardSeverity.HIGH) // ~133 m N
        val openSide = csvHazard("SIDE_EAST", lat = 12.9700, lon = 77.5912, severity = HazardSeverity.MEDIUM) // ~130 m E
        val openBehind = csvHazard("BEHIND_SOUTH", lat = 12.9688, lon = 77.5900, severity = HazardSeverity.LOW) // ~133 m S

        val fix = AcceptedLocationFix(12.9700, 77.5900, 6f, 10_000L, isMoving = true, speedMetersPerSecond = 8f)
        val direction = TravelDirectionState(bearingDegrees = 0.0, isReliable = true)
        val eval = ForwardHazardDetector().evaluate(
            fix.latitude,
            fix.longitude,
            direction,
            listOf(openAhead, openSide, openBehind)
        )

        val overlay = MapOverlayBuilder.build(
            allHazardsInDataset = listOf(openAhead, openSide, openBehind),
            viewport = MapViewportRegion(12.9700, 77.5900),
            rideState = RideTrackingUiState(
                isRideActive = true,
                gpsStatus = GpsTrackingStatus.ACTIVE,
                latestFix = fix,
                travelDirection = direction
            ),
            detectionEvaluation = eval,
            activeRideObservations = emptyList(),
            recordedRideObservations = emptyList()
        )

        val byId = overlay.hazardMarkers.associateBy { it.hazard.id }
        assertEquals(HazardDirectionRelation.AHEAD, byId.getValue("AHEAD").directionRelation)
        assertNotNull(byId.getValue("AHEAD").distanceMeters)
        assertEquals(HazardDirectionRelation.OUTSIDE_CORRIDOR, byId.getValue("SIDE_EAST").directionRelation)
        assertEquals(HazardDirectionRelation.BEHIND, byId.getValue("BEHIND_SOUTH").directionRelation)
        assertEquals(1, overlay.activeAheadCount)
        assertEquals(1, overlay.outsideCorridorCount)
        assertEquals(1, overlay.behindCount)
    }

    @Test
    fun `4 sensor observations remain separated from csv hazards and marked unverified`() {
        val csvPin = csvHazard("CSV_1", lat = 12.9716, lon = 77.5946)
        val validObs = sensorObs("OBS_1", "ride_1", lat = 12.9720, lon = 77.5950)
        val missingGpsObs = sensorObs("OBS_NO_GPS", "ride_1", lat = null, lon = null)

        val overlay = MapOverlayBuilder.build(
            allHazardsInDataset = listOf(csvPin),
            viewport = MapViewportRegion(12.9716, 77.5946),
            rideState = RideTrackingUiState(),
            detectionEvaluation = ForwardHazardDetector().evaluate(12.9716, 77.5946, TravelDirectionState(), emptyList()),
            activeRideObservations = listOf(validObs, missingGpsObs),
            recordedRideObservations = emptyList()
        )

        assertEquals(listOf("CSV_1"), overlay.hazardMarkers.map { it.hazard.id })
        assertEquals(listOf("OBS_1"), overlay.observationMarkers.map { it.id })
        assertEquals(RoadConditionVerificationStatus.UNVERIFIED, overlay.observationMarkers.single().verificationStatus)

        val obsJson = MapGeoJsonSerializer.observationsToGeoJson(overlay.observationMarkers)
        assertTrue(obsJson.contains("UNVERIFIED"))
        assertFalse(obsJson.contains("CSV_1"))
    }

    @Test
    fun `5 ride route sampler and room dao save and retrieve downsampled route points`() = runBlocking {
        rideHistoryRepository.startRide("ride_route_1", "uid-1", 1_000L, 12.9700, 77.5900)

        val sampler = RideRouteSampler(minIntervalMillis = 10_000L, minDistanceMeters = 15f)
        val p1 = sampler.considerFix("ride_route_1", AcceptedLocationFix(12.97000, 77.59000, 6f, 1_000L, true, 8f))
        // Small drift 2s later -> skipped
        val pDrift = sampler.considerFix("ride_route_1", AcceptedLocationFix(12.97002, 77.59000, 6f, 3_000L, true, 8f))
        // Meaningful movement ~111 m -> sampled
        val p2 = sampler.considerFix("ride_route_1", AcceptedLocationFix(12.97100, 77.59000, 6f, 8_000L, true, 9f))

        assertNotNull(p1)
        assertNull(pDrift)
        assertNotNull(p2)

        val savedCount = rideHistoryRepository.persistRoutePoints(listOf(p1!!, p2!!)).getOrThrow()
        assertEquals(2, savedCount)

        val retrieved = rideHistoryRepository.getRoutePointsForRide("ride_route_1", RideUserScope.Authenticated("uid-1"))
        assertEquals(2, retrieved.size)
        assertEquals(12.97000, retrieved[0].latitude, 0.00001)
        assertEquals(12.97100, retrieved[1].latitude, 0.00001)

        val routeJson = MapGeoJsonSerializer.routeToGeoJson(retrieved)
        assertTrue(routeJson.contains("LineString"))
    }

    @Test
    fun `6 room migration 1 to 2 preserves existing rides and events and creates route points table`() =
        runBlocking {
            val tempDbFile = File.createTempFile("saferide_v1_mig_test", ".db")
            tempDbFile.deleteOnExit()
            try {
                // 1. Create a real SQLite v1 file matching SafeRideDatabase schema v1.json
                val driver = BundledSQLiteDriver()
                val conn = driver.open(tempDbFile.absolutePath)
                try {
                    conn.execSQL(
                        """
                        CREATE TABLE IF NOT EXISTS `rides` (
                            `rideId` TEXT NOT NULL, `userId` TEXT, `startTimeMillis` INTEGER NOT NULL,
                            `endTimeMillis` INTEGER, `durationMillis` INTEGER NOT NULL,
                            `distanceMeters` REAL NOT NULL, `averageSpeedMetersPerSecond` REAL,
                            `maxSpeedMetersPerSecond` REAL, `startLatitude` REAL, `startLongitude` REAL,
                            `endLatitude` REAL, `endLongitude` REAL, `status` TEXT NOT NULL,
                            `createdAtMillis` INTEGER NOT NULL, PRIMARY KEY(`rideId`)
                        )
                        """.trimIndent()
                    )
                    conn.execSQL("CREATE INDEX IF NOT EXISTS `index_rides_userId_startTimeMillis` ON `rides` (`userId`, `startTimeMillis`)")
                    conn.execSQL("CREATE INDEX IF NOT EXISTS `index_rides_status` ON `rides` (`status`)")
                    conn.execSQL("CREATE INDEX IF NOT EXISTS `index_rides_startTimeMillis` ON `rides` (`startTimeMillis`)")
                    conn.execSQL(
                        """
                        CREATE TABLE IF NOT EXISTS `road_condition_events` (
                            `eventId` TEXT NOT NULL, `rideId` TEXT NOT NULL, `timestampMillis` INTEGER NOT NULL,
                            `eventType` TEXT NOT NULL, `severity` TEXT NOT NULL, `confidenceLevel` TEXT NOT NULL,
                            `confidenceScore` REAL NOT NULL, `peakLinearAccelerationMps2` REAL NOT NULL,
                            `latitude` REAL, `longitude` REAL, `gpsAccuracyMeters` REAL,
                            `speedMetersPerSecond` REAL, `source` TEXT NOT NULL, `verificationStatus` TEXT NOT NULL,
                            `clusteredSampleCount` INTEGER NOT NULL, PRIMARY KEY(`eventId`),
                            FOREIGN KEY(`rideId`) REFERENCES `rides`(`rideId`) ON UPDATE NO ACTION ON DELETE CASCADE
                        )
                        """.trimIndent()
                    )
                    conn.execSQL("CREATE INDEX IF NOT EXISTS `index_road_condition_events_rideId_timestampMillis` ON `road_condition_events` (`rideId`, `timestampMillis`)")
                    conn.execSQL("CREATE INDEX IF NOT EXISTS `index_road_condition_events_timestampMillis` ON `road_condition_events` (`timestampMillis`)")
                    conn.execSQL("CREATE TABLE IF NOT EXISTS room_master_table (id INTEGER PRIMARY KEY,identity_hash TEXT)")
                    conn.execSQL("INSERT OR REPLACE INTO room_master_table (id,identity_hash) VALUES(42, '74da7756d417dc9259870bec7b779dd8')")
                    conn.execSQL(
                        """
                        INSERT INTO rides VALUES (
                            'v1_ride_1', 'uid-mig', 100000, 160000, 60000, 750.0, 12.5, 16.0,
                            12.9716, 77.5946, 12.9780, 77.5990, 'COMPLETED', 100000
                        )
                        """.trimIndent()
                    )
                    conn.execSQL(
                        """
                        INSERT INTO road_condition_events VALUES (
                            'v1_evt_1', 'v1_ride_1', 120000, 'POSSIBLE_IMPACT', 'HIGH', 'HIGH',
                            0.9, 19.5, 12.9740, 77.5960, 7.0, 12.0, 'ACCELEROMETER', 'UNVERIFIED', 2
                        )
                        """.trimIndent()
                    )
                    conn.execSQL("PRAGMA user_version = 1")
                } finally {
                    conn.close()
                }

                // 2. Open with Room v2 + explicit MIGRATION_1_2 (no destructive migration)
                val migratedDb = Room.databaseBuilder(
                    testContext(),
                    SafeRideDatabase::class.java,
                    tempDbFile.absolutePath
                )
                    .setDriver(BundledSQLiteDriver())
                    .setJournalMode(RoomDatabase.JournalMode.WRITE_AHEAD_LOGGING)
                    .addMigrations(*SafeRideMigrations.ALL_MIGRATIONS)
                    .setQueryCoroutineContext(Dispatchers.IO)
                    .build()

                try {
                    val migratedRepo = RoomRideHistoryRepository(
                        rideDao = migratedDb.rideDao(),
                        eventDao = migratedDb.roadConditionEventDao(),
                        routePointDao = migratedDb.rideRoutePointDao(),
                        ioDispatcher = Dispatchers.IO
                    )

                    assertNotNull(migratedDb.rideDao().getRideById("v1_ride_1"))
                    val savedRide = migratedRepo.getRideById("v1_ride_1")
                    assertNotNull(savedRide)
                    assertEquals("uid-mig", savedRide?.userId)
                    assertEquals(750.0, savedRide?.distanceMeters!!, 0.01)
                    assertEquals(listOf("v1_evt_1"), migratedRepo.getEventsForRide("v1_ride_1").map { it.id })

                    // Verify newly added v2 table accepts route points linked to migrated v1 ride
                    migratedRepo.persistRoutePoints(
                        listOf(
                            RideRoutePoint(
                                rideId = "v1_ride_1",
                                latitude = 12.972,
                                longitude = 77.595,
                                timestampMillis = 110_000L,
                                accuracyMeters = 7f,
                                speedMetersPerSecond = 11f
                            )
                        )
                    ).getOrThrow()
                    assertEquals(
                        1,
                        migratedRepo.getRoutePointsForRide("v1_ride_1", RideUserScope.Authenticated("uid-mig")).size
                    )
                } finally {
                    migratedDb.close()
                }
            } finally {
                tempDbFile.delete()
                File("${tempDbFile.absolutePath}-wal").delete()
                File("${tempDbFile.absolutePath}-shm").delete()
            }
        }

    @Test
    fun `7 recorded ride route is strictly isolated by authenticated user`() = runBlocking {
        rideHistoryRepository.startRide("ride_owner_a", "uid-a", 10_000L, 12.97, 77.59)
        rideHistoryRepository.persistRoutePoints(
            listOf(
                RideRoutePoint(rideId = "ride_owner_a", latitude = 12.970, longitude = 77.590, timestampMillis = 10_000L, accuracyMeters = 6f, speedMetersPerSecond = 8f),
                RideRoutePoint(rideId = "ride_owner_a", latitude = 12.972, longitude = 77.592, timestampMillis = 20_000L, accuracyMeters = 6f, speedMetersPerSecond = 9f)
            )
        )

        assertEquals(2, rideHistoryRepository.getRoutePointsForRide("ride_owner_a", RideUserScope.Authenticated("uid-a")).size)
        assertTrue(rideHistoryRepository.getRoutePointsForRide("ride_owner_a", RideUserScope.Authenticated("uid-b")).isEmpty())
        assertTrue(rideHistoryRepository.getRoutePointsForRide("ride_owner_a", RideUserScope.Preview).isEmpty())
        assertTrue(rideHistoryRepository.getRoutePointsForRide("ride_owner_a", RideUserScope.None).isEmpty())
    }

    @Test
    fun `8 empty route, offline network, and denied gps states are handled cleanly in MapViewModel without inventing paths`() =
        runBlocking {
            Dispatchers.setMain(UnconfinedTestDispatcher())
            try {
                val hazardRepo = LocalHazardRepository(
                    readerProvider = { StringReader("") },
                    ioDispatcher = Dispatchers.IO
                )
                val rideManager = RideTrackingManager()
                val alertController = ActiveRideAlertController(
                    rideTrackingManager = rideManager,
                    hazardRepository = hazardRepo,
                    preferencesRepository = InMemoryVoiceAlertPreferencesRepository(),
                    speechEngine = SilentSpeechEngine()
                )
                val roadRepo = LocalRoadConditionRepository()

                // Create a completed ride with start/end coords ONLY and zero saved route points
                rideHistoryRepository.startRide("ride_no_points", "uid-1", 10_000L, 12.9700, 77.5900)
                rideHistoryRepository.completeRide("ride_no_points", 70_000L, 60_000L, 500.0, 8.3, 10.0, 12.9700, 77.5900, 12.9750, 77.5950)

                val mapViewModel = MapViewModel(
                    hazardRepository = hazardRepo,
                    rideTrackingManager = rideManager,
                    activeRideAlertController = alertController,
                    roadConditionRepository = roadRepo,
                    rideHistoryRepository = rideHistoryRepository
                )
                mapViewModel.onSessionModeChanged(SessionMode.Authenticated("uid-1", "rider@saferide.com"))
                mapViewModel.onPermissionAndGpsChecked(hasFineLocation = false, isLocationEnabled = true)
                mapViewModel.onNetworkConnectivityChanged(false)
                mapViewModel.onMapTilesFailed()
                mapViewModel.onRiderMovedManually()
                mapViewModel.showRecordedRideRoute("ride_no_points")

                val state = withTimeout(3_000L) {
                    mapViewModel.uiState.first {
                        it.recordedRoute.ride?.rideId == "ride_no_points" &&
                            !it.isOnline &&
                            it.mapTileLoadFailed
                    }
                }

                assertTrue(state.hazardMarkers.isEmpty())
                assertEquals(MapLocationPermissionStatus.DENIED, state.locationPermissionStatus)
                assertFalse(state.isOnline)
                assertTrue(state.mapTileLoadFailed)
                assertFalse(state.isCameraFollowEnabled)
                // Crucial: routePoints must remain empty rather than inventing a line from start/end coordinates!
                assertTrue(state.recordedRoute.routePoints.isEmpty())
                assertTrue(state.recordedRoute.missingOrEmptyMessage?.contains("No GPS route points", ignoreCase = true) == true)

                val rideManagerSample = RawLocationSample(12.97, 77.59, 8f, 0f, 1000L, 1000L)
                assertTrue(rideManagerSample.latitude == 12.97)
            } finally {
                Dispatchers.resetMain()
            }
        }
}
