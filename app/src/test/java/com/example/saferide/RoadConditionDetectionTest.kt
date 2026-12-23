package com.example.saferide

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import com.example.saferide.data.model.AcceptedLocationFix
import com.example.saferide.data.model.GpsTrackingStatus
import com.example.saferide.data.model.RawAccelerometerSample
import com.example.saferide.data.model.RawLocationSample
import com.example.saferide.data.model.RideTrackingUiState
import com.example.saferide.data.model.RoadConditionConfidence
import com.example.saferide.data.model.RoadConditionConfig
import com.example.saferide.data.model.RoadConditionEvent
import com.example.saferide.data.model.RoadConditionEventType
import com.example.saferide.data.model.RoadConditionSeverity
import com.example.saferide.data.model.RoadConditionSource
import com.example.saferide.data.model.RoadConditionVerificationStatus
import com.example.saferide.data.repository.InMemoryRoadConditionPreferencesRepository
import com.example.saferide.data.repository.LocalRoadConditionRepository
import com.example.saferide.data.repository.RideTrackingManager
import com.example.saferide.data.repository.SharedPreferencesRoadConditionRepository
import com.example.saferide.domain.AccelerometerProcessor
import com.example.saferide.domain.RoadConditionDetector
import com.example.saferide.service.AccelerometerSensorSource
import com.example.saferide.service.RoadConditionMonitor
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RoadConditionDetectionTest {

    private class FakeAccelerometerSensorSource(
        private val hardwareAvailable: Boolean = true
    ) : AccelerometerSensorSource {
        var registerCalls = 0
        var unregisterCalls = 0
        var isCurrentlyRegistered = false
        private var callback: ((RawAccelerometerSample) -> Unit)? = null

        override fun isAccelerometerAvailable(): Boolean = hardwareAvailable

        override fun register(onSample: (RawAccelerometerSample) -> Unit): Boolean {
            if (!hardwareAvailable) return false
            registerCalls++
            isCurrentlyRegistered = true
            callback = onSample
            return true
        }

        override fun unregister() {
            unregisterCalls++
            isCurrentlyRegistered = false
            callback = null
        }

        fun emit(sample: RawAccelerometerSample) {
            if (isCurrentlyRegistered) {
                callback?.invoke(sample)
            }
        }
    }

    private class InMemorySharedPreferences : SharedPreferences {
        private val values = mutableMapOf<String, Any?>()
        override fun getAll(): MutableMap<String, *> = values.toMutableMap()
        override fun getString(key: String?, defValue: String?): String? = (values[key] as? String) ?: defValue
        override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? = defValues
        override fun getInt(key: String?, defValue: Int): Int = (values[key] as? Int) ?: defValue
        override fun getLong(key: String?, defValue: Long): Long = (values[key] as? Long) ?: defValue
        override fun getFloat(key: String?, defValue: Float): Float = (values[key] as? Float) ?: defValue
        override fun getBoolean(key: String?, defValue: Boolean): Boolean = (values[key] as? Boolean) ?: defValue
        override fun contains(key: String?): Boolean = values.containsKey(key)
        override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
        override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
        override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
            private val pending = mutableMapOf<String, Any?>()
            private var clearAll = false
            override fun putString(key: String?, value: String?) = apply { if (key != null) pending[key] = value }
            override fun putStringSet(key: String?, valuesSet: MutableSet<String>?) = this
            override fun putInt(key: String?, value: Int) = apply { if (key != null) pending[key] = value }
            override fun putLong(key: String?, value: Long) = apply { if (key != null) pending[key] = value }
            override fun putFloat(key: String?, value: Float) = apply { if (key != null) pending[key] = value }
            override fun putBoolean(key: String?, value: Boolean) = apply { if (key != null) pending[key] = value }
            override fun remove(key: String?) = apply { if (key != null) pending[key] = null }
            override fun clear() = apply { clearAll = true }
            override fun commit(): Boolean { apply(); return true }
            override fun apply() {
                if (clearAll) values.clear()
                pending.forEach { (k, v) -> if (v == null) values.remove(k) else values[k] = v }
            }
        }
    }

    private fun ridingState(
        lat: Double = 12.9716,
        lon: Double = 77.5946,
        accuracyMeters: Float = 8f,
        fixTimestampMillis: Long = 10_000L,
        isMoving: Boolean = true,
        speedMetersPerSecond: Float? = 8.5f,
        isRideActive: Boolean = true,
        gpsStatus: GpsTrackingStatus = GpsTrackingStatus.ACTIVE
    ) = RideTrackingUiState(
        isRideActive = isRideActive,
        gpsStatus = gpsStatus,
        latestFix = AcceptedLocationFix(
            latitude = lat,
            longitude = lon,
            accuracyMeters = accuracyMeters,
            timestampMillis = fixTimestampMillis,
            isMoving = isMoving,
            speedMetersPerSecond = speedMetersPerSecond
        )
    )

    private fun seedBaseline(
        detector: RoadConditionDetector,
        rideState: RideTrackingUiState,
        startMillis: Long = 10_000L,
        count: Int = 5,
        gx: Float = 0f,
        gy: Float = 0f,
        gz: Float = 9.81f
    ) {
        for (i in 0 until count) {
            detector.onAccelerometerSample(
                RawAccelerometerSample(gx, gy, gz, startMillis + i * 20L),
                rideSessionId = "ride_1",
                rideState = rideState
            )
        }
    }

    @Test
    fun `1 normal stationary readings do not generate events`() {
        val detector = RoadConditionDetector()
        val state = ridingState(isMoving = false, speedMetersPerSecond = 0.1f)
        val emitted = mutableListOf<RoadConditionEvent>()

        for (i in 0 until 40) {
            emitted += detector.onAccelerometerSample(
                RawAccelerometerSample(0.05f, -0.04f, 9.81f, 10_000L + i * 20L),
                rideSessionId = "ride_1",
                rideState = state
            )
        }
        emitted += detector.flushPending(20_000L, "ride_1", state)

        assertTrue(emitted.isEmpty())
    }

    @Test
    fun `2 small normal engine or road vibrations are ignored`() {
        val detector = RoadConditionDetector()
        val state = ridingState(fixTimestampMillis = 10_000L)
        seedBaseline(detector, state, startMillis = 10_000L)

        val emitted = mutableListOf<RoadConditionEvent>()
        // Small alternating 1.2 m/s^2 jitter below rough threshold (3.2 m/s^2)
        for (i in 1..30) {
            val offset = if (i % 2 == 0) 1.2f else -1.2f
            emitted += detector.onAccelerometerSample(
                RawAccelerometerSample(offset, 0.3f, 9.81f, 10_200L + i * 40L),
                rideSessionId = "ride_1",
                rideState = state
            )
        }
        emitted += detector.flushPending(15_000L, "ride_1", state)

        assertTrue(emitted.isEmpty())
    }

    @Test
    fun `3 strong impact generates unverified possible impact event`() {
        val detector = RoadConditionDetector()
        val state = ridingState(fixTimestampMillis = 10_000L, accuracyMeters = 7f, speedMetersPerSecond = 10f)
        seedBaseline(detector, state, startMillis = 10_000L)

        // Inject sharp pothole-like impact spike (~16 m/s^2 linear delta)
        val spikeEvents = detector.onAccelerometerSample(
            RawAccelerometerSample(0f, 0f, 9.81f + 16.0f, 10_200L),
            rideSessionId = "ride_1",
            rideState = state
        )
        assertTrue(spikeEvents.isEmpty()) // Held during short cluster window

        // Quiet samples past impactClusterWindowMillis (350 ms) flush one clustered impact
        val flushed = detector.flushPending(10_600L, "ride_1", state)
        assertEquals(1, flushed.size)
        val event = flushed.single()
        assertEquals(RoadConditionEventType.POSSIBLE_IMPACT, event.eventType)
        assertEquals(RoadConditionSource.ACCELEROMETER, event.source)
        assertEquals(RoadConditionVerificationStatus.UNVERIFIED, event.verificationStatus)
        assertEquals(RoadConditionConfidence.HIGH, event.confidenceLevel)
        assertEquals(RoadConditionSeverity.MEDIUM, event.severity)
        assertEquals(12.9716, event.latitude!!, 0.0001)
    }

    @Test
    fun `4 repeated rough road vibrations generate a rough road event`() {
        val detector = RoadConditionDetector()
        val state = ridingState(fixTimestampMillis = 10_000L)
        seedBaseline(detector, state, startMillis = 10_000L)

        val emitted = mutableListOf<RoadConditionEvent>()
        // 6 oscillatory rough-road bumps (~5 m/s^2) spaced ~180ms apart with baseline samples between.
        for (i in 0 until 6) {
            val t = 10_200L + i * 180L
            val sign = if (i % 2 == 0) 1f else -1f
            emitted += detector.onAccelerometerSample(
                RawAccelerometerSample(0f, 0f, 9.81f + sign * 5.0f, t),
                rideSessionId = "ride_1",
                rideState = state
            )
            emitted += detector.onAccelerometerSample(
                RawAccelerometerSample(0f, 0f, 9.81f, t + 60L),
                rideSessionId = "ride_1",
                rideState = state
            )
            emitted += detector.onAccelerometerSample(
                RawAccelerometerSample(0f, 0f, 9.81f, t + 120L),
                rideSessionId = "ride_1",
                rideState = state
            )
        }

        assertEquals(1, emitted.size)
        val event = emitted.single()
        assertEquals(RoadConditionEventType.ROUGH_ROAD, event.eventType)
        assertEquals(RoadConditionVerificationStatus.UNVERIFIED, event.verificationStatus)
        assertTrue(event.clusteredSampleCount >= 5)
    }

    @Test
    fun `5 gravity is filtered out at tilted mounting angle`() {
        val processor = AccelerometerProcessor()
        // Phone mounted at ~45 deg tilt: static gravity split across Y and Z (~6.94 m/s^2 each)
        val p1 = processor.process(RawAccelerometerSample(0f, 6.94f, 6.94f, 1_000L))
        val p2 = processor.process(RawAccelerometerSample(0f, 6.94f, 6.94f, 1_020L))

        assertNotNull(p1)
        assertNotNull(p2)
        assertEquals(0f, p1!!.linearMagnitudeMps2, 0.001f)
        assertEquals(0f, p2!!.linearMagnitudeMps2, 0.001f)
    }

    @Test
    fun `6 phone orientation changes do not break magnitude based detection`() {
        fun runWithGravityOrientation(gx: Float, gy: Float, gz: Float, dx: Float, dy: Float, dz: Float): RoadConditionEvent {
            val detector = RoadConditionDetector()
            val state = ridingState(fixTimestampMillis = 10_000L)
            seedBaseline(detector, state, startMillis = 10_000L, gx = gx, gy = gy, gz = gz)
            detector.onAccelerometerSample(
                RawAccelerometerSample(gx + dx, gy + dy, gz + dz, 10_200L),
                rideSessionId = "ride_1",
                rideState = state
            )
            return detector.flushPending(10_600L, "ride_1", state).single()
        }

        // Upright phone (gravity on Z), vertical jolt on Z
        val uprightEvent = runWithGravityOrientation(0f, 0f, 9.81f, 0f, 0f, 15.0f)
        // Sideways phone in pocket (gravity on X), jolt on Y
        val sidewaysEvent = runWithGravityOrientation(9.81f, 0f, 0f, 0f, 15.0f, 0f)

        assertEquals(RoadConditionEventType.POSSIBLE_IMPACT, uprightEvent.eventType)
        assertEquals(RoadConditionEventType.POSSIBLE_IMPACT, sidewaysEvent.eventType)
        assertEquals(uprightEvent.severity, sidewaysEvent.severity)
        assertEquals(uprightEvent.peakLinearAccelerationMps2, sidewaysEvent.peakLinearAccelerationMps2, 0.1f)
    }

    @Test
    fun `7 one physical impact does not generate duplicate events`() {
        val detector = RoadConditionDetector()
        val state = ridingState(fixTimestampMillis = 10_000L)
        seedBaseline(detector, state, startMillis = 10_000L)

        val emitted = mutableListOf<RoadConditionEvent>()
        emitted += detector.onAccelerometerSample(RawAccelerometerSample(0f, 0f, 9.81f + 12.0f, 10_200L), "ride_1", state)
        emitted += detector.onAccelerometerSample(RawAccelerometerSample(0f, 0f, 9.81f + 19.0f, 10_260L), "ride_1", state)
        emitted += detector.onAccelerometerSample(RawAccelerometerSample(0f, 0f, 9.81f, 10_700L), "ride_1", state)

        assertEquals(1, emitted.size)
        assertEquals(RoadConditionEventType.POSSIBLE_IMPACT, emitted.single().eventType)
    }

    @Test
    fun `9 event clustering groups tight peaks and preserves highest peak magnitude`() {
        val detector = RoadConditionDetector()
        val state = ridingState(fixTimestampMillis = 10_000L)
        seedBaseline(detector, state, startMillis = 10_000L)

        // Single physical pothole causes 3 tight high peaks over 120 ms (10_200, 10_260, 10_320)
        val emitted = mutableListOf<RoadConditionEvent>()
        emitted += detector.onAccelerometerSample(RawAccelerometerSample(0f, 0f, 9.81f + 12.0f, 10_200L), "ride_1", state)
        emitted += detector.onAccelerometerSample(RawAccelerometerSample(0f, 0f, 9.81f + 22.0f, 10_260L), "ride_1", state)
        emitted += detector.onAccelerometerSample(RawAccelerometerSample(0f, 0f, 9.81f + 14.5f, 10_320L), "ride_1", state)
        // Baseline resumes at 10_700 (> 350ms cluster window after 10_320)
        emitted += detector.onAccelerometerSample(RawAccelerometerSample(0f, 0f, 9.81f, 10_700L), "ride_1", state)

        assertEquals(1, emitted.size)
        val event = emitted.single()
        assertEquals(3, event.clusteredSampleCount)
        assertEquals(RoadConditionSeverity.HIGH, event.severity)
        assertTrue(event.peakLinearAccelerationMps2 > 18.0f)
    }

    @Test
    fun `8 cooldown blocks immediate repeat impacts until cooldown expires`() {
        val config = RoadConditionConfig(impactClusterWindowMillis = 200L, impactCooldownMillis = 2_000L)
        val detector = RoadConditionDetector(config = config)
        val state = ridingState(fixTimestampMillis = 10_000L)
        seedBaseline(detector, state, startMillis = 10_000L)

        val events = mutableListOf<RoadConditionEvent>()
        // Impact 1 at 10_200 -> flushed at 10_450
        detector.onAccelerometerSample(RawAccelerometerSample(0f, 0f, 9.81f + 14.0f, 10_200L), "ride_1", state)
        events += detector.flushPending(10_450L, "ride_1", state)
        assertEquals(1, events.size)

        // Impact 2 at 11_000 (within 2000ms cooldown) -> suppressed
        detector.onAccelerometerSample(RawAccelerometerSample(0f, 0f, 9.81f + 14.0f, 11_000L), "ride_1", state)
        events += detector.flushPending(11_300L, "ride_1", state)
        assertEquals(1, events.size)

        // Impact 3 at 13_000 (after 2000ms cooldown) -> accepted
        detector.onAccelerometerSample(RawAccelerometerSample(0f, 0f, 9.81f + 14.0f, 13_000L), "ride_1", state)
        events += detector.flushPending(13_300L, "ride_1", state)
        assertEquals(2, events.size)
    }

    @Test
    fun `10 stationary phone handling confirmed by accurate non-moving gps is rejected`() {
        val detector = RoadConditionDetector()
        val stationaryState = ridingState(
            fixTimestampMillis = 10_150L,
            accuracyMeters = 6f,
            isMoving = false,
            speedMetersPerSecond = 0.0f
        )
        seedBaseline(detector, stationaryState, startMillis = 10_000L)
        detector.onAccelerometerSample(
            RawAccelerometerSample(0f, 0f, 9.81f + 16.0f, 10_200L),
            rideSessionId = "ride_1",
            rideState = stationaryState
        )
        val emitted = detector.flushPending(10_600L, "ride_1", stationaryState)

        assertTrue(emitted.isEmpty())
    }

    @Test
    fun `11 stale gps data reduces confidence and omits stale coordinates safely`() {
        val detector = RoadConditionDetector()
        // Fix is 40 seconds old (> 15s maxGpsAgeMillis)
        val staleGpsState = ridingState(
            fixTimestampMillis = 10_000L,
            accuracyMeters = 8f,
            isMoving = true,
            speedMetersPerSecond = 8f
        )
        seedBaseline(detector, staleGpsState, startMillis = 50_000L)
        detector.onAccelerometerSample(
            RawAccelerometerSample(0f, 0f, 9.81f + 15.0f, 50_200L),
            rideSessionId = "ride_1",
            rideState = staleGpsState
        )
        val event = detector.flushPending(50_600L, "ride_1", staleGpsState).single()

        assertTrue(event.confidenceLevel != RoadConditionConfidence.HIGH)
        assertNull(event.latitude)
        assertNull(event.longitude)
    }

    @Test
    fun `12 poor gps accuracy or unavailable gps reduces confidence without crashing`() {
        val detector = RoadConditionDetector()
        val poorGpsState = ridingState(
            fixTimestampMillis = 10_150L,
            accuracyMeters = 85f,
            isMoving = true,
            speedMetersPerSecond = 0.5f,
            gpsStatus = GpsTrackingStatus.UNAVAILABLE
        )
        seedBaseline(detector, poorGpsState, startMillis = 10_000L)
        detector.onAccelerometerSample(
            RawAccelerometerSample(0f, 0f, 9.81f + 15.0f, 10_200L),
            rideSessionId = "ride_1",
            rideState = poorGpsState
        )
        val event = detector.flushPending(10_600L, "ride_1", poorGpsState).single()

        assertEquals(RoadConditionConfidence.LOW, event.confidenceLevel)
        assertNull(event.latitude)
        assertNull(event.longitude)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `13 events are not generated outside an active ride and sensor stays unregistered`() = runTest(UnconfinedTestDispatcher()) {
        val sensorSource = FakeAccelerometerSensorSource()
        val rideManager = RideTrackingManager() // inactive
        val repo = LocalRoadConditionRepository()
        val monitor = RoadConditionMonitor(
            sensorSource = sensorSource,
            rideTrackingManager = rideManager,
            preferencesRepository = InMemoryRoadConditionPreferencesRepository(),
            roadConditionRepository = repo,
            scope = backgroundScope
        )
        advanceUntilIdle()

        assertFalse(monitor.monitorState.value.isActivelyMonitoring)
        assertEquals(0, sensorSource.registerCalls)
        assertFalse(sensorSource.isCurrentlyRegistered)

        // Direct detector call with inactive ride must return empty too.
        val detector = RoadConditionDetector()
        val events = detector.onAccelerometerSample(
            RawAccelerometerSample(0f, 0f, 28f, 10_000L),
            rideSessionId = "ride_1",
            rideState = ridingState(isRideActive = false)
        )
        assertTrue(events.isEmpty())
    }

    @Test
    fun `14 ending a ride clears temporary detector state before next ride`() {
        val detector = RoadConditionDetector()
        val state = ridingState(fixTimestampMillis = 10_000L)
        seedBaseline(detector, state, startMillis = 10_000L)

        // Start a cluster in ride_1, then end ride without flushing
        detector.onAccelerometerSample(RawAccelerometerSample(0f, 0f, 9.81f + 15.0f, 10_200L), "ride_1", state)
        detector.reset()

        // Starting ride_2 must not emit leftovers from ride_1 even on flush
        val leftover = detector.flushPending(20_000L, "ride_2", state)
        assertTrue(leftover.isEmpty())
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `15 missing accelerometer hardware is handled gracefully`() = runTest(UnconfinedTestDispatcher()) {
        val missingSensor = FakeAccelerometerSensorSource(hardwareAvailable = false)
        val rideManager = RideTrackingManager()
        val monitor = RoadConditionMonitor(
            sensorSource = missingSensor,
            rideTrackingManager = rideManager,
            preferencesRepository = InMemoryRoadConditionPreferencesRepository(),
            roadConditionRepository = LocalRoadConditionRepository(),
            scope = backgroundScope
        )
        advanceUntilIdle()

        rideManager.beginRideSession()
        monitor.onRideStarted()
        advanceUntilIdle()

        assertFalse(monitor.monitorState.value.isSensorAvailable)
        assertFalse(monitor.monitorState.value.isActivelyMonitoring)
        assertTrue(monitor.monitorState.value.statusMessage.contains("not available", ignoreCase = true))
        assertEquals(0, missingSensor.registerCalls)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `16 disabling monitoring unregisters sensor immediately and stops event detection`() = runTest(UnconfinedTestDispatcher()) {
        val sensor = FakeAccelerometerSensorSource()
        val rideManager = RideTrackingManager()
        val prefs = InMemoryRoadConditionPreferencesRepository()
        val repo = LocalRoadConditionRepository()
        var wallClock = 10_000L
        val monitor = RoadConditionMonitor(
            sensorSource = sensor,
            rideTrackingManager = rideManager,
            preferencesRepository = prefs,
            roadConditionRepository = repo,
            scope = backgroundScope,
            nowMillisProvider = { wallClock }
        )

        rideManager.beginRideSession()
        val baseNanos = 20_000_000_000L
        rideManager.onLocationSample(
            RawLocationSample(12.9716, 77.5946, 8f, 8f, 10_000L, baseNanos),
            baseNanos,
            10_000L
        )
        advanceUntilIdle()

        assertTrue(sensor.isCurrentlyRegistered)
        assertTrue(monitor.monitorState.value.isActivelyMonitoring)

        // Disabling setting immediately unregisters sensor listener
        prefs.setMonitoringEnabled(false)
        advanceUntilIdle()

        assertFalse(sensor.isCurrentlyRegistered)
        assertFalse(monitor.monitorState.value.isActivelyMonitoring)

        // Any emitted sample while disabled is ignored
        sensor.emit(RawAccelerometerSample(0f, 0f, 30f, 10_200L))
        advanceTimeBy(500L)
        advanceUntilIdle()
        assertEquals(0, repo.rideSummary.value.currentRideEventCount)

        // Re-enabling registers sensor once and stops cleanly on ride end without duplicate unregister
        prefs.setMonitoringEnabled(true)
        advanceUntilIdle()
        assertTrue(sensor.isCurrentlyRegistered)

        for (i in 0..3) {
            sensor.emit(RawAccelerometerSample(0f, 0f, 9.81f, 11_000L + i * 20L))
        }
        sensor.emit(RawAccelerometerSample(0f, 0f, 9.81f + 16.0f, 11_200L))
        advanceTimeBy(500L)
        advanceUntilIdle()
        assertEquals(1, repo.rideSummary.value.currentRideEventCount)

        rideManager.endRideSession()
        advanceUntilIdle()
        assertFalse(sensor.isCurrentlyRegistered)
        assertFalse(monitor.monitorState.value.isActivelyMonitoring)
    }

    @Test
    fun `17 event repository deduplicates tight bursts enforces memory cap and shared prefs persist`() {
        val repo = LocalRoadConditionRepository(
            maxEventsInMemory = 3,
            duplicateMergeWindowMillis = 1_000L
        )
        repo.startRideSession("ride_A")

        fun evt(id: String, ts: Long, mag: Float, sev: RoadConditionSeverity) = RoadConditionEvent(
            id = id,
            rideSessionId = "ride_A",
            timestampMillis = ts,
            latitude = 12.9716,
            longitude = 77.5946,
            eventType = RoadConditionEventType.POSSIBLE_IMPACT,
            peakLinearAccelerationMps2 = mag,
            severity = sev,
            confidenceLevel = RoadConditionConfidence.HIGH,
            confidenceScore = 0.9f,
            gpsAccuracyMeters = 8f,
            speedMetersPerSecond = 8f
        )

        // Two impacts within 500ms merge into one entry preserving higher magnitude & severity
        repo.recordEvents(listOf(evt("e1", 1_000L, 10f, RoadConditionSeverity.LOW)))
        repo.recordEvents(listOf(evt("e2", 1_500L, 19f, RoadConditionSeverity.HIGH)))
        assertEquals(1, repo.rideSummary.value.currentRideEventCount)
        assertEquals(RoadConditionSeverity.HIGH, repo.rideSummary.value.latestEvent?.severity)
        assertEquals(2, repo.rideSummary.value.latestEvent?.clusteredSampleCount)

        // Add distinct spaced impacts exceeding maxEventsInMemory = 3 -> caps oldest entry
        repo.recordEvents(
            listOf(
                evt("e3", 5_000L, 11f, RoadConditionSeverity.LOW),
                evt("e4", 10_000L, 12f, RoadConditionSeverity.MEDIUM),
                evt("e5", 15_000L, 13f, RoadConditionSeverity.MEDIUM)
            )
        )
        assertEquals(3, repo.getEventsForCurrentRide().size)
        assertEquals(listOf("e3", "e4", "e5"), repo.getEventsForCurrentRide().map { it.id })

        // Verify SharedPreferencesRoadConditionRepository persistence
        val sharedPrefs = InMemorySharedPreferences()
        val fakeContext: Context = object : ContextWrapper(null) {
            override fun getApplicationContext(): Context = this
            override fun getSharedPreferences(name: String?, mode: Int): SharedPreferences = sharedPrefs
        }
        val prefRepo1 = SharedPreferencesRoadConditionRepository(fakeContext)
        assertTrue(prefRepo1.preferences.value.monitoringEnabled)
        prefRepo1.setMonitoringEnabled(false)

        val prefRepo2 = SharedPreferencesRoadConditionRepository(fakeContext)
        assertFalse(prefRepo2.preferences.value.monitoringEnabled)
    }
}
