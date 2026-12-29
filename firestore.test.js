const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ADMIN_UID = "admin_uid_001";
const ADMIN_EMAIL = "bunyodjonumaraliyev7@gmail.com";
const ALICE_UID = "alice_uid_123";
const ALICE_EMAIL = "alice@example.com";
const BOB_UID = "bob_uid_456";
const BOB_EMAIL = "bob@example.com";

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
  if (testEnv) await testEnv.cleanup();
});

beforeEach(async () => {
  if (testEnv) await testEnv.clearFirestore();
});

function makeUserDoc(uid, email, overrides = {}) {
  const ts = new Date(Date.now() - 2000);
  return {
    userId: uid,
    email,
    displayName: "Test User",
    role: "user",
    premiumActive: false,
    premiumUnlimited: false,
    premiumExpiresAtMs: 0,
    premiumPlanLabel: "Bepul",
    lastSeenAt: ts,
    createdAt: ts,
    updatedAt: ts,
    ...overrides,
  };
}

test("Unauthenticated users cannot read or write any collection", async () => {
  const unauth = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauth.collection("users").doc(ALICE_UID).get());
  await assertFails(unauth.collection("users").get());
  await assertFails(unauth.collection("announcements").get());
  await assertFails(unauth.collection("publishedPackages").get());
});

test("User can register own free profile, cannot self-grant Premium or Admin", async () => {
  const alice = testEnv.authenticatedContext(ALICE_UID, { email: ALICE_EMAIL, email_verified: true }).firestore();

  // Valid create
  await assertSucceeds(alice.collection("users").doc(ALICE_UID).set(makeUserDoc(ALICE_UID, ALICE_EMAIL)));

  // Valid presence/displayName update
  await assertSucceeds(
    alice.collection("users").doc(ALICE_UID).update({
      displayName: "Alice Dev",
      lastSeenAt: new Date(Date.now() - 500),
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Blocked: self-grant premium
  await assertFails(
    alice.collection("users").doc(ALICE_UID).update({
      premiumActive: true,
      premiumUnlimited: true,
      premiumPlanLabel: "Cheksiz",
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Blocked: self-grant role=admin on create
  await assertFails(
    alice.collection("users").doc(BOB_UID).set(makeUserDoc(BOB_UID, BOB_EMAIL, { role: "admin" }))
  );

  // Blocked: cross-user read or list
  await assertFails(alice.collection("users").get());
  await assertFails(alice.collection("users").doc(BOB_UID).get());
});

test("Spoofed unverified admin email is rejected", async () => {
  const fakeAdmin = testEnv
    .authenticatedContext("fake_admin", { email: ADMIN_EMAIL, email_verified: false })
    .firestore();
  await assertFails(fakeAdmin.collection("users").get());
  await assertFails(
    fakeAdmin.collection("announcements").doc("msg1").set({
      title: "Fake",
      body: "Spoof",
      authorUid: "fake_admin",
      authorEmail: ADMIN_EMAIL,
      createdAt: new Date(Date.now() - 1000),
    })
  );
});

test("Verified admin can list users, grant/revoke Premium, and send announcements", async () => {
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    await ctx.firestore().collection("users").doc(ALICE_UID).set(makeUserDoc(ALICE_UID, ALICE_EMAIL));
  });

  const admin = testEnv
    .authenticatedContext(ADMIN_UID, { email: ADMIN_EMAIL, email_verified: true })
    .firestore();

  await assertSucceeds(admin.collection("users").get());
  await assertSucceeds(
    admin.collection("users").doc(ALICE_UID).update({
      premiumActive: true,
      premiumUnlimited: false,
      premiumExpiresAtMs: Date.now() + 3600 * 1000,
      premiumPlanLabel: "1 soat",
      updatedAt: new Date(Date.now() - 500),
    })
  );
  await assertSucceeds(
    admin.collection("announcements").doc("ann1").set({
      title: "Yangilanish",
      body: "PyTerm v2.0 ishga tushdi!",
      authorUid: ADMIN_UID,
      authorEmail: ADMIN_EMAIL,
      createdAt: new Date(Date.now() - 1000),
    })
  );

  // Regular user can read announcements but cannot create or delete them
  const alice = testEnv.authenticatedContext(ALICE_UID, { email: ALICE_EMAIL, email_verified: true }).firestore();
  await assertSucceeds(alice.collection("announcements").get());
  await assertFails(
    alice.collection("announcements").doc("ann2").set({
      title: "Spam",
      body: "Bad",
      authorUid: ALICE_UID,
      authorEmail: ALICE_EMAIL,
      createdAt: new Date(Date.now() - 1000),
    })
  );
});

test("Owner can auto-expire elapsed Premium on server, blocked if not yet expired", async () => {
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    await ctx.firestore().collection("users").doc(ALICE_UID).set(
      makeUserDoc(ALICE_UID, ALICE_EMAIL, {
        premiumActive: true,
        premiumUnlimited: false,
        premiumExpiresAtMs: Date.now() - 60000, // already expired
        premiumPlanLabel: "1 soat",
      })
    );
    await ctx.firestore().collection("users").doc(BOB_UID).set(
      makeUserDoc(BOB_UID, BOB_EMAIL, {
        premiumActive: true,
        premiumUnlimited: false,
        premiumExpiresAtMs: Date.now() + 3600 * 1000, // NOT expired
        premiumPlanLabel: "1 soat",
      })
    );
  });

  const alice = testEnv.authenticatedContext(ALICE_UID, { email: ALICE_EMAIL, email_verified: true }).firestore();
  await assertSucceeds(
    alice.collection("users").doc(ALICE_UID).update({
      premiumActive: false,
      premiumUnlimited: false,
      premiumExpiresAtMs: 0,
      premiumPlanLabel: "Bepul",
      updatedAt: new Date(Date.now() - 500),
    })
  );

  const bob = testEnv.authenticatedContext(BOB_UID, { email: BOB_EMAIL, email_verified: true }).firestore();
  await assertFails(
    bob.collection("users").doc(BOB_UID).update({
      premiumActive: false,
      premiumUnlimited: false,
      premiumExpiresAtMs: 0,
      premiumPlanLabel: "Bepul",
      updatedAt: new Date(Date.now() - 500),
    })
  );
});

test("Published packages are owner-scoped for normal users and visible to admin", async () => {
  const alice = testEnv.authenticatedContext(ALICE_UID, { email: ALICE_EMAIL, email_verified: true }).firestore();
  const bob = testEnv.authenticatedContext(BOB_UID, { email: BOB_EMAIL, email_verified: true }).firestore();
  const admin = testEnv.authenticatedContext(ADMIN_UID, { email: ADMIN_EMAIL, email_verified: true }).firestore();

  await assertSucceeds(
    alice.collection("publishedPackages").doc("pkg1").set({
      userId: ALICE_UID,
      name: "salom-lib",
      version: "1.0.0",
      summary: "Test lib",
      commands: ["salom1", "salom2"],
      fileCount: 2,
      createdAt: new Date(Date.now() - 1000),
    })
  );

  // Scoped query works; unfiltered fails for normal users
  await assertSucceeds(alice.collection("publishedPackages").where("userId", "==", ALICE_UID).get());
  await assertFails(alice.collection("publishedPackages").get());
  await assertFails(bob.collection("publishedPackages").doc("pkg1").get());

  // Admin can list all published packages for statistics
  await assertSucceeds(admin.collection("publishedPackages").get());
});
