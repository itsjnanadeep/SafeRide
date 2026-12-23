package com.example.saferide.data.repository

import android.content.Context
import com.example.saferide.data.model.HazardDatasetLoadResult
import com.example.saferide.data.model.HazardDatasetState
import com.example.saferide.data.model.NearbyHazard
import com.example.saferide.data.model.RoadHazard
import com.example.saferide.domain.HazardCsvParser
import com.example.saferide.domain.HazardSpatialSearch
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.Reader

/**
 * Local offline repository for the SafeRide hazard dataset.
 * Parses the CSV once and serves subsequent nearby-hazard queries strictly from memory.
 */
interface HazardRepository {
    val datasetState: StateFlow<HazardDatasetState>

    suspend fun loadDatasetOnce(): HazardDatasetLoadResult

    fun findNearbyActiveHazards(
        latitude: Double,
        longitude: Double,
        radiusMeters: Double = HazardSpatialSearch.DEFAULT_RADIUS_METERS,
        limit: Int? = null
    ): List<NearbyHazard>

    fun getAllHazards(): List<RoadHazard>

    fun getActiveHazards(): List<RoadHazard>
}

class LocalHazardRepository(
    private val readerProvider: () -> Reader,
    private val csvParser: HazardCsvParser = HazardCsvParser(),
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) : HazardRepository {

    private val loadMutex = Mutex()

    @Volatile
    private var cachedResult: HazardDatasetLoadResult? = null

    private val _datasetState = MutableStateFlow<HazardDatasetState>(HazardDatasetState.NotLoaded)
    override val datasetState: StateFlow<HazardDatasetState> = _datasetState.asStateFlow()

    override suspend fun loadDatasetOnce(): HazardDatasetLoadResult {
        cachedResult?.let { return it }

        return loadMutex.withLock {
            cachedResult?.let { return@withLock it }

            _datasetState.value = HazardDatasetState.Loading
            try {
                val parsed = withContext(ioDispatcher) {
                    readerProvider().use { reader ->
                        csvParser.parse(reader)
                    }
                }
                cachedResult = parsed
                _datasetState.value = HazardDatasetState.Loaded(parsed)
                parsed
            } catch (error: Exception) {
                val message = error.localizedMessage ?: "Unable to read local hazard CSV."
                _datasetState.value = HazardDatasetState.Error(message)
                HazardDatasetLoadResult(
                    allHazards = emptyList(),
                    activeHazards = emptyList(),
                    totalRecordsCount = 0,
                    activeRecordsCount = 0,
                    excludedFixedCount = 0,
                    unknownSeverityActiveCount = 0,
                    failures = emptyList()
                )
            }
        }
    }

    override fun findNearbyActiveHazards(
        latitude: Double,
        longitude: Double,
        radiusMeters: Double,
        limit: Int?
    ): List<NearbyHazard> {
        val active = cachedResult?.activeHazards ?: return emptyList()
        return HazardSpatialSearch.findNearbyActiveHazards(
            hazards = active,
            centerLatitude = latitude,
            centerLongitude = longitude,
            radiusMeters = radiusMeters,
            limit = limit
        )
    }

    override fun getAllHazards(): List<RoadHazard> = cachedResult?.allHazards.orEmpty()

    override fun getActiveHazards(): List<RoadHazard> = cachedResult?.activeHazards.orEmpty()

    companion object {
        const val ASSET_FILE_NAME = "saferide_hazards_clean.csv"

        fun fromAssets(
            context: Context,
            assetFileName: String = ASSET_FILE_NAME
        ): LocalHazardRepository {
            val appContext = context.applicationContext
            return LocalHazardRepository(
                readerProvider = {
                    appContext.assets.open(assetFileName).bufferedReader(Charsets.UTF_8)
                }
            )
        }
    }
}
