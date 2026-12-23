package com.example.saferide.data.repository

import com.example.saferide.data.model.CommunityAggregationConfig
import com.example.saferide.data.model.CommunityFeedbackSubmission
import com.example.saferide.data.model.CommunityHazard
import com.example.saferide.data.model.CommunityHazardLifecycleStatus
import com.example.saferide.data.model.CommunityObservationSubmission
import com.example.saferide.data.model.HazardSeverity
import com.example.saferide.data.model.RoadConditionEventType
import com.example.saferide.domain.CommunityAggregationEngine
import com.example.saferide.domain.SubmissionIngestOutcome
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.Source
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.floor

/**
 * Signals a permanent validation/security rejection from Firestore rules rather than a
 * transient offline or network error so local queues do not retry malformed payloads indefinitely.
 */
class PermanentRemoteRejectionException(
    message: String,
    cause: Throwable? = null
) : IllegalArgumentException(message, cause)

/**
 * Abstraction over Firestore community backend endpoints so Android synchronization can run
 * against live Cloud Firestore in production and deterministic fake/emulator engines in tests.
 */
interface CommunityRemoteDataSource {
    suspend fun uploadObservation(observation: CommunityObservationSubmission): Result<Unit>
    suspend fun uploadFeedback(feedback: CommunityFeedbackSubmission): Result<Unit>
    suspend fun fetchHazardsUpdatedAfter(updatedAfterMillis: Long): Result<List<CommunityHazard>>
}

class FirestoreCommunityDataSource(
    private val firebaseAuth: FirebaseAuth,
    private val firestore: FirebaseFirestore,
    private val config: CommunityAggregationConfig = CommunityAggregationConfig(),
    private val networkTimeoutMillis: Long = DEFAULT_NETWORK_TIMEOUT_MILLIS
) : CommunityRemoteDataSource {

    override suspend fun uploadObservation(observation: CommunityObservationSubmission): Result<Unit> {
        val currentUser = firebaseAuth.currentUser
            ?: return Result.failure(IllegalStateException("Authentication required to upload observations."))
        if (currentUser.uid != observation.ownerUid) {
            return Result.failure(SecurityException("Observation owner mismatch."))
        }

        val docRef = firestore.collection(COLLECTION_OBSERVATIONS).document(observation.observationId)
        val payload = hashMapOf<String, Any?>(
            "observationId" to observation.observationId,
            "ownerUid" to currentUser.uid,
            "contributorRef" to observation.contributorRef,
            "rideRef" to observation.rideRef,
            "latitude" to observation.latitude,
            "longitude" to observation.longitude,
            "spatialCellKey" to spatialCellKey(observation.latitude, observation.longitude),
            "gpsAccuracyMeters" to observation.gpsAccuracyMeters.toDouble(),
            "speedMetersPerSecond" to observation.speedMetersPerSecond?.toDouble(),
            "travelBearingDegrees" to observation.travelBearingDegrees,
            "isDirectionReliable" to observation.isDirectionReliable,
            "timestampMillis" to observation.timestampMillis,
            "eventType" to observation.eventType.name,
            "severity" to observation.severity.name,
            "confidenceLevel" to observation.confidenceLevel.name,
            "confidenceScore" to observation.confidenceScore.toDouble(),
            "peakLinearAccelerationMps2" to observation.peakLinearAccelerationMps2.toDouble(),
            "source" to observation.source.name,
            "verificationStatus" to observation.verificationStatus.name,
            "createdAtMillis" to observation.createdAtMillis
        )

        return createIdempotent(docRef = docRef, payload = payload, expectedOwnerUid = currentUser.uid)
    }

    override suspend fun uploadFeedback(feedback: CommunityFeedbackSubmission): Result<Unit> {
        val currentUser = firebaseAuth.currentUser
            ?: return Result.failure(IllegalStateException("Authentication required to submit feedback."))
        if (currentUser.uid != feedback.ownerUid) {
            return Result.failure(SecurityException("Feedback owner mismatch."))
        }

        val docRef = firestore.collection(COLLECTION_FEEDBACK).document(feedback.feedbackId)
        val payload = hashMapOf<String, Any?>(
            "feedbackId" to feedback.feedbackId,
            "communityHazardId" to feedback.communityHazardId,
            "ownerUid" to currentUser.uid,
            "contributorRef" to feedback.contributorRef,
            "feedbackType" to feedback.feedbackType.name,
            "note" to feedback.note?.take(240),
            "timestampMillis" to feedback.timestampMillis
        )

        return createIdempotent(docRef = docRef, payload = payload, expectedOwnerUid = currentUser.uid)
    }

    override suspend fun fetchHazardsUpdatedAfter(updatedAfterMillis: Long): Result<List<CommunityHazard>> {
        return try {
            val collected = mutableListOf<CommunityHazard>()
            var cursor = updatedAfterMillis
            for (page in 0 until MAX_SYNC_PAGES) {
                val snapshot = withTimeoutOrNull(networkTimeoutMillis) {
                    firestore.collection(COLLECTION_HAZARDS)
                        .whereGreaterThan("updatedAtMillis", cursor)
                        .orderBy("updatedAtMillis", Query.Direction.ASCENDING)
                        .limit(SYNC_BATCH_LIMIT)
                        .get(Source.SERVER)
                        .await()
                } ?: return Result.failure(IllegalStateException("Timed out fetching community hazards from Firestore."))

                val pageItems = snapshot.documents.mapNotNull { doc ->
                    val lat = doc.getDouble("latitude") ?: return@mapNotNull null
                    val lon = doc.getDouble("longitude") ?: return@mapNotNull null
                    val categoryRaw = doc.getString("eventCategory") ?: RoadConditionEventType.POSSIBLE_IMPACT.name
                    val severityRaw = doc.getString("severity") ?: HazardSeverity.UNKNOWN.name
                    val lifecycleRaw = doc.getString("lifecycleStatus") ?: CommunityHazardLifecycleStatus.OBSERVED.name

                    CommunityHazard(
                        communityHazardId = doc.getString("communityHazardId") ?: doc.id,
                        latitude = lat,
                        longitude = lon,
                        eventCategory = RoadConditionEventType.entries.firstOrNull { it.name == categoryRaw }
                            ?: RoadConditionEventType.POSSIBLE_IMPACT,
                        severity = HazardSeverity.entries.firstOrNull { it.name == severityRaw }
                            ?: HazardSeverity.UNKNOWN,
                        confidenceScore = doc.getDouble("confidenceScore") ?: 0.0,
                        lifecycleStatus = CommunityHazardLifecycleStatus.entries.firstOrNull { it.name == lifecycleRaw }
                            ?: CommunityHazardLifecycleStatus.OBSERVED,
                        independentContributorCount = (doc.getLong("independentContributorCount") ?: 0L).toInt(),
                        independentRideCount = (doc.getLong("independentRideCount") ?: 0L).toInt(),
                        observationCount = (doc.getLong("observationCount") ?: 0L).toInt(),
                        repairReportCount = (doc.getLong("repairReportCount") ?: 0L).toInt(),
                        falsePositiveReportCount = (doc.getLong("falsePositiveReportCount") ?: 0L).toInt(),
                        firstObservedMillis = doc.getLong("firstObservedMillis") ?: 0L,
                        lastObservedMillis = doc.getLong("lastObservedMillis") ?: 0L,
                        updatedAtMillis = doc.getLong("updatedAtMillis") ?: 0L,
                        evidenceSummary = doc.getString("evidenceSummary") ?: "Community observation cluster",
                        matchesCsvHazardId = doc.getString("matchesCsvHazardId"),
                        travelBearingDegrees = doc.getDouble("travelBearingDegrees"),
                        sourceLabel = doc.getString("sourceLabel") ?: "COMMUNITY"
                    )
                }
                collected.addAll(pageItems)
                if (snapshot.documents.size < SYNC_BATCH_LIMIT) {
                    break
                }
                val pageMax = pageItems.maxOfOrNull { it.updatedAtMillis } ?: break
                if (pageMax <= cursor) break
                cursor = pageMax
            }
            Result.success(collected)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private suspend fun createIdempotent(
        docRef: DocumentReference,
        payload: Map<String, Any?>,
        expectedOwnerUid: String
    ): Result<Unit> {
        return try {
            val completed = withTimeoutOrNull(networkTimeoutMillis) {
                docRef.set(payload).await()
                true
            }
            if (completed == true) {
                Result.success(Unit)
            } else {
                // Firestore SDK queues writes locally when offline so Task.await() won't finish;
                // returning failure keeps SyncRepository unlocked and queues a Room retry cleanly.
                Result.failure(IllegalStateException("Timed out waiting for Firestore write confirmation."))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (e is FirebaseFirestoreException) {
                if (e.code == FirebaseFirestoreException.Code.PERMISSION_DENIED) {
                    // Attempting set() on an already-created immutable doc triggers update -> PERMISSION_DENIED.
                    // Check SERVER only after set() failed so missing-doc reads never fail rules unnecessarily.
                    val alreadyOwnedOnServer = runCatching {
                        withTimeoutOrNull(networkTimeoutMillis) {
                            val existing = docRef.get(Source.SERVER).await()
                            existing.exists() && existing.getString("ownerUid") == expectedOwnerUid
                        } ?: false
                    }.getOrDefault(false)
                    if (alreadyOwnedOnServer) {
                        return Result.success(Unit)
                    }
                    return Result.failure(
                        PermanentRemoteRejectionException(
                            e.localizedMessage ?: "Submission rejected by Firestore security rules.",
                            e
                        )
                    )
                }
                if (e.code == FirebaseFirestoreException.Code.INVALID_ARGUMENT ||
                    e.code == FirebaseFirestoreException.Code.ALREADY_EXISTS
                ) {
                    return Result.failure(
                        PermanentRemoteRejectionException(
                            e.localizedMessage ?: "Submission failed validation.",
                            e
                        )
                    )
                }
            }
            Result.failure(e)
        }
    }

    private fun spatialCellKey(latitude: Double, longitude: Double): String {
        val latIdx = floor(latitude / config.cellDegreesApprox).toLong()
        val lonIdx = floor(longitude / config.cellDegreesApprox).toLong()
        return "${latIdx}_${lonIdx}"
    }

    companion object {
        const val COLLECTION_OBSERVATIONS = "community_observations"
        const val COLLECTION_HAZARDS = "community_hazards"
        const val COLLECTION_FEEDBACK = "community_hazard_feedback"
        private const val SYNC_BATCH_LIMIT = 250L
        private const val MAX_SYNC_PAGES = 4
        private const val DEFAULT_NETWORK_TIMEOUT_MILLIS = 12_000L
    }
}

/**
 * Deterministic in-memory fake backed by [CommunityAggregationEngine] for unit tests,
 * supporting simulated offline failures, replay checks, and client write-restriction verification.
 */
class FakeEngineCommunityRemoteDataSource(
    val engine: CommunityAggregationEngine = CommunityAggregationEngine(),
    var failUploadsWithError: String? = null,
    var failDownloadsWithError: String? = null
) : CommunityRemoteDataSource {

    val uploadedObservationIds = mutableListOf<String>()
    val uploadedFeedbackIds = mutableListOf<String>()
    var fetchCallCount = 0
        private set

    override suspend fun uploadObservation(observation: CommunityObservationSubmission): Result<Unit> {
        failUploadsWithError?.let { return Result.failure(IllegalStateException(it)) }
        uploadedObservationIds.add(observation.observationId)
        return when (val outcome = engine.submitObservation(observation)) {
            is SubmissionIngestOutcome.Accepted -> Result.success(Unit)
            is SubmissionIngestOutcome.Rejected -> Result.failure(IllegalArgumentException(outcome.reason))
        }
    }

    override suspend fun uploadFeedback(feedback: CommunityFeedbackSubmission): Result<Unit> {
        failUploadsWithError?.let { return Result.failure(IllegalStateException(it)) }
        uploadedFeedbackIds.add(feedback.feedbackId)
        val updated = engine.submitFeedback(feedback)
        return if (updated != null) {
            Result.success(Unit)
        } else {
            Result.failure(IllegalArgumentException("Unknown community hazard ${feedback.communityHazardId}"))
        }
    }

    override suspend fun fetchHazardsUpdatedAfter(updatedAfterMillis: Long): Result<List<CommunityHazard>> {
        fetchCallCount++
        failDownloadsWithError?.let { return Result.failure(IllegalStateException(it)) }
        return Result.success(engine.getHazardsUpdatedAfter(updatedAfterMillis))
    }

    fun attemptDirectClientPromotion(hazardId: String, requestedStatus: CommunityHazardLifecycleStatus): Boolean {
        // Security invariant: client apps are never permitted to directly force COMMUNITY_CONFIRMED.
        if (requestedStatus == CommunityHazardLifecycleStatus.COMMUNITY_CONFIRMED) {
            return false
        }
        return false
    }
}
