const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_user_123";
const BOB_UID = "bob_user_456";
const ADMIN_UID = "owner_admin_999";
const ADMIN_EMAIL = "soomrowaqas949@gmail.com";

const [emulatorHost, emulatorPortStr] = (
  process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085"
).split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

before(async () => {
  const rules = fs.readFileSync("./firestore.rules", "utf8");
  testEnv = await initializeTestEnvironment({
    projectId: PROJECT_ID,
    firestore: {
      rules,
      host: emulatorHost,
      port: emulatorPort,
    },
  });
});

after(async () => {
  if (testEnv) {
    await testEnv.cleanup();
  }
});

beforeEach(async () => {
  if (testEnv) {
    await testEnv.clearFirestore();
  }
});

test("Unauthenticated context: cannot read or write any collection", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const now = new Date(Date.now() - 1000);

  await assertFails(unauthDb.collection("users").doc(ALICE_UID).get());
  await assertFails(unauthDb.collection("users").get());
  await assertFails(unauthDb.collection("auditLogs").get());
  await assertFails(unauthDb.collection("securityLogs").get());
  await assertFails(unauthDb.collection("adminConfig").doc("security").get());
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).set({
      userId: ALICE_UID,
      displayName: "Alice",
      email: "alice@example.com",
      role: "user",
      accountStatus: "active",
      deviceName: "Alice-Phone",
      totalSharesCount: 0,
      totalLoginsCount: 1,
      createdAt: now,
      lastLoginAt: now,
      updatedAt: now,
    })
  );
});

test("User profile: owner can create and update own profile, cannot escalate role or read others", async () => {
  const aliceDb = testEnv
    .authenticatedContext(ALICE_UID, { email: "alice@example.com", email_verified: true })
    .firestore();
  const bobDb = testEnv
    .authenticatedContext(BOB_UID, { email: "bob@example.com", email_verified: true })
    .firestore();
  const now = new Date(Date.now() - 5000);

  // Alice creates valid profile (NO @DocumentId `id` field)
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).set({
      userId: ALICE_UID,
      displayName: "Alice",
      email: "alice@example.com",
      role: "user",
      accountStatus: "active",
      deviceName: "Pixel-Alice",
      totalSharesCount: 0,
      totalLoginsCount: 1,
      createdAt: now,
      lastLoginAt: now,
      updatedAt: now,
    })
  );

  // Alice updates allowed fields
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).update({
      deviceName: "Alice-Studio",
      totalSharesCount: 3,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Alice cannot self-escalate to admin or change accountStatus
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      role: "admin",
      updatedAt: new Date(Date.now() - 1000),
    })
  );
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      accountStatus: "suspended",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Alice cannot create account with role: "admin" directly
  await assertFails(
    bobDb.collection("users").doc(BOB_UID).set({
      userId: BOB_UID,
      displayName: "Bob",
      email: "bob@example.com",
      role: "admin",
      accountStatus: "active",
      deviceName: "Bob-Phone",
      totalSharesCount: 0,
      totalLoginsCount: 1,
      createdAt: now,
      lastLoginAt: now,
      updatedAt: now,
    })
  );

  // Bob cannot read Alice's profile (PII isolation) or list all users
  await assertFails(bobDb.collection("users").doc(ALICE_UID).get());
  await assertFails(bobDb.collection("users").get());
});

test("Email spoofing attack: unverified admin email is rejected", async () => {
  const spoofDb = testEnv
    .authenticatedContext("spoof_uid", { email: ADMIN_EMAIL, email_verified: false })
    .firestore();

  await assertFails(spoofDb.collection("users").get());
  await assertFails(spoofDb.collection("securityLogs").get());
  await assertFails(spoofDb.collection("adminConfig").doc("security").get());
});

test("Verified owner admin: can list users, manage status, read security logs, and configure adminConfig", async () => {
  const aliceDb = testEnv
    .authenticatedContext(ALICE_UID, { email: "alice@example.com", email_verified: true })
    .firestore();
  const adminDb = testEnv
    .authenticatedContext(ADMIN_UID, { email: ADMIN_EMAIL, email_verified: true })
    .firestore();
  const now = new Date(Date.now() - 5000);

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).set({
      userId: ALICE_UID,
      displayName: "Alice",
      email: "alice@example.com",
      role: "user",
      accountStatus: "active",
      deviceName: "Pixel-Alice",
      totalSharesCount: 2,
      totalLoginsCount: 1,
      createdAt: now,
      lastLoginAt: now,
      updatedAt: now,
    })
  );

  await assertSucceeds(adminDb.collection("users").get());
  await assertSucceeds(
    adminDb.collection("users").doc(ALICE_UID).update({
      accountStatus: "suspended",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  await assertSucceeds(
    adminDb.collection("adminConfig").doc("security").set({
      ownerUserId: ADMIN_UID,
      adminUsername: "waqas_admin",
      passcodeSaltBase64: "MTIzNDU2Nzg5MDEyMzQ1Ng==",
      passcodeHashBase64: "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
      iterations: 120000,
      createdAt: now,
      updatedAt: now,
    })
  );

  // Regular user cannot read adminConfig or securityLogs
  await assertFails(aliceDb.collection("adminConfig").doc("security").get());
  await assertFails(aliceDb.collection("securityLogs").get());
});

test("Audit logs & security logs: immutable once created, scoped list enforced", async () => {
  const aliceDb = testEnv
    .authenticatedContext(ALICE_UID, { email: "alice@example.com", email_verified: true })
    .firestore();
  const adminDb = testEnv
    .authenticatedContext(ADMIN_UID, { email: ADMIN_EMAIL, email_verified: true })
    .firestore();
  const now = new Date(Date.now() - 2000);

  await assertSucceeds(
    aliceDb.collection("auditLogs").doc("log_1").set({
      userId: ALICE_UID,
      userEmail: "alice@example.com",
      eventType: "LOGIN_SUCCESS",
      details: "Signed in via Google",
      deviceModel: "Pixel 9",
      createdAt: now,
    })
  );

  // Matches Kotlin repository filtered query
  await assertSucceeds(
    aliceDb.collection("auditLogs").where("userId", "==", ALICE_UID).get()
  );

  // Unfiltered auditLogs query by non-admin fails
  await assertFails(aliceDb.collection("auditLogs").get());

  // Audit logs are immutable
  await assertFails(
    aliceDb.collection("auditLogs").doc("log_1").update({ details: "Tampered" })
  );
  await assertFails(aliceDb.collection("auditLogs").doc("log_1").delete());

  // Admin can list all audit logs and security logs
  await assertSucceeds(adminDb.collection("auditLogs").get());
  await assertSucceeds(
    aliceDb.collection("securityLogs").doc("sec_1").set({
      userId: ALICE_UID,
      userEmail: "alice@example.com",
      eventType: "SUSPICIOUS_ACCESS_ATTEMPT",
      severity: "HIGH",
      details: "Blocked unauthorized admin panel attempt",
      createdAt: now,
    })
  );
  await assertSucceeds(adminDb.collection("securityLogs").get());
});
