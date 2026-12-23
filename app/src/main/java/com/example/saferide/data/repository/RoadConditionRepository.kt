package com.example.saferide.data.repository

import android.content.Context
import com.example.saferide.data.model.RoadConditionEvent
import com.example.saferide.data.model.RoadConditionMonitoringPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Local preference storage for accelerometer road-condition monitoring.
 */
interface RoadConditionPreferencesRepository {
    val preferences: StateFlow<RoadConditionMonitoringPreferences>
    fun setMonitoringEnabled(enabled: Boolean)
}

class SharedPreferencesRoadConditionRepository(
    context: Context
) : RoadConditionPreferencesRepository {

    private val prefs = context.applicationContext.getSharedPreferences(
        PREFS_NAME,
        Context.MODE_PRIVATE
    )

    private val _preferences = MutableStateFlow(readStoredPreferences())
    override val preferences: StateFlow<RoadConditionMonitoringPreferences> = _preferences.asStateFlow()

    override fun setMonitoringEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_MONITORING_ENABLED, enabled).apply()
        _preferences.value = _preferences.value.copy(monitoringEnabled = enabled)
    }

    private fun readStoredPreferences(): RoadConditionMonitoringPreferences {
        return RoadConditionMonitoringPreferences(
            monitoringEnabled = prefs.getBoolean(KEY_MONITORING_ENABLED, true)
        )
    }

    companion object {
        private const val PREFS_NAME = "saferide_road_condition_prefs"
        private const val KEY_MONITORING_ENABLED = "road_condition_monitoring_enabled"
    }
}

class InMemoryRoadConditionPreferencesRepository(
    initialPreferences: RoadConditionMonitoringPreferences = RoadConditionMonitoringPreferences()
) : RoadConditionPreferencesRepository {

    private val _preferences = MutableStateFlow(initialPreferences)
    override val preferences: StateFlow<RoadConditionMonitoringPreferences> = _preferences.asStateFlow()

    override fun setMonitoringEnabled(enabled: Boolean) {
        _preferences.value = _preferences.value.copy(monitoringEnabled = enabled)
    }
}

/**
 * Active-ride summary of local unverified accelerometer road-condition observations.
 */
data class RoadConditionRideSummary(
    val activeRideSessionId: String? = null,
    val currentRideEventCount: Int = 0,
    val latestEvent: RoadConditionEvent? = null,
    val currentRideEvents: List<RoadConditionEvent> = emptyList()
)

/**
 * Local in-memory manager for ride-scoped unverified road-condition observations.
 * Keeps sensor observations completely separate from the verified hazard CSV dataset
 * and never uploads raw sensor streams to Firebase.
 */
interface RoadConditionRepository {
    val rideSummary: StateFlow<RoadConditionRideSummary>

    fun startRideSession(rideSessionId: String)

    fun recordEvents(events: List<RoadConditionEvent>)

    fun endRideSession()

    fun clearAll()

    fun getEventsForCurrentRide(): List<RoadConditionEvent>
}

class LocalRoadConditionRepository(
    private val maxEventsInMemory: Int = DEFAULT_MAX_EVENTS_IN_MEMORY,
    private val duplicateMergeWindowMillis: Long = DEFAULT_DUPLICATE_MERGE_WINDOW_MILLIS
) : RoadConditionRepository {

    private val lock = Any()
    private val storedEvents = mutableListOf<RoadConditionEvent>()
    private var currentRideSessionId: String? = null

    private val _rideSummary = MutableStateFlow(RoadConditionRideSummary())
    override val rideSummary: StateFlow<RoadConditionRideSummary> = _rideSummary.asStateFlow()

    override fun startRideSession(rideSessionId: String) {
        synchronized(lock) {
            if (currentRideSessionId == rideSessionId) return
            currentRideSessionId = rideSessionId
            storedEvents.clear()
            publishSummaryLocked()
        }
    }

    override fun recordEvents(events: List<RoadConditionEvent>) {
        if (events.isEmpty()) return
        synchronized(lock) {
            val activeRideId = currentRideSessionId ?: return
            for (event in events) {
                if (event.rideSessionId != activeRideId) continue
                if (storedEvents.any { it.id == event.id }) continue

                val lastIdx = storedEvents.indexOfLast { existing ->
                    existing.rideSessionId == activeRideId &&
                        existing.eventType == event.eventType &&
                        kotlin.math.abs(event.timestampMillis - existing.timestampMillis) <= duplicateMergeWindowMillis
                }

                if (lastIdx >= 0) {
                    val existing = storedEvents[lastIdx]
                    val merged = existing.copy(
                        timestampMillis = maxOf(existing.timestampMillis, event.timestampMillis),
                        peakLinearAccelerationMps2 = maxOf(
                            existing.peakLinearAccelerationMps2,
                            event.peakLinearAccelerationMps2
                        ),
                        severity = maxSeverity(existing.severity, event.severity),
                        confidenceLevel = maxConfidence(existing.confidenceLevel, event.confidenceLevel),
                        confidenceScore = maxOf(existing.confidenceScore, event.confidenceScore),
                        latitude = event.latitude ?: existing.latitude,
                        longitude = event.longitude ?: existing.longitude,
                        gpsAccuracyMeters = event.gpsAccuracyMeters ?: existing.gpsAccuracyMeters,
                        speedMetersPerSecond = event.speedMetersPerSecond ?: existing.speedMetersPerSecond,
                        clusteredSampleCount = existing.clusteredSampleCount + event.clusteredSampleCount
                    )
                    storedEvents[lastIdx] = merged
                } else {
                    storedEvents.add(event)
                    while (storedEvents.size > maxEventsInMemory) {
                        storedEvents.removeAt(0)
                    }
                }
            }
            publishSummaryLocked()
        }
    }

    override fun endRideSession() {
        synchronized(lock) {
            currentRideSessionId = null
            publishSummaryLocked()
        }
    }

    override fun clearAll() {
        synchronized(lock) {
            currentRideSessionId = null
            storedEvents.clear()
            publishSummaryLocked()
        }
    }

    override fun getEventsForCurrentRide(): List<RoadConditionEvent> {
        synchronized(lock) {
            return storedEvents.toList()
        }
    }

    private fun publishSummaryLocked() {
        val snapshot = storedEvents.toList()
        _rideSummary.update {
            RoadConditionRideSummary(
                activeRideSessionId = currentRideSessionId,
                currentRideEventCount = snapshot.size,
                latestEvent = snapshot.lastOrNull(),
                currentRideEvents = snapshot
            )
        }
    }

    private fun maxSeverity(
        first: com.example.saferide.data.model.RoadConditionSeverity,
        second: com.example.saferide.data.model.RoadConditionSeverity
    ): com.example.saferide.data.model.RoadConditionSeverity {
        return if (second.ordinal > first.ordinal) second else first
    }

    private fun maxConfidence(
        first: com.example.saferide.data.model.RoadConditionConfidence,
        second: com.example.saferide.data.model.RoadConditionConfidence
    ): com.example.saferide.data.model.RoadConditionConfidence {
        return if (second.ordinal > first.ordinal) second else first
    }

    companion object {
        const val DEFAULT_MAX_EVENTS_IN_MEMORY = 100
        const val DEFAULT_DUPLICATE_MERGE_WINDOW_MILLIS = 1_000L
    }
}
