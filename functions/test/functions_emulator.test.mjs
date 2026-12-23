import test from "node:test";
import assert from "node:assert/strict";
import { createHash } from "node:crypto";

const PROJECT_ID = "saferide-e6623";
const FIRESTORE_HOST = process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8080";
const AUTH_HOST = process.env.FIREBASE_AUTH_EMULATOR_HOST || "127.0.0.1:9099";
const DOC_BASE = `http://${FIRESTORE_HOST}/v1/projects/${PROJECT_ID}/databases/(default)/documents`;

function pseudoRef(domain, input) {
  return createHash("sha256").update(`${domain}:${input}`).digest("hex").slice(0, 32);
}

function toFirestoreValue(value) {
  if (value === null || value === undefined) return { nullValue: null };
  if (typeof value === "boolean") return { booleanValue: value };
  if (typeof value === "number") {
    return Number.isInteger(value) ? { integerValue: String(value) } : { doubleValue: value };
  }
  if (typeof value === "string") return { stringValue: value };
  if (Array.isArray(value)) return { arrayValue: { values: value.map(toFirestoreValue) } };
  if (typeof value === "object") {
    const fields = {};
    for (const [k, v] of Object.entries(value)) fields[k] = toFirestoreValue(v);
    return { mapValue: { fields } };
  }
  throw new Error(`Unsupported value type: ${typeof value}`);
}

function toFirestoreDoc(obj) {
  const fields = {};
  for (const [k, v] of Object.entries(obj)) fields[k] = toFirestoreValue(v);
  return { fields };
}

function fromFirestoreValue(v) {
  if ("nullValue" in v) return null;
  if ("booleanValue" in v) return v.booleanValue;
  if ("integerValue" in v) return Number(v.integerValue);
  if ("doubleValue" in v) return Number(v.doubleValue);
  if ("stringValue" in v) return v.stringValue;
  if ("arrayValue" in v) return (v.arrayValue.values || []).map(fromFirestoreValue);
  if ("mapValue" in v) return fromFirestoreFields(v.mapValue.fields || {});
  return undefined;
}

function fromFirestoreFields(fields = {}) {
  const out = {};
  for (const [k, v] of Object.entries(fields)) out[k] = fromFirestoreValue(v);
  return out;
}

async function createUser(email) {
  const res = await fetch(
    `http://${AUTH_HOST}/identitytoolkit.googleapis.com/v1/accounts:signUp?key=fake-emulator-key`,
    {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ email, password: "Password123!", returnSecureToken: true }),
    }
  );
  const json = await res.json();
  assert.equal(res.status, 200);
  return { uid: json.localId, token: json.idToken };
}

async function createObservation(obsId, user, rideId, opts = {}) {
  const now = Date.now();
  const payload = {
    observationId: obsId,
    ownerUid: user.uid,
    contributorRef: pseudoRef("saferide-contributor-v1", user.uid),
    rideRef: pseudoRef("saferide-ride-v1", `${user.uid}:${rideId}`),
    latitude: opts.lat ?? 12.9716,
    longitude: opts.lon ?? 77.5946,
    spatialCellKey: "72064_431081",
    gpsAccuracyMeters: 7.5,
    speedMetersPerSecond: 11.0,
    travelBearingDegrees: 90.0,
    isDirectionReliable: true,
    timestampMillis: now - 3_000,
    eventType: "POSSIBLE_IMPACT",
    severity: "HIGH",
    confidenceLevel: "HIGH",
    confidenceScore: 0.92,
    peakLinearAccelerationMps2: 19.8,
    source: "ACCELEROMETER",
    verificationStatus: "UNVERIFIED",
    createdAtMillis: now - 1_000,
  };
  const res = await fetch(`${DOC_BASE}/community_observations?documentId=${encodeURIComponent(obsId)}`, {
    method: "POST",
    headers: {
      "Content-Type": "application/json",
      Authorization: `Bearer ${user.token}`,
    },
    body: JSON.stringify(toFirestoreDoc(payload)),
  });
  assert.equal(res.status, 200, `Observation create failed: ${await res.text()}`);
}

async function listAdminDocs(collection) {
  const res = await fetch(`${DOC_BASE}/${collection}?pageSize=100`, {
    headers: { Authorization: "Bearer owner" },
  });
  assert.equal(res.status, 200);
  const json = await res.json();
  return (json.documents || []).map((d) => ({
    id: d.name.split("/").pop(),
    data: fromFirestoreFields(d.fields),
  }));
}

async function waitForCondition(checkFn, timeoutMs = 15_000) {
  const start = Date.now();
  while (Date.now() - start < timeoutMs) {
    const val = await checkFn();
    if (val) return val;
    await new Promise((r) => setTimeout(r, 250));
  }
  throw new Error(`Condition not met within ${timeoutMs}ms`);
}

test("Cloud Functions E2E: multi-rider promotion, solo-rider blocking, no PII leak, and repair feedback lifecycle", async () => {
  await fetch(`http://${FIRESTORE_HOST}/emulator/v1/projects/${PROJECT_ID}/databases/(default)/documents`, {
    method: "DELETE",
  });

  const u1 = await createUser("fn.rider1@saferide.test");
  const u2 = await createUser("fn.rider2@saferide.test");
  const u3 = await createUser("fn.rider3@saferide.test");
  const u4 = await createUser("fn.rider4@saferide.test");
  const u5 = await createUser("fn.rider5@saferide.test");

  // 1. Rider 1 on Ride A -> OBSERVED (1 contributor, 1 ride)
  await createObservation("fn_obs_1", u1, "ride_1a");
  const after1 = await waitForCondition(async () => {
    const hazards = await listAdminDocs("community_hazards");
    return hazards.length === 1 ? hazards[0] : null;
  });
  assert.equal(after1.data.lifecycleStatus, "OBSERVED");
  assert.equal(after1.data.independentContributorCount, 1);

  // 2. Rider 1 on Ride B & Ride C (3 total rides from same rider!) -> still 1 contributor, NOT confirmed
  await createObservation("fn_obs_2", u1, "ride_1b");
  await waitForCondition(async () => {
    const hazards = await listAdminDocs("community_hazards");
    return hazards[0]?.data?.independentRideCount === 2 ? hazards[0] : null;
  });
  await createObservation("fn_obs_3", u1, "ride_1c");
  const afterSolo3 = await waitForCondition(async () => {
    const hazards = await listAdminDocs("community_hazards");
    return hazards[0]?.data?.independentRideCount === 3 ? hazards[0] : null;
  });
  assert.equal(afterSolo3.data.independentContributorCount, 1);
  assert.notEqual(afterSolo3.data.lifecycleStatus, "COMMUNITY_CONFIRMED");

  // 3. Rider 2 and Rider 3 observe same location -> promotes to COMMUNITY_CONFIRMED
  await createObservation("fn_obs_4", u2, "ride_2a", { lat: 12.97162, lon: 77.59462 });
  await waitForCondition(async () => {
    const hazards = await listAdminDocs("community_hazards");
    return hazards[0]?.data?.independentContributorCount === 2 ? hazards[0] : null;
  });
  await createObservation("fn_obs_5", u3, "ride_3a", { lat: 12.97164, lon: 77.59463 });
  const confirmed = await waitForCondition(async () => {
    const hazards = await listAdminDocs("community_hazards");
    return hazards[0]?.data?.lifecycleStatus === "COMMUNITY_CONFIRMED" ? hazards[0] : null;
  });
  assert.equal(confirmed.data.independentContributorCount, 3);
  assert.equal(confirmed.data.independentRideCount, 5);
  assert.equal(confirmed.data.ownerUid, undefined);
  assert.equal(confirmed.data.contributorRef, undefined);
  assert.equal(confirmed.data.email, undefined);

  // 4. Two independent repair feedback reports transition cluster to REPAIR_REPORTED without deleting observations
  const hazardId = confirmed.id;
  for (const [idx, u] of [
    [1, u4],
    [2, u5],
  ]) {
    const fbId = `fb_e2e_000${idx}`;
    const fbRes = await fetch(
      `${DOC_BASE}/community_hazard_feedback?documentId=${encodeURIComponent(fbId)}`,
      {
        method: "POST",
        headers: {
          "Content-Type": "application/json",
          Authorization: `Bearer ${u.token}`,
        },
        body: JSON.stringify(
          toFirestoreDoc({
            feedbackId: fbId,
            communityHazardId: hazardId,
            ownerUid: u.uid,
            contributorRef: pseudoRef("saferide-contributor-v1", u.uid),
            feedbackType: "REPAIR_EVIDENCE",
            note: "Fresh asphalt patch",
            timestampMillis: Date.now() - 500,
          })
        ),
      }
    );
    assert.equal(fbRes.status, 200);
  }

  const repairReported = await waitForCondition(async () => {
    const hazards = await listAdminDocs("community_hazards");
    return hazards[0]?.data?.lifecycleStatus === "REPAIR_REPORTED" ? hazards[0] : null;
  });
  assert.equal(repairReported.data.repairReportCount, 2);

  // Verify original observations remain preserved in community_clusters and audit trail recorded transitions
  const clusters = await listAdminDocs("community_clusters");
  assert.equal(clusters.length, 1);
  assert.equal(clusters[0].data.observations.length, 5);

  const audits = await listAdminDocs("hazard_evidence_audit");
  assert.ok(audits.length >= 3, `Expected >= 3 lifecycle audit transitions, got ${audits.length}`);
});
