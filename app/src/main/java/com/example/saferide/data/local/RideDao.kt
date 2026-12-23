package com.example.saferide.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.example.saferide.data.model.RideStatus
import kotlinx.coroutines.flow.Flow

@Dao
interface RideDao {

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertRideIgnore(ride: RideEntity): Long

    @Query("SELECT * FROM rides WHERE rideId = :rideId LIMIT 1")
    suspend fun getRideById(rideId: String): RideEntity?

    @Query("SELECT * FROM rides WHERE status = :status")
    suspend fun getRidesByStatus(status: RideStatus): List<RideEntity>

    @Query(
        """
        SELECT r.*, COUNT(DISTINCT e.eventId) AS eventCount
        FROM rides r
        LEFT JOIN road_condition_events e ON r.rideId = e.rideId
        WHERE r.userId = :userId
        GROUP BY r.rideId
        ORDER BY r.startTimeMillis DESC
        """
    )
    fun observeRidesWithCountsForUser(userId: String): Flow<List<RideWithEventCount>>

    @Query(
        """
        SELECT r.*, COUNT(DISTINCT e.eventId) AS eventCount
        FROM rides r
        LEFT JOIN road_condition_events e ON r.rideId = e.rideId
        WHERE r.userId IS NULL
        GROUP BY r.rideId
        ORDER BY r.startTimeMillis DESC
        """
    )
    fun observeAnonymousRidesWithCounts(): Flow<List<RideWithEventCount>>

    @Query(
        """
        SELECT r.*, COUNT(DISTINCT e.eventId) AS eventCount
        FROM rides r
        LEFT JOIN road_condition_events e ON r.rideId = e.rideId
        WHERE r.rideId = :rideId
        GROUP BY r.rideId
        LIMIT 1
        """
    )
    fun observeRideWithCount(rideId: String): Flow<RideWithEventCount?>

    @Query(
        """
        UPDATE rides
        SET durationMillis = :durationMillis,
            distanceMeters = :distanceMeters,
            averageSpeedMetersPerSecond = :averageSpeedMps,
            maxSpeedMetersPerSecond = :maxSpeedMps,
            startLatitude = COALESCE(startLatitude, :startLatitude),
            startLongitude = COALESCE(startLongitude, :startLongitude),
            endLatitude = COALESCE(:endLatitude, endLatitude),
            endLongitude = COALESCE(:endLongitude, endLongitude)
        WHERE rideId = :rideId AND status = :activeStatus
        """
    )
    suspend fun updateActiveProgress(
        rideId: String,
        durationMillis: Long,
        distanceMeters: Double,
        averageSpeedMps: Double?,
        maxSpeedMps: Double?,
        startLatitude: Double?,
        startLongitude: Double?,
        endLatitude: Double?,
        endLongitude: Double?,
        activeStatus: RideStatus = RideStatus.ACTIVE
    ): Int

    @Query(
        """
        UPDATE rides
        SET endTimeMillis = :endTimeMillis,
            durationMillis = :durationMillis,
            distanceMeters = :distanceMeters,
            averageSpeedMetersPerSecond = :averageSpeedMps,
            maxSpeedMetersPerSecond = :maxSpeedMps,
            startLatitude = COALESCE(startLatitude, :startLatitude),
            startLongitude = COALESCE(startLongitude, :startLongitude),
            endLatitude = COALESCE(:endLatitude, endLatitude),
            endLongitude = COALESCE(:endLongitude, endLongitude),
            status = :completedStatus
        WHERE rideId = :rideId AND status = :activeStatus
        """
    )
    suspend fun completeActiveRide(
        rideId: String,
        endTimeMillis: Long,
        durationMillis: Long,
        distanceMeters: Double,
        averageSpeedMps: Double?,
        maxSpeedMps: Double?,
        startLatitude: Double?,
        startLongitude: Double?,
        endLatitude: Double?,
        endLongitude: Double?,
        completedStatus: RideStatus = RideStatus.COMPLETED,
        activeStatus: RideStatus = RideStatus.ACTIVE
    ): Int

    @Query(
        """
        UPDATE rides
        SET status = :interruptedStatus
        WHERE rideId = :rideId AND status = :activeStatus
        """
    )
    suspend fun markRideInterrupted(
        rideId: String,
        interruptedStatus: RideStatus = RideStatus.INTERRUPTED,
        activeStatus: RideStatus = RideStatus.ACTIVE
    ): Int
}
