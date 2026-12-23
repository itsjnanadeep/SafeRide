package com.example.saferide.data.repository

import com.example.saferide.data.model.HazardCategoryInfo
import com.example.saferide.data.model.HomeDashboardData
import com.example.saferide.data.model.RideTrackingState
import com.example.saferide.data.model.SafetyTip
import com.example.saferide.data.model.SensorConnectionState

/**
 * Provides initial dashboard state and static motorcycle road-safety guidance.
 */
interface SafetyRepository {
    fun getHomeDashboardData(): HomeDashboardData
    fun getPlannedHazardCategories(): List<HazardCategoryInfo>
}

class LocalSafetyRepository : SafetyRepository {

    override fun getHomeDashboardData(): HomeDashboardData {
        return HomeDashboardData(
            gpsStatus = SensorConnectionState.NOT_CONNECTED,
            rideStatus = RideTrackingState.INACTIVE_NOT_CONNECTED,
            locationSummary = "Location is only collected during an active ride.",
            nearbyHazardsNotice = "No hazard data loaded yet. Road-hazard dataset and Firestore sync will be connected in an upcoming milestone.",
            safetyTips = listOf(
                SafetyTip(
                    id = "scan_ahead",
                    title = "Scan 12 Seconds Ahead",
                    description = "Look well past your front wheel to spot potholes, gravel patches, and standing water early enough to adjust your line smoothly."
                ),
                SafetyTip(
                    id = "tire_gear",
                    title = "Check Tire Pressure & Helmet",
                    description = "Proper tire pressure improves impact absorption over unexpected road imperfections. Always secure your helmet strap before riding."
                ),
                SafetyTip(
                    id = "voice_alerts",
                    title = "Hands-Free Voice Warnings (Planned)",
                    description = "Future milestones will combine GPS, accelerometer detection, and Text-to-Speech to warn you before reaching reported hazards."
                )
            )
        )
    }

    override fun getPlannedHazardCategories(): List<HazardCategoryInfo> {
        return listOf(
            HazardCategoryInfo(
                title = "Potholes & Deep Cracks",
                description = "Sharp surface drops detected via accelerometer spikes and rider reports."
            ),
            HazardCategoryInfo(
                title = "Loose Gravel & Sand",
                description = "Low-traction road edges and construction spillover hazardous on two wheels."
            ),
            HazardCategoryInfo(
                title = "Waterlogging & Oil Slicks",
                description = "Slippery patches and flooded stretches marked by fellow riders."
            )
        )
    }
}
