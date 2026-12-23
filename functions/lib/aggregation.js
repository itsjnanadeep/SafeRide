"use strict";
Object.defineProperty(exports, "__esModule", { value: true });
exports.DEFAULT_CONFIG = void 0;
exports.toSpatialCellKey = toSpatialCellKey;
exports.neighborSpatialCellKeys = neighborSpatialCellKeys;
exports.haversineDistanceMeters = haversineDistanceMeters;
exports.angularDifferenceDegrees = angularDifferenceDegrees;
exports.isCompatibleCarriageway = isCompatibleCarriageway;
exports.evaluateClusterEvidence = evaluateClusterEvidence;
exports.DEFAULT_CONFIG = {
    spatialClusterRadiusMeters: 20,
    parallelRoadMaxHeadingDiffDegrees: 45,
    parallelRoadLateralSeparationMeters: 10,
    minObservationsForCandidate: 2,
    minIndependentContributorsForPromotion: 3,
    minIndependentRidesForPromotion: 3,
    evidenceWindowMillis: 30 * 24 * 60 * 60 * 1000,
    minConfidenceForHighConfidence: 0.6,
    minConfidenceForConfirmed: 0.75,
    maxReliableGpsAccuracyMeters: 30,
    maxHourlySubmissionsPerUser: 30,
    repairReportsToFlagRepairReported: 2,
    repairReportsToInactivate: 4,
    contradictoryFalsePositivePenaltyRatio: 0.4,
    cellDegreesApprox: 0.00018,
};
const EARTH_RADIUS_METERS = 6_371_000;
function toSpatialCellKey(latitude, longitude, cellDeg = exports.DEFAULT_CONFIG.cellDegreesApprox) {
    const latIdx = Math.floor(latitude / cellDeg);
    const lonIdx = Math.floor(longitude / cellDeg);
    return `${latIdx}_${lonIdx}`;
}
function neighborSpatialCellKeys(latitude, longitude, cellDeg = exports.DEFAULT_CONFIG.cellDegreesApprox) {
    const latIdx = Math.floor(latitude / cellDeg);
    const lonIdx = Math.floor(longitude / cellDeg);
    const keys = [];
    for (let dLat = -1; dLat <= 1; dLat++) {
        for (let dLon = -1; dLon <= 1; dLon++) {
            keys.push(`${latIdx + dLat}_${lonIdx + dLon}`);
        }
    }
    return keys;
}
function haversineDistanceMeters(lat1, lon1, lat2, lon2) {
    const toRad = (deg) => (deg * Math.PI) / 180;
    const dLat = toRad(lat2 - lat1);
    const dLon = toRad(lon2 - lon1);
    const rLat1 = toRad(lat1);
    const rLat2 = toRad(lat2);
    const a = Math.min(1, Math.max(0, Math.sin(dLat / 2) ** 2 + Math.cos(rLat1) * Math.cos(rLat2) * Math.sin(dLon / 2) ** 2));
    return EARTH_RADIUS_METERS * 2 * Math.asin(Math.sqrt(a));
}
function angularDifferenceDegrees(a, b) {
    const normA = ((a % 360) + 360) % 360;
    const normB = ((b % 360) + 360) % 360;
    const diff = Math.abs(normA - normB);
    return diff > 180 ? 360 - diff : diff;
}
function isCompatibleCarriageway(clusterLat, clusterLon, clusterBearing, obs, config = exports.DEFAULT_CONFIG) {
    const obsBearing = obs.isDirectionReliable ? obs.travelBearingDegrees : null;
    if (clusterBearing == null || obsBearing == null) {
        return true;
    }
    if (angularDifferenceDegrees(clusterBearing, obsBearing) > config.parallelRoadMaxHeadingDiffDegrees) {
        return false;
    }
    const metersPerDegLat = 111_320;
    const metersPerDegLon = 111_320 * Math.max(1e-4, Math.cos((clusterLat * Math.PI) / 180));
    const northMeters = (obs.latitude - clusterLat) * metersPerDegLat;
    const eastMeters = (obs.longitude - clusterLon) * metersPerDegLon;
    const rad = (clusterBearing * Math.PI) / 180;
    const lateralOffset = Math.abs(eastMeters * Math.cos(rad) - northMeters * Math.sin(rad));
    return lateralOffset <= config.parallelRoadLateralSeparationMeters;
}
function evaluateClusterEvidence(observations, feedbacks, centroidLat, centroidLon, nowMillis, config = exports.DEFAULT_CONFIG) {
    const windowStart = nowMillis - config.evidenceWindowMillis;
    const inWindow = observations.filter((o) => o.timestampMillis >= windowStart);
    const uniqueContributors = new Set(inWindow.map((o) => o.contributorRef));
    const uniqueRides = new Set(inWindow.map((o) => `${o.contributorRef}:${o.rideRef}`));
    const contributorCount = uniqueContributors.size;
    const rideCount = uniqueRides.size;
    const contributorFactor = Math.min(1, contributorCount / Math.max(1, config.minIndependentContributorsForPromotion)) * 0.4;
    const effectiveRides = contributorCount <= 1 ? 1 : Math.min(rideCount, contributorCount * 1.5);
    const rideFactor = Math.min(1, effectiveRides / Math.max(1, config.minIndependentRidesForPromotion)) * 0.2;
    const bestByContributor = new Map();
    for (const obs of inWindow) {
        const prev = bestByContributor.get(obs.contributorRef);
        if (!prev || obs.confidenceScore > prev.confidenceScore) {
            bestByContributor.set(obs.contributorRef, obs);
        }
    }
    const perContributor = Array.from(bestByContributor.values());
    const qualityFactor = perContributor.length === 0
        ? 0
        : (perContributor
            .map((o) => {
            const sev = o.severity === "HIGH" ? 1 : o.severity === "MEDIUM" ? 0.78 : 0.55;
            const conf = Math.min(1, Math.max(0.1, o.confidenceScore));
            return 0.5 * sev + 0.5 * conf;
        })
            .reduce((a, b) => a + b, 0) /
            perContributor.length) *
            0.2;
    const meanSpread = inWindow.length <= 1
        ? 0
        : inWindow
            .map((o) => haversineDistanceMeters(centroidLat, centroidLon, o.latitude, o.longitude))
            .reduce((a, b) => a + b, 0) / inWindow.length;
    const spatialFactor = inWindow.length === 0
        ? 0
        : Math.min(1, Math.max(0.2, 1 - meanSpread / Math.max(1, config.spatialClusterRadiusMeters))) * 0.1;
    const latestTs = inWindow.reduce((acc, o) => Math.max(acc, o.timestampMillis), nowMillis);
    const ageRatio = Math.max(0, (nowMillis - latestTs) / Math.max(1, config.evidenceWindowMillis));
    const freshnessFactor = inWindow.length === 0 ? 0 : Math.min(1, Math.max(0.25, Math.exp(-1.2 * ageRatio))) * 0.1;
    const latestFbByContributor = new Map();
    for (const fb of feedbacks) {
        const prev = latestFbByContributor.get(fb.contributorRef);
        if (!prev || fb.timestampMillis > prev.timestampMillis) {
            latestFbByContributor.set(fb.contributorRef, fb);
        }
    }
    const fbList = Array.from(latestFbByContributor.values());
    const repairCount = fbList.filter((f) => f.feedbackType === "REPAIR_EVIDENCE").length;
    const falsePositiveCount = fbList.filter((f) => f.feedbackType === "FALSE_POSITIVE").length;
    const stillPresentCount = fbList.filter((f) => f.feedbackType === "STILL_PRESENT").length;
    const netNegative = Math.max(0, repairCount + falsePositiveCount - stillPresentCount);
    const penalty = Math.min(0.65, netNegative * 0.18);
    const score = Math.min(1, Math.max(0, contributorFactor + rideFactor + qualityFactor + spatialFactor + freshnessFactor - penalty));
    const repairDominantRatio = contributorCount === 0 ? 0 : netNegative / contributorCount;
    let lifecycleStatus = "OBSERVED";
    if ((repairCount >= config.repairReportsToInactivate &&
        netNegative >= config.repairReportsToInactivate) ||
        (falsePositiveCount >= config.repairReportsToInactivate &&
            repairDominantRatio >= 1.0)) {
        lifecycleStatus = "INACTIVE";
    }
    else if ((repairCount >= config.repairReportsToFlagRepairReported ||
        (falsePositiveCount >= config.repairReportsToFlagRepairReported &&
            repairDominantRatio >= config.contradictoryFalsePositivePenaltyRatio)) &&
        netNegative >= config.repairReportsToFlagRepairReported) {
        lifecycleStatus = "REPAIR_REPORTED";
    }
    else if (contributorCount >= config.minIndependentContributorsForPromotion &&
        rideCount >= config.minIndependentRidesForPromotion &&
        score >= config.minConfidenceForConfirmed) {
        lifecycleStatus = "COMMUNITY_CONFIRMED";
    }
    else if (contributorCount >= config.minIndependentContributorsForPromotion &&
        rideCount >= config.minIndependentRidesForPromotion &&
        score >= config.minConfidenceForHighConfidence) {
        lifecycleStatus = "HIGH_CONFIDENCE";
    }
    else if (inWindow.length >= config.minObservationsForCandidate || rideCount >= config.minObservationsForCandidate) {
        lifecycleStatus = "CANDIDATE";
    }
    const highCount = perContributor.filter((o) => o.severity === "HIGH").length;
    const medCount = perContributor.filter((o) => o.severity === "MEDIUM").length;
    const severity = highCount >= Math.ceil(perContributor.length / 2)
        ? "HIGH"
        : highCount + medCount >= Math.ceil(perContributor.length / 2)
            ? "MEDIUM"
            : "LOW";
    return {
        lifecycleStatus,
        severity,
        confidenceScore: score,
        independentContributorCount: contributorCount,
        independentRideCount: rideCount,
        observationCount: inWindow.length,
        repairReportCount: repairCount,
        falsePositiveReportCount: falsePositiveCount,
        evidenceSummary: `${contributorCount} independent riders, ${rideCount} rides, ${inWindow.length} obs • Confidence ${Math.round(score * 100)}%`,
    };
}
//# sourceMappingURL=aggregation.js.map