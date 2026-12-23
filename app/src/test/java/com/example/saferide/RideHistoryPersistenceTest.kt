package com.example.saferide

import android.content.Context
import android.content.ContextWrapper
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.example.saferide.data.local.RideDao
import com.example.saferide.data.local.RoadConditionEventDao
import com.example.saferide.data.local.SafeRideDatabase
import com.example.saferide.data.model.RawLocationSample
import com.example.saferide.data.model.RideDateFilter
import com.example.saferide.data.model.RideHistorySummary
import com.example.saferide.data.model.RideSortOption
import com.example.saferide.data.model.RideStatus
import com.example.saferide.data.model.RideUserScope
import com.example.saferide.data.model.RoadConditionConfidence
import com.example.saferide.data.model.RoadConditionEvent
import com.example.saferide.data.model.RoadConditionEventType
import com.example.saferide.data.model.RoadConditionSeverity
import com.example.saferide.data.model.RoadConditionSource
import com.example.saferide.data.model.RoadConditionVerificationStatus
import com.example.saferide.data.repository.LocalRoadConditionRepository
import com.example.saferide.data.repository.RideTrackingManager
import com.example.saferide.data.repository.RoomRideHistoryRepository
import com.example.saferide.domain.RideAnalyticsCalculator
import com.example.saferide.service.RidePersistenceCoordinator
import com.example.saferide.ui.viewmodel.ActivityViewModel
import com.example.saferide.ui.viewmodel.SessionMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class RideHistoryPersistenceTest {

    private lateinit var db: SafeRideDatabase
    private lateinit var rideDao: RideDao
    private lateinit var eventDao: RoadConditionEventDao
    private lateinit var repository: RoomRideHistoryRepository

    @Before
    fun setUp() {
        val fakeContext: Context = object : ContextWrapper(null) {
            override fun getApplicationContext(): Context = this
            override fun getSystemService(name: String): Any? = null
        }
        db = Room.inMemoryDatabaseBuilder(
            fakeContext,
            SafeRideDatabase::class.java
        )
            .setDriver(BundledSQLiteDriver())
            .setJournalMode(RoomDatabase.JournalMode.TRUNCATE)
            .setQueryCoroutineContext(Dispatchers.IO)
            .build()
        rideDao = db.rideDao()
        eventDao = db.roadConditionEventDao()
        repository = RoomRideHistoryRepository(
            rideDao = rideDao,
            eventDao = eventDao,
            routePointDao = db.rideRoutePointDao(),
            ioDispatcher = Dispatchers.IO
        )
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun sampleEvent(
        eventId: String,
        rideId: String,
        timestampMillis: Long = 10_500L,
        eventType: RoadConditionEventType = RoadConditionEventType.POSSIBLE_IMPACT,
        severity: RoadConditionSeverity = RoadConditionSeverity.HIGH,
        confidence: RoadConditionConfidence = RoadConditionConfidence.HIGH,
        lat: Double? = 12.9716,
        lon: Double? = 77.5946
    ) = RoadConditionEvent(
        id = eventId,
        rideSessionId = rideId,
        timestampMillis = timestampMillis,
        latitude = lat,
        longitude = lon,
        eventType = eventType,
        peakLinearAccelerationMps2 = 19.2f,
        severity = severity,
        confidenceLevel = confidence,
        confidenceScore = if (confidence == RoadConditionConfidence.HIGH) 0.9f else 0.3f,
        gpsAccuracyMeters = if (lat != null) 7.5f else null,
        speedMetersPerSecond = 8.4f,
        source = RoadConditionSource.ACCELEROMETER,
        verificationStatus = RoadConditionVerificationStatus.UNVERIFIED,
        clusteredSampleCount = 2
    )

    private fun sampleSummary(
        rideId: String,
        userId: String? = "uid-1",
        startMillis: Long = 1_000_000L,
        durationMillis: Long = 60_000L,
        distanceMeters: Double = 500.0,
        status: RideStatus = RideStatus.COMPLETED,
        eventCount: Int = 1
    ) = RideHistorySummary(
        rideId = rideId,
        userId = userId,
        startTimeMillis = startMillis,
        endTimeMillis = if (status == RideStatus.COMPLETED) startMillis + durationMillis else null,
        durationMillis = durationMillis,
        distanceMeters = distanceMeters,
        averageSpeedMetersPerSecond = if (durationMillis > 0) distanceMeters / (durationMillis / 1000.0) else null,
        maxSpeedMetersPerSecond = 12.0,
        startLatitude = 12.97,
        startLongitude = 77.59,
        endLatitude = 12.98,
        endLongitude = 77.60,
        status = status,
        createdAtMillis = startMillis,
        eventCount = eventCount
    )

    @Test
    fun `01 insert a new active ride persists ride row`() = runBlocking {
        val inserted = repository.startRide(
            rideId = "ride_1",
            userId = "uid-1",
            startTimeMillis = 1_000_000L,
            startLatitude = 12.9716,
            startLongitude = 77.5946
        )

        assertTrue(inserted.getOrThrow())
        assertEquals(RideStatus.ACTIVE, rideDao.getRideById("ride_1")?.status)
    }

    @Test
    fun `02 retrieve saved ride returns full ride summary`() = runBlocking {
        repository.startRide("ride_get", "uid-1", 1_000_000L, 12.9716, 77.5946)

        val saved = repository.getRideById("ride_get")
        assertNotNull(saved)
        assertEquals("uid-1", saved?.userId)
        assertEquals(RideStatus.ACTIVE, saved?.status)
        assertEquals(1_000_000L, saved?.startTimeMillis)
        assertEquals(12.9716, saved?.startLatitude!!, 0.0001)
    }

    @Test
    fun `3 update active ride statistics preserves start position and updates progress`() = runBlocking {
        repository.startRide("ride_prog", "uid-1", 10_000L, 12.9700, 77.5900)

        val updated = repository.updateActiveRideProgress(
            rideId = "ride_prog",
            durationMillis = 45_000L,
            distanceMeters = 420.5,
            averageSpeedMetersPerSecond = 9.34,
            maxSpeedMetersPerSecond = 13.5,
            startLatitude = 12.9999, // Should NOT overwrite non-null original start coords
            startLongitude = 77.9999,
            endLatitude = 12.9740,
            endLongitude = 77.5920
        )

        assertTrue(updated.getOrThrow())
        val saved = repository.getRideById("ride_prog")!!
        assertEquals(45_000L, saved.durationMillis)
        assertEquals(420.5, saved.distanceMeters, 0.01)
        assertEquals(13.5, saved.maxSpeedMetersPerSecond!!, 0.01)
        assertEquals(12.9700, saved.startLatitude!!, 0.0001)
        assertEquals(12.9740, saved.endLatitude!!, 0.0001)
    }

    @Test
    fun `4 complete an active ride transitions status cleanly`() = runBlocking {
        repository.startRide("ride_done", "uid-1", 10_000L, 12.9700, 77.5900)

        val completed = repository.completeRide(
            rideId = "ride_done",
            endTimeMillis = 70_000L,
            durationMillis = 60_000L,
            distanceMeters = 720.0,
            averageSpeedMetersPerSecond = 12.0,
            maxSpeedMetersPerSecond = 16.5,
            startLatitude = 12.9700,
            startLongitude = 77.5900,
            endLatitude = 12.9760,
            endLongitude = 77.5950
        )

        assertTrue(completed.getOrThrow())
        val saved = repository.getRideById("ride_done")!!
        assertEquals(RideStatus.COMPLETED, saved.status)
        assertEquals(70_000L, saved.endTimeMillis)
        assertEquals(60_000L, saved.durationMillis)
        assertEquals(720.0, saved.distanceMeters, 0.01)
        assertEquals(16.5, saved.maxSpeedMetersPerSecond!!, 0.01)
    }

    @Test
    fun `5 prevent duplicate ride completion when completeRide is called again`() = runBlocking {
        repository.startRide("ride_dup", "uid-1", 10_000L, 12.97, 77.59)
        assertTrue(
            repository.completeRide("ride_dup", 70_000L, 60_000L, 600.0, 10.0, 14.0, 12.97, 77.59, 12.98, 77.60)
                .getOrThrow()
        )

        val secondAttempt = repository.completeRide(
            rideId = "ride_dup",
            endTimeMillis = 999_999L,
            durationMillis = 900_000L,
            distanceMeters = 99_999.0,
            averageSpeedMetersPerSecond = 99.0,
            maxSpeedMetersPerSecond = 99.0,
            startLatitude = 12.97,
            startLongitude = 77.59,
            endLatitude = 12.99,
            endLongitude = 77.61
        )

        assertFalse(secondAttempt.getOrThrow())
        val saved = repository.getRideById("ride_dup")!!
        assertEquals(70_000L, saved.endTimeMillis)
        assertEquals(600.0, saved.distanceMeters, 0.01)
        assertEquals(1, repository.observeUserRides(RideUserScope.Authenticated("uid-1")).first().size)
    }

    @Test
    fun `06 persist road condition events stores observation metadata`() = runBlocking {
        repository.startRide("ride_1", "uid-1", 10_000L, 12.97, 77.59)
        val e1 = sampleEvent("evt_1", "ride_1", timestampMillis = 12_000L, eventType = RoadConditionEventType.POSSIBLE_IMPACT)

        val inserted = repository.persistRoadConditionEvents(listOf(e1)).getOrThrow()
        assertEquals(1, inserted)
        val stored = repository.getEventsForRide("ride_1").single()
        assertEquals(RoadConditionEventType.POSSIBLE_IMPACT, stored.eventType)
        assertEquals(RoadConditionVerificationStatus.UNVERIFIED, stored.verificationStatus)
        assertEquals(RoadConditionSource.ACCELEROMETER, stored.source)
    }

    @Test
    fun `07 associate events cleanly with the correct parent ride`() = runBlocking {
        repository.startRide("ride_1", "uid-1", 10_000L, 12.97, 77.59)
        repository.startRide("ride_2", "uid-1", 20_000L, 12.98, 77.60)

        val e1 = sampleEvent("evt_1", "ride_1", timestampMillis = 12_000L, eventType = RoadConditionEventType.POSSIBLE_IMPACT)
        val e2 = sampleEvent("evt_2", "ride_2", timestampMillis = 22_000L, eventType = RoadConditionEventType.ROUGH_ROAD)

        val inserted = repository.persistRoadConditionEvents(listOf(e1, e2)).getOrThrow()
        assertEquals(2, inserted)
        assertEquals(listOf("evt_1"), repository.getEventsForRide("ride_1").map { it.id })
        assertEquals(listOf("evt_2"), repository.getEventsForRide("ride_2").map { it.id })
    }

    @Test
    fun `08 prevent duplicate event insertion preserves original event`() = runBlocking {
        repository.startRide("ride_1", "uid-1", 10_000L, 12.97, 77.59)
        val original = sampleEvent("evt_same", "ride_1", timestampMillis = 12_000L, severity = RoadConditionSeverity.MEDIUM)
        val duplicateWithChangedValues = original.copy(severity = RoadConditionSeverity.LOW, timestampMillis = 99_999L)

        val firstCount = repository.persistRoadConditionEvents(listOf(original, duplicateWithChangedValues)).getOrThrow()
        assertEquals(1, firstCount)
        val secondCount = repository.persistRoadConditionEvents(listOf(duplicateWithChangedValues)).getOrThrow()
        assertEquals(0, secondCount)

        val stored = repository.getEventsForRide("ride_1")
        assertEquals(1, stored.size)
        assertEquals(RoadConditionSeverity.MEDIUM, stored.single().severity)
        assertEquals(12_000L, stored.single().timestampMillis)
    }

    @Test
    fun `09 retrieve events for an individual ride ordered chronologically`() = runBlocking {
        repository.startRide("ride_1", "uid-1", 10_000L, 12.97, 77.59)
        val eLate = sampleEvent("evt_later", "ride_1", timestampMillis = 15_000L, eventType = RoadConditionEventType.ROUGH_ROAD)
        val eEarly = sampleEvent("evt_early", "ride_1", timestampMillis = 11_000L, eventType = RoadConditionEventType.POSSIBLE_IMPACT)

        repository.persistRoadConditionEvents(listOf(eLate, eEarly)).getOrThrow()

        val detail = repository.observeRideDetail("ride_1", RideUserScope.Authenticated("uid-1")).first()
        assertNotNull(detail)
        assertEquals(listOf("evt_early", "evt_later"), detail!!.events.map { it.id })
        assertEquals(2, detail.ride.eventCount)
    }

    @Test
    fun `10 calculate total distance across completed rides`() {
        val rides = listOf(
            sampleSummary("r1", distanceMeters = 1_500.0, durationMillis = 120_000L, status = RideStatus.COMPLETED),
            sampleSummary("r2", distanceMeters = 2_500.0, durationMillis = 240_000L, status = RideStatus.COMPLETED)
        )
        assertEquals(4_000.0, RideAnalyticsCalculator.calculateAnalytics(rides).totalDistanceMeters, 0.01)
    }

    @Test
    fun `11 calculate total riding time across completed rides`() {
        val rides = listOf(
            sampleSummary("r1", distanceMeters = 1_500.0, durationMillis = 120_000L, status = RideStatus.COMPLETED),
            sampleSummary("r2", distanceMeters = 2_500.0, durationMillis = 240_000L, status = RideStatus.COMPLETED)
        )
        assertEquals(360_000L, RideAnalyticsCalculator.calculateAnalytics(rides).totalRidingTimeMillis)
    }

    @Test
    fun `12 calculate average ride duration and distance across completed rides`() {
        val rides = listOf(
            sampleSummary("r1", distanceMeters = 1_500.0, durationMillis = 120_000L, status = RideStatus.COMPLETED),
            sampleSummary("r2", distanceMeters = 2_500.0, durationMillis = 240_000L, status = RideStatus.COMPLETED)
        )
        val analytics = RideAnalyticsCalculator.calculateAnalytics(rides)
        assertEquals(180_000L, analytics.averageDurationMillis)
        assertEquals(2_000.0, analytics.averageDistanceMeters, 0.01)
    }

    @Test
    fun `13 exclude interrupted rides from completed metrics while preserving observations`() {
        val rides = listOf(
            sampleSummary("r1", distanceMeters = 1_500.0, durationMillis = 120_000L, status = RideStatus.COMPLETED, eventCount = 2),
            sampleSummary("r2", distanceMeters = 2_500.0, durationMillis = 240_000L, status = RideStatus.COMPLETED, eventCount = 1),
            sampleSummary("r_int", distanceMeters = 900.0, durationMillis = 90_000L, status = RideStatus.INTERRUPTED, eventCount = 3),
            sampleSummary("r_act", distanceMeters = 50.0, durationMillis = 10_000L, status = RideStatus.ACTIVE, eventCount = 4)
        )

        val analytics = RideAnalyticsCalculator.calculateAnalytics(rides)

        assertEquals(3, analytics.totalRidesCount)
        assertEquals(2, analytics.completedRidesCount)
        assertEquals(1, analytics.interruptedRidesCount)
        assertEquals(4_000.0, analytics.totalDistanceMeters, 0.01)
        assertEquals(360_000L, analytics.totalRidingTimeMillis)
        assertEquals(6, analytics.totalSensorObservations)
    }

    @Test
    fun `14 detect active ride after process restart leaving live session untouched`() = runBlocking {
        repository.startRide("ride_live", "uid-1", 2_000_000L, 12.9800, 77.6000)

        val recovered = repository.recoverInterruptedRides(activeInMemoryRideId = "ride_live").getOrThrow()
        assertEquals(0, recovered)
        assertEquals(RideStatus.ACTIVE, repository.getRideById("ride_live")?.status)
    }

    @Test
    fun `15 mark unrecoverable active ride interrupted preserving partial progress`() = runBlocking {
        repository.startRide("ride_killed", "uid-1", 1_000_000L, 12.9716, 77.5946)
        repository.updateActiveRideProgress(
            rideId = "ride_killed",
            durationMillis = 185_000L,
            distanceMeters = 1_420.0,
            averageSpeedMetersPerSecond = 7.67,
            maxSpeedMetersPerSecond = 11.2,
            startLatitude = 12.9716,
            startLongitude = 77.5946,
            endLatitude = 12.9800,
            endLongitude = 77.6000
        )

        val recovered = repository.recoverInterruptedRides(activeInMemoryRideId = null).getOrThrow()
        assertEquals(1, recovered)

        val interrupted = repository.getRideById("ride_killed")!!
        assertEquals(RideStatus.INTERRUPTED, interrupted.status)
        assertNull(interrupted.endTimeMillis)
        assertEquals(185_000L, interrupted.durationMillis)
        assertEquals(1_420.0, interrupted.distanceMeters, 0.01)
    }

    @Test
    fun `16 preserve road condition events belonging to interrupted rides`() = runBlocking {
        repository.startRide("ride_killed", "uid-1", 1_000_000L, 12.9716, 77.5946)
        repository.persistRoadConditionEvents(
            listOf(sampleEvent("evt_int_1", "ride_killed", timestampMillis = 1_080_000L))
        )

        repository.recoverInterruptedRides(activeInMemoryRideId = null).getOrThrow()

        val interrupted = repository.getRideById("ride_killed")!!
        assertEquals(RideStatus.INTERRUPTED, interrupted.status)
        assertEquals(1, interrupted.eventCount)
        assertEquals(listOf("evt_int_1"), repository.getEventsForRide("ride_killed").map { it.id })
    }

    @Test
    fun `17 sort rides by date and filter by date window`() {
        val now = 10_000_000_000L
        val rides = listOf(
            sampleSummary("r_old", startMillis = now - 40L * 86_400_000L, distanceMeters = 5_000.0),
            sampleSummary("r_mid", startMillis = now - 10L * 86_400_000L, distanceMeters = 1_000.0),
            sampleSummary("r_new", startMillis = now - 2L * 86_400_000L, distanceMeters = 2_000.0)
        )

        val newestFirst = RideAnalyticsCalculator.filterAndSortRides(
            rides = rides,
            sortOption = RideSortOption.MOST_RECENT,
            dateFilter = RideDateFilter.ALL,
            nowMillis = now
        )
        assertEquals(listOf("r_new", "r_mid", "r_old"), newestFirst.map { it.rideId })

        val oldestFirst = RideAnalyticsCalculator.filterAndSortRides(
            rides = rides,
            sortOption = RideSortOption.OLDEST,
            dateFilter = RideDateFilter.ALL,
            nowMillis = now
        )
        assertEquals(listOf("r_old", "r_mid", "r_new"), oldestFirst.map { it.rideId })

        val last7Days = RideAnalyticsCalculator.filterAndSortRides(
            rides = rides,
            sortOption = RideSortOption.MOST_RECENT,
            dateFilter = RideDateFilter.LAST_7_DAYS,
            nowMillis = now
        )
        assertEquals(listOf("r_new"), last7Days.map { it.rideId })

        val last30Days = RideAnalyticsCalculator.filterAndSortRides(
            rides = rides,
            sortOption = RideSortOption.MOST_RECENT,
            dateFilter = RideDateFilter.LAST_30_DAYS,
            nowMillis = now
        )
        assertEquals(listOf("r_new", "r_mid"), last30Days.map { it.rideId })
    }

    @Test
    fun `18 sort rides by longest distance`() {
        val rides = listOf(
            sampleSummary("short", distanceMeters = 450.0, startMillis = 3_000L),
            sampleSummary("longest", distanceMeters = 9_800.0, startMillis = 1_000L),
            sampleSummary("medium", distanceMeters = 3_200.0, startMillis = 2_000L)
        )

        val sorted = RideAnalyticsCalculator.filterAndSortRides(
            rides = rides,
            sortOption = RideSortOption.LONGEST_DISTANCE,
            dateFilter = RideDateFilter.ALL
        )
        assertEquals(listOf("longest", "medium", "short"), sorted.map { it.rideId })
    }

    @Test
    fun `19 isolate ride records and details cleanly by user uid and preview mode`() = runBlocking {
        repository.startRide("ride_user_a", "uid-a", 10_000L, 12.97, 77.59)
        repository.completeRide("ride_user_a", 70_000L, 60_000L, 1_000.0, 16.6, 20.0, 12.97, 77.59, 12.98, 77.60)
        repository.persistRoadConditionEvents(listOf(sampleEvent("evt_a", "ride_user_a")))

        repository.startRide("ride_user_b", "uid-b", 20_000L, 12.98, 77.60)
        repository.completeRide("ride_user_b", 50_000L, 30_000L, 500.0, 16.6, 18.0, 12.98, 77.60, 12.99, 77.61)

        repository.startRide("ride_preview", null, 30_000L, 12.95, 77.55)
        repository.completeRide("ride_preview", 40_000L, 10_000L, 100.0, 10.0, 10.0, 12.95, 77.55, 12.95, 77.55)

        val userARides = repository.observeUserRides(RideUserScope.Authenticated("uid-a")).first()
        val userBRides = repository.observeUserRides(RideUserScope.Authenticated("uid-b")).first()
        val previewRides = repository.observeUserRides(RideUserScope.Preview).first()
        val loggedOutRides = repository.observeUserRides(RideUserScope.None).first()

        assertEquals(listOf("ride_user_a"), userARides.map { it.rideId })
        assertEquals(listOf("ride_user_b"), userBRides.map { it.rideId })
        assertEquals(listOf("ride_preview"), previewRides.map { it.rideId })
        assertTrue(loggedOutRides.isEmpty())

        // Cross-user detail access must be blocked cleanly.
        assertNull(repository.observeRideDetail("ride_user_a", RideUserScope.Authenticated("uid-b")).first())
        assertNull(repository.observeRideDetail("ride_user_a", RideUserScope.Preview).first())
        assertNotNull(repository.observeRideDetail("ride_user_a", RideUserScope.Authenticated("uid-a")).first())
    }

    @Test
    fun `20 handle empty history cleanly in analytics and viewModel`() = runBlocking {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        try {
            val viewModel = ActivityViewModel(repository)
            viewModel.onSessionModeChanged(SessionMode.Authenticated("uid-empty", "empty@saferide.com"))
            val state = withTimeout(3_000L) {
                viewModel.uiState.first { it.userScope is RideUserScope.Authenticated }
            }

            val emptyAnalytics = RideAnalyticsCalculator.calculateAnalytics(emptyList())
            assertEquals(0, emptyAnalytics.totalRidesCount)
            assertEquals(0, emptyAnalytics.completedRidesCount)
            assertEquals(0, emptyAnalytics.interruptedRidesCount)
            assertEquals(0.0, emptyAnalytics.totalDistanceMeters, 0.0)
            assertEquals(0L, emptyAnalytics.totalRidingTimeMillis)
            assertEquals(0L, emptyAnalytics.averageDurationMillis)
            assertEquals(0, emptyAnalytics.totalSensorObservations)
            assertTrue(state.visibleRides.isEmpty())
            assertEquals(0, state.totalPersistedHistoryCount)
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `21 handle missing gps coordinates safely on rides and road condition events`() = runBlocking {
        repository.startRide(
            rideId = "ride_no_gps",
            userId = "uid-1",
            startTimeMillis = 50_000L,
            startLatitude = null,
            startLongitude = null
        )
        repository.persistRoadConditionEvents(
            listOf(
                sampleEvent(
                    eventId = "evt_no_gps",
                    rideId = "ride_no_gps",
                    confidence = RoadConditionConfidence.LOW,
                    lat = null,
                    lon = null
                )
            )
        )
        repository.completeRide(
            rideId = "ride_no_gps",
            endTimeMillis = 80_000L,
            durationMillis = 30_000L,
            distanceMeters = 0.0,
            averageSpeedMetersPerSecond = null,
            maxSpeedMetersPerSecond = null,
            startLatitude = null,
            startLongitude = null,
            endLatitude = null,
            endLongitude = null
        )

        val detail = repository.observeRideDetail("ride_no_gps", RideUserScope.Authenticated("uid-1")).first()!!
        assertEquals(RideStatus.COMPLETED, detail.ride.status)
        assertNull(detail.ride.startLatitude)
        assertNull(detail.ride.endLongitude)
        assertEquals(1, detail.events.size)
        assertNull(detail.events.single().latitude)
        assertNull(detail.events.single().longitude)
    }

    @Test
    fun `22 ride persistence coordinator handles full ride lifecycle repeated endRide and preserves history across logout`() =
        runBlocking {
            val coordScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            try {
                var currentUserId: String? = "uid-rider"
                var clockMs = 1_000_000L
                val rideManager = RideTrackingManager(
                    nowEpochMillisProvider = { clockMs },
                    rideIdGenerator = { "ride_coord_1" }
                )
                val roadRepo = LocalRoadConditionRepository()
                val coordinator = RidePersistenceCoordinator(
                    rideTrackingManager = rideManager,
                    roadConditionRepository = roadRepo,
                    rideHistoryRepository = repository,
                    currentUserIdProvider = { currentUserId },
                    scope = coordScope,
                    nowMillisProvider = { clockMs },
                    checkpointIntervalMillis = 15_000L
                )

                // Start ride -> ACTIVE record created for uid-rider
                assertTrue(rideManager.beginRideSession())
                val rideId = rideManager.uiState.value.activeRideId!!
                roadRepo.startRideSession(rideId)

                withTimeout(3_000L) {
                    while (repository.getRideById(rideId) == null) {
                        kotlinx.coroutines.delay(10L)
                    }
                }

                val activeRow = repository.getRideById(rideId)!!
                assertEquals(RideStatus.ACTIVE, activeRow.status)
                assertEquals("uid-rider", activeRow.userId)

                // Acquire initial GPS fix, ride ~111 m, and emit one sensor observation
                val baseNanos = 10_000_000_000L
                rideManager.onLocationSample(
                    RawLocationSample(12.97000, 77.59000, 6f, 8f, clockMs, baseNanos),
                    baseNanos,
                    clockMs
                )
                clockMs += 10_000L
                rideManager.updateElapsedSeconds(10L)
                rideManager.onLocationSample(
                    RawLocationSample(12.97100, 77.59000, 6f, 10f, clockMs, baseNanos + 10_000_000_000L),
                    baseNanos + 10_000_000_000L,
                    clockMs
                )
                roadRepo.recordEvents(listOf(sampleEvent("evt_coord_1", rideId, timestampMillis = clockMs)))
                withTimeout(3_000L) {
                    while (repository.getEventsForRide(rideId).isEmpty()) {
                        kotlinx.coroutines.delay(10L)
                    }
                }

                // Repeated End Ride callbacks must save ONE completed ride without duplicating.
                clockMs += 5_000L
                rideManager.updateElapsedSeconds(15L)
                rideManager.endRideSession()
                val endedSnapshot = rideManager.lastEndedRide.value!!
                rideManager.endRideSession("Duplicate end callback")
                rideManager.endRideSession("Third end callback")
                coordinator.flushCompletedRide(endedSnapshot)

                val saved = repository.getRideById(rideId)!!
                assertEquals(RideStatus.COMPLETED, saved.status)
                assertEquals(15_000L, saved.durationMillis)
                assertTrue(saved.distanceMeters > 90.0)
                assertEquals(10.0, saved.maxSpeedMetersPerSecond!!, 0.1)
                assertEquals(1, saved.eventCount)
                assertEquals(1, repository.observeUserRides(RideUserScope.Authenticated("uid-rider")).first().size)

                // Logout clears UI buffer & hides records from logged-out scope without deleting SQLite history,
                // and restores cleanly when uid-rider logs back in.
                coordinator.onSessionExited(rideManager.lastEndedRide.value)
                currentUserId = null
                withTimeout(3_000L) {
                    while (roadRepo.rideSummary.value.currentRideEventCount > 0) {
                        kotlinx.coroutines.delay(10L)
                    }
                }

                assertTrue(repository.observeUserRides(RideUserScope.None).first().isEmpty())
                assertEquals(1, repository.observeUserRides(RideUserScope.Authenticated("uid-rider")).first().size)
            } finally {
                coordScope.cancel()
            }
        }
}
