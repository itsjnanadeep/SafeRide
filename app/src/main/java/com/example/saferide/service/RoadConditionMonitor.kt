package com.example.saferide.service

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.SystemClock
import com.example.saferide.data.model.RawAccelerometerSample
import com.example.saferide.data.model.RoadConditionConfig
import com.example.saferide.data.model.RoadConditionMonitorState
import com.example.saferide.data.repository.RideTrackingManager
import com.example.saferide.data.repository.RoadConditionPreferencesRepository
import com.example.saferide.data.repository.RoadConditionRepository
import com.example.saferide.domain.RoadConditionDetector
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Abstraction over Android [SensorManager] accelerometers so unit tests can inject
 * synthetic readings without device hardware.
 */
interface AccelerometerSensorSource {
    fun isAccelerometerAvailable(): Boolean
    fun register(onSample: (RawAccelerometerSample) -> Unit): Boolean
    fun unregister()
}

/**
 * Native Android [Sensor.TYPE_ACCELEROMETER] implementation sampled at [SensorManager.SENSOR_DELAY_GAME].
 * Holds only applicationContext to avoid leaking Activity or Service instances.
 */
class AndroidAccelerometerSensorSource(
    context: Context,
    private val samplingPeriodUs: Int = SensorManager.SENSOR_DELAY_GAME
) : AccelerometerSensorSource {

    private val appContext = context.applicationContext
    private val sensorManager: SensorManager? by lazy {
        appContext.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    }

    @Volatile
    private var isRegistered = false

    @Volatile
    private var sampleCallback: ((RawAccelerometerSample) -> Unit)? = null

    private val sensorListener = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent?) {
            if (event == null || event.sensor?.type != Sensor.TYPE_ACCELEROMETER || event.values.size < 3) {
                return
            }
            val nowElapsedNanos = SystemClock.elapsedRealtimeNanos()
            val sampleAgeMillis = ((nowElapsedNanos - event.timestamp) / 1_000_000L).coerceIn(0L, 5_000L)
            val sample = RawAccelerometerSample(
                xMps2 = event.values[0],
                yMps2 = event.values[1],
                zMps2 = event.values[2],
                timestampMillis = System.currentTimeMillis() - sampleAgeMillis
            )
            sampleCallback?.invoke(sample)
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
    }

    @Synchronized
    override fun isAccelerometerAvailable(): Boolean {
        return sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) != null
    }

    @Synchronized
    override fun register(onSample: (RawAccelerometerSample) -> Unit): Boolean {
        if (isRegistered) {
            sampleCallback = onSample
            return true
        }
        val manager = sensorManager ?: return false
        val accelerometer = manager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) ?: return false

        sampleCallback = onSample
        val success = runCatching {
            manager.registerListener(sensorListener, accelerometer, samplingPeriodUs)
        }.getOrDefault(false)

        isRegistered = success
        if (!success) {
            sampleCallback = null
        }
        return success
    }

    @Synchronized
    override fun unregister() {
        sampleCallback = null
        if (!isRegistered) return
        isRegistered = false
        runCatching {
            sensorManager?.unregisterListener(sensorListener)
        }
    }
}

/**
 * Coordinates accelerometer lifecycle with ride tracking, preferences, and background
 * off-main-thread signal processing.
 */
class RoadConditionMonitor(
    private val sensorSource: AccelerometerSensorSource,
    private val rideTrackingManager: RideTrackingManager,
    private val preferencesRepository: RoadConditionPreferencesRepository,
    private val roadConditionRepository: RoadConditionRepository,
    private val detector: RoadConditionDetector = RoadConditionDetector(),
    private val config: RoadConditionConfig = RoadConditionConfig(),
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
    private val nowMillisProvider: () -> Long = { System.currentTimeMillis() }
) {
    private val lock = Any()
    private val sampleChannel = Channel<RawAccelerometerSample>(
        capacity = SAMPLE_CHANNEL_CAPACITY,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )

    private var activeRideSessionId: String? = null
    private var sensorRegistered = false
    private var tailFlushJob: Job? = null
    private var rideSequence = 0L
    private var lastSampleTimestampMillis = 0L

    private val sensorAvailable: Boolean = sensorSource.isAccelerometerAvailable()

    private val _monitorState = MutableStateFlow(
        RoadConditionMonitorState(
            isSensorAvailable = sensorAvailable,
            isPreferenceEnabled = preferencesRepository.preferences.value.monitoringEnabled,
            isActivelyMonitoring = false,
            statusMessage = buildStatusMessage(
                sensorAvailable = sensorAvailable,
                preferenceEnabled = preferencesRepository.preferences.value.monitoringEnabled,
                activelyMonitoring = false
            )
        )
    )
    val monitorState: StateFlow<RoadConditionMonitorState> = _monitorState.asStateFlow()

    init {
        scope.launch {
            for (sample in sampleChannel) {
                val (sessionId, isMonitoring) = synchronized(lock) {
                    activeRideSessionId to sensorRegistered
                }
                if (!isMonitoring || sessionId == null) continue

                val events = synchronized(lock) {
                    if (!sensorRegistered || activeRideSessionId != sessionId) {
                        emptyList()
                    } else {
                        lastSampleTimestampMillis = sample.timestampMillis
                        detector.onAccelerometerSample(
                            sample = sample,
                            rideSessionId = sessionId,
                            rideState = rideTrackingManager.uiState.value
                        )
                    }
                }
                if (events.isNotEmpty()) {
                    roadConditionRepository.recordEvents(events)
                }
                scheduleClusterTailFlush(sessionId)
            }
        }

        scope.launch {
            preferencesRepository.preferences.collect { prefs ->
                onPreferenceChanged(prefs.monitoringEnabled)
            }
        }

        scope.launch {
            rideTrackingManager.uiState
                .map { it.isRideActive }
                .distinctUntilChanged()
                .collect { rideActive ->
                    if (rideActive) {
                        onRideStarted()
                    } else {
                        onRideStopped()
                    }
                }
        }
    }

    fun onRideStarted() {
        synchronized(lock) {
            if (activeRideSessionId != null) {
                return
            }
            val newSessionId = rideTrackingManager.uiState.value.activeRideId
                ?: "ride_${++rideSequence}_${nowMillisProvider()}"
            activeRideSessionId = newSessionId
            detector.reset()
            roadConditionRepository.startRideSession(newSessionId)
            syncSensorRegistrationLocked()
        }
    }

    fun onRideStopped() {
        synchronized(lock) {
            tailFlushJob?.cancel()
            tailFlushJob = null
            unregisterSensorLocked()
            activeRideSessionId = null
            detector.reset()
            drainSampleChannel()
            roadConditionRepository.endRideSession()
            publishStateLocked()
        }
    }

    private fun onPreferenceChanged(enabled: Boolean) {
        synchronized(lock) {
            if (!enabled) {
                tailFlushJob?.cancel()
                tailFlushJob = null
                unregisterSensorLocked()
                detector.reset()
                drainSampleChannel()
            } else {
                syncSensorRegistrationLocked()
            }
            publishStateLocked()
        }
    }

    private fun syncSensorRegistrationLocked() {
        val rideActive = activeRideSessionId != null && rideTrackingManager.uiState.value.isRideActive
        val prefEnabled = preferencesRepository.preferences.value.monitoringEnabled
        if (rideActive && prefEnabled && sensorAvailable) {
            if (!sensorRegistered) {
                val registered = sensorSource.register { sample ->
                    sampleChannel.trySend(sample)
                }
                sensorRegistered = registered
            }
        } else {
            unregisterSensorLocked()
        }
        publishStateLocked()
    }

    private fun unregisterSensorLocked() {
        if (sensorRegistered) {
            sensorSource.unregister()
            sensorRegistered = false
        }
    }

    private fun drainSampleChannel() {
        while (sampleChannel.tryReceive().isSuccess) {
            // Discard stale queued samples cleanly on stop/disable.
        }
    }

    private fun scheduleClusterTailFlush(sessionId: String) {
        tailFlushJob?.cancel()
        tailFlushJob = scope.launch {
            delay(config.impactClusterWindowMillis)
            val flushed = synchronized(lock) {
                if (!sensorRegistered || activeRideSessionId != sessionId) {
                    emptyList()
                } else {
                    detector.flushPending(
                        nowMillis = lastSampleTimestampMillis + config.impactClusterWindowMillis,
                        rideSessionId = sessionId,
                        rideState = rideTrackingManager.uiState.value
                    )
                }
            }
            if (flushed.isNotEmpty()) {
                roadConditionRepository.recordEvents(flushed)
            }
        }
    }

    private fun publishStateLocked() {
        val prefEnabled = preferencesRepository.preferences.value.monitoringEnabled
        val activelyMonitoring = sensorRegistered && activeRideSessionId != null
        _monitorState.value = RoadConditionMonitorState(
            isSensorAvailable = sensorAvailable,
            isPreferenceEnabled = prefEnabled,
            isActivelyMonitoring = activelyMonitoring,
            activeRideSessionId = activeRideSessionId,
            statusMessage = buildStatusMessage(
                sensorAvailable = sensorAvailable,
                preferenceEnabled = prefEnabled,
                activelyMonitoring = activelyMonitoring
            )
        )
    }

    private fun buildStatusMessage(
        sensorAvailable: Boolean,
        preferenceEnabled: Boolean,
        activelyMonitoring: Boolean
    ): String {
        return when {
            !sensorAvailable -> "Accelerometer not available on this device."
            !preferenceEnabled -> "Road condition monitoring is turned off in Settings."
            activelyMonitoring -> "Accelerometer active (unverified road observations)."
            else -> "Ready. Starts automatically when a ride begins."
        }
    }

    companion object {
        private const val SAMPLE_CHANNEL_CAPACITY = 128
    }
}
