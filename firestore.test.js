const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_uid_123";
const BOB_UID = "bob_uid_456";
const VALID_ACCOUNT_ID = "acct_9f86d081884c7d659a2feaa0";

const [emulatorHost, emulatorPortStr] = (process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085").split(":");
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

test("Unauthenticated users cannot read or write profiles or drive_accounts", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const past = new Date(Date.now() - 2000);

  await assertFails(unauthDb.collection("users").doc(ALICE_UID).get());
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).set({
      userId: ALICE_UID,
      displayName: "Hacker",
      createdAt: past,
      updatedAt: past,
    })
  );
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("drive_accounts").get()
  );
  await assertFails(
    unauthDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("drive_accounts")
      .doc(VALID_ACCOUNT_ID)
      .set({
        userId: ALICE_UID,
        email: "alice@gmail.com",
        quotaUsedBytes: 0,
        quotaLimitBytes: 15000000000,
        photoCount: 0,
        status: "IDLE",
        createdAt: past,
        updatedAt: past,
      })
  );
});

test("Owner can create, update, and read their own UserProfile; rejects tampering", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const created = new Date(Date.now() - 10000);

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).set({
      userId: ALICE_UID,
      displayName: "Alice",
      email: "alice@gmail.com",
      createdAt: created,
      updatedAt: created,
    })
  );

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).update({
      displayName: "Alice M.",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Reject future timestamp
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      displayName: "Future Alice",
      updatedAt: new Date(Date.now() + 60000),
    })
  );

  // Reject immutable createdAt overwrite
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      createdAt: new Date(Date.now() - 500),
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Reject ghost field
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      isAdmin: true,
      updatedAt: new Date(Date.now() - 500),
    })
  );
});

test("Owner can list empty drive_accounts, create, update, and delete; rejects invalid payloads", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const created = new Date(Date.now() - 10000);
  const accountsCol = aliceDb.collection("users").doc(ALICE_UID).collection("drive_accounts");

  // Empty subcollection list query must succeed (no existing() inspection)
  await assertSucceeds(accountsCol.get());

  // Mirror Kotlin create payload (NO @DocumentId `id` field)
  await assertSucceeds(
    accountsCol.doc(VALID_ACCOUNT_ID).set({
      userId: ALICE_UID,
      email: "alice.photos@gmail.com",
      displayName: "Alice Photos",
      quotaUsedBytes: 1024000,
      quotaLimitBytes: 16106127360,
      photoCount: 42,
      status: "READY",
      createdAt: created,
      updatedAt: created,
    })
  );

  await assertSucceeds(accountsCol.get());

  // Mirror Kotlin partial update payload
  await assertSucceeds(
    accountsCol.doc(VALID_ACCOUNT_ID).update({
      quotaUsedBytes: 2048000,
      photoCount: 45,
      status: "READY",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Reject @DocumentId `id` leaked into body
  await assertFails(
    accountsCol.doc("acct_extra").set({
      id: "acct_extra",
      userId: ALICE_UID,
      email: "extra@gmail.com",
      quotaUsedBytes: 0,
      quotaLimitBytes: 15000000000,
      photoCount: 0,
      status: "IDLE",
      createdAt: created,
      updatedAt: created,
    })
  );

  // Reject invalid accountId with '@'
  await assertFails(
    accountsCol.doc("alice@gmail.com").set({
      userId: ALICE_UID,
      email: "alice@gmail.com",
      quotaUsedBytes: 0,
      quotaLimitBytes: 15000000000,
      photoCount: 0,
      status: "IDLE",
      createdAt: created,
      updatedAt: created,
    })
  );

  // Reject invalid status enum
  await assertFails(
    accountsCol.doc(VALID_ACCOUNT_ID).update({
      status: "UNKNOWN_STATUS",
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Reject negative quotaUsedBytes
  await assertFails(
    accountsCol.doc(VALID_ACCOUNT_ID).update({
      quotaUsedBytes: -10,
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Reject immutable email mutation
  await assertFails(
    accountsCol.doc(VALID_ACCOUNT_ID).update({
      email: "spoofed@gmail.com",
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Owner can delete their connected account
  await assertSucceeds(accountsCol.doc(VALID_ACCOUNT_ID).delete());
});

test("Cross-user isolation: Bob cannot read, list, create, update, or delete Alice's data", async () => {
  const past = new Date(Date.now() - 10000);
  await testEnv.withSecurityRulesDisabled(async (context) => {
    const db = context.firestore();
    await db.collection("users").doc(ALICE_UID).set({
      userId: ALICE_UID,
      displayName: "Alice",
      email: "alice@gmail.com",
      createdAt: past,
      updatedAt: past,
    });
    await db
      .collection("users")
      .doc(ALICE_UID)
      .collection("drive_accounts")
      .doc(VALID_ACCOUNT_ID)
      .set({
        userId: ALICE_UID,
        email: "alice@gmail.com",
        quotaUsedBytes: 500,
        quotaLimitBytes: 15000000000,
        photoCount: 5,
        status: "READY",
        createdAt: past,
        updatedAt: past,
      });
  });

  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  await assertFails(bobDb.collection("users").doc(ALICE_UID).get());
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).update({
      displayName: "Hacked",
      updatedAt: new Date(Date.now() - 500),
    })
  );
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("drive_accounts").get()
  );
  await assertFails(
    bobDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("drive_accounts")
      .doc(VALID_ACCOUNT_ID)
      .get()
  );
  await assertFails(
    bobDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("drive_accounts")
      .doc(VALID_ACCOUNT_ID)
      .update({
        photoCount: 999,
        updatedAt: new Date(Date.now() - 500),
      })
  );
  await assertFails(
    bobDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("drive_accounts")
      .doc(VALID_ACCOUNT_ID)
      .delete()
  );
});
