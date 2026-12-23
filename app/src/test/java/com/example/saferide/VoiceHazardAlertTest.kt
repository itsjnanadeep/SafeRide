package com.example.saferide

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import com.example.saferide.data.model.AcceptedLocationFix
import com.example.saferide.data.model.ForwardHazardDetection
import com.example.saferide.data.model.GpsTrackingStatus
import com.example.saferide.data.model.HazardDetectionEvaluation
import com.example.saferide.data.model.HazardDetectionPriority
import com.example.saferide.data.model.HazardSeverity
import com.example.saferide.data.model.HazardStatus
import com.example.saferide.data.model.RawLocationSample
import com.example.saferide.data.model.RideTrackingUiState
import com.example.saferide.data.model.RoadHazard
import com.example.saferide.data.model.SpeechEngineStatus
import com.example.saferide.data.model.SpeechRatePreset
import com.example.saferide.data.model.SpeechRequest
import com.example.saferide.data.model.TravelDirectionState
import com.example.saferide.data.repository.InMemoryVoiceAlertPreferencesRepository
import com.example.saferide.data.repository.LocalHazardRepository
import com.example.saferide.data.repository.RideTrackingManager
import com.example.saferide.data.repository.SharedPreferencesVoiceAlertRepository
import com.example.saferide.domain.HazardVoiceAlertCoordinator
import com.example.saferide.service.ActiveRideAlertController
import com.example.saferide.service.SpeechEngine
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.StringReader

class VoiceHazardAlertTest {

    private class FakeSpeechEngine(
        private val autoCompleteOnSpeak: Boolean = true,
        private val failInitialize: Boolean = false
    ) : SpeechEngine {
        private val _status = MutableStateFlow(SpeechEngineStatus.UNINITIALIZED)
        override val status: StateFlow<SpeechEngineStatus> = _status.asStateFlow()

        val spokenRequests = mutableListOf<SpeechRequest>()
        var initializeCalls = 0
        var stopAndClearCalls = 0
        var shutdownCalls = 0

        private var activeCallback: Pair<String, (String) -> Unit>? = null

        override fun initialize() {
            initializeCalls++
            _status.value = if (failInitialize) {
                SpeechEngineStatus.FAILED
            } else {
                SpeechEngineStatus.READY
            }
        }

        override fun speak(
            request: SpeechRequest,
            onDone: (utteranceId: String) -> Unit,
            onError: (utteranceId: String) -> Unit
        ): Boolean {
            if (_status.value != SpeechEngineStatus.READY) return false
            spokenRequests.add(request)
            if (autoCompleteOnSpeak) {
                onDone(request.utteranceId)
            } else {
                activeCallback = request.utteranceId to onDone
            }
            return true
        }

        fun completeActiveUtterance() {
            val (id, callback) = activeCallback ?: return
            activeCallback = null
            callback(id)
        }

        override fun stopAndClear() {
            stopAndClearCalls++
            activeCallback = null
        }

        override fun shutdown() {
            shutdownCalls++
            activeCallback = null
            _status.value = SpeechEngineStatus.UNINITIALIZED
        }
    }

    private class InMemorySharedPreferences : SharedPreferences {
        private val values = mutableMapOf<String, Any?>()

        override fun getAll(): MutableMap<String, *> = values.toMutableMap()
        override fun getString(key: String?, defValue: String?): String? =
            (values[key] as? String) ?: defValue
        override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? =
            defValues
        override fun getInt(key: String?, defValue: Int): Int = (values[key] as? Int) ?: defValue
        override fun getLong(key: String?, defValue: Long): Long = (values[key] as? Long) ?: defValue
        override fun getFloat(key: String?, defValue: Float): Float = (values[key] as? Float) ?: defValue
        override fun getBoolean(key: String?, defValue: Boolean): Boolean =
            (values[key] as? Boolean) ?: defValue
        override fun contains(key: String?): Boolean = values.containsKey(key)
        override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
        override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit

        override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
            private val pending = mutableMapOf<String, Any?>()
            private var clearAll = false

            override fun putString(key: String?, value: String?): SharedPreferences.Editor {
                if (key != null) pending[key] = value
                return this
            }

            override fun putStringSet(key: String?, valuesSet: MutableSet<String>?): SharedPreferences.Editor = this
            override fun putInt(key: String?, value: Int): SharedPreferences.Editor {
                if (key != null) pending[key] = value
                return this
            }

            override fun putLong(key: String?, value: Long): SharedPreferences.Editor {
                if (key != null) pending[key] = value
                return this
            }

            override fun putFloat(key: String?, value: Float): SharedPreferences.Editor {
                if (key != null) pending[key] = value
                return this
            }

            override fun putBoolean(key: String?, value: Boolean): SharedPreferences.Editor {
                if (key != null) pending[key] = value
                return this
            }

            override fun remove(key: String?): SharedPreferences.Editor {
                if (key != null) pending[key] = null
                return this
            }

            override fun clear(): SharedPreferences.Editor {
                clearAll = true
                return this
            }

            override fun commit(): Boolean {
                apply()
                return true
            }

            override fun apply() {
                if (clearAll) values.clear()
                pending.forEach { (k, v) ->
                    if (v == null) values.remove(k) else values[k] = v
                }
            }
        }
    }

    private fun testHazard(
        id: String,
        lat: Double = 12.9718,
        lon: Double = 77.5900,
        status: HazardStatus = HazardStatus.OPEN,
        verifiedRepair: Boolean = false,
        severity: HazardSeverity = HazardSeverity.HIGH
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
        area = "MG Road",
        source = "UnitTest",
        beforePhotoUrl = null,
        afterPhotoUrl = null,
        repairPage = null
    )

    private fun activeRideState(
        lat: Double = 12.9700,
        lon: Double = 77.5900,
        isMoving: Boolean = true,
        directionReliable: Boolean = true,
        bearingDegrees: Double? = 0.0,
        isRideActive: Boolean = true,
        gpsStatus: GpsTrackingStatus = GpsTrackingStatus.ACTIVE
    ) = RideTrackingUiState(
        isRideActive = isRideActive,
        gpsStatus = gpsStatus,
        latestFix = AcceptedLocationFix(
            latitude = lat,
            longitude = lon,
            accuracyMeters = 8f,
            timestampMillis = 10_000L,
            isMoving = isMoving
        ),
        travelDirection = TravelDirectionState(
            bearingDegrees = bearingDegrees,
            isReliable = directionReliable
        )
    )

    private fun forwardDetection(
        hazard: RoadHazard,
        distanceMeters: Float,
        bearingFromRiderDegrees: Double = 0.0,
        angularOffsetDegrees: Double = 5.0
    ) = ForwardHazardDetection(
        hazard = hazard,
        distanceMeters = distanceMeters,
        bearingFromRiderDegrees = bearingFromRiderDegrees,
        angularOffsetDegrees = angularOffsetDegrees,
        priority = if (hazard.severity == HazardSeverity.HIGH) {
            HazardDetectionPriority.HIGH
        } else {
            HazardDetectionPriority.STANDARD
        },
        isNewDetection = true
    )

    private fun evaluationWith(
        detections: List<ForwardHazardDetection>,
        directionReliable: Boolean = true,
        bearingDegrees: Double? = 0.0
    ) = HazardDetectionEvaluation(
        directionState = TravelDirectionState(
            bearingDegrees = bearingDegrees,
            isReliable = directionReliable
        ),
        aheadHazards = detections,
        newlyDetectedAheadHazards = detections,
        prioritizedHighSeverityHazard = detections.firstOrNull {
            it.hazard.severity == HazardSeverity.HIGH
        }
    )

    @Test
    fun `advance warning speaks actual calculated distance around 200m with severity`() {
        val fakeSpeech = FakeSpeechEngine()
        val coordinator = HazardVoiceAlertCoordinator(
            speechEngine = fakeSpeech,
            preferencesRepository = InMemoryVoiceAlertPreferencesRepository(),
            elapsedMillisProvider = { 1_000L }
        )

        coordinator.onRideStarted()
        val hazard = testHazard("H_ADV", severity = HazardSeverity.HIGH)
        coordinator.onDetectionUpdate(
            rideState = activeRideState(),
            evaluation = evaluationWith(listOf(forwardDetection(hazard, distanceMeters = 186.4f)))
        )

        assertEquals(1, fakeSpeech.spokenRequests.size)
        assertEquals(
            "Road hazard ahead in approximately 186 metres. High severity.",
            fakeSpeech.spokenRequests.single().text
        )
    }

    @Test
    fun `close warning speaks caution with actual calculated distance around 75m`() {
        val fakeSpeech = FakeSpeechEngine()
        val coordinator = HazardVoiceAlertCoordinator(
            speechEngine = fakeSpeech,
            preferencesRepository = InMemoryVoiceAlertPreferencesRepository(),
            elapsedMillisProvider = { 1_000L }
        )

        coordinator.onRideStarted()
        val hazard = testHazard("H_CLOSE", severity = HazardSeverity.MEDIUM)
        coordinator.onDetectionUpdate(
            rideState = activeRideState(),
            evaluation = evaluationWith(listOf(forwardDetection(hazard, distanceMeters = 62.2f)))
        )

        assertEquals(1, fakeSpeech.spokenRequests.size)
        assertEquals(
            "Caution. Road hazard ahead in approximately 62 metres.",
            fakeSpeech.spokenRequests.single().text
        )
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `no voice warning is triggered for hazards outside forward corridor`() = runTest(UnconfinedTestDispatcher()) {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val csv = """
            id,city,latitude,longitude,status,verified_repair,severity,reported_on,repaired_on,repair_authority,area,source,before_photo_url,after_photo_url,repair_page
            SIDE_EAST,Bengaluru,12.97000,77.59120,open,no,high,2026-01-01,,,Side Street,,,,
            BEHIND_SOUTH,Bengaluru,12.96900,77.59000,open,no,high,2026-01-01,,,Behind Road,,,,
        """.trimIndent()

        val fakeSpeech = FakeSpeechEngine()
        val rideManager = RideTrackingManager()
        val controller = ActiveRideAlertController(
            rideTrackingManager = rideManager,
            hazardRepository = LocalHazardRepository(
                readerProvider = { StringReader(csv) },
                ioDispatcher = dispatcher
            ),
            preferencesRepository = InMemoryVoiceAlertPreferencesRepository(),
            speechEngine = fakeSpeech,
            scope = backgroundScope
        )
        advanceUntilIdle()

        rideManager.beginRideSession()
        controller.onRideStarted()
        val baseNanos = 10_000_000_000L
        rideManager.onLocationSample(
            RawLocationSample(12.96950, 77.59000, 8f, 6f, 1_000L, baseNanos),
            baseNanos,
            1_000L
        )
        rideManager.onLocationSample(
            RawLocationSample(12.97000, 77.59000, 8f, 7f, 5_000L, baseNanos + 4_000_000_000L),
            baseNanos + 4_000_000_000L,
            5_000L
        )
        advanceUntilIdle()

        assertTrue(rideManager.uiState.value.travelDirection.isReliable)
        assertTrue(controller.hazardDetectionEvaluation.value.directionState.isReliable)
        assertTrue(controller.hazardDetectionEvaluation.value.aheadHazards.isEmpty())
        assertEquals(2, controller.hazardDetectionEvaluation.value.nearbyOutsideCorridorHazards.size)
        assertTrue(fakeSpeech.spokenRequests.isEmpty())
    }

    @Test
    fun `no voice warning is triggered for fixed hazards even when in forward path`() {
        val fakeSpeech = FakeSpeechEngine()
        val coordinator = HazardVoiceAlertCoordinator(
            speechEngine = fakeSpeech,
            preferencesRepository = InMemoryVoiceAlertPreferencesRepository()
        )
        coordinator.onRideStarted()

        val fixedVerified = testHazard("FIXED_1", status = HazardStatus.FIXED, verifiedRepair = true)
        val fixedUnverified = testHazard("FIXED_2", status = HazardStatus.FIXED, verifiedRepair = false)
        coordinator.onDetectionUpdate(
            rideState = activeRideState(),
            evaluation = evaluationWith(
                listOf(
                    forwardDetection(fixedVerified, 60f),
                    forwardDetection(fixedUnverified, 150f)
                )
            )
        )

        assertTrue(fakeSpeech.spokenRequests.isEmpty())
    }

    @Test
    fun `no warning when travel direction is unreliable or rider is stationary`() {
        val fakeSpeech = FakeSpeechEngine()
        val coordinator = HazardVoiceAlertCoordinator(
            speechEngine = fakeSpeech,
            preferencesRepository = InMemoryVoiceAlertPreferencesRepository()
        )
        coordinator.onRideStarted()
        val hazard = testHazard("H_DIR")

        coordinator.onDetectionUpdate(
            rideState = activeRideState(directionReliable = false, bearingDegrees = null),
            evaluation = evaluationWith(listOf(forwardDetection(hazard, 100f)), directionReliable = false)
        )
        coordinator.onDetectionUpdate(
            rideState = activeRideState(isMoving = false, directionReliable = true),
            evaluation = evaluationWith(listOf(forwardDetection(hazard, 100f)), directionReliable = true)
        )

        assertTrue(fakeSpeech.spokenRequests.isEmpty())
    }

    @Test
    fun `no warning when ride is inactive`() {
        val fakeSpeech = FakeSpeechEngine()
        val coordinator = HazardVoiceAlertCoordinator(
            speechEngine = fakeSpeech,
            preferencesRepository = InMemoryVoiceAlertPreferencesRepository()
        )

        coordinator.onDetectionUpdate(
            rideState = activeRideState(isRideActive = false, gpsStatus = GpsTrackingStatus.INACTIVE),
            evaluation = evaluationWith(listOf(forwardDetection(testHazard("H_INACTIVE"), 100f)))
        )

        assertTrue(fakeSpeech.spokenRequests.isEmpty())
        assertEquals(0, fakeSpeech.initializeCalls)
    }

    @Test
    fun `repeated gps updates do not duplicate advance announcements`() {
        val fakeSpeech = FakeSpeechEngine()
        var nowMs = 1_000L
        val coordinator = HazardVoiceAlertCoordinator(
            speechEngine = fakeSpeech,
            preferencesRepository = InMemoryVoiceAlertPreferencesRepository(),
            elapsedMillisProvider = { nowMs },
            cooldownMillis = 0L
        )
        coordinator.onRideStarted()
        val hazard = testHazard("H_ADV_DUP", severity = HazardSeverity.HIGH)

        listOf(195f, 175f, 130f, 82f).forEach { dist ->
            nowMs += 4_000L
            coordinator.onDetectionUpdate(
                activeRideState(),
                evaluationWith(listOf(forwardDetection(hazard, dist)))
            )
        }

        assertEquals(1, fakeSpeech.spokenRequests.size)
        assertTrue(fakeSpeech.spokenRequests[0].text.contains("195 metres"))
    }

    @Test
    fun `close warning triggers once and resists distance fluctuations back across 75m`() {
        val fakeSpeech = FakeSpeechEngine()
        var nowMs = 1_000L
        val coordinator = HazardVoiceAlertCoordinator(
            speechEngine = fakeSpeech,
            preferencesRepository = InMemoryVoiceAlertPreferencesRepository(),
            elapsedMillisProvider = { nowMs },
            cooldownMillis = 0L
        )
        coordinator.onRideStarted()
        val hazard = testHazard("H_CLOSE_JITTER", severity = HazardSeverity.MEDIUM)

        // First detection happens inside close threshold (72 m), then GPS fluctuates out to 82 m and back in.
        listOf(72f, 82f, 65f, 40f).forEach { dist ->
            nowMs += 4_000L
            coordinator.onDetectionUpdate(
                activeRideState(),
                evaluationWith(listOf(forwardDetection(hazard, dist)))
            )
        }

        assertEquals(1, fakeSpeech.spokenRequests.size)
        assertEquals(
            "Caution. Road hazard ahead in approximately 72 metres.",
            fakeSpeech.spokenRequests.single().text
        )
    }

    @Test
    fun `advance and close warnings each trigger once per approach and re-arm after moving away`() {
        val fakeSpeech = FakeSpeechEngine()
        var nowMs = 1_000L
        val coordinator = HazardVoiceAlertCoordinator(
            speechEngine = fakeSpeech,
            preferencesRepository = InMemoryVoiceAlertPreferencesRepository(),
            elapsedMillisProvider = { nowMs },
            rearmDistanceMeters = 450f,
            cooldownMillis = 1_000L
        )
        coordinator.onRideStarted()
        val hazard = testHazard("H_REARM", lat = 12.9720, lon = 77.5900, severity = HazardSeverity.HIGH)

        // Approach 1: Advance (180 m) -> Close (65 m)
        coordinator.onDetectionUpdate(
            activeRideState(lat = 12.97038, lon = 77.5900),
            evaluationWith(listOf(forwardDetection(hazard, 180f)))
        )
        nowMs += 2_000L
        coordinator.onDetectionUpdate(
            activeRideState(lat = 12.97141, lon = 77.5900),
            evaluationWith(listOf(forwardDetection(hazard, 65f)))
        )
        assertEquals(2, fakeSpeech.spokenRequests.size)

        // Moving 300 m away (< 450 m re-arm radius) keeps warning suppressed on return.
        nowMs += 5_000L
        coordinator.onDetectionUpdate(
            activeRideState(lat = 12.96930, lon = 77.5900),
            evaluationWith(emptyList())
        )
        nowMs += 5_000L
        coordinator.onDetectionUpdate(
            activeRideState(lat = 12.97038, lon = 77.5900),
            evaluationWith(listOf(forwardDetection(hazard, 180f)))
        )
        assertEquals(2, fakeSpeech.spokenRequests.size)

        // Moving > 550 m away re-arms hazard so next approach speaks again.
        nowMs += 5_000L
        coordinator.onDetectionUpdate(
            activeRideState(lat = 12.96650, lon = 77.5900),
            evaluationWith(emptyList())
        )
        nowMs += 5_000L
        coordinator.onDetectionUpdate(
            activeRideState(lat = 12.97038, lon = 77.5900),
            evaluationWith(listOf(forwardDetection(hazard, 180f)))
        )
        assertEquals(3, fakeSpeech.spokenRequests.size)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `high severity hazard is prioritised ahead of lower severity hazards at same stage`() = runTest {
        val fakeSpeech = FakeSpeechEngine(autoCompleteOnSpeak = false)
        var nowMs = 10_000L
        val coordinator = HazardVoiceAlertCoordinator(
            speechEngine = fakeSpeech,
            preferencesRepository = InMemoryVoiceAlertPreferencesRepository(),
            coroutineScope = backgroundScope,
            elapsedMillisProvider = { nowMs },
            cooldownMillis = 1_000L
        )
        coordinator.onRideStarted()
        advanceUntilIdle()

        val lowCloser = testHazard("LOW_150", severity = HazardSeverity.LOW)
        val highFarther = testHazard("HIGH_195", severity = HazardSeverity.HIGH)
        val mediumMid = testHazard("MED_170", severity = HazardSeverity.MEDIUM)

        coordinator.onDetectionUpdate(
            activeRideState(),
            evaluationWith(
                listOf(
                    forwardDetection(lowCloser, 150f),
                    forwardDetection(mediumMid, 170f),
                    forwardDetection(highFarther, 195f)
                )
            )
        )

        assertEquals(1, fakeSpeech.spokenRequests.size)
        assertEquals(
            "Road hazard ahead in approximately 195 metres. High severity.",
            fakeSpeech.spokenRequests[0].text
        )

        fakeSpeech.completeActiveUtterance()
        nowMs += 1_500L
        advanceTimeBy(1_500L)
        assertEquals(2, fakeSpeech.spokenRequests.size)
        assertEquals(
            "Road hazard ahead in approximately 170 metres. Medium severity.",
            fakeSpeech.spokenRequests[1].text
        )
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `cooldown prevents rapid-fire speech and dispatches next queued alert only after cooldown`() = runTest {
        val fakeSpeech = FakeSpeechEngine(autoCompleteOnSpeak = false)
        var nowMs = 5_000L
        val coordinator = HazardVoiceAlertCoordinator(
            speechEngine = fakeSpeech,
            preferencesRepository = InMemoryVoiceAlertPreferencesRepository(),
            coroutineScope = backgroundScope,
            elapsedMillisProvider = { nowMs },
            cooldownMillis = 4_000L
        )
        coordinator.onRideStarted()
        advanceUntilIdle()

        val firstHazard = testHazard("H_1", severity = HazardSeverity.HIGH)
        val secondHazard = testHazard("H_2", severity = HazardSeverity.MEDIUM)
        coordinator.onDetectionUpdate(
            activeRideState(),
            evaluationWith(
                listOf(
                    forwardDetection(firstHazard, 180f),
                    forwardDetection(secondHazard, 190f)
                )
            )
        )
        assertEquals(1, fakeSpeech.spokenRequests.size)

        fakeSpeech.completeActiveUtterance()
        // At 2000ms (< 4000ms cooldown), second announcement must still wait.
        nowMs += 2_000L
        advanceTimeBy(2_000L)
        assertEquals(1, fakeSpeech.spokenRequests.size)

        // Past 4000ms cooldown, queued announcement plays.
        nowMs += 2_500L
        advanceTimeBy(2_500L)
        assertEquals(2, fakeSpeech.spokenRequests.size)
        assertTrue(fakeSpeech.spokenRequests[1].text.contains("190 metres"))
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `multiple nearby hazards prioritize close alerts over advance and cap queue against flooding`() = runTest {
        val fakeSpeech = FakeSpeechEngine(autoCompleteOnSpeak = false)
        var nowMs = 10_000L
        val coordinator = HazardVoiceAlertCoordinator(
            speechEngine = fakeSpeech,
            preferencesRepository = InMemoryVoiceAlertPreferencesRepository(),
            coroutineScope = backgroundScope,
            elapsedMillisProvider = { nowMs },
            cooldownMillis = 4_000L,
            maxQueueSize = 2
        )
        coordinator.onRideStarted()
        advanceUntilIdle()

        val adv1 = testHazard("ADV_1", severity = HazardSeverity.HIGH)
        val adv2 = testHazard("ADV_2", severity = HazardSeverity.MEDIUM)
        val adv3 = testHazard("ADV_3", severity = HazardSeverity.LOW)
        val closeDuringCooldown = testHazard("CLOSE_NEW", severity = HazardSeverity.MEDIUM)

        coordinator.onDetectionUpdate(
            activeRideState(),
            evaluationWith(
                listOf(
                    forwardDetection(adv1, 185f),
                    forwardDetection(adv2, 160f),
                    forwardDetection(adv3, 140f)
                )
            )
        )
        // ADV_1 speaking immediately; pending queue bounded at maxQueueSize = 2.
        assertEquals(1, fakeSpeech.spokenRequests.size)
        assertEquals(2, coordinator.snapshot.value.pendingQueueCount)

        fakeSpeech.completeActiveUtterance()
        // New close warning enters during cooldown and jumps ahead of queued advance alerts.
        nowMs += 500L
        coordinator.onDetectionUpdate(
            activeRideState(),
            evaluationWith(
                listOf(
                    forwardDetection(closeDuringCooldown, 55f),
                    forwardDetection(adv2, 150f),
                    forwardDetection(adv3, 130f)
                )
            )
        )
        nowMs += 4_000L
        advanceTimeBy(4_001L)

        assertEquals(2, fakeSpeech.spokenRequests.size)
        assertEquals(
            "Caution. Road hazard ahead in approximately 55 metres.",
            fakeSpeech.spokenRequests[1].text
        )
    }

    @Test
    fun `alert state resets cleanly when starting a new ride`() {
        val fakeSpeech = FakeSpeechEngine()
        var nowMs = 1_000L
        val coordinator = HazardVoiceAlertCoordinator(
            speechEngine = fakeSpeech,
            preferencesRepository = InMemoryVoiceAlertPreferencesRepository(),
            elapsedMillisProvider = { nowMs }
        )
        val hazard = testHazard("H_RESET", severity = HazardSeverity.HIGH)

        coordinator.onRideStarted()
        coordinator.onDetectionUpdate(
            activeRideState(),
            evaluationWith(listOf(forwardDetection(hazard, 180f)))
        )
        assertEquals(1, fakeSpeech.spokenRequests.size)

        coordinator.onRideEnded()
        coordinator.onRideStarted()
        nowMs += 10_000L
        coordinator.onDetectionUpdate(
            activeRideState(),
            evaluationWith(listOf(forwardDetection(hazard, 180f)))
        )

        assertEquals(2, fakeSpeech.spokenRequests.size)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `queued and active announcements are cleared immediately when a ride ends`() = runTest {
        val fakeSpeech = FakeSpeechEngine(autoCompleteOnSpeak = false)
        var nowMs = 1_000L
        val coordinator = HazardVoiceAlertCoordinator(
            speechEngine = fakeSpeech,
            preferencesRepository = InMemoryVoiceAlertPreferencesRepository(),
            coroutineScope = backgroundScope,
            elapsedMillisProvider = { nowMs },
            cooldownMillis = 4_000L
        )
        val hazardA = testHazard("H_A", severity = HazardSeverity.HIGH)
        val hazardB = testHazard("H_B", severity = HazardSeverity.MEDIUM)

        coordinator.onRideStarted()
        advanceUntilIdle()
        coordinator.onDetectionUpdate(
            activeRideState(),
            evaluationWith(
                listOf(
                    forwardDetection(hazardA, 180f),
                    forwardDetection(hazardB, 190f)
                )
            )
        )
        assertEquals(1, fakeSpeech.spokenRequests.size)
        assertEquals(1, coordinator.snapshot.value.pendingQueueCount)

        coordinator.onRideEnded()
        assertEquals(0, coordinator.snapshot.value.pendingQueueCount)
        assertNull(coordinator.snapshot.value.currentlySpeakingHazardId)
        assertTrue(fakeSpeech.stopAndClearCalls >= 1)
        assertEquals(1, fakeSpeech.shutdownCalls)

        // Advancing past cooldown after ride ends must NOT speak hazardB.
        nowMs += 10_000L
        advanceTimeBy(10_000L)
        assertEquals(1, fakeSpeech.spokenRequests.size)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `disabling voice alerts keeps visual hazard detection active while muting audio`() = runTest(UnconfinedTestDispatcher()) {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val csv = """
            id,city,latitude,longitude,status,verified_repair,severity,reported_on,repaired_on,repair_authority,area,source,before_photo_url,after_photo_url,repair_page
            N_HIGH,Bengaluru,12.97140,77.59000,open,no,high,2026-01-01,,,Brigade Road,,,,
        """.trimIndent()
        val prefsRepo = InMemoryVoiceAlertPreferencesRepository()
        prefsRepo.setVoiceAlertsEnabled(false)

        val fakeSpeech = FakeSpeechEngine()
        val rideManager = RideTrackingManager()
        val controller = ActiveRideAlertController(
            rideTrackingManager = rideManager,
            hazardRepository = LocalHazardRepository(
                readerProvider = { StringReader(csv) },
                ioDispatcher = dispatcher
            ),
            preferencesRepository = prefsRepo,
            speechEngine = fakeSpeech,
            scope = backgroundScope
        )
        advanceUntilIdle()

        rideManager.beginRideSession()
        controller.onRideStarted()
        val baseNanos = 30_000_000_000L
        rideManager.onLocationSample(
            RawLocationSample(12.96950, 77.59000, 8f, 6f, 1_000L, baseNanos),
            baseNanos,
            1_000L
        )
        rideManager.onLocationSample(
            RawLocationSample(12.97000, 77.59000, 8f, 7f, 5_000L, baseNanos + 4_000_000_000L),
            baseNanos + 4_000_000_000L,
            5_000L
        )
        advanceUntilIdle()

        assertEquals(listOf("N_HIGH"), controller.hazardDetectionEvaluation.value.aheadHazards.map { it.hazard.id })
        assertTrue(fakeSpeech.spokenRequests.isEmpty())

        prefsRepo.setSpeechRatePreset(SpeechRatePreset.FAST)
        prefsRepo.setVoiceAlertsEnabled(true)
        advanceUntilIdle()
        rideManager.onLocationSample(
            RawLocationSample(12.97080, 77.59000, 8f, 7f, 9_000L, baseNanos + 8_000_000_000L),
            baseNanos + 8_000_000_000L,
            9_000L
        )
        advanceUntilIdle()

        assertEquals(1, fakeSpeech.spokenRequests.size)
        assertEquals(SpeechRatePreset.FAST.rate, fakeSpeech.spokenRequests.single().speechRate, 0.001f)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `stale queued announcement is pruned if hazard leaves forward corridor before cooldown ends`() = runTest {
        val fakeSpeech = FakeSpeechEngine(autoCompleteOnSpeak = false)
        var nowMs = 1_000L
        val coordinator = HazardVoiceAlertCoordinator(
            speechEngine = fakeSpeech,
            preferencesRepository = InMemoryVoiceAlertPreferencesRepository(),
            coroutineScope = backgroundScope,
            elapsedMillisProvider = { nowMs },
            cooldownMillis = 4_000L
        )
        val hazardFirst = testHazard("H_FIRST", severity = HazardSeverity.HIGH)
        val hazardPassed = testHazard("H_PASSED", severity = HazardSeverity.LOW)

        coordinator.onRideStarted()
        advanceUntilIdle()
        coordinator.onDetectionUpdate(
            activeRideState(),
            evaluationWith(
                listOf(
                    forwardDetection(hazardFirst, 180f),
                    forwardDetection(hazardPassed, 190f)
                )
            )
        )
        assertEquals(1, coordinator.snapshot.value.pendingQueueCount)

        fakeSpeech.completeActiveUtterance()
        // Rider passes hazardPassed so it is no longer ahead in corridor
        coordinator.onDetectionUpdate(activeRideState(), evaluationWith(emptyList()))
        assertEquals(0, coordinator.snapshot.value.pendingQueueCount)

        nowMs += 5_000L
        advanceTimeBy(5_000L)
        assertEquals(1, fakeSpeech.spokenRequests.size)
    }

    @Test
    fun `tts initialization failure is handled safely without crashing ride alerts`() {
        val failingSpeech = FakeSpeechEngine(failInitialize = true)
        val coordinator = HazardVoiceAlertCoordinator(
            speechEngine = failingSpeech,
            preferencesRepository = InMemoryVoiceAlertPreferencesRepository()
        )
        coordinator.onRideStarted()
        coordinator.onDetectionUpdate(
            activeRideState(),
            evaluationWith(listOf(forwardDetection(testHazard("H_FAIL"), 150f)))
        )

        assertEquals(SpeechEngineStatus.FAILED, failingSpeech.status.value)
        assertTrue(failingSpeech.spokenRequests.isEmpty())
        coordinator.onRideEnded()
        assertEquals(0, coordinator.snapshot.value.pendingQueueCount)
    }

    @Test
    fun `shared preferences repository defaults enabled true and persists changes locally`() {
        val sharedPrefs = InMemorySharedPreferences()
        val fakeContext: Context = object : ContextWrapper(null) {
            override fun getApplicationContext(): Context = this
            override fun getSharedPreferences(name: String?, mode: Int): SharedPreferences = sharedPrefs
        }

        val repo1 = SharedPreferencesVoiceAlertRepository(fakeContext)
        assertTrue(repo1.preferences.value.voiceAlertsEnabled)
        assertEquals(SpeechRatePreset.NORMAL, repo1.preferences.value.speechRatePreset)

        repo1.setVoiceAlertsEnabled(false)
        repo1.setSpeechRatePreset(SpeechRatePreset.SLOW)

        val repo2 = SharedPreferencesVoiceAlertRepository(fakeContext)
        assertFalse(repo2.preferences.value.voiceAlertsEnabled)
        assertEquals(SpeechRatePreset.SLOW, repo2.preferences.value.speechRatePreset)
    }
}
