"use strict";
Object.defineProperty(exports, "__esModule", { value: true });
exports.onFeedbackCreated = exports.onObservationCreated = void 0;
const node_crypto_1 = require("node:crypto");
const app_1 = require("firebase-admin/app");
const firestore_1 = require("firebase-admin/firestore");
const firestore_2 = require("firebase-functions/v2/firestore");
const aggregation_1 = require("./aggregation");
(0, app_1.initializeApp)();
const db = (0, firestore_1.getFirestore)();
const MAX_OBSERVATIONS_STORED_PER_CLUSTER = 200;
function clusterSuffixFromId(id) {
    return (0, node_crypto_1.createHash)("sha256").update(id).digest("hex").slice(0, 16);
}
/**
 * Trusted server-side trigger executing when an authenticated client uploads an observation.
 * Uses Admin SDK transactions (strictly executing ALL reads before ANY writes) to enforce
 * per-user rate limits, deduplicate replayed deliveries, run bounded 3x3 cell spatial queries,
 * separate opposite/parallel carriageways, and control community_hazards lifecycle promotion.
 */
exports.onObservationCreated = (0, firestore_2.onDocumentCreated)("community_observations/{observationId}", async (event) => {
    const snapshot = event.data;
    if (!snapshot)
        return;
    const data = snapshot.data();
    const obsId = event.params.observationId;
    const ownerUid = String(data.ownerUid || "");
    const contributorRef = String(data.contributorRef || "");
    const rideRef = String(data.rideRef || "");
    if (!contributorRef || contributorRef.length < 16 || !rideRef || rideRef.length < 16) {
        return;
    }
    const rawEventType = String(data.eventType || "");
    if (rawEventType !== "POSSIBLE_IMPACT" && rawEventType !== "ROUGH_ROAD") {
        return;
    }
    const rawSeverity = String(data.severity || "");
    if (rawSeverity !== "LOW" && rawSeverity !== "MEDIUM" && rawSeverity !== "HIGH") {
        return;
    }
    const observation = {
        observationId: obsId,
        contributorRef,
        rideRef,
        latitude: Number(data.latitude),
        longitude: Number(data.longitude),
        gpsAccuracyMeters: Number(data.gpsAccuracyMeters),
        travelBearingDegrees: data.travelBearingDegrees === null || data.travelBearingDegrees === undefined
            ? null
            : Number(data.travelBearingDegrees),
        isDirectionReliable: Boolean(data.isDirectionReliable),
        timestampMillis: Number(data.timestampMillis),
        eventType: rawEventType,
        severity: rawSeverity,
        confidenceScore: Number(data.confidenceScore ?? 0.5),
        peakLinearAccelerationMps2: Number(data.peakLinearAccelerationMps2 ?? 0),
    };
    if (!Number.isFinite(observation.latitude) ||
        observation.latitude < -90 ||
        observation.latitude > 90 ||
        !Number.isFinite(observation.longitude) ||
        observation.longitude < -180 ||
        observation.longitude > 180 ||
        !Number.isFinite(observation.gpsAccuracyMeters) ||
        observation.gpsAccuracyMeters <= 0 ||
        observation.gpsAccuracyMeters > aggregation_1.DEFAULT_CONFIG.maxReliableGpsAccuracyMeters ||
        !Number.isFinite(observation.timestampMillis) ||
        !Number.isFinite(observation.peakLinearAccelerationMps2) ||
        observation.peakLinearAccelerationMps2 <= 0) {
        return;
    }
    const nowMillis = Date.now();
    const rateRef = db.collection("contributor_rate_limits").doc(ownerUid || contributorRef);
    const receiptRef = db.collection("observation_ingest_receipts").doc(obsId);
    const cellKeys = (0, aggregation_1.neighborSpatialCellKeys)(observation.latitude, observation.longitude);
    await db.runTransaction(async (tx) => {
        // ALL Firestore transaction reads MUST happen before ANY writes.
        const receiptSnap = await tx.get(receiptRef);
        if (receiptSnap.exists) {
            // Idempotent Cloud Functions retry guard: already aggregated.
            return;
        }
        const rateSnap = await tx.get(rateRef);
        const clusterSnap = await tx.get(db
            .collection("community_clusters")
            .where("spatialCellKey", "in", cellKeys.slice(0, 10))
            .where("eventType", "==", observation.eventType));
        const hourCutoff = nowMillis - 60 * 60 * 1000;
        const existingTimestamps = rateSnap.exists
            ? (rateSnap.data()?.timestamps || []).filter((t) => t >= hourCutoff)
            : [];
        if (existingTimestamps.length >= aggregation_1.DEFAULT_CONFIG.maxHourlySubmissionsPerUser) {
            return;
        }
        const targetDoc = clusterSnap.docs.find((doc) => {
            const c = doc.data();
            const dist = (0, aggregation_1.haversineDistanceMeters)(Number(c.centroidLat), Number(c.centroidLon), observation.latitude, observation.longitude);
            if (dist > aggregation_1.DEFAULT_CONFIG.spatialClusterRadiusMeters)
                return false;
            return (0, aggregation_1.isCompatibleCarriageway)(Number(c.centroidLat), Number(c.centroidLon), c.travelBearingDegrees, observation);
        });
        const primaryCell = (0, aggregation_1.toSpatialCellKey)(observation.latitude, observation.longitude);
        const clusterRef = targetDoc
            ? targetDoc.ref
            : db.collection("community_clusters").doc(`ch_${primaryCell}_${clusterSuffixFromId(obsId)}`);
        const existingObs = targetDoc
            ? (targetDoc.data().observations || [])
            : [];
        if (existingObs.some((o) => o.observationId === observation.observationId)) {
            tx.set(receiptRef, {
                observationId: obsId,
                clusterId: clusterRef.id,
                processedAtMillis: nowMillis,
            });
            return;
        }
        // Guard cluster document size while preserving distinct independent contributor coverage.
        const nextObsAll = [...existingObs, observation];
        const nextObs = nextObsAll.length <= MAX_OBSERVATIONS_STORED_PER_CLUSTER
            ? nextObsAll
            : nextObsAll.slice(nextObsAll.length - MAX_OBSERVATIONS_STORED_PER_CLUSTER);
        const feedbacks = targetDoc
            ? (targetDoc.data().feedbacks || [])
            : [];
        const centroidLat = nextObs.reduce((s, o) => s + o.latitude, 0) / nextObs.length;
        const centroidLon = nextObs.reduce((s, o) => s + o.longitude, 0) / nextObs.length;
        const prevStatus = targetDoc ? targetDoc.data().lifecycleStatus : null;
        const evalResult = (0, aggregation_1.evaluateClusterEvidence)(nextObs, feedbacks, centroidLat, centroidLon, nowMillis);
        const prevFirst = targetDoc?.data().firstObservedMillis;
        const firstObservedMillis = prevFirst !== undefined
            ? Math.min(prevFirst, observation.timestampMillis)
            : Math.min(...nextObs.map((o) => o.timestampMillis));
        const lastObservedMillis = Math.max(...nextObs.map((o) => o.timestampMillis));
        const bearing = targetDoc?.data().travelBearingDegrees ??
            (observation.isDirectionReliable ? observation.travelBearingDegrees : null);
        // Now execute all writes atomically.
        existingTimestamps.push(nowMillis);
        tx.set(rateRef, { timestamps: existingTimestamps, updatedAtMillis: nowMillis });
        tx.set(receiptRef, {
            observationId: obsId,
            clusterId: clusterRef.id,
            processedAtMillis: nowMillis,
        });
        tx.set(clusterRef, {
            clusterId: clusterRef.id,
            spatialCellKey: (0, aggregation_1.toSpatialCellKey)(centroidLat, centroidLon),
            centroidLat,
            centroidLon,
            eventType: observation.eventType,
            travelBearingDegrees: bearing ?? null,
            observations: nextObs,
            feedbacks,
            firstObservedMillis,
            lifecycleStatus: evalResult.lifecycleStatus,
            updatedAtMillis: nowMillis,
        });
        // Anonymized public hazard document — ZERO ownerUid or contributorRef fields.
        const hazardRef = db.collection("community_hazards").doc(clusterRef.id);
        tx.set(hazardRef, {
            communityHazardId: clusterRef.id,
            latitude: centroidLat,
            longitude: centroidLon,
            eventCategory: observation.eventType,
            severity: evalResult.severity,
            confidenceScore: evalResult.confidenceScore,
            lifecycleStatus: evalResult.lifecycleStatus,
            independentContributorCount: evalResult.independentContributorCount,
            independentRideCount: evalResult.independentRideCount,
            observationCount: evalResult.observationCount,
            repairReportCount: evalResult.repairReportCount,
            falsePositiveReportCount: evalResult.falsePositiveReportCount,
            firstObservedMillis,
            lastObservedMillis,
            updatedAtMillis: nowMillis,
            evidenceSummary: evalResult.evidenceSummary,
            sourceLabel: "COMMUNITY",
            travelBearingDegrees: bearing ?? null,
        });
        if (prevStatus !== evalResult.lifecycleStatus) {
            const auditRef = db.collection("hazard_evidence_audit").doc();
            tx.set(auditRef, {
                auditId: auditRef.id,
                communityHazardId: clusterRef.id,
                previousStatus: prevStatus,
                newStatus: evalResult.lifecycleStatus,
                reason: `Server aggregation after observation ${obsId}`,
                timestampMillis: nowMillis,
            });
        }
    });
});
/**
 * Re-evaluates community hazard confidence when independent repair or false-positive evidence arrives.
 * Never deletes original observation records; appends an audit entry on lifecycle transitions.
 */
exports.onFeedbackCreated = (0, firestore_2.onDocumentCreated)("community_hazard_feedback/{feedbackId}", async (event) => {
    const snap = event.data;
    if (!snap)
        return;
    const data = snap.data();
    const hazardId = String(data.communityHazardId || "");
    const contributorRef = String(data.contributorRef || "");
    const rawFeedbackType = String(data.feedbackType || "");
    if (!hazardId ||
        contributorRef.length < 16 ||
        (rawFeedbackType !== "REPAIR_EVIDENCE" &&
            rawFeedbackType !== "FALSE_POSITIVE" &&
            rawFeedbackType !== "STILL_PRESENT")) {
        return;
    }
    const feedback = {
        feedbackId: event.params.feedbackId,
        contributorRef,
        feedbackType: rawFeedbackType,
        timestampMillis: Number(data.timestampMillis || Date.now()),
    };
    const clusterRef = db.collection("community_clusters").doc(hazardId);
    const hazardRef = db.collection("community_hazards").doc(hazardId);
    const nowMillis = Date.now();
    await db.runTransaction(async (tx) => {
        const clusterSnap = await tx.get(clusterRef);
        if (!clusterSnap.exists)
            return;
        const cData = clusterSnap.data();
        const observations = cData.observations || [];
        const existingFeedbacks = cData.feedbacks || [];
        if (existingFeedbacks.some((f) => f.feedbackId === feedback.feedbackId))
            return;
        const nextFeedbacks = [...existingFeedbacks, feedback];
        const centroidLat = Number(cData.centroidLat);
        const centroidLon = Number(cData.centroidLon);
        const evalResult = (0, aggregation_1.evaluateClusterEvidence)(observations, nextFeedbacks, centroidLat, centroidLon, nowMillis);
        const prevStatus = String(cData.lifecycleStatus || "OBSERVED");
        tx.update(clusterRef, {
            feedbacks: nextFeedbacks,
            lifecycleStatus: evalResult.lifecycleStatus,
            updatedAtMillis: nowMillis,
        });
        tx.set(hazardRef, {
            communityHazardId: hazardId,
            severity: evalResult.severity,
            confidenceScore: evalResult.confidenceScore,
            lifecycleStatus: evalResult.lifecycleStatus,
            repairReportCount: evalResult.repairReportCount,
            falsePositiveReportCount: evalResult.falsePositiveReportCount,
            updatedAtMillis: nowMillis,
            evidenceSummary: evalResult.evidenceSummary,
        }, { merge: true });
        if (prevStatus !== evalResult.lifecycleStatus) {
            const auditRef = db.collection("hazard_evidence_audit").doc();
            tx.set(auditRef, {
                auditId: auditRef.id,
                communityHazardId: hazardId,
                previousStatus: prevStatus,
                newStatus: evalResult.lifecycleStatus,
                reason: `Feedback ${feedback.feedbackType} (${feedback.feedbackId})`,
                timestampMillis: nowMillis,
            });
        }
    });
});
//# sourceMappingURL=index.js.map