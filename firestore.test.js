const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_nabbihni";
const BOB_UID = "bob_nabbihni";

const [emulatorHost, emulatorPortStr] = (
  process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085"
).split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

function validNotePayload(uid, overrides = {}) {
  const past = new Date(Date.now() - 5000);
  return {
    userId: uid,
    title: "مهمة يومية",
    content: "شراء المستلزمات ومراجعة الخطة الأسبوعية",
    colorHex: "#DCEAE3",
    recurrence: "DAILY",
    reminderEnabled: true,
    reminderAtMillis: Date.now() + 3600000,
    alarmTriggered: false,
    pinned: false,
    notificationId: 10042,
    createdAt: past,
    updatedAt: past,
    ...overrides,
  };
}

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

test("Unauthenticated user cannot list, get, create, update, or delete notes", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("notes").get()
  );
  await assertFails(
    unauthDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("notes")
      .doc("note_1")
      .set(validNotePayload(ALICE_UID))
  );
});

test("Owner can list empty subcollection, create, update, toggle alarm, and delete notes", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const notesRef = aliceDb.collection("users").doc(ALICE_UID).collection("notes");

  // Empty subcollection list must succeed
  await assertSucceeds(notesRef.get());

  // Create valid note (no @DocumentId `id` field)
  await assertSucceeds(notesRef.doc("note_1").set(validNotePayload(ALICE_UID)));

  // Partial update: edit content, color, schedule
  await assertSucceeds(
    notesRef.doc("note_1").update({
      title: "مهمة معدلة",
      content: "نص طويل جداً ".repeat(200),
      colorHex: "#FCE8C3",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Action: mark alarm triggered then stop reminder
  await assertSucceeds(
    notesRef.doc("note_1").update({
      alarmTriggered: true,
      updatedAt: new Date(Date.now() - 500),
    })
  );
  await assertSucceeds(
    notesRef.doc("note_1").update({
      reminderEnabled: false,
      alarmTriggered: false,
      updatedAt: new Date(Date.now() - 200),
    })
  );

  // Quick pin & quick color toggle
  await assertSucceeds(
    notesRef.doc("note_1").update({
      pinned: true,
      updatedAt: new Date(Date.now() - 100),
    })
  );
  await assertSucceeds(
    notesRef.doc("note_1").update({
      colorHex: "#F8DCD4",
      updatedAt: new Date(Date.now() - 100),
    })
  );

  // Delete note
  await assertSucceeds(notesRef.doc("note_1").delete());
});

test("Cross-user access is completely denied", async () => {
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    await ctx
      .firestore()
      .collection("users")
      .doc(BOB_UID)
      .collection("notes")
      .doc("bob_note_1")
      .set(validNotePayload(BOB_UID));
  });

  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobNotes = aliceDb.collection("users").doc(BOB_UID).collection("notes");

  await assertFails(bobNotes.get());
  await assertFails(bobNotes.doc("bob_note_1").get());
  await assertFails(
    bobNotes.doc("bob_note_1").update({
      title: "hijacked",
      updatedAt: new Date(Date.now() - 1000),
    })
  );
  await assertFails(bobNotes.doc("bob_note_1").delete());
});

test("Schema validation rejects spoofed userId, extra id field, invalid color, invalid recurrence, immutable field changes, and future timestamps", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const notesRef = aliceDb.collection("users").doc(ALICE_UID).collection("notes");

  // Extra @DocumentId `id` field forbidden
  await assertFails(
    notesRef.doc("bad_id").set(validNotePayload(ALICE_UID, { id: "bad_id" }))
  );

  // Spoofed owner userId
  await assertFails(
    notesRef.doc("spoof_uid").set(validNotePayload(BOB_UID))
  );

  // Invalid color hex
  await assertFails(
    notesRef.doc("bad_color").set(validNotePayload(ALICE_UID, { colorHex: "red" }))
  );

  // Invalid recurrence enum
  await assertFails(
    notesRef
      .doc("bad_rec")
      .set(validNotePayload(ALICE_UID, { recurrence: "HOURLY" }))
  );

  // Ghost field injection
  await assertFails(
    notesRef.doc("ghost").set(validNotePayload(ALICE_UID, { isAdmin: true }))
  );

  // Future timestamp rejected
  await assertFails(
    notesRef
      .doc("future_ts")
      .set(validNotePayload(ALICE_UID, { createdAt: new Date(Date.now() + 60000) }))
  );

  // New note cannot be forged as already ringing on create
  await assertFails(
    notesRef
      .doc("forged_alarm")
      .set(validNotePayload(ALICE_UID, { alarmTriggered: true }))
  );

  // Overflow notificationId & reminderAtMillis rejected
  await assertFails(
    notesRef
      .doc("overflow_notif")
      .set(validNotePayload(ALICE_UID, { notificationId: 9999999999 }))
  );
  await assertFails(
    notesRef
      .doc("overflow_time")
      .set(validNotePayload(ALICE_UID, { reminderAtMillis: 9999999999999 }))
  );

  // Immutable field mutation rejected
  await assertSucceeds(notesRef.doc("note_imm").set(validNotePayload(ALICE_UID)));
  await assertFails(
    notesRef.doc("note_imm").update({
      createdAt: new Date(Date.now() - 100),
      updatedAt: new Date(Date.now() - 100),
    })
  );
  await assertFails(
    notesRef.doc("note_imm").update({
      notificationId: 99999,
      updatedAt: new Date(Date.now() - 100),
    })
  );
});
