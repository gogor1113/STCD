const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_dev_001";
const BOB_UID = "bob_dev_002";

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

function validSnippet(userId, overrides = {}) {
  const now = new Date(Date.now() - 2000);
  return {
    userId,
    title: "Fibonacci JS Helper",
    language: "javascript",
    code: "console.log('Hello DevVault Pro');",
    sizeBytes: 34,
    sheetSynced: false,
    syncVersion: 1,
    createdAt: now,
    updatedAt: now,
    ...overrides,
  };
}

function validSheetConfig(userId, overrides = {}) {
  const now = new Date(Date.now() - 2000);
  return {
    userId,
    appsScriptUrl: "https://script.google.com/macros/s/AKfycbxTest/exec",
    spreadsheetId: "1BxiMVs0XRA5nFMdKvBdBZjgmUUqptlbs74OgvE2upms",
    spreadsheetUrl: "https://docs.google.com/spreadsheets/d/1BxiMVs0XRA5nFMdKvBdBZjgmUUqptlbs74OgvE2upms/edit",
    sheetName: "DevVault_Snippets",
    autoSync: true,
    lastSyncAtMillis: Date.now() - 2000,
    lastSyncStatus: "Sinkronisasi berhasil",
    lastSyncCount: 3,
    createdAt: now,
    updatedAt: now,
    ...overrides,
  };
}

test("Unauthenticated user cannot read or write snippets", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("snippets").get()
  );
  await assertFails(
    unauthDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("snippets")
      .doc("snip_1")
      .set(validSnippet(ALICE_UID))
  );
});

test("Owner can create, list, update, mark synced, and delete own snippets", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const ref = aliceDb
    .collection("users")
    .doc(ALICE_UID)
    .collection("snippets")
    .doc("snip_001");

  await assertSucceeds(ref.set(validSnippet(ALICE_UID)));
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("snippets").get()
  );

  // Full content update preserving createdAt and userId
  await assertSucceeds(
    ref.update({
      title: "Fibonacci Updated",
      language: "javascript",
      code: "console.log(42);",
      sizeBytes: 16,
      sheetSynced: false,
      syncVersion: 2,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Sheet sync flag-only update
  await assertSucceeds(
    ref.update({
      sheetSynced: true,
      updatedAt: new Date(Date.now() - 500),
    })
  );

  await assertSucceeds(ref.delete());
});

test("Rules reject shadow fields, @DocumentId id key, bad language, future timestamp", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const col = aliceDb.collection("users").doc(ALICE_UID).collection("snippets");

  await assertFails(
    col.doc("bad_id_field").set(validSnippet(ALICE_UID, { id: "bad_id_field" }))
  );
  await assertFails(
    col.doc("bad_ghost").set(validSnippet(ALICE_UID, { isAdmin: true }))
  );
  await assertFails(
    col.doc("bad_lang").set(validSnippet(ALICE_UID, { language: "ruby" }))
  );
  await assertFails(
    col
      .doc("bad_future")
      .set(validSnippet(ALICE_UID, { createdAt: new Date(Date.now() + 120000) }))
  );
});

test("Cross-user isolation blocks Bob from reading or modifying Alice data", async () => {
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    await db
      .collection("users")
      .doc(ALICE_UID)
      .collection("snippets")
      .doc("alice_snip")
      .set(validSnippet(ALICE_UID));
    await db
      .collection("users")
      .doc(ALICE_UID)
      .collection("settings")
      .doc("sheetConfig")
      .set(validSheetConfig(ALICE_UID));
  });

  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("snippets").get()
  );
  await assertFails(
    bobDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("snippets")
      .doc("alice_snip")
      .delete()
  );
  await assertFails(
    bobDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("settings")
      .doc("sheetConfig")
      .get()
  );
});

test("SheetConfig enforces HTTPS URLs and immutable createdAt", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const ref = aliceDb
    .collection("users")
    .doc(ALICE_UID)
    .collection("settings")
    .doc("sheetConfig");

  await assertFails(
    ref.set(validSheetConfig(ALICE_UID, { appsScriptUrl: "http://evil.com" }))
  );
  await assertSucceeds(ref.set(validSheetConfig(ALICE_UID)));
  await assertFails(
    ref.update({
      createdAt: new Date(Date.now() - 100),
      updatedAt: new Date(Date.now() - 100),
    })
  );
});

test("AuditLogs are append-only (no client update allowed)", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const ref = aliceDb
    .collection("users")
    .doc(ALICE_UID)
    .collection("auditLogs")
    .doc("log_001");

  await assertSucceeds(
    ref.set({
      userId: ALICE_UID,
      action: "LOGIN_SUCCESS",
      detail: "Berhasil masuk via Google Sign-In",
      status: "SUCCESS",
      createdAt: new Date(Date.now() - 1000),
    })
  );
  await assertFails(ref.update({ detail: "Tampered" }));
});
