package com.example.saferide.domain

import android.content.Context
import com.example.saferide.data.local.SafeRideDatabase
import com.example.saferide.data.model.RawAccelerometerSample
import com.example.saferide.data.model.SpeechEngineStatus
import com.example.saferide.data.model.SpeechRequest
import com.example.saferide.data.repository.AuthRepository
import com.example.saferide.data.repository.CommunityContributionPreferencesRepository
import com.example.saferide.data.repository.CommunityRemoteDataSource
import com.example.saferide.data.repository.CommunitySyncRepository
import com.example.saferide.data.repository.FakeEngineCommunityRemoteDataSource
import com.example.saferide.data.repository.FirebaseAuthRepository
import com.example.saferide.data.repository.FirestoreCommunityDataSource
import com.example.saferide.data.repository.FirestoreUserProfileRepository
import com.example.saferide.data.repository.HazardRepository
import com.example.saferide.data.repository.InMemoryCommunityContributionPreferencesRepository
import com.example.saferide.data.repository.InMemoryRideHistoryRepository
import com.example.saferide.data.repository.InMemoryRoadConditionPreferencesRepository
import com.example.saferide.data.repository.InMemoryVoiceAlertPreferencesRepository
import com.example.saferide.data.repository.LocalHazardRepository
import com.example.saferide.data.repository.LocalRoadConditionRepository
import com.example.saferide.data.repository.LocalSafetyRepository
import com.example.saferide.data.repository.RideHistoryRepository
import com.example.saferide.data.repository.RideTrackingManager
import com.example.saferide.data.repository.RoadConditionPreferencesRepository
import com.example.saferide.data.repository.RoadConditionRepository
import com.example.saferide.data.repository.RoomRideHistoryRepository
import com.example.saferide.data.repository.SafetyRepository
import com.example.saferide.data.repository.SharedPreferencesCommunityContributionRepository
import com.example.saferide.data.repository.SharedPreferencesRoadConditionRepository
import com.example.saferide.data.repository.SharedPreferencesVoiceAlertRepository
import com.example.saferide.data.repository.UnifiedHazardRepository
import com.example.saferide.data.repository.UserProfileRepository
import com.example.saferide.data.repository.VoiceAlertPreferencesRepository
import com.example.saferide.service.AccelerometerSensorSource
import com.example.saferide.service.ActiveRideAlertController
import com.example.saferide.service.AndroidAccelerometerSensorSource
import com.example.saferide.service.AndroidTextToSpeechEngine
import com.example.saferide.service.CommunityIntelligenceCoordinator
import com.example.saferide.service.RidePersistenceCoordinator
import com.example.saferide.service.RoadConditionMonitor
import com.example.saferide.service.SpeechEngine
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.StringReader

/**
 * Process-scoped manual dependency container connecting repositories and use cases.
 */
class AppContainer(private val context: Context? = null) {
    private val firebaseAuth: FirebaseAuth by lazy { FirebaseAuth.getInstance() }
    private val firestore: FirebaseFirestore by lazy { FirebaseFirestore.getInstance() }

    private val authRepository: AuthRepository by lazy { FirebaseAuthRepository(firebaseAuth) }
    private val userProfileRepository: UserProfileRepository by lazy {
        FirestoreUserProfileRepository(firestore)
    }
    private val safetyRepository: SafetyRepository = LocalSafetyRepository()

    val localCsvHazardRepository: HazardRepository by lazy {
        val appContext = context?.applicationContext
        if (appContext != null) {
            LocalHazardRepository.fromAssets(appContext)
        } else {
            LocalHazardRepository(readerProvider = { StringReader("") })
        }
    }

    val communityContributionPreferencesRepository: CommunityContributionPreferencesRepository by lazy {
        val appContext = context?.applicationContext
        if (appContext != null) {
            SharedPreferencesCommunityContributionRepository(appContext)
        } else {
            InMemoryCommunityContributionPreferencesRepository()
        }
    }

    private val communityRemoteDataSource: CommunityRemoteDataSource by lazy {
        if (context != null) {
            FirestoreCommunityDataSource(firebaseAuth, firestore)
        } else {
            FakeEngineCommunityRemoteDataSource()
        }
    }

    val communitySyncRepository: CommunitySyncRepository by lazy {
        val db = database
        CommunitySyncRepository(
            preferencesRepository = communityContributionPreferencesRepository,
            observationDao = db?.pendingCommunityObservationDao(),
            cachedHazardDao = db?.cachedCommunityHazardDao(),
            feedbackDao = db?.pendingHazardFeedbackDao(),
            syncMetadataDao = db?.communitySyncMetadataDao(),
            remoteDataSource = communityRemoteDataSource
        )
    }

    val hazardRepository: HazardRepository by lazy {
        UnifiedHazardRepository(
            localHazardRepository = localCsvHazardRepository,
            communityHazards = communitySyncRepository.cachedCommunityHazards
        )
    }

    val voiceAlertPreferencesRepository: VoiceAlertPreferencesRepository by lazy {
        val appContext = context?.applicationContext
        if (appContext != null) {
            SharedPreferencesVoiceAlertRepository(appContext)
        } else {
            InMemoryVoiceAlertPreferencesRepository()
        }
    }

    val roadConditionPreferencesRepository: RoadConditionPreferencesRepository by lazy {
        val appContext = context?.applicationContext
        if (appContext != null) {
            SharedPreferencesRoadConditionRepository(appContext)
        } else {
            InMemoryRoadConditionPreferencesRepository()
        }
    }

    val roadConditionRepository: RoadConditionRepository by lazy { LocalRoadConditionRepository() }

    private val database: SafeRideDatabase? by lazy {
        context?.applicationContext?.let { SafeRideDatabase.buildPersistent(it) }
    }

    val rideHistoryRepository: RideHistoryRepository by lazy {
        val db = database
        if (db != null) {
            RoomRideHistoryRepository(
                rideDao = db.rideDao(),
                eventDao = db.roadConditionEventDao(),
                routePointDao = db.rideRoutePointDao()
            )
        } else {
            InMemoryRideHistoryRepository()
        }
    }

    private val accelerometerSensorSource: AccelerometerSensorSource by lazy {
        val appContext = context?.applicationContext
        if (appContext != null) {
            AndroidAccelerometerSensorSource(appContext)
        } else {
            NoOpAccelerometerSensorSource()
        }
    }

    private val speechEngine: SpeechEngine by lazy {
        val appContext = context?.applicationContext
        if (appContext != null) {
            AndroidTextToSpeechEngine(appContext)
        } else {
            NoOpSpeechEngine()
        }
    }

    val attemptLoginUseCase: AttemptLoginUseCase by lazy { AttemptLoginUseCase(authRepository) }
    val attemptSignupUseCase: AttemptSignupUseCase by lazy {
        AttemptSignupUseCase(authRepository, userProfileRepository)
    }
    val sendPasswordResetUseCase: SendPasswordResetUseCase by lazy {
        SendPasswordResetUseCase(authRepository)
    }
    val getCurrentUserUseCase: GetCurrentUserUseCase by lazy {
        GetCurrentUserUseCase(authRepository)
    }
    val loadUserProfileUseCase: LoadUserProfileUseCase by lazy {
        LoadUserProfileUseCase(userProfileRepository)
    }
    val saveUserProfileUseCase: SaveUserProfileUseCase by lazy {
        SaveUserProfileUseCase(userProfileRepository)
    }
    val signOutUseCase: SignOutUseCase by lazy { SignOutUseCase(authRepository) }
    val getHomeDashboardUseCase: GetHomeDashboardUseCase = GetHomeDashboardUseCase(safetyRepository)
    val rideTrackingManager: RideTrackingManager by lazy { RideTrackingManager() }

    val activeRideAlertController: ActiveRideAlertController by lazy {
        ActiveRideAlertController(
            rideTrackingManager = rideTrackingManager,
            hazardRepository = hazardRepository,
            preferencesRepository = voiceAlertPreferencesRepository,
            speechEngine = speechEngine
        )
    }

    val roadConditionMonitor: RoadConditionMonitor by lazy {
        RoadConditionMonitor(
            sensorSource = accelerometerSensorSource,
            rideTrackingManager = rideTrackingManager,
            preferencesRepository = roadConditionPreferencesRepository,
            roadConditionRepository = roadConditionRepository
        )
    }

    val ridePersistenceCoordinator: RidePersistenceCoordinator by lazy {
        RidePersistenceCoordinator(
            rideTrackingManager = rideTrackingManager,
            roadConditionRepository = roadConditionRepository,
            rideHistoryRepository = rideHistoryRepository,
            currentUserIdProvider = { authRepository.getCurrentUser()?.uid }
        )
    }

    val communityIntelligenceCoordinator: CommunityIntelligenceCoordinator by lazy {
        CommunityIntelligenceCoordinator(
            rideTrackingManager = rideTrackingManager,
            roadConditionRepository = roadConditionRepository,
            preferencesRepository = communityContributionPreferencesRepository,
            syncRepository = communitySyncRepository,
            currentUserIdProvider = { authRepository.getCurrentUser()?.uid }
        )
    }

    private class NoOpAccelerometerSensorSource : AccelerometerSensorSource {
        override fun isAccelerometerAvailable(): Boolean = false
        override fun register(onSample: (RawAccelerometerSample) -> Unit): Boolean = false
        override fun unregister() = Unit
    }

    private class NoOpSpeechEngine : SpeechEngine {
        override val status: StateFlow<SpeechEngineStatus> =
            MutableStateFlow(SpeechEngineStatus.UNINITIALIZED)

        override fun initialize() = Unit

        override fun speak(
            request: SpeechRequest,
            onDone: (utteranceId: String) -> Unit,
            onError: (utteranceId: String) -> Unit
        ): Boolean = false

        override fun stopAndClear() = Unit

        override fun shutdown() = Unit
    }
}
