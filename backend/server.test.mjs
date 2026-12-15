import test from "node:test";
import assert from "node:assert/strict";
import crypto from "node:crypto";
import { EventEmitter } from "node:events";
import { AuthError } from "./authVerifier.mjs";
import { createInMemoryBillingStore } from "./store.mjs";
import { createStripeClient } from "./stripeClient.mjs";
import { createBillingApp } from "./server.mjs";

function invokeApp(app, { method = "GET", url = "/", headers = {}, body = "" } = {}) {
  return new Promise((resolve) => {
    const req = new EventEmitter();
    req.method = method;
    req.url = url;
    req.headers = Object.fromEntries(
      Object.entries(headers).map(([k, v]) => [k.toLowerCase(), v]),
    );
    req[Symbol.asyncIterator] = async function* () {
      if (body) {
        yield Buffer.from(body, "utf8");
      }
    };

    const resState = { statusCode: 200, headers: {}, body: "" };
    const res = {
      writeHead(code, hdrs = {}) {
        resState.statusCode = code;
        resState.headers = hdrs;
      },
      end(chunk = "") {
        resState.body = String(chunk);
        resolve({
          statusCode: resState.statusCode,
          headers: resState.headers,
          json: resState.body ? JSON.parse(resState.body) : null,
          rawBody: resState.body,
        });
      },
    };

    app(req, res);
  });
}

function buildTestHarness({ secretKey = "sk_test_mock_server_only", webhookSecret = "whsec_test_123" } = {}) {
  const store = createInMemoryBillingStore({ defaultDailyLimitCents: 100_000 });
  const stripeCalls = [];

  const mockFetch = async (targetUrl, init = {}) => {
    stripeCalls.push({ targetUrl, method: init.method, headers: init.headers, body: init.body });
    const path = new URL(targetUrl).pathname;
    if (path === "/v1/payment_intents") {
      return new Response(
        JSON.stringify({
          id: "pi_123",
          client_secret: "pi_123_secret_shortlived",
          amount: 5000,
          currency: "usd",
          status: "requires_payment_method",
        }),
        { status: 200 },
      );
    }
    if (path === "/v1/balance") {
      return new Response(
        JSON.stringify({
          available: [{ amount: 250000, currency: "usd" }],
          pending: [{ amount: 15000, currency: "usd" }],
        }),
        { status: 200 },
      );
    }
    if (path === "/v1/accounts/acct_test_1/external_accounts" && init.method === "GET") {
      return new Response(
        JSON.stringify({
          data: [
            {
              id: "ba_live_sync_99",
              object: "bank_account",
              bank_name: "ING Bank N.V.",
              last4: "2146",
              routing_number: "INGBLA2",
              currency: "eur",
              default_for_currency: true,
              status: "verified",
            },
          ],
        }),
        { status: 200 },
      );
    }
    if (path === "/v1/accounts/acct_test_1/external_accounts" && init.method === "POST") {
      return new Response(
        JSON.stringify({
          id: "ba_attached_1",
          object: "bank_account",
          bank_name: "Stripe Treasury Clearing",
          last4: "8844",
          routing_number: "110000000",
          currency: "usd",
          default_for_currency: true,
          status: "verified",
        }),
        { status: 200 },
      );
    }
    if (path === "/v1/payouts") {
      const count = stripeCalls.filter((c) => c.targetUrl.endsWith("/v1/payouts")).length;
      const bodyParams = new URLSearchParams(String(init.body || ""));
      return new Response(
        JSON.stringify({
          id: `po_${count}`,
          amount: 40000,
          currency: bodyParams.get("currency") || "usd",
          destination: bodyParams.get("destination") || null,
          status: "pending",
          arrival_date: 1790000000,
        }),
        { status: 200 },
      );
    }
    if (path.endsWith("/cancel")) {
      const payoutId = path.split("/")[3];
      return new Response(JSON.stringify({ id: payoutId, status: "canceled" }), { status: 200 });
    }
    if (path.startsWith("/v1/payouts/")) {
      const payoutId = path.split("/")[3];
      return new Response(
        JSON.stringify({ id: payoutId, amount: 40000, currency: "usd", status: "paid" }),
        { status: 200 },
      );
    }
    return new Response(JSON.stringify({ error: { message: "Not mocked" } }), { status: 404 });
  };

  const stripeClient = createStripeClient({
    secretKey,
    webhookSecret,
    fetchImpl: mockFetch,
  });

  const verifyIdToken = async (authHeader) => {
    if (authHeader === "Bearer token_alice") return { uid: "alice_1", email: "alice@example.com" };
    if (authHeader === "Bearer token_bob") return { uid: "bob_2", email: "bob@example.com" };
    throw new AuthError("Unauthorized Firebase ID token");
  };

  const app = createBillingApp({
    verifyIdToken,
    stripeClient,
    store,
    publishableKey: "pk_test_public_only",
    maxSinglePayoutCents: 60_000,
  });

  return { app, store, stripeCalls };
}

test("rejects unauthenticated requests with 401", async () => {
  const { app } = buildTestHarness();
  const res = await invokeApp(app, { method: "GET", url: "/api/v1/balance" });
  assert.equal(res.statusCode, 401);
});

test("billing config exposes only publishable key and never leaks secret key", async () => {
  const { app } = buildTestHarness();
  const res = await invokeApp(app, {
    method: "GET",
    url: "/api/v1/billing/config",
    headers: { Authorization: "Bearer token_alice" },
  });
  assert.equal(res.statusCode, 200);
  assert.equal(res.json.publishableKey, "pk_test_public_only");
  assert.equal(res.rawBody.includes("sk_"), false);
  assert.equal(res.rawBody.includes("rk_"), false);
});

test("creates PaymentIntent with Firebase auth and idempotency replay", async () => {
  const { app, store, stripeCalls } = buildTestHarness();
  const headers = {
    Authorization: "Bearer token_alice",
    "Idempotency-Key": "idem_pi_0001",
    "Content-Type": "application/json",
  };
  const body = JSON.stringify({ amountCents: 5000, currency: "USD", description: "Vault top-up" });

  const first = await invokeApp(app, { method: "POST", url: "/api/v1/payment-intents", headers, body });
  assert.equal(first.statusCode, 201);
  assert.equal(first.json.clientSecret, "pi_123_secret_shortlived");
  assert.equal(first.json.publishableKey, "pk_test_public_only");

  const replay = await invokeApp(app, { method: "POST", url: "/api/v1/payment-intents", headers, body });
  assert.equal(replay.statusCode, 200);
  assert.equal(replay.json.idempotentReplay, true);
  assert.equal(stripeCalls.length, 1);
  assert.equal(store.getAuditLogsForUser("alice_1").length, 1);
});

test("enforces ownership, single/daily payout limits, cancel, and status reconciliation", async () => {
  const { app, store } = buildTestHarness();
  await store.registerDestination("alice_1", "dest_alice_1", { label: "Alice Chase" });

  // Bob cannot use Alice's destination
  const bobAttempt = await invokeApp(app, {
    method: "POST",
    url: "/api/v1/payouts",
    headers: { Authorization: "Bearer token_bob", "Idempotency-Key": "idem_bob_0001" },
    body: JSON.stringify({ amountCents: 10_000, currency: "USD", destinationId: "dest_alice_1" }),
  });
  assert.equal(bobAttempt.statusCode, 403);

  // Over per-payout cap fails
  const overSingleCap = await invokeApp(app, {
    method: "POST",
    url: "/api/v1/payouts",
    headers: { Authorization: "Bearer token_alice", "Idempotency-Key": "idem_alice_cap" },
    body: JSON.stringify({ amountCents: 80_000, currency: "USD", destinationId: "dest_alice_1" }),
  });
  assert.equal(overSingleCap.statusCode, 400);

  // Valid payout 1 (40,000 cents)
  const p1 = await invokeApp(app, {
    method: "POST",
    url: "/api/v1/payouts",
    headers: { Authorization: "Bearer token_alice", "Idempotency-Key": "idem_alice_001" },
    body: JSON.stringify({ amountCents: 40_000, currency: "USD", destinationId: "dest_alice_1" }),
  });
  assert.equal(p1.statusCode, 201);
  assert.equal(p1.json.payoutId, "po_1");

  // Valid payout 2 (40,000 cents -> total 80,000 <= 100,000 daily limit)
  const p2 = await invokeApp(app, {
    method: "POST",
    url: "/api/v1/payouts",
    headers: { Authorization: "Bearer token_alice", "Idempotency-Key": "idem_alice_002" },
    body: JSON.stringify({ amountCents: 40_000, currency: "USD", destinationId: "dest_alice_1" }),
  });
  assert.equal(p2.statusCode, 201);

  // Payout 3 (40,000 cents -> total 120,000 > 100,000 daily limit) rejected
  const p3 = await invokeApp(app, {
    method: "POST",
    url: "/api/v1/payouts",
    headers: { Authorization: "Bearer token_alice", "Idempotency-Key": "idem_alice_003" },
    body: JSON.stringify({ amountCents: 40_000, currency: "USD", destinationId: "dest_alice_1" }),
  });
  assert.equal(p3.statusCode, 403);

  // Bob cannot cancel or reconcile Alice's payout
  const bobCancel = await invokeApp(app, {
    method: "POST",
    url: "/api/v1/payouts/po_1/cancel",
    headers: { Authorization: "Bearer token_bob" },
  });
  assert.equal(bobCancel.statusCode, 403);

  // Alice reconciles po_1 from pending -> paid
  const reconcile = await invokeApp(app, {
    method: "POST",
    url: "/api/v1/payouts/po_1/reconcile",
    headers: { Authorization: "Bearer token_alice" },
  });
  assert.equal(reconcile.statusCode, 200);
  assert.equal(reconcile.json.status, "paid");

  // Alice cancels po_2
  const cancel = await invokeApp(app, {
    method: "POST",
    url: "/api/v1/payouts/po_2/cancel",
    headers: { Authorization: "Bearer token_alice" },
  });
  assert.equal(cancel.statusCode, 200);
  assert.equal(cancel.json.status, "canceled");

  // Audit logs captured creation, limit rejection, reconciliation, and cancellation
  const actions = store.getAuditLogsForUser("alice_1").map((a) => a.action);
  assert.ok(actions.includes("PAYOUT_CREATED"));
  assert.ok(actions.includes("PAYOUT_REJECTED_LIMIT"));
  assert.ok(actions.includes("PAYOUT_RECONCILED"));
  assert.ok(actions.includes("PAYOUT_CANCELED"));
});

test("verifies Stripe webhook signature and reconciles payout state", async () => {
  const { app, store } = buildTestHarness({ webhookSecret: "whsec_test_123" });
  await store.savePayout({
    id: "po_wh_1",
    uid: "alice_1",
    destinationId: "dest_alice_1",
    amountCents: 15_000,
    currency: "USD",
    status: "pending",
  });

  const payload = JSON.stringify({
    id: "evt_1",
    type: "payout.paid",
    data: { object: { id: "po_wh_1", status: "paid" } },
  });
  const ts = Math.floor(Date.now() / 1000);
  const sig = crypto
    .createHmac("sha256", "whsec_test_123")
    .update(`${ts}.${payload}`, "utf8")
    .digest("hex");

  const okRes = await invokeApp(app, {
    method: "POST",
    url: "/api/v1/webhooks/stripe",
    headers: { "Stripe-Signature": `t=${ts},v1=${sig}` },
    body: payload,
  });
  assert.equal(okRes.statusCode, 200);
  assert.equal((await store.getPayout("po_wh_1")).status, "paid");

  const badRes = await invokeApp(app, {
    method: "POST",
    url: "/api/v1/webhooks/stripe",
    headers: { "Stripe-Signature": `t=${ts},v1=${"0".repeat(64)}` },
    body: payload,
  });
  assert.equal(badRes.statusCode, 400);
});

test("AEGIS backend guard blocks secret/PAN leaks and throttles payout bursts", async () => {
  const store = createInMemoryBillingStore({ defaultDailyLimitCents: 10_000_000 });
  const mockFetch = async (targetUrl) => {
    const path = new URL(targetUrl).pathname;
    if (path === "/v1/payouts") {
      return new Response(
        JSON.stringify({ id: "po_burst", amount: 1000, currency: "usd", status: "pending" }),
        { status: 200 },
      );
    }
    return new Response(JSON.stringify({ id: "pi_1", client_secret: "cs_1", amount: 1000, currency: "usd", status: "requires_payment_method" }), { status: 200 });
  };
  const stripeClient = createStripeClient({ secretKey: "sk_test_only", webhookSecret: "whsec_1", fetchImpl: mockFetch });
  const app = createBillingApp({
    verifyIdToken: async (h) => (h === "Bearer token_alice" ? { uid: "alice_1" } : (() => { throw new AuthError("unauth"); })()),
    stripeClient,
    store,
    publishableKey: "pk_test_only",
    maxSinglePayoutCents: 60_000,
  });
  await store.registerDestination("alice_1", "dest_alice_1", { label: "Alice Chase" });

  // DLP blocks Stripe secret key inside description
  const leakAttempt = await invokeApp(app, {
    method: "POST",
    url: "/api/v1/payment-intents",
    headers: { Authorization: "Bearer token_alice", "Idempotency-Key": "idem_aegis_leak" },
    body: JSON.stringify({
      amountCents: 2500,
      currency: "USD",
      description: "Key sk_live_51N9xSecretTest999",
    }),
  });
  assert.equal(leakAttempt.statusCode, 400);
  assert.ok(leakAttempt.json.error.includes("AEGIS"));

  // Velocity throttling triggers 429 on 7th rapid payout within 5 minutes
  for (let i = 1; i <= 6; i += 1) {
    const res = await invokeApp(app, {
      method: "POST",
      url: "/api/v1/payouts",
      headers: { Authorization: "Bearer token_alice", "Idempotency-Key": `idem_burst_${i}` },
      body: JSON.stringify({
        amountCents: 1000,
        currency: "USD",
        destinationId: "dest_alice_1",
        description: `Burst payout #${i}`,
      }),
    });
    assert.equal(res.statusCode, 201);
  }

  const throttled = await invokeApp(app, {
    method: "POST",
    url: "/api/v1/payouts",
    headers: { Authorization: "Bearer token_alice", "Idempotency-Key": "idem_burst_7" },
    body: JSON.stringify({
      amountCents: 1000,
      currency: "USD",
      destinationId: "dest_alice_1",
      description: "Burst payout #7",
    }),
  });
  assert.equal(throttled.statusCode, 429);
  assert.ok(throttled.json.error.includes("AEGIS"));
});

test("links tokenized Stripe external account, syncs destinations, and routes payouts to ba_* destination", async () => {
  const { app, store, stripeCalls } = buildTestHarness();
  await store.setConnectedAccountId("alice_1", "acct_test_1");

  // 1. Sync external accounts from connected Stripe account
  const syncRes = await invokeApp(app, {
    method: "GET",
    url: "/api/v1/payout-destinations/stripe",
    headers: { Authorization: "Bearer token_alice" },
  });
  assert.equal(syncRes.statusCode, 200);
  assert.equal(syncRes.json.connectedAccountConfigured, true);
  assert.equal(syncRes.json.destinations.length, 1);
  assert.equal(syncRes.json.destinations[0].stripeExternalAccountId, "ba_live_sync_99");
  assert.equal(syncRes.json.destinations[0].last4, "2146");

  // 2. Attach tokenized bank account btok_*
  const linkRes = await invokeApp(app, {
    method: "POST",
    url: "/api/v1/payout-destinations/stripe",
    headers: { Authorization: "Bearer token_alice", "Idempotency-Key": "idem_link_stripe_1" },
    body: JSON.stringify({
      externalAccountToken: "btok_test_us_checking",
      label: "Stripe Treasury USD",
      primaryDefault: true,
    }),
  });
  assert.equal(linkRes.statusCode, 201);
  assert.equal(linkRes.json.stripeExternalAccountId, "ba_attached_1");
  assert.equal(linkRes.json.last4, "8844");

  // 3. Payout to that linked Stripe destination passes destination=ba_attached_1 to Stripe /v1/payouts
  const payoutRes = await invokeApp(app, {
    method: "POST",
    url: "/api/v1/payouts",
    headers: { Authorization: "Bearer token_alice", "Idempotency-Key": "idem_payout_stripe_1" },
    body: JSON.stringify({
      amountCents: 25_000,
      currency: "USD",
      destinationId: linkRes.json.destinationId,
      description: "Live Stripe rail payout",
    }),
  });
  assert.equal(payoutRes.statusCode, 201);
  assert.equal(payoutRes.json.stripeExternalAccountId, "ba_attached_1");

  const payoutCall = stripeCalls.find((c) => c.targetUrl.endsWith("/v1/payouts"));
  assert.ok(payoutCall);
  const sentParams = new URLSearchParams(String(payoutCall.body || ""));
  assert.equal(sentParams.get("destination"), "ba_attached_1");

  // 4. Reject secret keys or raw IBANs in Stripe destination payload
  const badRes = await invokeApp(app, {
    method: "POST",
    url: "/api/v1/payout-destinations/stripe",
    headers: { Authorization: "Bearer token_alice", "Idempotency-Key": "idem_link_bad_1" },
    body: JSON.stringify({
      stripeExternalAccountId: "sk_live_forbidden999",
      label: "Bad Key",
      last4: "9999",
      currency: "USD",
    }),
  });
  assert.equal(badRes.statusCode, 400);
});

