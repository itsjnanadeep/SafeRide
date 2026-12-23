package com.example.saferide.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface RoadConditionEventDao {

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertEventIgnore(event: RoadConditionEventEntity): Long

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertEventsIgnore(events: List<RoadConditionEventEntity>): List<Long>

    @Update
    suspend fun updateEvent(event: RoadConditionEventEntity): Int

    @Query("SELECT * FROM road_condition_events WHERE rideId = :rideId ORDER BY timestampMillis ASC")
    fun observeEventsForRide(rideId: String): Flow<List<RoadConditionEventEntity>>

    @Query("SELECT * FROM road_condition_events WHERE rideId = :rideId ORDER BY timestampMillis ASC")
    suspend fun getEventsForRide(rideId: String): List<RoadConditionEventEntity>
}
