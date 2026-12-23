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
import com.example.saferide.data.model.CommunityAggregationConfig
import com.example.saferide.data.model.CommunityFeedbackSubmission
import com.example.saferide.data.model.CommunityFeedbackType
import com.example.saferide.data.model.CommunityHazard
import com.example.saferide.data.model.CommunityHazardLifecycleStatus
import com.example.saferide.data.model.CommunityObservationSubmission
import com.example.saferide.data.model.HazardDirectionRelation
import com.example.saferide.data.model.HazardSeverity
import com.example.saferide.data.model.HazardStatus
import com.example.saferide.data.model.MapViewportRegion
import com.example.saferide.data.model.ObservationCollectOutcome
import com.example.saferide.data.model.ObservationUploadSyncState
import com.example.saferide.data.model.RideTrackingUiState
import com.example.saferide.data.model.RoadConditionConfidence
import com.example.saferide.data.model.RoadConditionEvent
import com.example.saferide.data.model.RoadConditionEventType
import com.example.saferide.data.model.RoadConditionSeverity
import com.example.saferide.data.model.RoadHazard
import com.example.saferide.data.model.TravelDirectionState
import com.example.saferide.data.repository.CommunitySyncRepository
import com.example.saferide.data.repository.FakeEngineCommunityRemoteDataSource
import com.example.saferide.data.repository.InMemoryCommunityContributionPreferencesRepository
import com.example.saferide.data.repository.LocalHazardRepository
import com.example.saferide.data.repository.PermanentRemoteRejectionException
import com.example.saferide.data.repository.RoomRideHistoryRepository
import com.example.saferide.data.repository.UnifiedHazardRepository
import com.example.saferide.domain.CommunityAggregationEngine
import com.example.saferide.domain.CommunityObservationCollector
import com.example.saferide.domain.ContributorPseudonymGenerator
import com.example.saferide.domain.ForwardHazardDetector
import com.example.saferide.domain.GeoBoundingBox
import com.example.saferide.domain.MapOverlayBuilder
import com.example.saferide.domain.SubmissionIngestOutcome
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.io.StringReader

class CommunityHazardIntelligenceTest {

    private lateinit var db: SafeRideDatabase
    private val baseNowMillis = 1_750_000_000_000L

    private fun testContext(): Context = object : ContextWrapper(null) {
        override fun getApplicationContext(): Context = this
        override fun getSystemService(name: String): Any? = null
        override fun getDatabasePath(name: String): File = File(name)
        override fun getFilesDir(): File = File(System.getProperty("java.io.tmpdir") ?: ".")
    }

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
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun makeObservation(
        id: String,
        uid: String = "uid-1",
        rideId: String = "ride-1",
        lat: Double = 12.97160,
        lon: Double = 77.59460,
        accuracy: Float = 8f,
        timestampMillis: Long = baseNowMillis - 60_000L,
        severity: RoadConditionSeverity = RoadConditionSeverity.HIGH,
        confidenceScore: Float = 0.90f,
        bearingDeg: Double? = 90.0,
        directionReliable: Boolean = true
    ): CommunityObservationSubmission {
        return CommunityObservationSubmission(
            observationId = id,
            ownerUid = uid,
            contributorRef = ContributorPseudonymGenerator.pseudonymousContributorRef(uid),
            rideRef = ContributorPseudonymGenerator.pseudonymousRideRef(uid, rideId),
            latitude = lat,
            longitude = lon,
            gpsAccuracyMeters = accuracy,
            speedMetersPerSecond = 11.5f,
            travelBearingDegrees = bearingDeg,
            isDirectionReliable = directionReliable,
            timestampMillis = timestampMillis,
            eventType = RoadConditionEventType.POSSIBLE_IMPACT,
            severity = severity,
            confidenceLevel = RoadConditionConfidence.HIGH,
            confidenceScore = confidenceScore,
            peakLinearAccelerationMps2 = 19.2f,
            createdAtMillis = timestampMillis
        )
    }

    private fun makeEvent(
        id: String = "evt-1",
        rideId: String = "ride-1",
        lat: Double? = 12.97160,
        lon: Double? = 77.59460,
        accuracy: Float? = 7f,
        timestampMillis: Long = baseNowMillis - 10_000L
    ): RoadConditionEvent {
        return RoadConditionEvent(
            id = id,
            rideSessionId = rideId,
            timestampMillis = timestampMillis,
            latitude = lat,
            longitude = lon,
            eventType = RoadConditionEventType.POSSIBLE_IMPACT,
            peakLinearAccelerationMps2 = 18.5f,
            severity = RoadConditionSeverity.HIGH,
            confidenceLevel = RoadConditionConfidence.HIGH,
            confidenceScore = 0.90f,
            gpsAccuracyMeters = accuracy,
            speedMetersPerSecond = 11.0f
        )
    }

    @Test
    fun `01 single observation creates an OBSERVED record`() {
        val engine = CommunityAggregationEngine(nowMillisProvider = { baseNowMillis })
        val outcome = engine.submitObservation(makeObservation(id = "obs_1")) as SubmissionIngestOutcome.Accepted
        assertEquals(CommunityHazardLifecycleStatus.OBSERVED, outcome.hazard.lifecycleStatus)
        assertEquals(1, outcome.hazard.independentContributorCount)
        assertEquals(1, outcome.hazard.observationCount)
    }

    @Test
    fun `02 multiple observations create a CANDIDATE cluster`() {
        val engine = CommunityAggregationEngine(nowMillisProvider = { baseNowMillis })
        engine.submitObservation(makeObservation(id = "obs_1", uid = "uid-a", rideId = "ride-a"))
        val second = engine.submitObservation(
            makeObservation(id = "obs_2", uid = "uid-b", rideId = "ride-b", lat = 12.97164, lon = 77.59464)
        ) as SubmissionIngestOutcome.Accepted

        assertEquals(CommunityHazardLifecycleStatus.CANDIDATE, second.hazard.lifecycleStatus)
        assertEquals(2, second.hazard.independentContributorCount)
        assertEquals(2, second.hazard.observationCount)
    }

    @Test
    fun `03 three observations from one rider in one ride do not count as three independent contributors`() {
        val engine = CommunityAggregationEngine(nowMillisProvider = { baseNowMillis })
        repeat(3) { idx ->
            engine.submitObservation(
                makeObservation(
                    id = "obs_solo_$idx",
                    uid = "solo-rider",
                    rideId = "same-ride",
                    timestampMillis = baseNowMillis - (idx + 1) * 5_000L
                )
            )
        }
        val hazard = engine.getAllHazards().single()
        assertEquals(1, hazard.independentContributorCount)
        assertEquals(1, hazard.independentRideCount)
        assertNotEquals(CommunityHazardLifecycleStatus.COMMUNITY_CONFIRMED, hazard.lifecycleStatus)
        assertNotEquals(CommunityHazardLifecycleStatus.HIGH_CONFIDENCE, hazard.lifecycleStatus)
    }

    @Test
    fun `04 multiple independent riders increase confidence score`() {
        val engine = CommunityAggregationEngine(nowMillisProvider = { baseNowMillis })
        val first = engine.submitObservation(makeObservation(id = "o1", uid = "u1", rideId = "r1"))
            as SubmissionIngestOutcome.Accepted
        val second = engine.submitObservation(makeObservation(id = "o2", uid = "u2", rideId = "r2"))
            as SubmissionIngestOutcome.Accepted
        assertTrue(second.hazard.confidenceScore > first.hazard.confidenceScore)
    }

    @Test
    fun `05 multiple rides from one rider do not count as independent contributors or promote`() {
        val engine = CommunityAggregationEngine(nowMillisProvider = { baseNowMillis })
        repeat(5) { idx ->
            engine.submitObservation(
                makeObservation(
                    id = "multi_ride_$idx",
                    uid = "solo-commuter",
                    rideId = "commute-day-$idx",
                    timestampMillis = baseNowMillis - idx * 10_000L
                )
            )
        }
        val hazard = engine.getAllHazards().single()
        assertEquals(1, hazard.independentContributorCount)
        assertEquals(5, hazard.independentRideCount)
        assertNotEquals(CommunityHazardLifecycleStatus.COMMUNITY_CONFIRMED, hazard.lifecycleStatus)
        assertNotEquals(CommunityHazardLifecycleStatus.HIGH_CONFIDENCE, hazard.lifecycleStatus)
    }

    @Test
    fun `06 three independent contributors and rides satisfy promotion thresholds to COMMUNITY_CONFIRMED`() {
        val engine = CommunityAggregationEngine(nowMillisProvider = { baseNowMillis })
        engine.submitObservation(makeObservation(id = "c1", uid = "rider-1", rideId = "r-1"))
        engine.submitObservation(makeObservation(id = "c2", uid = "rider-2", rideId = "r-2", lat = 12.97161, lon = 77.59462))
        val third = engine.submitObservation(
            makeObservation(id = "c3", uid = "rider-3", rideId = "r-3", lat = 12.97162, lon = 77.59464)
        ) as SubmissionIngestOutcome.Accepted

        assertEquals(3, third.hazard.independentContributorCount)
        assertEquals(3, third.hazard.independentRideCount)
        assertEquals(CommunityHazardLifecycleStatus.COMMUNITY_CONFIRMED, third.hazard.lifecycleStatus)
        assertTrue(third.hazard.confidenceScore >= 0.75)
        assertTrue(third.hazard.isEligibleForActiveDetection)
    }

    @Test
    fun `07 old observations outside 30 day evidence window no longer support confirmation`() {
        var virtualNow = baseNowMillis
        val engine = CommunityAggregationEngine(nowMillisProvider = { virtualNow })
        engine.submitObservation(makeObservation(id = "old_1", uid = "u1", rideId = "r1", timestampMillis = virtualNow - 1_000L))
        engine.submitObservation(makeObservation(id = "old_2", uid = "u2", rideId = "r2", timestampMillis = virtualNow - 1_000L))
        engine.submitObservation(makeObservation(id = "old_3", uid = "u3", rideId = "r3", timestampMillis = virtualNow - 1_000L))
        assertEquals(CommunityHazardLifecycleStatus.COMMUNITY_CONFIRMED, engine.getAllHazards().single().lifecycleStatus)

        // Advance past the 30-day evidence window
        virtualNow += 32L * 24L * 60L * 60L * 1000L
        val reevaluated = engine.reevaluateAllForWindow(virtualNow).single()
        assertEquals(0, reevaluated.observationCount)
        assertEquals(0, reevaluated.independentContributorCount)
        assertNotEquals(CommunityHazardLifecycleStatus.COMMUNITY_CONFIRMED, reevaluated.lifecycleStatus)
        // Original observations remain preserved in backend cluster store (never deleted on reevaluation)
        assertEquals(3, engine.getObservationsForCluster(reevaluated.communityHazardId).size)
    }

    @Test
    fun `08 duplicate observation submissions do not increase confidence or counts`() {
        val engine = CommunityAggregationEngine(nowMillisProvider = { baseNowMillis })
        val obs = makeObservation(id = "dup_obs_1", uid = "u1", rideId = "r1")
        val first = engine.submitObservation(obs) as SubmissionIngestOutcome.Accepted
        val replay = engine.submitObservation(obs) as SubmissionIngestOutcome.Accepted

        assertTrue(replay.deduplicatedReplay)
        assertEquals(first.hazard.confidenceScore, replay.hazard.confidenceScore, 0.0001)
        assertEquals(1, engine.getAllHazards().single().observationCount)
    }

    @Test
    fun `09 nearby hazards outside 20m or on opposite parallel carriageways remain separate clusters`() {
        val engine = CommunityAggregationEngine(nowMillisProvider = { baseNowMillis })
        // Eastbound carriageway (bearing 90 deg)
        engine.submitObservation(
            makeObservation(id = "east_1", uid = "u1", rideId = "r1", lat = 12.97160, lon = 77.59460, bearingDeg = 90.0)
        )
        // ~12m north, Westbound opposite carriageway (bearing 270 deg) -> must remain separate
        engine.submitObservation(
            makeObservation(id = "west_1", uid = "u2", rideId = "r2", lat = 12.97170, lon = 77.59460, bearingDeg = 270.0)
        )
        // ~15m north, Parallel eastbound service road (> 10m perpendicular offset) -> separate
        engine.submitObservation(
            makeObservation(id = "service_1", uid = "u3", rideId = "r3", lat = 12.97173, lon = 77.59460, bearingDeg = 90.0)
        )
        // ~40m further east -> separate cluster (> 20m)
        engine.submitObservation(
            makeObservation(id = "far_1", uid = "u4", rideId = "r4", lat = 12.97160, lon = 77.59505, bearingDeg = 90.0)
        )

        assertEquals(4, engine.getAllHazards().size)
    }

    @Test
    fun `10 unreliable GPS coordinates and poor accuracy are rejected from spatial aggregation`() {
        val collector = CommunityObservationCollector(nowMillisProvider = { baseNowMillis })
        val missingCoords = collector.prepareSubmission(
            event = makeEvent(lat = null, lon = null, accuracy = 8f),
            isOptedIn = true,
            authenticatedUid = "uid-1",
            travelDirection = TravelDirectionState(90.0, true, "OK")
        )
        assertTrue(missingCoords is CommunityObservationCollector.BuildResult.Rejected)

        val poorAccuracy = collector.prepareSubmission(
            event = makeEvent(lat = 12.9716, lon = 77.5946, accuracy = 55f),
            isOptedIn = true,
            authenticatedUid = "uid-1",
            travelDirection = TravelDirectionState(90.0, true, "OK")
        )
        assertTrue(poorAccuracy is CommunityObservationCollector.BuildResult.Rejected)

        val engine = CommunityAggregationEngine(nowMillisProvider = { baseNowMillis })
        val backendReject = engine.submitObservation(makeObservation(id = "bad_acc", accuracy = 45f))
        assertTrue(backendReject is SubmissionIngestOutcome.Rejected)
        assertTrue(engine.getAllHazards().isEmpty())
    }

    @Test
    fun `11 weak candidates and high confidence unpromoted hazards cannot trigger active forward warnings`() {
        val localRepo = LocalHazardRepository(readerProvider = { StringReader("") })
        val candidate = CommunityHazard(
            communityHazardId = "cand_1",
            latitude = 12.9725,
            longitude = 77.5946,
            eventCategory = RoadConditionEventType.POSSIBLE_IMPACT,
            severity = HazardSeverity.HIGH,
            confidenceScore = 0.45,
            lifecycleStatus = CommunityHazardLifecycleStatus.CANDIDATE,
            independentContributorCount = 2,
            independentRideCount = 2,
            observationCount = 2,
            firstObservedMillis = baseNowMillis,
            lastObservedMillis = baseNowMillis,
            updatedAtMillis = baseNowMillis,
            evidenceSummary = "2 riders"
        )
        val highConfUnpromoted = candidate.copy(
            communityHazardId = "hc_1",
            lifecycleStatus = CommunityHazardLifecycleStatus.HIGH_CONFIDENCE,
            confidenceScore = 0.70,
            independentContributorCount = 3,
            independentRideCount = 3
        )
        val confirmed = candidate.copy(
            communityHazardId = "conf_1",
            latitude = 12.9728,
            lifecycleStatus = CommunityHazardLifecycleStatus.COMMUNITY_CONFIRMED,
            confidenceScore = 0.91,
            independentContributorCount = 4,
            independentRideCount = 4
        )
        val communityState = kotlinx.coroutines.flow.MutableStateFlow(listOf(candidate, highConfUnpromoted, confirmed))
        val unified = UnifiedHazardRepository(localRepo, communityState)

        val active = unified.findNearbyActiveHazards(12.9716, 77.5946, 500.0)
        assertEquals(listOf("conf_1"), active.map { it.hazard.id })

        val detector = ForwardHazardDetector()
        val evaluation = detector.evaluateNearbyActive(
            riderLatitude = 12.9716,
            riderLongitude = 77.5946,
            directionState = TravelDirectionState(0.0, true, "North"),
            nearbyActiveHazards = active
        )
        assertEquals(listOf("conf_1"), evaluation.aheadHazards.map { it.hazard.id })

        // Verify map overlay keeps candidate/high_confidence informational only (not marked AHEAD warning)
        val overlay = MapOverlayBuilder.build(
            allHazardsInDataset = emptyList(),
            viewport = MapViewportRegion(
                centerLatitude = 12.9720,
                centerLongitude = 77.5946,
                bounds = GeoBoundingBox(12.96, 12.98, 77.58, 77.61, wrapsAntimeridian = false)
            ),
            rideState = RideTrackingUiState(
                isRideActive = true,
                latestFix = AcceptedLocationFix(12.9716, 77.5946, 8f, baseNowMillis, true, 10f)
            ),
            detectionEvaluation = evaluation,
            activeRideObservations = emptyList(),
            recordedRideObservations = emptyList(),
            allCommunityHazards = communityState.value
        )
        val candMarker = overlay.communityMarkers.first { it.hazard.communityHazardId == "cand_1" }
        val confMarker = overlay.communityMarkers.first { it.hazard.communityHazardId == "conf_1" }
        assertEquals(HazardDirectionRelation.NEARBY_AREA, candMarker.directionRelation)
        assertFalse(candMarker.isActiveWarningAhead)
        assertEquals(HazardDirectionRelation.AHEAD, confMarker.directionRelation)
        assertTrue(confMarker.isActiveWarningAhead)
    }

    @Test
    fun `12 existing CSV hazards are never duplicated by overlapping community clusters`() = runBlocking {
        val csv = """
            id,city,latitude,longitude,status,verified_repair,severity,reported_on,repaired_on,repair_authority,area,source,before_photo_url,after_photo_url,repair_page
            csv_101,Bengaluru,12.97160,77.59460,open,false,high,2026-01-10,,,,UnitCSV,,,
        """.trimIndent()
        val localRepo = LocalHazardRepository(readerProvider = { StringReader(csv) }, ioDispatcher = Dispatchers.IO)
        localRepo.loadDatasetOnce()

        val overlappingCommunity = CommunityHazard(
            communityHazardId = "comm_overlap",
            latitude = 12.97163, // ~3.3m away from csv_101
            longitude = 77.59462,
            eventCategory = RoadConditionEventType.POSSIBLE_IMPACT,
            severity = HazardSeverity.HIGH,
            confidenceScore = 0.92,
            lifecycleStatus = CommunityHazardLifecycleStatus.COMMUNITY_CONFIRMED,
            independentContributorCount = 4,
            independentRideCount = 4,
            observationCount = 5,
            firstObservedMillis = baseNowMillis,
            lastObservedMillis = baseNowMillis,
            updatedAtMillis = baseNowMillis,
            evidenceSummary = "4 riders"
        )
        val distantCommunity = overlappingCommunity.copy(
            communityHazardId = "comm_distinct",
            latitude = 12.97300,
            longitude = 77.59600
        )

        val unified = UnifiedHazardRepository(
            localHazardRepository = localRepo,
            communityHazards = kotlinx.coroutines.flow.MutableStateFlow(listOf(overlappingCommunity, distantCommunity))
        )

        val nearbyIds = unified.findNearbyActiveHazards(12.9716, 77.5946, 500.0).map { it.hazard.id }
        assertTrue("csv_101" in nearbyIds)
        assertTrue("comm_distinct" in nearbyIds)
        assertFalse("comm_overlap" in nearbyIds)
    }

    @Test
    fun `13 offline observations remain queued in Room when network is unavailable`() = runBlocking {
        val prefs = InMemoryCommunityContributionPreferencesRepository()
        prefs.setContributionEnabled(true)
        val remote = FakeEngineCommunityRemoteDataSource(failUploadsWithError = "Offline timeout")
        val syncRepo = CommunitySyncRepository(
            preferencesRepository = prefs,
            observationDao = db.pendingCommunityObservationDao(),
            cachedHazardDao = db.cachedCommunityHazardDao(),
            feedbackDao = db.pendingHazardFeedbackDao(),
            syncMetadataDao = db.communitySyncMetadataDao(),
            remoteDataSource = remote,
            ioDispatcher = Dispatchers.IO,
            nowMillisProvider = { baseNowMillis }
        )
        syncRepo.setAuthenticatedUser("uid-offline")

        val enqueueOutcome = syncRepo.enqueueObservationIfEligible(
            event = makeEvent(id = "offline_evt_1"),
            authenticatedUid = "uid-offline",
            travelDirection = TravelDirectionState(90.0, true, "East")
        )
        assertTrue(enqueueOutcome is ObservationCollectOutcome.Enqueued)

        val syncResult = syncRepo.synchronize("uid-offline")
        assertEquals(0, syncResult.uploadedObservations)
        assertNotNull(syncResult.errorMessage)

        val stored = db.pendingCommunityObservationDao().getById("offline_evt_1")!!
        assertEquals(ObservationUploadSyncState.FAILED_RETRY, stored.syncState)
        assertEquals(1, stored.retryCount)
    }

    @Test
    fun `14 upload retries succeed cleanly without duplicating observations`() = runBlocking {
        val prefs = InMemoryCommunityContributionPreferencesRepository()
        prefs.setContributionEnabled(true)
        val engine = CommunityAggregationEngine(nowMillisProvider = { baseNowMillis })
        val remote = FakeEngineCommunityRemoteDataSource(engine = engine, failUploadsWithError = "Network reset")
        val syncRepo = CommunitySyncRepository(
            preferencesRepository = prefs,
            observationDao = db.pendingCommunityObservationDao(),
            cachedHazardDao = db.cachedCommunityHazardDao(),
            feedbackDao = db.pendingHazardFeedbackDao(),
            syncMetadataDao = db.communitySyncMetadataDao(),
            remoteDataSource = remote,
            ioDispatcher = Dispatchers.IO,
            nowMillisProvider = { baseNowMillis }
        )
        syncRepo.setAuthenticatedUser("uid-retry")

        syncRepo.enqueueObservationIfEligible(
            event = makeEvent(id = "retry_evt_1"),
            authenticatedUid = "uid-retry",
            travelDirection = TravelDirectionState(45.0, true, "NE")
        )
        // Duplicate local enqueue call must remain idempotent
        syncRepo.enqueueObservationIfEligible(
            event = makeEvent(id = "retry_evt_1"),
            authenticatedUid = "uid-retry",
            travelDirection = TravelDirectionState(45.0, true, "NE")
        )

        syncRepo.synchronize("uid-retry")
        remote.failUploadsWithError = null
        val secondSync = syncRepo.synchronize("uid-retry")
        assertEquals(1, secondSync.uploadedObservations)

        // Third sync must not upload anything again
        val thirdSync = syncRepo.synchronize("uid-retry")
        assertEquals(0, thirdSync.uploadedObservations)
        assertEquals(1, remote.uploadedObservationIds.size)
        assertEquals(1, engine.getAllHazards().single().observationCount)
    }

    @Test
    fun `15 contribution defaults OFF and disabling prevents future uploads`() = runBlocking {
        val prefs = InMemoryCommunityContributionPreferencesRepository()
        assertFalse(prefs.preferences.value.contributeAnonymousObservations)

        val remote = FakeEngineCommunityRemoteDataSource()
        val syncRepo = CommunitySyncRepository(
            preferencesRepository = prefs,
            observationDao = db.pendingCommunityObservationDao(),
            cachedHazardDao = db.cachedCommunityHazardDao(),
            feedbackDao = db.pendingHazardFeedbackDao(),
            syncMetadataDao = db.communitySyncMetadataDao(),
            remoteDataSource = remote,
            ioDispatcher = Dispatchers.IO,
            nowMillisProvider = { baseNowMillis }
        )
        syncRepo.setAuthenticatedUser("uid-privacy")

        // When OFF by default, enqueue is refused
        val skipped = syncRepo.enqueueObservationIfEligible(
            event = makeEvent(id = "privacy_evt_1"),
            authenticatedUid = "uid-privacy",
            travelDirection = TravelDirectionState(90.0, true, "East")
        )
        assertTrue(skipped is ObservationCollectOutcome.Skipped)

        // Enable, queue while offline, then disable BEFORE syncing -> upload MUST stay blocked!
        prefs.setContributionEnabled(true)
        syncRepo.enqueueObservationIfEligible(
            event = makeEvent(id = "privacy_evt_2"),
            authenticatedUid = "uid-privacy",
            travelDirection = TravelDirectionState(90.0, true, "East")
        )
        prefs.setContributionEnabled(false)

        val syncResult = syncRepo.synchronize("uid-privacy")
        assertTrue(syncResult.skippedUploadDueToOptOut)
        assertEquals(0, syncResult.uploadedObservations)
        assertTrue(remote.uploadedObservationIds.isEmpty())
    }

    @Test
    fun `16 pseudonyms and public community hazards protect user identity and strip PII`() {
        val uid = "firebase-real-uid-9876"
        val email = "rider.secret@example.com"
        val pseudonym = ContributorPseudonymGenerator.pseudonymousContributorRef(uid)
        val rideRef = ContributorPseudonymGenerator.pseudonymousRideRef(uid, "ride_personal_42")

        assertFalse(pseudonym.contains(uid))
        assertFalse(pseudonym.contains("secret"))
        assertFalse(rideRef.contains("ride_personal_42"))

        val engine = CommunityAggregationEngine(nowMillisProvider = { baseNowMillis })
        val accepted = engine.submitObservation(
            makeObservation(id = "priv_obs", uid = uid, rideId = "ride_personal_42")
        ) as SubmissionIngestOutcome.Accepted

        val summary = accepted.hazard.evidenceSummary
        assertFalse(summary.contains(uid))
        assertFalse(summary.contains(email))
        assertFalse(summary.contains(pseudonym))
    }

    @Test
    fun `17 client cannot directly promote a hazard to COMMUNITY_CONFIRMED`() {
        val remote = FakeEngineCommunityRemoteDataSource(
            engine = CommunityAggregationEngine(nowMillisProvider = { baseNowMillis })
        )
        val accepted = remote.engine.submitObservation(
            makeObservation(id = "promo_guard_1", uid = "uid-1", rideId = "r-1")
        )
        assertTrue(accepted is SubmissionIngestOutcome.Accepted)
        val clusterId = remote.engine.getAllHazards().single().communityHazardId

        val promoted = remote.attemptDirectClientPromotion(clusterId, CommunityHazardLifecycleStatus.COMMUNITY_CONFIRMED)
        assertFalse(promoted)
        assertEquals(CommunityHazardLifecycleStatus.OBSERVED, remote.engine.getAllHazards().single().lifecycleStatus)
    }

    @Test
    fun `18 incremental synchronization caches community hazards locally for offline availability`() = runBlocking {
        var virtualTime = baseNowMillis
        val engine = CommunityAggregationEngine(nowMillisProvider = { virtualTime })
        engine.submitObservation(makeObservation(id = "s1", uid = "r1", rideId = "d1", timestampMillis = virtualTime - 5_000))
        engine.submitObservation(makeObservation(id = "s2", uid = "r2", rideId = "d2", timestampMillis = virtualTime - 4_000))
        engine.submitObservation(makeObservation(id = "s3", uid = "r3", rideId = "d3", timestampMillis = virtualTime - 3_000))

        val remote = FakeEngineCommunityRemoteDataSource(engine = engine)
        val syncRepo = CommunitySyncRepository(
            preferencesRepository = InMemoryCommunityContributionPreferencesRepository(),
            observationDao = db.pendingCommunityObservationDao(),
            cachedHazardDao = db.cachedCommunityHazardDao(),
            feedbackDao = db.pendingHazardFeedbackDao(),
            syncMetadataDao = db.communitySyncMetadataDao(),
            remoteDataSource = remote,
            ioDispatcher = Dispatchers.IO,
            nowMillisProvider = { virtualTime }
        )

        val firstDownload = syncRepo.synchronize(null)
        assertEquals(1, firstDownload.downloadedHazards)
        assertEquals(1, db.cachedCommunityHazardDao().getAll().size)

        // Second sync without remote changes downloads 0 unchanged records
        virtualTime += 10_000L
        val secondDownload = syncRepo.synchronize(null)
        assertEquals(0, secondDownload.downloadedHazards)

        // When offline, Room cache still retains the previously synced community hazard!
        remote.failDownloadsWithError = "No internet"
        val offlineResult = syncRepo.synchronize(null)
        assertNotNull(offlineResult.errorMessage)
        assertEquals(1, db.cachedCommunityHazardDao().getAll().size)
        assertEquals(CommunityHazardLifecycleStatus.COMMUNITY_CONFIRMED, db.cachedCommunityHazardDao().getAll().single().lifecycleStatus)
    }

    @Test
    fun `19 repair and false positive evidence transitions lifecycle with audit trail while preserving observations`() {
        var virtualTime = baseNowMillis
        val engine = CommunityAggregationEngine(nowMillisProvider = { virtualTime })
        engine.submitObservation(makeObservation(id = "rep_o1", uid = "u1", rideId = "r1", timestampMillis = virtualTime - 5_000))
        engine.submitObservation(makeObservation(id = "rep_o2", uid = "u2", rideId = "r2", timestampMillis = virtualTime - 4_000))
        engine.submitObservation(makeObservation(id = "rep_o3", uid = "u3", rideId = "r3", timestampMillis = virtualTime - 3_000))
        val clusterId = engine.getAllHazards().single().communityHazardId
        assertEquals(CommunityHazardLifecycleStatus.COMMUNITY_CONFIRMED, engine.getAllHazards().single().lifecycleStatus)

        // Two independent riders submit REPAIR_EVIDENCE -> flips to REPAIR_REPORTED
        virtualTime += 60_000L
        engine.submitFeedback(
            CommunityFeedbackSubmission("fb1", clusterId, "u4", "contrib_fb_44444444", CommunityFeedbackType.REPAIR_EVIDENCE, null, virtualTime),
            nowMillis = virtualTime
        )
        val afterTwoRepairs = engine.submitFeedback(
            CommunityFeedbackSubmission("fb2", clusterId, "u5", "contrib_fb_55555555", CommunityFeedbackType.REPAIR_EVIDENCE, null, virtualTime),
            nowMillis = virtualTime
        )!!
        assertEquals(CommunityHazardLifecycleStatus.REPAIR_REPORTED, afterTwoRepairs.lifecycleStatus)

        // Four independent repair votes -> flips to INACTIVE, preserving original 3 sensor observations & audit log
        engine.submitFeedback(
            CommunityFeedbackSubmission("fb3", clusterId, "u6", "contrib_fb_66666666", CommunityFeedbackType.REPAIR_EVIDENCE, null, virtualTime),
            nowMillis = virtualTime
        )
        val inactivated = engine.submitFeedback(
            CommunityFeedbackSubmission("fb4", clusterId, "u7", "contrib_fb_77777777", CommunityFeedbackType.REPAIR_EVIDENCE, null, virtualTime),
            nowMillis = virtualTime
        )!!
        assertEquals(CommunityHazardLifecycleStatus.INACTIVE, inactivated.lifecycleStatus)
        assertEquals(3, engine.getObservationsForCluster(clusterId).size)
        assertTrue(engine.getAuditTrail(clusterId).size >= 3)
    }

    @Test
    fun `20 room migration 2 to 3 preserves rides, route points, and events and creates community tables`() =
        runBlocking {
            val tempDbFile = File.createTempFile("saferide_v2_mig_test", ".db")
            tempDbFile.deleteOnExit()
            try {
                // Build a real v2 SQLite database file matching schema 2.json directly
                val conn = BundledSQLiteDriver().open(tempDbFile.absolutePath)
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
                    conn.execSQL(
                        """
                        CREATE TABLE IF NOT EXISTS `ride_route_points` (
                            `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `rideId` TEXT NOT NULL,
                            `latitude` REAL NOT NULL, `longitude` REAL NOT NULL, `timestampMillis` INTEGER NOT NULL,
                            `accuracyMeters` REAL NOT NULL, `speedMetersPerSecond` REAL,
                            FOREIGN KEY(`rideId`) REFERENCES `rides`(`rideId`) ON UPDATE NO ACTION ON DELETE CASCADE
                        )
                        """.trimIndent()
                    )
                    conn.execSQL("CREATE INDEX IF NOT EXISTS `index_ride_route_points_rideId_timestampMillis` ON `ride_route_points` (`rideId`, `timestampMillis`)")
                    conn.execSQL("CREATE TABLE IF NOT EXISTS room_master_table (id INTEGER PRIMARY KEY,identity_hash TEXT)")
                    conn.execSQL("INSERT OR REPLACE INTO room_master_table (id,identity_hash) VALUES(42, 'eb348660d9c2822816db819779e27428')")
                    conn.execSQL(
                        """
                        INSERT INTO rides VALUES (
                            'v2_ride_1', 'uid-mig-v2', 100000, 160000, 60000, 820.0, 13.6, 17.0,
                            12.9716, 77.5946, 12.9790, 77.5990, 'COMPLETED', 100000
                        )
                        """.trimIndent()
                    )
                    conn.execSQL(
                        """
                        INSERT INTO ride_route_points (rideId, latitude, longitude, timestampMillis, accuracyMeters, speedMetersPerSecond)
                        VALUES ('v2_ride_1', 12.9716, 77.5946, 105000, 6.0, 12.0)
                        """.trimIndent()
                    )
                    conn.execSQL("PRAGMA user_version = 2")
                } finally {
                    conn.close()
                }

                // Re-open with Room v3 + explicit MIGRATION_2_3
                val migratedV3 = Room.databaseBuilder(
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
                    val repo = RoomRideHistoryRepository(
                        rideDao = migratedV3.rideDao(),
                        eventDao = migratedV3.roadConditionEventDao(),
                        routePointDao = migratedV3.rideRoutePointDao(),
                        ioDispatcher = Dispatchers.IO
                    )
                    val preservedRide = repo.getRideById("v2_ride_1")
                    assertNotNull(preservedRide)
                    assertEquals(820.0, preservedRide?.distanceMeters!!, 0.01)
                    assertEquals(
                        1,
                        repo.getRoutePointsForRide(
                            "v2_ride_1",
                            com.example.saferide.data.model.RideUserScope.Authenticated("uid-mig-v2")
                        ).size
                    )

                    // Confirm newly created v3 tables accept queue + cached hazard writes
                    val syncRepo = CommunitySyncRepository(
                        preferencesRepository = InMemoryCommunityContributionPreferencesRepository(),
                        observationDao = migratedV3.pendingCommunityObservationDao(),
                        cachedHazardDao = migratedV3.cachedCommunityHazardDao(),
                        feedbackDao = migratedV3.pendingHazardFeedbackDao(),
                        syncMetadataDao = migratedV3.communitySyncMetadataDao(),
                        remoteDataSource = FakeEngineCommunityRemoteDataSource(),
                        ioDispatcher = Dispatchers.IO,
                        nowMillisProvider = { baseNowMillis }
                    )
                    syncRepo.setAuthenticatedUser("uid-mig-v2")
                    val outcome = syncRepo.enqueueObservationIfEligible(
                        event = makeEvent(id = "v3_obs_1"),
                        authenticatedUid = "uid-mig-v2",
                        travelDirection = TravelDirectionState(90.0, true, "East")
                    )
                    // Default is OFF unless explicitly enabled
                    assertTrue(outcome is ObservationCollectOutcome.Skipped)
                } finally {
                    migratedV3.close()
                }
            } finally {
                tempDbFile.delete()
                File("${tempDbFile.absolutePath}-wal").delete()
                File("${tempDbFile.absolutePath}-shm").delete()
            }
        }

    @Test
    fun `21 per-user hourly submission rate limit protects backend against sensor flood abuse`() {
        val engine = CommunityAggregationEngine(
            config = CommunityAggregationConfig(maxHourlySubmissionsPerUser = 3),
            nowMillisProvider = { baseNowMillis }
        )
        repeat(3) { i ->
            val ok = engine.submitObservation(
                makeObservation(id = "rate_$i", uid = "spammer", rideId = "r-$i")
            )
            assertTrue(ok is SubmissionIngestOutcome.Accepted)
        }
        val throttled = engine.submitObservation(
            makeObservation(id = "rate_overflow", uid = "spammer", rideId = "r-overflow")
        )
        assertTrue(throttled is SubmissionIngestOutcome.Rejected)
    }

    @Test
    fun `22 expired queued observations and permanent Firestore rule rejections stop retrying without blocking valid uploads`() =
        runBlocking {
            val prefs = InMemoryCommunityContributionPreferencesRepository()
            prefs.setContributionEnabled(true)
            var currentNow = baseNowMillis

            val rejectingRemote = object : com.example.saferide.data.repository.CommunityRemoteDataSource {
                override suspend fun uploadObservation(observation: CommunityObservationSubmission): Result<Unit> {
                    return if (observation.observationId == "obs_rule_bad") {
                        Result.failure(PermanentRemoteRejectionException("Rule rejected"))
                    } else {
                        Result.success(Unit)
                    }
                }

                override suspend fun uploadFeedback(feedback: CommunityFeedbackSubmission): Result<Unit> =
                    Result.success(Unit)

                override suspend fun fetchHazardsUpdatedAfter(updatedAfterMillis: Long): Result<List<CommunityHazard>> =
                    Result.success(emptyList())
            }

            val syncRepo = CommunitySyncRepository(
                preferencesRepository = prefs,
                observationDao = db.pendingCommunityObservationDao(),
                cachedHazardDao = db.cachedCommunityHazardDao(),
                feedbackDao = db.pendingHazardFeedbackDao(),
                syncMetadataDao = db.communitySyncMetadataDao(),
                remoteDataSource = rejectingRemote,
                ioDispatcher = Dispatchers.IO,
                nowMillisProvider = { currentNow }
            )
            syncRepo.setAuthenticatedUser("uid-audit")

            // 1. Queued observation that sits offline > 7 days expires locally before upload
            syncRepo.enqueueObservationIfEligible(
                event = makeEvent(id = "obs_expired_old", timestampMillis = currentNow - 1_000L),
                authenticatedUid = "uid-audit",
                travelDirection = TravelDirectionState(90.0, true, "East")
            )
            currentNow += 8L * 24L * 60L * 60L * 1000L

            // 2. Fresh observation that fails Firestore rules permanently
            syncRepo.enqueueObservationIfEligible(
                event = makeEvent(id = "obs_rule_bad", timestampMillis = currentNow - 1_000L),
                authenticatedUid = "uid-audit",
                travelDirection = TravelDirectionState(90.0, true, "East")
            )
            // 3. Valid fresh observation
            syncRepo.enqueueObservationIfEligible(
                event = makeEvent(id = "obs_valid_fresh", timestampMillis = currentNow - 1_000L),
                authenticatedUid = "uid-audit",
                travelDirection = TravelDirectionState(90.0, true, "East")
            )

            val res = syncRepo.synchronize("uid-audit")
            assertEquals(1, res.uploadedObservations)
            assertEquals(
                ObservationUploadSyncState.REJECTED_INVALID,
                db.pendingCommunityObservationDao().getById("obs_expired_old")?.syncState
            )
            assertEquals(
                ObservationUploadSyncState.REJECTED_INVALID,
                db.pendingCommunityObservationDao().getById("obs_rule_bad")?.syncState
            )
            assertEquals(
                ObservationUploadSyncState.UPLOADED,
                db.pendingCommunityObservationDao().getById("obs_valid_fresh")?.syncState
            )
        }
}
