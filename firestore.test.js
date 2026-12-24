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

const [emulatorHost, emulatorPortStr] = (process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085").split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

function validRecordPayload(uid, overrides = {}) {
  const past = new Date(Date.now() - 5000);
  return {
    userId: uid,
    tab: "vehicles",
    type: "",
    name: "BB/85990",
    docNumber: "BB/85990",
    phone: "",
    whatsapp: "",
    ownerId: "",
    ownerName: "Own Fleet",
    trn: "",
    accountDetails: "",
    location: "",
    issueDate: "2026-01-10",
    expiryDate: "2027-01-10",
    vatExpiryDate: "",
    dutyStart: "",
    dutyStop: "",
    driveUrl: "",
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
  if (testEnv) await testEnv.cleanup();
});

beforeEach(async () => {
  if (testEnv) await testEnv.clearFirestore();
});

test("Unauthenticated user cannot read or write fleet records", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).collection("fleet_records").get());
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("fleet_records").doc("veh_1").set(
      validRecordPayload(ALICE_UID)
    )
  );
});

test("Owner can create, list, get, partially update duty, and delete record", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const ref = aliceDb.collection("users").doc(ALICE_UID).collection("fleet_records").doc("veh_1");

  await assertSucceeds(ref.set(validRecordPayload(ALICE_UID)));
  await assertSucceeds(ref.get());
  await assertSucceeds(aliceDb.collection("users").doc(ALICE_UID).collection("fleet_records").get());

  // Partial duty toggle update matching Kotlin repository
  await assertSucceeds(
    ref.update({
      dutyStart: "2026-12-23T17:15",
      dutyStop: "",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  await assertSucceeds(ref.delete());
});

test("Rejects @DocumentId 'id' field, ghost fields, invalid tab, and future timestamps", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const col = aliceDb.collection("users").doc(ALICE_UID).collection("fleet_records");

  await assertFails(
    col.doc("veh_id").set({ ...validRecordPayload(ALICE_UID), id: "veh_id" })
  );
  await assertFails(
    col.doc("veh_ghost").set({ ...validRecordPayload(ALICE_UID), isAdmin: true })
  );
  await assertFails(
    col.doc("veh_bad_tab").set(validRecordPayload(ALICE_UID, { tab: "unknown_tab" }))
  );
  await assertFails(
    col.doc("veh_future").set(validRecordPayload(ALICE_UID, { createdAt: new Date(Date.now() + 60000) }))
  );
});

test("Cross-user access and immutable field mutation are denied", async () => {
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    await ctx.firestore().collection("users").doc(BOB_UID).collection("fleet_records").doc("veh_bob").set(
      validRecordPayload(BOB_UID)
    );
  });

  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobRef = aliceDb.collection("users").doc(BOB_UID).collection("fleet_records").doc("veh_bob");
  await assertFails(bobRef.get());
  await assertFails(aliceDb.collection("users").doc(BOB_UID).collection("fleet_records").get());
  await assertFails(bobRef.update({ name: "Hijacked", updatedAt: new Date(Date.now() - 1000) }));
  await assertFails(bobRef.delete());

  // Cannot mutate immutable createdAt or tab on own record
  const aliceRef = aliceDb.collection("users").doc(ALICE_UID).collection("fleet_records").doc("veh_own");
  await assertSucceeds(aliceRef.set(validRecordPayload(ALICE_UID)));
  await assertFails(
    aliceRef.update({ createdAt: new Date(Date.now() - 200), updatedAt: new Date(Date.now() - 200) })
  );
  await assertFails(
    aliceRef.update({ tab: "drivers", updatedAt: new Date(Date.now() - 200) })
  );
});
