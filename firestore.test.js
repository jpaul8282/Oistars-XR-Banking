const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_uid_101";
const BOB_UID = "bob_uid_202";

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

function pastDate(offsetMs = 2000) {
  return new Date(Date.now() - offsetMs);
}

// --- 1. Unauthenticated Denials ---
test("Unauthenticated user cannot read or write any collection", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).get());
  await assertFails(
    unauthDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("banking_blocks")
      .get()
  );
  await assertFails(
    unauthDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("payout_destinations")
      .get()
  );
  await assertFails(
    unauthDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("transactions")
      .get()
  );
});

// --- 2. UserProfile Ownership, PII Protection, and Shadow-Field Rejection ---
test("Owner can create and update UserProfile; cross-user and ghost fields fail", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const created = pastDate(10000);

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).set({
      userId: ALICE_UID,
      displayName: "Jordan Vance",
      email: "jordan@oistars.io",
      businessEntity: "Oistars Spatial Labs",
      preferredCurrency: "USD",
      spatialModeDefault: "FULL_SPACE",
      spatialGridEnabled: true,
      biometricGateEnabled: true,
      payoutAlertsEnabled: true,
      autoApproveSmallPayouts: false,
      dailyPayoutLimitCents: 2500000,
      createdAt: created,
      updatedAt: created,
    })
  );

  // Partial update on mutable profile fields succeeds
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).update({
      displayName: "Jordan V.",
      dailyPayoutLimitCents: 5000000,
      updatedAt: pastDate(1000),
    })
  );

  // Cross-user PII read fails
  await assertFails(bobDb.collection("users").doc(ALICE_UID).get());

  // List query on /users fails (prevents scraping)
  await assertFails(aliceDb.collection("users").get());

  // Ghost field ("isAdmin") fails
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      isAdmin: true,
      updatedAt: pastDate(500),
    })
  );
});

// --- 3. Banking Blocks CRUD & Balance Updates ---
test("Owner banking_blocks create, update, query, and cross-user denial", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const created = pastDate(10000);

  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("banking_blocks")
      .doc("block_treasury")
      .set({
        blockName: "Primary Treasury",
        blockType: "TREASURY",
        balanceCents: 4850000,
        allocatedLimitCents: 10000000,
        currency: "USD",
        accentColorKey: "CYAN",
        spatialOrder: 0,
        spatialDepthDp: 40,
        status: "ACTIVE",
        createdAt: created,
        updatedAt: created,
      })
  );

  // List query matching Kotlin repository
  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("banking_blocks")
      .orderBy("spatialOrder", "asc")
      .get()
  );

  // Balance update succeeds
  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("banking_blocks")
      .doc("block_treasury")
      .update({
        balanceCents: 4600000,
        updatedAt: pastDate(1000),
      })
  );

  // Negative balance fails
  await assertFails(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("banking_blocks")
      .doc("block_treasury")
      .update({
        balanceCents: -100,
        updatedAt: pastDate(500),
      })
  );

  // Including @DocumentId "id" field fails
  await assertFails(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("banking_blocks")
      .doc("block_extra")
      .set({
        id: "block_extra",
        blockName: "Invalid",
        blockType: "OPERATING",
        balanceCents: 1000,
        allocatedLimitCents: 5000,
        currency: "USD",
        accentColorKey: "GOLD",
        spatialOrder: 1,
        spatialDepthDp: 80,
        status: "ACTIVE",
        createdAt: created,
        updatedAt: created,
      })
  );

  // Bob cannot read or modify Alice's blocks
  await assertFails(
    bobDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("banking_blocks")
      .get()
  );
});

// --- 4. Payout Destinations ---
test("Owner payout_destinations create, toggle default, and reject invalid last4", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const created = pastDate(10000);

  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("payout_destinations")
      .doc("dest_chase")
      .set({
        label: "Chase Commercial",
        institutionName: "JPMorgan Chase",
        railType: "ACH",
        accountLast4: "4829",
        routingHint: "•••• 0210",
        currency: "USD",
        primaryDefault: true,
        verificationStatus: "VERIFIED",
        createdAt: created,
        updatedAt: created,
      })
  );

  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("payout_destinations")
      .doc("dest_chase")
      .update({
        primaryDefault: false,
        updatedAt: pastDate(1000),
      })
  );

  // Invalid accountLast4 length fails
  await assertFails(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("payout_destinations")
      .doc("dest_bad")
      .set({
        label: "Bad Account",
        institutionName: "Test Bank",
        railType: "WIRE",
        accountLast4: "12345",
        currency: "USD",
        primaryDefault: false,
        verificationStatus: "PENDING",
        createdAt: created,
        updatedAt: created,
      })
  );

  // STRIPE destination with tokenized external account ID succeeds
  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("payout_destinations")
      .doc("dest_stripe_1")
      .set({
        label: "Stripe Connect Treasury",
        institutionName: "Stripe Express Bank",
        railType: "STRIPE",
        accountLast4: "8844",
        routingHint: "Stripe ba_live",
        stripeExternalAccountId: "ba_1QStripeBankAcc99",
        currency: "USD",
        primaryDefault: false,
        verificationStatus: "VERIFIED",
        createdAt: created,
        updatedAt: created,
      })
  );

  // Reject secret keys stored in stripeExternalAccountId
  await assertFails(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("payout_destinations")
      .doc("dest_stripe_bad")
      .set({
        label: "Invalid Stripe Key",
        institutionName: "Stripe",
        railType: "STRIPE",
        accountLast4: "8844",
        stripeExternalAccountId: "sk_live_forbidden999",
        currency: "USD",
        primaryDefault: false,
        verificationStatus: "VERIFIED",
        createdAt: created,
        updatedAt: created,
      })
  );
});

// --- 5. Transactions & Terminal State Locking ---
test("Transactions support lifecycle PENDING -> COMPLETED and lock terminal status/amount", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const created = pastDate(10000);

  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("transactions")
      .doc("tx_payout_1")
      .set({
        title: "Cloud Infrastructure Settlement",
        txType: "PAYOUT",
        amountCents: 125000,
        currency: "USD",
        sourceBlockId: "block_treasury",
        sourceBlockName: "Primary Treasury",
        destinationId: "dest_chase",
        destinationLabel: "Chase Commercial",
        category: "Infrastructure",
        note: "Monthly GPU cluster invoice",
        status: "PENDING",
        referenceCode: "OBX-77102",
        remotePayoutId: "po_test_12345",
        idempotencyKey: "idem-uuid-98765",
        createdAt: created,
        updatedAt: created,
      })
  );

  // Settle PENDING -> COMPLETED
  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("transactions")
      .doc("tx_payout_1")
      .update({
        status: "COMPLETED",
        updatedAt: pastDate(1000),
      })
  );

  // Terminal state lock: cannot revert COMPLETED -> PENDING or tamper with amountCents
  await assertFails(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("transactions")
      .doc("tx_payout_1")
      .update({
        status: "PENDING",
        updatedAt: pastDate(500),
      })
  );

  await assertFails(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("transactions")
      .doc("tx_payout_1")
      .update({
        amountCents: 1,
        updatedAt: pastDate(500),
      })
  );

  // Memo note update remains allowed
  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("transactions")
      .doc("tx_payout_1")
      .update({
        note: "Verified in Q4 ledger",
        updatedAt: pastDate(400),
      })
  );
});

// --- 6. Audit Logs & Private Billing Server-Only Enforcement ---
test("Owner can read audit_logs but cannot write; private_billing denies all client access", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("audit_logs").get()
  );
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("audit_logs").get()
  );
  await assertFails(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("audit_logs")
      .doc("log_1")
      .set({ action: "PAYOUT_CREATED", status: "COMPLETED", createdAt: pastDate(500) })
  );

  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("private_billing").get()
  );
  await assertFails(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("private_billing")
      .doc("stripe_account")
      .set({ stripeAccountId: "acct_123" })
  );
});
