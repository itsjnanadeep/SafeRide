package com.example.saferide.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.saferide.data.model.RideAnalyticsSummary
import com.example.saferide.data.model.RideDateFilter
import com.example.saferide.data.model.RideHistoryDetail
import com.example.saferide.data.model.RideHistorySummary
import com.example.saferide.data.model.RideSortOption
import com.example.saferide.data.model.RideUserScope
import com.example.saferide.data.repository.RideHistoryRepository
import com.example.saferide.domain.AppContainer
import com.example.saferide.domain.RideAnalyticsCalculator
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn

data class ActivityUiState(
    val userScope: RideUserScope = RideUserScope.None,
    val analytics: RideAnalyticsSummary = RideAnalyticsSummary(),
    val visibleRides: List<RideHistorySummary> = emptyList(),
    val totalPersistedHistoryCount: Int = 0,
    val sortOption: RideSortOption = RideSortOption.MOST_RECENT,
    val dateFilter: RideDateFilter = RideDateFilter.ALL
)

/**
 * Drives the offline-first Activity ride-history dashboard, analytics, sorting/date filters,
 * and per-user isolated ride detail streams.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ActivityViewModel(
    private val rideHistoryRepository: RideHistoryRepository,
    private val nowMillisProvider: () -> Long = { System.currentTimeMillis() }
) : ViewModel() {

    private val userScope = MutableStateFlow<RideUserScope>(RideUserScope.None)
    private val sortOption = MutableStateFlow(RideSortOption.MOST_RECENT)
    private val dateFilter = MutableStateFlow(RideDateFilter.ALL)

    private val scopedRidesFlow: Flow<List<RideHistorySummary>> =
        userScope.flatMapLatest { scope ->
            rideHistoryRepository.observeUserRides(scope)
        }

    val uiState: StateFlow<ActivityUiState> = combine(
        userScope,
        scopedRidesFlow,
        sortOption,
        dateFilter
    ) { scope, rides, sort, filter ->
        val analytics = RideAnalyticsCalculator.calculateAnalytics(rides)
        val filteredSorted = RideAnalyticsCalculator.filterAndSortRides(
            rides = rides,
            sortOption = sort,
            dateFilter = filter,
            nowMillis = nowMillisProvider()
        )
        ActivityUiState(
            userScope = scope,
            analytics = analytics,
            visibleRides = filteredSorted,
            totalPersistedHistoryCount = analytics.totalRidesCount,
            sortOption = sort,
            dateFilter = filter
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = ActivityUiState()
    )

    fun onSessionModeChanged(mode: SessionMode) {
        userScope.value = when (mode) {
            is SessionMode.Authenticated -> RideUserScope.Authenticated(mode.uid)
            SessionMode.Preview -> RideUserScope.Preview
            SessionMode.Loading,
            SessionMode.Unauthenticated -> RideUserScope.None
        }
    }

    fun onSortOptionSelected(option: RideSortOption) {
        sortOption.value = option
    }

    fun onDateFilterSelected(filter: RideDateFilter) {
        dateFilter.value = filter
    }

    fun observeRideDetail(rideId: String): Flow<RideHistoryDetail?> {
        return userScope.flatMapLatest { scope ->
            rideHistoryRepository.observeRideDetail(rideId = rideId, scope = scope)
        }
    }

    companion object {
        fun factory(appContainer: AppContainer): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return ActivityViewModel(
                        rideHistoryRepository = appContainer.rideHistoryRepository
                    ) as T
                }
            }
    }
}
