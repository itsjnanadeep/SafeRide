package com.example.saferide.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface RideRoutePointDao {

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertRoutePoint(point: RideRoutePointEntity): Long

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertRoutePoints(points: List<RideRoutePointEntity>): List<Long>

    @Query(
        "SELECT * FROM ride_route_points WHERE rideId = :rideId ORDER BY timestampMillis ASC, id ASC"
    )
    fun observeRoutePointsForRide(rideId: String): Flow<List<RideRoutePointEntity>>

    @Query(
        "SELECT * FROM ride_route_points WHERE rideId = :rideId ORDER BY timestampMillis ASC, id ASC"
    )
    suspend fun getRoutePointsForRide(rideId: String): List<RideRoutePointEntity>
}
