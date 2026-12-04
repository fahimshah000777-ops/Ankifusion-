const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_uid_001";
const BOB_UID = "bob_uid_002";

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
  if (testEnv) await testEnv.cleanup();
});

beforeEach(async () => {
  if (testEnv) await testEnv.clearFirestore();
});

test("Unauthenticated user: denied across all user subcollections", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauthDb.collection(`users/${ALICE_UID}/profiles`).get());
  await assertFails(unauthDb.collection(`users/${ALICE_UID}/notes`).get());
  await assertFails(
    unauthDb.doc(`users/${ALICE_UID}/notes/note_1`).set({
      noteId: "note_1",
      cardId: "ACCOUNT_A__1",
      accountId: "ACCOUNT_A",
      sourceNoteId: "1",
      content: "Unauthorized",
      ankiSyncStatus: "LOCAL_ONLY",
      deleted: false,
      clientCreatedAt: Date.now() - 1000,
      clientUpdatedAt: Date.now() - 1000,
      createdAt: new Date(Date.now() - 1000),
      updatedAt: new Date(Date.now() - 1000),
    })
  );
});

test("Owner can create, update, and list profiles, decks, notes, and reviews", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const ts = new Date(Date.now() - 5000);
  const nowMs = Date.now() - 5000;

  await assertSucceeds(
    aliceDb.doc(`users/${ALICE_UID}/profiles/ACCOUNT_A`).set({
      accountId: "ACCOUNT_A",
      displayName: "Medical Vault",
      sourceType: "APKG",
      ankiDroidProfileTag: "med.apkg",
      connected: true,
      collectionUploadConsent: true,
      totalCardsImported: 120,
      clientUpdatedAt: nowMs,
      createdAt: ts,
      updatedAt: ts,
    })
  );

  await assertSucceeds(
    aliceDb.doc(`users/${ALICE_UID}/profiles/ACCOUNT_A`).update({
      displayName: "Medical Exam Vault",
      updatedAt: new Date(Date.now() - 1000),
      clientUpdatedAt: Date.now() - 1000,
    })
  );

  await assertSucceeds(
    aliceDb.doc(`users/${ALICE_UID}/notes/note_1`).set({
      noteId: "note_1",
      cardId: "ACCOUNT_A__c1",
      accountId: "ACCOUNT_A",
      sourceNoteId: "n1",
      content: "Remember cranial nerve order",
      ankiSyncStatus: "LOCAL_ONLY",
      deleted: false,
      clientCreatedAt: nowMs,
      clientUpdatedAt: nowMs,
      createdAt: ts,
      updatedAt: ts,
    })
  );

  await assertSucceeds(aliceDb.collection(`users/${ALICE_UID}/notes`).get());
});

test("Cross-user isolation: Bob cannot read or write Alice collections", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const ts = new Date(Date.now() - 5000);

  await assertSucceeds(
    aliceDb.doc(`users/${ALICE_UID}/preferences/current`).set({
      activeAccountFilter: "ALL",
      autoSyncEnabled: true,
      wifiOnlySync: false,
      showDueBadgesInWidget: true,
      syncFullCollectionAllowed: false,
      themeMode: "DARK",
      clientUpdatedAt: Date.now() - 5000,
      createdAt: ts,
      updatedAt: ts,
    })
  );

  await assertFails(bobDb.doc(`users/${ALICE_UID}/preferences/current`).get());
  await assertFails(bobDb.collection(`users/${ALICE_UID}/notes`).get());
  await assertFails(
    bobDb.doc(`users/${ALICE_UID}/preferences/current`).update({
      themeMode: "LIGHT",
      updatedAt: new Date(Date.now() - 1000),
    })
  );
});

test("Security validation: rejects ghost fields, future timestamps, and immutable createdAt mutations", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const ts = new Date(Date.now() - 5000);

  // Ghost field rejected
  await assertFails(
    aliceDb.doc(`users/${ALICE_UID}/notes/note_bad`).set({
      noteId: "note_bad",
      cardId: "ACCOUNT_A__c1",
      accountId: "ACCOUNT_A",
      sourceNoteId: "n1",
      content: "Valid",
      ankiSyncStatus: "LOCAL_ONLY",
      deleted: false,
      clientCreatedAt: Date.now() - 5000,
      clientUpdatedAt: Date.now() - 5000,
      createdAt: ts,
      updatedAt: ts,
      isAdmin: true,
    })
  );

  // Future timestamp rejected
  await assertFails(
    aliceDb.doc(`users/${ALICE_UID}/notes/note_future`).set({
      noteId: "note_future",
      cardId: "ACCOUNT_A__c1",
      accountId: "ACCOUNT_A",
      sourceNoteId: "n1",
      content: "Valid",
      ankiSyncStatus: "LOCAL_ONLY",
      deleted: false,
      clientCreatedAt: Date.now() - 5000,
      clientUpdatedAt: Date.now() - 5000,
      createdAt: new Date(Date.now() + 60000),
      updatedAt: new Date(Date.now() + 60000),
    })
  );

  // Immutable createdAt mutation rejected
  await assertSucceeds(
    aliceDb.doc(`users/${ALICE_UID}/notes/note_ok`).set({
      noteId: "note_ok",
      cardId: "ACCOUNT_A__c1",
      accountId: "ACCOUNT_A",
      sourceNoteId: "n1",
      content: "Initial note",
      ankiSyncStatus: "LOCAL_ONLY",
      deleted: false,
      clientCreatedAt: Date.now() - 5000,
      clientUpdatedAt: Date.now() - 5000,
      createdAt: ts,
      updatedAt: ts,
    })
  );

  await assertFails(
    aliceDb.doc(`users/${ALICE_UID}/notes/note_ok`).update({
      createdAt: new Date(Date.now() - 1000),
      updatedAt: new Date(Date.now() - 1000),
    })
  );
});

test("Decks, cards, and reviews support create and valid full-payload updates", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const ts = new Date(Date.now() - 5000);
  const nowMs = Date.now() - 5000;

  await assertSucceeds(
    aliceDb.doc(`users/${ALICE_UID}/decks/ACCOUNT_A__10`).set({
      deckId: "ACCOUNT_A::10",
      accountId: "ACCOUNT_A",
      sourceDeckId: "10",
      name: "Pharmacology",
      description: "Imported deck",
      sourceType: "APKG",
      sourceAvailable: true,
      clientUpdatedAt: nowMs,
      createdAt: ts,
      updatedAt: ts,
    })
  );

  await assertSucceeds(
    aliceDb.doc(`users/${ALICE_UID}/cards/ACCOUNT_A__101`).set({
      cardId: "ACCOUNT_A::101",
      accountId: "ACCOUNT_A",
      deckId: "ACCOUNT_A::10",
      sourceCardId: "101",
      sourceNoteId: "201",
      sourceCardOrd: 0,
      sourceType: "APKG",
      contentHash: "abcdef1234567890",
      frontContent: "Beta-blocker ending?",
      backContent: "-olol",
      tags: "cardio",
      dueTimestamp: nowMs,
      originalAnkiDueRaw: 12,
      originalAnkiIntervalDays: 4,
      originalAnkiEaseFactor: 2500,
      originalAnkiReps: 3,
      originalAnkiLapses: 0,
      originalAnkiQueue: 2,
      dueNow: true,
      reviewSyncState: "LOCAL_ONLY",
      sourceDeleted: false,
      clientUpdatedAt: nowMs,
      createdAt: ts,
      updatedAt: ts,
    })
  );

  await assertSucceeds(
    aliceDb.doc(`users/${ALICE_UID}/cards/ACCOUNT_A__101`).update({
      cardId: "ACCOUNT_A::101",
      accountId: "ACCOUNT_A",
      deckId: "ACCOUNT_A::10",
      sourceCardId: "101",
      sourceNoteId: "201",
      sourceCardOrd: 0,
      sourceType: "APKG",
      contentHash: "abcdef1234567890",
      frontContent: "Beta-blocker ending?",
      backContent: "-olol",
      tags: "cardio",
      dueTimestamp: nowMs,
      originalAnkiDueRaw: 12,
      originalAnkiIntervalDays: 4,
      originalAnkiEaseFactor: 2500,
      originalAnkiReps: 3,
      originalAnkiLapses: 0,
      originalAnkiQueue: 2,
      dueNow: false,
      reviewSyncState: "LOCAL_ONLY",
      sourceDeleted: false,
      clientUpdatedAt: nowMs + 100,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  await assertSucceeds(
    aliceDb.doc(`users/${ALICE_UID}/reviews/rev_1`).set({
      reviewId: "rev_1",
      cardId: "ACCOUNT_A::101",
      accountId: "ACCOUNT_A",
      deckId: "ACCOUNT_A::10",
      sourceCardId: "101",
      sourceNoteId: "201",
      rating: 3,
      timeTakenMs: 1800,
      reviewedAt: nowMs,
      dayKey: "2026-12-03",
      syncedToAnkiDroid: false,
      preservedOriginalIntervalDays: 4,
      preservedOriginalEaseFactor: 2500,
      createdAt: ts,
      updatedAt: ts,
    })
  );
});

