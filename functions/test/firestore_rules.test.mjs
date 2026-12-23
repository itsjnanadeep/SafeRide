import test from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { resolve } from "node:path";

const PROJECT_ID = "saferide-e6623";
const FIRESTORE_HOST = process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8080";
const AUTH_HOST = process.env.FIREBASE_AUTH_EMULATOR_HOST || "127.0.0.1:9099";
const DOC_BASE = `http://${FIRESTORE_HOST}/v1/projects/${PROJECT_ID}/databases/(default)/documents`;

// Read actual firestore.rules if rules need reloading verification (emulator already loads E:\SafeRide\firestore.rules)
const RULES_PATH = resolve(process.cwd(), "..", "firestore.rules");
assert.ok(readFileSync(RULES_PATH, "utf8").includes("community_observations"));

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
    for (const [k, v] of Object.entries(value)) {
      fields[k] = toFirestoreValue(v);
    }
    return { mapValue: { fields } };
  }
  throw new Error(`Unsupported value type: ${typeof value}`);
}

function toFirestoreDoc(obj) {
  const fields = {};
  for (const [k, v] of Object.entries(obj)) {
    fields[k] = toFirestoreValue(v);
  }
  return { fields };
}

async function createTestUser(email) {
  const res = await fetch(
    `http://${AUTH_HOST}/identitytoolkit.googleapis.com/v1/accounts:signUp?key=fake-emulator-key`,
    {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ email, password: "Password123!", returnSecureToken: true }),
    }
  );
  const json = await res.json();
  assert.equal(res.status, 200, `Auth emulator user signup failed: ${JSON.stringify(json)}`);
  return { uid: json.localId, token: json.idToken };
}

async function createDoc(collection, docId, data, token = null) {
  const headers = { "Content-Type": "application/json" };
  if (token) headers["Authorization"] = `Bearer ${token}`;
  return fetch(`${DOC_BASE}/${collection}?documentId=${encodeURIComponent(docId)}`, {
    method: "POST",
    headers,
    body: JSON.stringify(toFirestoreDoc(data)),
  });
}

async function patchDoc(collection, docId, data, token = null) {
  const headers = { "Content-Type": "application/json" };
  if (token) headers["Authorization"] = `Bearer ${token}`;
  return fetch(`${DOC_BASE}/${collection}/${encodeURIComponent(docId)}`, {
    method: "PATCH",
    headers,
    body: JSON.stringify(toFirestoreDoc(data)),
  });
}

async function getDoc(collection, docId, token = null) {
  const headers = {};
  if (token) headers["Authorization"] = `Bearer ${token}`;
  return fetch(`${DOC_BASE}/${collection}/${encodeURIComponent(docId)}`, { headers });
}

async function deleteDoc(collection, docId, token = null) {
  const headers = {};
  if (token) headers["Authorization"] = `Bearer ${token}`;
  return fetch(`${DOC_BASE}/${collection}/${encodeURIComponent(docId)}`, {
    method: "DELETE",
    headers,
  });
}

async function runQuery(structuredQuery, token = null) {
  const headers = { "Content-Type": "application/json" };
  if (token) headers["Authorization"] = `Bearer ${token}`;
  return fetch(`${DOC_BASE}:runQuery`, {
    method: "POST",
    headers,
    body: JSON.stringify({ structuredQuery }),
  });
}

function validObservationPayload(observationId, ownerUid, nowMillis = Date.now()) {
  // Mirrors the EXACT 20 fields built in FirestoreCommunityDataSource.uploadObservation()
  return {
    observationId,
    ownerUid,
    contributorRef: "a".repeat(32),
    rideRef: "b".repeat(32),
    latitude: 12.9716,
    longitude: 77.5946,
    spatialCellKey: "72064_431081",
    gpsAccuracyMeters: 8.5,
    speedMetersPerSecond: 10.2,
    travelBearingDegrees: 90.0,
    isDirectionReliable: true,
    timestampMillis: nowMillis - 5_000,
    eventType: "POSSIBLE_IMPACT",
    severity: "HIGH",
    confidenceLevel: "HIGH",
    confidenceScore: 0.91,
    peakLinearAccelerationMps2: 19.4,
    source: "ACCELEROMETER",
    verificationStatus: "UNVERIFIED",
    createdAtMillis: nowMillis - 2_000,
  };
}

let userA;
let userB;

test.before(async () => {
  // Clear Firestore emulator data before running test suite
  await fetch(`http://${FIRESTORE_HOST}/emulator/v1/projects/${PROJECT_ID}/databases/(default)/documents`, {
    method: "DELETE",
  });
  userA = await createTestUser("rider.a@saferide.test");
  userB = await createTestUser("rider.b@saferide.test");
});

test("01 unauthenticated observation reads and queries are denied (403)", async () => {
  const resDoc = await getDoc("community_observations", "any_obs_id");
  assert.equal(resDoc.status, 403);

  const resQuery = await runQuery({
    from: [{ collectionId: "community_observations" }],
  });
  assert.equal(resQuery.status, 403);
});

test("02 public community_hazards allows unauthenticated read (200) and blocks all client writes (403)", async () => {
  // Admin seed (emulator 'owner' token simulates backend Cloud Function Admin SDK)
  const seedRes = await createDoc(
    "community_hazards",
    "ch_seeded_1",
    {
      communityHazardId: "ch_seeded_1",
      latitude: 12.9716,
      longitude: 77.5946,
      eventCategory: "POSSIBLE_IMPACT",
      severity: "HIGH",
      confidenceScore: 0.92,
      lifecycleStatus: "COMMUNITY_CONFIRMED",
      independentContributorCount: 3,
      independentRideCount: 3,
      observationCount: 4,
      repairReportCount: 0,
      falsePositiveReportCount: 0,
      firstObservedMillis: Date.now() - 100_000,
      lastObservedMillis: Date.now() - 10_000,
      updatedAtMillis: Date.now() - 5_000,
      evidenceSummary: "3 independent riders",
      sourceLabel: "COMMUNITY",
      travelBearingDegrees: 90.0,
    },
    "owner"
  );
  assert.equal(seedRes.status, 200);

  // Public read succeeds unauthenticated (HTTP 200) & incremental query succeeds (HTTP 200)
  const unauthGet = await getDoc("community_hazards", "ch_seeded_1");
  assert.equal(unauthGet.status, 200);
  const unauthQuery = await runQuery({
    from: [{ collectionId: "community_hazards" }],
    where: {
      fieldFilter: {
        field: { fieldPath: "updatedAtMillis" },
        op: "GREATER_THAN",
        value: { integerValue: "0" },
      },
    },
    orderBy: [{ field: { fieldPath: "updatedAtMillis" }, direction: "ASCENDING" }],
  });
  assert.equal(unauthQuery.status, 200);

  // Clients (unauthenticated & authenticated) MUST NOT write/promote/modify/delete canonical hazards
  const unauthCreate = await createDoc("community_hazards", "ch_client_fake", {
    communityHazardId: "ch_client_fake",
    lifecycleStatus: "COMMUNITY_CONFIRMED",
  });
  assert.equal(unauthCreate.status, 403);

  const authCreate = await createDoc(
    "community_hazards",
    "ch_client_fake_2",
    {
      communityHazardId: "ch_client_fake_2",
      lifecycleStatus: "COMMUNITY_CONFIRMED",
    },
    userA.token
  );
  assert.equal(authCreate.status, 403);

  const authUpdate = await patchDoc(
    "community_hazards",
    "ch_seeded_1",
    { lifecycleStatus: "INACTIVE" },
    userA.token
  );
  assert.equal(authUpdate.status, 403);

  const authDelete = await deleteDoc("community_hazards", "ch_seeded_1", userA.token);
  assert.equal(authDelete.status, 403);
});

test("03 valid observation submissions (matching Android payload, including nullable fields) succeed", async () => {
  const payloadWithValues = validObservationPayload("obs_valid_1", userA.uid);
  const res1 = await createDoc("community_observations", "obs_valid_1", payloadWithValues, userA.token);
  assert.equal(res1.status, 200, `Expected 200 for valid observation, got ${await res1.text()}`);

  const payloadWithNullOptionals = {
    ...validObservationPayload("obs_valid_nulls", userA.uid),
    speedMetersPerSecond: null,
    travelBearingDegrees: null,
    isDirectionReliable: false,
  };
  const res2 = await createDoc("community_observations", "obs_valid_nulls", payloadWithNullOptionals, userA.token);
  assert.equal(res2.status, 200, `Expected 200 with null optional fields, got ${await res2.text()}`);
});

test("04 authenticated users can read only their own observations", async () => {
  const ownerGet = await getDoc("community_observations", "obs_valid_1", userA.token);
  assert.equal(ownerGet.status, 200);

  // User B reading User A's observation MUST fail
  const otherUserGet = await getDoc("community_observations", "obs_valid_1", userB.token);
  assert.equal(otherUserGet.status, 403);

  // Unbounded list query by User B (not filtered to User B) MUST fail
  const unscopedQuery = await runQuery(
    { from: [{ collectionId: "community_observations" }] },
    userB.token
  );
  assert.equal(unscopedQuery.status, 403);

  // Scoped query by User A MUST succeed
  const ownerQuery = await runQuery(
    {
      from: [{ collectionId: "community_observations" }],
      where: {
        fieldFilter: {
          field: { fieldPath: "ownerUid" },
          op: "EQUAL",
          value: { stringValue: userA.uid },
        },
      },
    },
    userA.token
  );
  assert.equal(ownerQuery.status, 200);
});

test("05 invalid observation submissions are rejected (403)", async () => {
  const now = Date.now();

  // 1. Unauthenticated
  assert.equal(
    (await createDoc("community_observations", "obs_bad_unauth", validObservationPayload("obs_bad_unauth", userA.uid, now))).status,
    403
  );

  // 2. Spoofed ownerUid (User B claiming to be User A)
  assert.equal(
    (await createDoc("community_observations", "obs_bad_spoof", validObservationPayload("obs_bad_spoof", userA.uid, now), userB.token)).status,
    403
  );

  // 3. Poor GPS accuracy (> 30m)
  assert.equal(
    (await createDoc("community_observations", "obs_bad_acc", { ...validObservationPayload("obs_bad_acc", userA.uid, now), gpsAccuracyMeters: 45.0 }, userA.token)).status,
    403
  );

  // 4. Hidden PII / extra field injection
  assert.equal(
    (await createDoc("community_observations", "obs_bad_pii", { ...validObservationPayload("obs_bad_pii", userA.uid, now), email: "leak@test.com" }, userA.token)).status,
    403
  );
  assert.equal(
    (await createDoc("community_observations", "obs_bad_extra", { ...validObservationPayload("obs_bad_extra", userA.uid, now), lifecycleStatus: "COMMUNITY_CONFIRMED" }, userA.token)).status,
    403
  );

  // 5. Client trying to force verificationStatus != UNVERIFIED
  assert.equal(
    (await createDoc("community_observations", "obs_bad_ver", { ...validObservationPayload("obs_bad_ver", userA.uid, now), verificationStatus: "VERIFIED" }, userA.token)).status,
    403
  );

  // 6. Stale timestamp (> 7 days old)
  assert.equal(
    (await createDoc("community_observations", "obs_bad_old", { ...validObservationPayload("obs_bad_old", userA.uid, now), timestampMillis: now - 8 * 24 * 60 * 60 * 1000 }, userA.token)).status,
    403
  );
});

test("06 observation updates and deletes are rejected even by owner", async () => {
  const updRes = await patchDoc(
    "community_observations",
    "obs_valid_1",
    validObservationPayload("obs_valid_1", userA.uid),
    userA.token
  );
  assert.equal(updRes.status, 403);

  const delRes = await deleteDoc("community_observations", "obs_valid_1", userA.token);
  assert.equal(delRes.status, 403);
});

test("07 unauthorized feedback submissions are rejected while valid feedback on real hazard succeeds", async () => {
  const now = Date.now();
  const validFb = {
    feedbackId: "fb_valid_0001",
    communityHazardId: "ch_seeded_1",
    ownerUid: userA.uid,
    contributorRef: "c".repeat(32),
    feedbackType: "REPAIR_EVIDENCE",
    note: null,
    timestampMillis: now - 1_000,
  };

  // Unauthenticated rejected
  assert.equal((await createDoc("community_hazard_feedback", "fb_unauth", validFb)).status, 403);

  // Spoofed ownerUid rejected
  assert.equal((await createDoc("community_hazard_feedback", "fb_spoof", validFb, userB.token)).status, 403);

  // Non-existent target hazard rejected
  assert.equal(
    (await createDoc("community_hazard_feedback", "fb_missing_hazard", { ...validFb, feedbackId: "fb_missing_hazard", communityHazardId: "ch_nonexistent" }, userA.token)).status,
    403
  );

  // Valid feedback accepted (200)
  const okRes = await createDoc("community_hazard_feedback", "fb_valid_0001", validFb, userA.token);
  assert.equal(okRes.status, 200, `Expected 200 for valid feedback, got ${await okRes.text()}`);

  // Update & delete rejected even by owner
  assert.equal((await patchDoc("community_hazard_feedback", "fb_valid_0001", validFb, userA.token)).status, 403);
  assert.equal((await deleteDoc("community_hazard_feedback", "fb_valid_0001", userA.token)).status, 403);
});

test("08 internal backend collections remain locked and existing user profile rules remain intact", async () => {
  assert.equal((await getDoc("community_clusters", "ch_seeded_1", userA.token)).status, 403);
  assert.equal((await getDoc("hazard_evidence_audit", "a1", userA.token)).status, 403);
  assert.equal((await getDoc("contributor_rate_limits", userA.uid, userA.token)).status, 403);
  assert.equal((await getDoc("observation_ingest_receipts", "obs_valid_1", userA.token)).status, 403);

  // Existing /users/{uid} behavior preserved
  assert.equal(
    (await createDoc("users", userA.uid, { name: "Rider A", email: "rider.a@saferide.test" }, userA.token)).status,
    200
  );
  assert.equal((await getDoc("users", userA.uid, userA.token)).status, 200);
  assert.equal((await getDoc("users", userA.uid, userB.token)).status, 403);
});
