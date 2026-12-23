package com.example.saferide.domain

import com.example.saferide.data.model.RideAnalyticsSummary
import com.example.saferide.data.model.RideDateFilter
import com.example.saferide.data.model.RideHistorySummary
import com.example.saferide.data.model.RideSortOption
import com.example.saferide.data.model.RideStatus

/**
 * Computes Activity analytics strictly from persisted ride summaries and applies
 * sorting/date filtering.
 *
 * Analytics treatment:
 * - [RideStatus.COMPLETED] rides contribute to total distance, total riding time,
 *   average duration, and average distance so interrupted sessions do not skew reliable averages.
 * - [RideStatus.INTERRUPTED] rides remain counted in `totalRidesCount`, `interruptedRidesCount`,
 *   and `totalSensorObservations` so partial road-condition evidence is preserved.
 * - Currently [RideStatus.ACTIVE] rides are excluded from historical summaries until they end.
 */
object RideAnalyticsCalculator {

    private const val MILLIS_PER_DAY = 86_400_000L

    fun calculateAnalytics(rides: List<RideHistorySummary>): RideAnalyticsSummary {
        val historical = rides.filter { it.status != RideStatus.ACTIVE }
        if (historical.isEmpty()) {
            return RideAnalyticsSummary()
        }

        val completed = historical.filter { it.status == RideStatus.COMPLETED }
        val interrupted = historical.filter { it.status == RideStatus.INTERRUPTED }

        val totalCompletedDistance = completed.sumOf { it.distanceMeters.coerceAtLeast(0.0) }
        val totalCompletedDuration = completed.sumOf { it.durationMillis.coerceAtLeast(0L) }
        val completedCount = completed.size

        val averageDuration = if (completedCount > 0) {
            totalCompletedDuration / completedCount
        } else {
            0L
        }
        val averageDistance = if (completedCount > 0) {
            totalCompletedDistance / completedCount
        } else {
            0.0
        }

        val totalObservations = historical.sumOf { it.eventCount.coerceAtLeast(0) }

        return RideAnalyticsSummary(
            totalRidesCount = historical.size,
            completedRidesCount = completedCount,
            interruptedRidesCount = interrupted.size,
            totalDistanceMeters = totalCompletedDistance,
            totalRidingTimeMillis = totalCompletedDuration,
            averageDurationMillis = averageDuration,
            averageDistanceMeters = averageDistance,
            totalSensorObservations = totalObservations
        )
    }

    fun filterAndSortRides(
        rides: List<RideHistorySummary>,
        sortOption: RideSortOption,
        dateFilter: RideDateFilter,
        nowMillis: Long = System.currentTimeMillis()
    ): List<RideHistorySummary> {
        val historical = rides.asSequence().filter { it.status != RideStatus.ACTIVE }

        val dateFiltered = dateFilter.windowDays?.let { days ->
            val cutoffMillis = nowMillis - days.toLong() * MILLIS_PER_DAY
            historical.filter { it.startTimeMillis >= cutoffMillis }
        } ?: historical

        val comparator = when (sortOption) {
            RideSortOption.MOST_RECENT -> compareByDescending<RideHistorySummary> { it.startTimeMillis }
                .thenBy { it.rideId }
            RideSortOption.OLDEST -> compareBy<RideHistorySummary> { it.startTimeMillis }
                .thenBy { it.rideId }
            RideSortOption.LONGEST_DISTANCE -> compareByDescending<RideHistorySummary> { it.distanceMeters }
                .thenByDescending { it.startTimeMillis }
        }

        return dateFiltered.sortedWith(comparator).toList()
    }
}
