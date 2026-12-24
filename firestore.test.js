const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_123";
const BOB_UID = "bob_456";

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

test("Unauthenticated users cannot read or write memories, tasks, or preferences", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const now = new Date(Date.now() - 1000);
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).collection("memories").get());
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).collection("tasks").get());
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("memories").doc("m1").set({
      userId: ALICE_UID,
      category: "Fact",
      title: "Test",
      content: "Should fail",
      pinned: false,
      createdAt: now,
      updatedAt: now,
    })
  );
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("preferences").doc("arfin_ui").get()
  );
});

test("Owner can create, update, list, and delete CloudMemory documents", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const created = new Date(Date.now() - 10000);
  const memRef = aliceDb.collection("users").doc(ALICE_UID).collection("memories").doc("mem_1");

  await assertSucceeds(
    memRef.set({
      userId: ALICE_UID,
      category: "Preference",
      title: "Language",
      content: "Prefers Bengali responses",
      source: "Cloud Sync",
      pinned: true,
      createdAt: created,
      updatedAt: created,
    })
  );

  await assertSucceeds(
    memRef.update({
      category: "Preference",
      title: "Language",
      content: "Prefers Bengali and English",
      pinned: false,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  await assertFails(
    memRef.update({
      createdAt: new Date(Date.now() - 500),
      updatedAt: new Date(Date.now() - 500),
    })
  );

  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("memories").doc("mem_bad_id").set({
      id: "mem_bad_id",
      userId: ALICE_UID,
      category: "Fact",
      title: "Extra id",
      content: "Forbidden",
      pinned: false,
      createdAt: created,
      updatedAt: created,
    })
  );

  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("memories").doc("mem_future").set({
      userId: ALICE_UID,
      category: "Fact",
      title: "Future",
      content: "Tampered timestamp",
      pinned: false,
      createdAt: new Date(Date.now() + 60000),
      updatedAt: new Date(Date.now() + 60000),
    })
  );

  await assertSucceeds(aliceDb.collection("users").doc(ALICE_UID).collection("memories").get());
  await assertSucceeds(memRef.delete());
});

test("Owner can manage CloudTask documents and cross-user access is denied", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const created = new Date(Date.now() - 10000);
  const taskRef = aliceDb.collection("users").doc(ALICE_UID).collection("tasks").doc("task_1");

  await assertSucceeds(
    taskRef.set({
      userId: ALICE_UID,
      title: "Morning review",
      kind: "Task",
      timeLabel: "08:00 AM",
      completed: false,
      createdAt: created,
      updatedAt: created,
    })
  );

  await assertSucceeds(
    taskRef.update({
      completed: true,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("tasks").doc("task_bad").set({
      userId: ALICE_UID,
      title: "Invalid kind",
      kind: "Other",
      completed: false,
      createdAt: created,
      updatedAt: created,
    })
  );

  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("tasks").doc("task_1").get());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("tasks").get());
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("tasks").doc("task_1").update({
      completed: false,
      updatedAt: new Date(Date.now() - 1000),
    })
  );
});

test("Owner can sync preferences and other users cannot access them", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const prefRef = aliceDb.collection("users").doc(ALICE_UID).collection("preferences").doc("arfin_ui");

  await assertSucceeds(
    prefRef.set(
      {
        voiceEngine: "Maya-1 Neural",
        voiceOutputEnabled: true,
        startupVoiceEnabled: true,
        startupAnimationEnabled: true,
        particleEffectsEnabled: true,
        maya1BackendUrl: "",
        emotionMood: "Happy",
        updatedAt: new Date(Date.now() - 1000),
      },
      { merge: true }
    )
  );

  await assertFails(
    prefRef.set({
      unexpectedField: "blocked",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("preferences").doc("arfin_ui").get()
  );
});
