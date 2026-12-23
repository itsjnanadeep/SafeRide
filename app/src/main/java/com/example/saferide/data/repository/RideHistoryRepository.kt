package com.example.saferide.data.repository

import com.example.saferide.data.local.RideDao
import com.example.saferide.data.local.RideEntity
import com.example.saferide.data.local.RideRoutePointDao
import com.example.saferide.data.local.RideRoutePointEntity
import com.example.saferide.data.local.RideWithEventCount
import com.example.saferide.data.local.RoadConditionEventDao
import com.example.saferide.data.local.RoadConditionEventEntity
import com.example.saferide.data.model.RideHistoryDetail
import com.example.saferide.data.model.RideHistorySummary
import com.example.saferide.data.model.RideRoutePoint
import com.example.saferide.data.model.RideStatus
import com.example.saferide.data.model.RideUserScope
import com.example.saferide.data.model.RoadConditionEvent
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

/**
 * Offline-first repository for persisted SafeRide trips and road-condition events.
 * Strictly isolated per user account scope and never syncs to Firebase in this milestone.
 */
interface RideHistoryRepository {
    fun observeUserRides(scope: RideUserScope): Flow<List<RideHistorySummary>>

    fun observeRideDetail(rideId: String, scope: RideUserScope): Flow<RideHistoryDetail?>

    suspend fun getRideById(rideId: String): RideHistorySummary?

    suspend fun getEventsForRide(rideId: String): List<RoadConditionEvent>

    suspend fun startRide(
        rideId: String,
        userId: String?,
        startTimeMillis: Long,
        startLatitude: Double?,
        startLongitude: Double?
    ): Result<Boolean>

    suspend fun updateActiveRideProgress(
        rideId: String,
        durationMillis: Long,
        distanceMeters: Double,
        averageSpeedMetersPerSecond: Double?,
        maxSpeedMetersPerSecond: Double?,
        startLatitude: Double?,
        startLongitude: Double?,
        endLatitude: Double?,
        endLongitude: Double?
    ): Result<Boolean>

    suspend fun completeRide(
        rideId: String,
        endTimeMillis: Long,
        durationMillis: Long,
        distanceMeters: Double,
        averageSpeedMetersPerSecond: Double?,
        maxSpeedMetersPerSecond: Double?,
        startLatitude: Double?,
        startLongitude: Double?,
        endLatitude: Double?,
        endLongitude: Double?
    ): Result<Boolean>

    suspend fun persistRoadConditionEvents(events: List<RoadConditionEvent>): Result<Int>

    suspend fun persistRoutePoints(points: List<RideRoutePoint>): Result<Int>

    suspend fun getRoutePointsForRide(rideId: String, scope: RideUserScope): List<RideRoutePoint>

    fun observeRoutePointsForRide(rideId: String, scope: RideUserScope): Flow<List<RideRoutePoint>>

    suspend fun recoverInterruptedRides(activeInMemoryRideId: String? = null): Result<Int>
}

class RoomRideHistoryRepository(
    private val rideDao: RideDao,
    private val eventDao: RoadConditionEventDao,
    private val routePointDao: RideRoutePointDao? = null,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) : RideHistoryRepository {

    override fun observeUserRides(scope: RideUserScope): Flow<List<RideHistorySummary>> {
        val rawFlow = when (scope) {
            RideUserScope.None -> return flowOf(emptyList())
            RideUserScope.Preview -> rideDao.observeAnonymousRidesWithCounts()
            is RideUserScope.Authenticated -> rideDao.observeRidesWithCountsForUser(scope.uid)
        }
        return rawFlow
            .map { rows -> rows.map { it.toSummary() } }
            .catch { emit(emptyList()) }
    }

    override fun observeRideDetail(rideId: String, scope: RideUserScope): Flow<RideHistoryDetail?> {
        if (rideId.isBlank() || scope is RideUserScope.None) {
            return flowOf(null)
        }
        val routeFlow = routePointDao?.observeRoutePointsForRide(rideId) ?: flowOf(emptyList())
        return combine(
            rideDao.observeRideWithCount(rideId),
            eventDao.observeEventsForRide(rideId),
            routeFlow
        ) { rideRow, eventRows, routeRows ->
            val summary = rideRow?.toSummary() ?: return@combine null
            if (!belongsToScope(summary.userId, scope)) {
                return@combine null
            }
            RideHistoryDetail(
                ride = summary,
                events = eventRows.map { it.toDomainModel() },
                routePoints = routeRows.map { it.toDomainModel() }
            )
        }.catch { emit(null) }
    }

    override suspend fun getRideById(rideId: String): RideHistorySummary? {
        return withContext(ioDispatcher) {
            runCatching {
                val ride = rideDao.getRideById(rideId) ?: return@runCatching null
                val events = eventDao.getEventsForRide(rideId)
                ride.toSummary(eventCount = events.size)
            }.getOrNull()
        }
    }

    override suspend fun getEventsForRide(rideId: String): List<RoadConditionEvent> {
        return withContext(ioDispatcher) {
            runCatching {
                eventDao.getEventsForRide(rideId).map { it.toDomainModel() }
            }.getOrDefault(emptyList())
        }
    }

    override suspend fun startRide(
        rideId: String,
        userId: String?,
        startTimeMillis: Long,
        startLatitude: Double?,
        startLongitude: Double?
    ): Result<Boolean> {
        return withContext(ioDispatcher) {
            runCatching {
                val entity = RideEntity(
                    rideId = rideId,
                    userId = userId,
                    startTimeMillis = startTimeMillis,
                    endTimeMillis = null,
                    durationMillis = 0L,
                    distanceMeters = 0.0,
                    averageSpeedMetersPerSecond = null,
                    maxSpeedMetersPerSecond = null,
                    startLatitude = startLatitude,
                    startLongitude = startLongitude,
                    endLatitude = null,
                    endLongitude = null,
                    status = RideStatus.ACTIVE,
                    createdAtMillis = startTimeMillis
                )
                rideDao.insertRideIgnore(entity) != -1L
            }
        }
    }

    override suspend fun updateActiveRideProgress(
        rideId: String,
        durationMillis: Long,
        distanceMeters: Double,
        averageSpeedMetersPerSecond: Double?,
        maxSpeedMetersPerSecond: Double?,
        startLatitude: Double?,
        startLongitude: Double?,
        endLatitude: Double?,
        endLongitude: Double?
    ): Result<Boolean> {
        return withContext(ioDispatcher) {
            runCatching {
                val updatedRows = rideDao.updateActiveProgress(
                    rideId = rideId,
                    durationMillis = durationMillis.coerceAtLeast(0L),
                    distanceMeters = distanceMeters.coerceAtLeast(0.0),
                    averageSpeedMps = averageSpeedMetersPerSecond?.takeIf { it.isFinite() && it >= 0.0 },
                    maxSpeedMps = maxSpeedMetersPerSecond?.takeIf { it.isFinite() && it >= 0.0 },
                    startLatitude = startLatitude,
                    startLongitude = startLongitude,
                    endLatitude = endLatitude,
                    endLongitude = endLongitude
                )
                updatedRows > 0
            }
        }
    }

    override suspend fun completeRide(
        rideId: String,
        endTimeMillis: Long,
        durationMillis: Long,
        distanceMeters: Double,
        averageSpeedMetersPerSecond: Double?,
        maxSpeedMetersPerSecond: Double?,
        startLatitude: Double?,
        startLongitude: Double?,
        endLatitude: Double?,
        endLongitude: Double?
    ): Result<Boolean> {
        return withContext(ioDispatcher) {
            runCatching {
                val updatedRows = rideDao.completeActiveRide(
                    rideId = rideId,
                    endTimeMillis = endTimeMillis,
                    durationMillis = durationMillis.coerceAtLeast(0L),
                    distanceMeters = distanceMeters.coerceAtLeast(0.0),
                    averageSpeedMps = averageSpeedMetersPerSecond?.takeIf { it.isFinite() && it >= 0.0 },
                    maxSpeedMps = maxSpeedMetersPerSecond?.takeIf { it.isFinite() && it >= 0.0 },
                    startLatitude = startLatitude,
                    startLongitude = startLongitude,
                    endLatitude = endLatitude,
                    endLongitude = endLongitude
                )
                updatedRows > 0
            }
        }
    }

    override suspend fun persistRoadConditionEvents(events: List<RoadConditionEvent>): Result<Int> {
        if (events.isEmpty()) return Result.success(0)
        return withContext(ioDispatcher) {
            runCatching {
                var insertedCount = 0
                val validEntities = mutableListOf<RoadConditionEventEntity>()
                val checkedRides = HashMap<String, Boolean>()
                for (event in events) {
                    val rideExists = checkedRides.getOrPut(event.rideSessionId) {
                        rideDao.getRideById(event.rideSessionId) != null
                    }
                    if (rideExists) {
                        validEntities.add(event.toEntity())
                    }
                }
                if (validEntities.isNotEmpty()) {
                    val results = eventDao.insertEventsIgnore(validEntities)
                    insertedCount = results.count { it != -1L }
                }
                insertedCount
            }
        }
    }

    override suspend fun persistRoutePoints(points: List<RideRoutePoint>): Result<Int> {
        val dao = routePointDao ?: return Result.success(0)
        if (points.isEmpty()) return Result.success(0)
        return withContext(ioDispatcher) {
            runCatching {
                val checkedRides = HashMap<String, Boolean>()
                val validEntities = mutableListOf<RideRoutePointEntity>()
                for (point in points) {
                    val rideExists = checkedRides.getOrPut(point.rideId) {
                        rideDao.getRideById(point.rideId) != null
                    }
                    if (rideExists) {
                        validEntities.add(point.toEntity())
                    }
                }
                if (validEntities.isNotEmpty()) {
                    dao.insertRoutePoints(validEntities).count { it != -1L }
                } else {
                    0
                }
            }
        }
    }

    override suspend fun getRoutePointsForRide(
        rideId: String,
        scope: RideUserScope
    ): List<RideRoutePoint> {
        val dao = routePointDao ?: return emptyList()
        if (rideId.isBlank() || scope is RideUserScope.None) return emptyList()
        return withContext(ioDispatcher) {
            runCatching {
                val ride = rideDao.getRideById(rideId) ?: return@runCatching emptyList()
                if (!belongsToScope(ride.userId, scope)) return@runCatching emptyList()
                dao.getRoutePointsForRide(rideId).map { it.toDomainModel() }
            }.getOrDefault(emptyList())
        }
    }

    override fun observeRoutePointsForRide(
        rideId: String,
        scope: RideUserScope
    ): Flow<List<RideRoutePoint>> {
        val dao = routePointDao
        if (dao == null || rideId.isBlank() || scope is RideUserScope.None) {
            return flowOf(emptyList())
        }
        return combine(
            rideDao.observeRideWithCount(rideId),
            dao.observeRoutePointsForRide(rideId)
        ) { rideRow, routeRows ->
            val summary = rideRow?.toSummary() ?: return@combine emptyList()
            if (!belongsToScope(summary.userId, scope)) return@combine emptyList()
            routeRows.map { it.toDomainModel() }
        }.catch { emit(emptyList()) }
    }

    override suspend fun recoverInterruptedRides(activeInMemoryRideId: String?): Result<Int> {
        return withContext(ioDispatcher) {
            runCatching {
                val staleActiveRides = rideDao.getRidesByStatus(RideStatus.ACTIVE)
                var recoveredCount = 0
                for (ride in staleActiveRides) {
                    if (ride.rideId != activeInMemoryRideId) {
                        if (rideDao.markRideInterrupted(ride.rideId) > 0) {
                            recoveredCount++
                        }
                    }
                }
                recoveredCount
            }
        }
    }

    private fun belongsToScope(rideUserId: String?, scope: RideUserScope): Boolean {
        return when (scope) {
            RideUserScope.None -> false
            RideUserScope.Preview -> rideUserId == null
            is RideUserScope.Authenticated -> rideUserId == scope.uid
        }
    }

    private fun RideWithEventCount.toSummary(): RideHistorySummary =
        ride.toSummary(eventCount = eventCount)

    private fun RideEntity.toSummary(eventCount: Int): RideHistorySummary = RideHistorySummary(
        rideId = rideId,
        userId = userId,
        startTimeMillis = startTimeMillis,
        endTimeMillis = endTimeMillis,
        durationMillis = durationMillis,
        distanceMeters = distanceMeters,
        averageSpeedMetersPerSecond = averageSpeedMetersPerSecond,
        maxSpeedMetersPerSecond = maxSpeedMetersPerSecond,
        startLatitude = startLatitude,
        startLongitude = startLongitude,
        endLatitude = endLatitude,
        endLongitude = endLongitude,
        status = status,
        createdAtMillis = createdAtMillis,
        eventCount = eventCount
    )

    private fun RoadConditionEvent.toEntity(): RoadConditionEventEntity = RoadConditionEventEntity(
        eventId = id,
        rideId = rideSessionId,
        timestampMillis = timestampMillis,
        eventType = eventType,
        severity = severity,
        confidenceLevel = confidenceLevel,
        confidenceScore = confidenceScore,
        peakLinearAccelerationMps2 = peakLinearAccelerationMps2,
        latitude = latitude,
        longitude = longitude,
        gpsAccuracyMeters = gpsAccuracyMeters,
        speedMetersPerSecond = speedMetersPerSecond,
        source = source,
        verificationStatus = verificationStatus,
        clusteredSampleCount = clusteredSampleCount
    )

    private fun RideRoutePoint.toEntity(): RideRoutePointEntity = RideRoutePointEntity(
        id = id,
        rideId = rideId,
        latitude = latitude,
        longitude = longitude,
        timestampMillis = timestampMillis,
        accuracyMeters = accuracyMeters,
        speedMetersPerSecond = speedMetersPerSecond
    )

    private fun RideRoutePointEntity.toDomainModel(): RideRoutePoint = RideRoutePoint(
        id = id,
        rideId = rideId,
        latitude = latitude,
        longitude = longitude,
        timestampMillis = timestampMillis,
        accuracyMeters = accuracyMeters,
        speedMetersPerSecond = speedMetersPerSecond
    )

    private fun RoadConditionEventEntity.toDomainModel(): RoadConditionEvent = RoadConditionEvent(
        id = eventId,
        rideSessionId = rideId,
        timestampMillis = timestampMillis,
        latitude = latitude,
        longitude = longitude,
        eventType = eventType,
        peakLinearAccelerationMps2 = peakLinearAccelerationMps2,
        severity = severity,
        confidenceLevel = confidenceLevel,
        confidenceScore = confidenceScore,
        gpsAccuracyMeters = gpsAccuracyMeters,
        speedMetersPerSecond = speedMetersPerSecond,
        source = source,
        verificationStatus = verificationStatus,
        clusteredSampleCount = clusteredSampleCount
    )
}

/**
 * Lightweight fallback repository used when [com.example.saferide.domain.AppContainer]
 * is instantiated without an Android [android.content.Context] (e.g. non-DB JVM unit tests).
 */
class InMemoryRideHistoryRepository : RideHistoryRepository {
    override fun observeUserRides(scope: RideUserScope): Flow<List<RideHistorySummary>> =
        flowOf(emptyList())

    override fun observeRideDetail(rideId: String, scope: RideUserScope): Flow<RideHistoryDetail?> =
        flowOf(null)

    override suspend fun getRideById(rideId: String): RideHistorySummary? = null

    override suspend fun getEventsForRide(rideId: String): List<RoadConditionEvent> = emptyList()

    override suspend fun startRide(
        rideId: String,
        userId: String?,
        startTimeMillis: Long,
        startLatitude: Double?,
        startLongitude: Double?
    ): Result<Boolean> = Result.success(true)

    override suspend fun updateActiveRideProgress(
        rideId: String,
        durationMillis: Long,
        distanceMeters: Double,
        averageSpeedMetersPerSecond: Double?,
        maxSpeedMetersPerSecond: Double?,
        startLatitude: Double?,
        startLongitude: Double?,
        endLatitude: Double?,
        endLongitude: Double?
    ): Result<Boolean> = Result.success(true)

    override suspend fun completeRide(
        rideId: String,
        endTimeMillis: Long,
        durationMillis: Long,
        distanceMeters: Double,
        averageSpeedMetersPerSecond: Double?,
        maxSpeedMetersPerSecond: Double?,
        startLatitude: Double?,
        startLongitude: Double?,
        endLatitude: Double?,
        endLongitude: Double?
    ): Result<Boolean> = Result.success(true)

    override suspend fun persistRoadConditionEvents(events: List<RoadConditionEvent>): Result<Int> =
        Result.success(events.size)

    override suspend fun persistRoutePoints(points: List<RideRoutePoint>): Result<Int> =
        Result.success(points.size)

    override suspend fun getRoutePointsForRide(rideId: String, scope: RideUserScope): List<RideRoutePoint> =
        emptyList()

    override fun observeRoutePointsForRide(rideId: String, scope: RideUserScope): Flow<List<RideRoutePoint>> =
        flowOf(emptyList())

    override suspend fun recoverInterruptedRides(activeInMemoryRideId: String?): Result<Int> =
        Result.success(0)
}
