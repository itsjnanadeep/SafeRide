package com.example.saferide.domain

import com.example.saferide.data.model.HazardCategoryInfo
import com.example.saferide.data.model.HomeDashboardData
import com.example.saferide.data.repository.SafetyRepository

/**
 * Loads the initial Home dashboard snapshot and planned hazard categories.
 */
class GetHomeDashboardUseCase(
    private val safetyRepository: SafetyRepository
) {
    operator fun invoke(): HomeDashboardData = safetyRepository.getHomeDashboardData()

    fun getPlannedHazardCategories(): List<HazardCategoryInfo> =
        safetyRepository.getPlannedHazardCategories()
}
