package com.example.saferide.data.repository

import com.example.saferide.data.model.CommunityAggregationConfig
import com.example.saferide.data.model.CommunityHazard
import com.example.saferide.data.model.HazardDatasetLoadResult
import com.example.saferide.data.model.HazardDatasetState
import com.example.saferide.data.model.HazardStatus
import com.example.saferide.data.model.NearbyHazard
import com.example.saferide.data.model.RoadHazard
import com.example.saferide.domain.HazardSpatialSearch
import com.example.saferide.domain.LocationFixEvaluator
import kotlinx.coroutines.flow.StateFlow

/**
 * Unifies the immutable offline CSV dataset ([localHazardRepository]) with locally cached
 * community-confirmed hazards without altering CSV files or duplicating existing CSV hazards.
 *
 * Strictly enforces:
 * - Only backend-promoted [CommunityHazardLifecycleStatus.COMMUNITY_CONFIRMED] hazards enter
 *   active hazard warning detection; weak candidates and repair-reported/inactive items never do.
 * - Any community hazard spatially matching an existing CSV hazard within
 *   [CommunityAggregationConfig.csvDeduplicationRadiusMeters] is deduplicated against CSV.
 */
class UnifiedHazardRepository(
    private val localHazardRepository: HazardRepository,
    val communityHazards: StateFlow<List<CommunityHazard>>,
    private val config: CommunityAggregationConfig = CommunityAggregationConfig()
) : HazardRepository {

    override val datasetState: StateFlow<HazardDatasetState>
        get() = localHazardRepository.datasetState

    override suspend fun loadDatasetOnce(): HazardDatasetLoadResult {
        return localHazardRepository.loadDatasetOnce()
    }

    override fun findNearbyActiveHazards(
        latitude: Double,
        longitude: Double,
        radiusMeters: Double,
        limit: Int?
    ): List<NearbyHazard> {
        val csvNearby = localHazardRepository.findNearbyActiveHazards(
            latitude = latitude,
            longitude = longitude,
            radiusMeters = radiusMeters,
            limit = null
        )
        val eligibleCommunity = buildNonDuplicateActiveCommunityRoadHazards(
            existingCsvHazards = localHazardRepository.getActiveHazards()
        )
        val communityNearby = HazardSpatialSearch.findNearbyActiveHazards(
            hazards = eligibleCommunity,
            centerLatitude = latitude,
            centerLongitude = longitude,
            radiusMeters = radiusMeters,
            limit = null
        )
        val combined = (csvNearby + communityNearby).sortedBy { it.distanceMeters }
        return if (limit != null && limit >= 0) combined.take(limit) else combined
    }

    override fun getAllHazards(): List<RoadHazard> {
        val csvAll = localHazardRepository.getAllHazards()
        val confirmedCommunity = buildNonDuplicateActiveCommunityRoadHazards(csvAll)
        return csvAll + confirmedCommunity
    }

    override fun getActiveHazards(): List<RoadHazard> {
        val csvActive = localHazardRepository.getActiveHazards()
        val confirmedCommunity = buildNonDuplicateActiveCommunityRoadHazards(csvActive)
        return csvActive + confirmedCommunity
    }

    private fun buildNonDuplicateActiveCommunityRoadHazards(
        existingCsvHazards: List<RoadHazard>
    ): List<RoadHazard> {
        val confirmed = communityHazards.value.filter { it.isEligibleForActiveDetection }
        if (confirmed.isEmpty()) return emptyList()

        return confirmed.mapNotNull { community ->
            val duplicatesCsv = existingCsvHazards.any { csv ->
                LocationFixEvaluator.haversineDistanceMeters(
                    lat1 = community.latitude,
                    lon1 = community.longitude,
                    lat2 = csv.latitude,
                    lon2 = csv.longitude
                ) <= config.csvDeduplicationRadiusMeters
            }
            if (duplicatesCsv) null else community.toActiveRoadHazard()
        }
    }

    private fun CommunityHazard.toActiveRoadHazard(): RoadHazard {
        return RoadHazard(
            id = communityHazardId,
            city = "Community Verified",
            latitude = latitude,
            longitude = longitude,
            status = HazardStatus.OPEN,
            verifiedRepair = false,
            severity = severity,
            reportedOn = null,
            repairedOn = null,
            repairAuthority = null,
            area = "${eventCategory.label} ($independentContributorCount riders)",
            source = sourceLabel,
            beforePhotoUrl = null,
            afterPhotoUrl = null,
            repairPage = null
        )
    }
}
