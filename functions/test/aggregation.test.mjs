import test from "node:test";
import assert from "node:assert/strict";
import {
  DEFAULT_CONFIG,
  evaluateClusterEvidence,
  haversineDistanceMeters,
  isCompatibleCarriageway,
  neighborSpatialCellKeys,
  toSpatialCellKey,
} from "../lib/aggregation.js";

test("single observation stays OBSERVED and does not promote", () => {
  const now = 1_700_000_000_000;
  const res = evaluateClusterEvidence(
    [
      {
        observationId: "o1",
        contributorRef: "contrib_aaaaaaaaaaaaaaaa",
        rideRef: "ride_1111111111111111",
        latitude: 12.9716,
        longitude: 77.5946,
        gpsAccuracyMeters: 8,
        timestampMillis: now - 10_000,
        eventType: "POSSIBLE_IMPACT",
        severity: "HIGH",
        confidenceScore: 0.9,
        peakLinearAccelerationMps2: 19,
      },
    ],
    [],
    12.9716,
    77.5946,
    now
  );
  assert.equal(res.lifecycleStatus, "OBSERVED");
  assert.equal(res.independentContributorCount, 1);
});

test("three independent riders confirm hazard while one rider with three rides stays blocked", () => {
  const now = 1_700_000_000_000;
  const sameRiderThreeRides = evaluateClusterEvidence(
    [1, 2, 3].map((i) => ({
      observationId: `obs_${i}`,
      contributorRef: "single_contributor_aaaaaaaa",
      rideRef: `ride_${i}_aaaaaaaaaaaaaaaa`,
      latitude: 12.9716,
      longitude: 77.5946,
      gpsAccuracyMeters: 7,
      timestampMillis: now - i * 10_000,
      eventType: "POSSIBLE_IMPACT",
      severity: "HIGH",
      confidenceScore: 0.95,
      peakLinearAccelerationMps2: 20,
    })),
    [],
    12.9716,
    77.5946,
    now
  );
  assert.equal(sameRiderThreeRides.independentContributorCount, 1);
  assert.notEqual(sameRiderThreeRides.lifecycleStatus, "COMMUNITY_CONFIRMED");

  const threeRiders = evaluateClusterEvidence(
    [1, 2, 3].map((i) => ({
      observationId: `ind_${i}`,
      contributorRef: `contrib_${i}_aaaaaaaaaaaaaaa`,
      rideRef: `ride_${i}_aaaaaaaaaaaaaaaa`,
      latitude: 12.9716,
      longitude: 77.5946,
      gpsAccuracyMeters: 7,
      timestampMillis: now - i * 10_000,
      eventType: "POSSIBLE_IMPACT",
      severity: "HIGH",
      confidenceScore: 0.92,
      peakLinearAccelerationMps2: 19,
    })),
    [],
    12.9716,
    77.5946,
    now
  );
  assert.equal(threeRiders.independentContributorCount, 3);
  assert.equal(threeRiders.lifecycleStatus, "COMMUNITY_CONFIRMED");
});

test("opposite direction and laterally separated parallel carriageways do not combine", () => {
  const opposite = isCompatibleCarriageway(12.9716, 77.5946, 90, {
    observationId: "opp1",
    contributorRef: "contrib_2_aaaaaaaaaaaaaaa",
    rideRef: "ride_2_aaaaaaaaaaaaaaaa",
    latitude: 12.97162,
    longitude: 77.59465,
    gpsAccuracyMeters: 8,
    travelBearingDegrees: 270,
    isDirectionReliable: true,
    timestampMillis: 1_700_000_000_000,
    eventType: "POSSIBLE_IMPACT",
    severity: "MEDIUM",
    confidenceScore: 0.8,
    peakLinearAccelerationMps2: 15,
  });
  assert.equal(opposite, false);

  const parallelLane = isCompatibleCarriageway(12.9716, 77.5946, 90, {
    observationId: "par1",
    contributorRef: "contrib_3_aaaaaaaaaaaaaaa",
    rideRef: "ride_3_aaaaaaaaaaaaaaaa",
    latitude: 12.97173, // ~14.4 m north perpendicular to eastbound heading (90 deg)
    longitude: 77.5946,
    gpsAccuracyMeters: 8,
    travelBearingDegrees: 90,
    isDirectionReliable: true,
    timestampMillis: 1_700_000_000_000,
    eventType: "POSSIBLE_IMPACT",
    severity: "MEDIUM",
    confidenceScore: 0.8,
    peakLinearAccelerationMps2: 15,
  });
  assert.equal(parallelLane, false);
});

test("evidence window expiry removes stale support while repair feedback ratio matches Kotlin engine", () => {
  const now = 1_750_000_000_000;
  const expired = evaluateClusterEvidence(
    [1, 2, 3].map((i) => ({
      observationId: `stale_${i}`,
      contributorRef: `contrib_${i}_aaaaaaaaaaaaaaa`,
      rideRef: `ride_${i}_aaaaaaaaaaaaaaaa`,
      latitude: 12.9716,
      longitude: 77.5946,
      gpsAccuracyMeters: 7,
      timestampMillis: now - DEFAULT_CONFIG.evidenceWindowMillis - 10_000,
      eventType: "POSSIBLE_IMPACT",
      severity: "HIGH",
      confidenceScore: 0.9,
      peakLinearAccelerationMps2: 19,
    })),
    [],
    12.9716,
    77.5946,
    now
  );
  assert.equal(expired.observationCount, 0);
  assert.equal(expired.lifecycleStatus, "OBSERVED");

  // 6 contributors confirm; 2 FALSE_POSITIVE reports (ratio 2/6 = 0.33 < 0.40) must NOT falsely flag REPAIR_REPORTED
  const sixConfirmed = [1, 2, 3, 4, 5, 6].map((i) => ({
    observationId: `c_${i}`,
    contributorRef: `contrib_${i}_aaaaaaaaaaaaaaa`,
    rideRef: `ride_${i}_aaaaaaaaaaaaaaaa`,
    latitude: 12.9716,
    longitude: 77.5946,
    gpsAccuracyMeters: 7,
    timestampMillis: now - 10_000,
    eventType: "POSSIBLE_IMPACT",
    severity: "HIGH",
    confidenceScore: 0.95,
    peakLinearAccelerationMps2: 20,
  }));
  const twoFalsePositives = [
    { feedbackId: "fp1", contributorRef: "fb_1_aaaaaaaaaaaaaaa", feedbackType: "FALSE_POSITIVE", timestampMillis: now - 1000 },
    { feedbackId: "fp2", contributorRef: "fb_2_aaaaaaaaaaaaaaa", feedbackType: "FALSE_POSITIVE", timestampMillis: now - 1000 },
  ];
  const resWithMinorityFp = evaluateClusterEvidence(sixConfirmed, twoFalsePositives, 12.9716, 77.5946, now);
  assert.notEqual(resWithMinorityFp.lifecycleStatus, "REPAIR_REPORTED");
});

test("spatial cell key and neighbor lookup cover 3x3 cells deterministically", () => {
  const key = toSpatialCellKey(12.9716, 77.5946);
  const neighbors = neighborSpatialCellKeys(12.9716, 77.5946);
  assert.equal(neighbors.length, 9);
  assert.ok(neighbors.includes(key));
  assert.ok(haversineDistanceMeters(12.9716, 77.5946, 12.9716, 77.5946) < 0.01);
});
