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

function buildTestHarness({
  secretKey = "sk_test_mock_server_only",
  webhookSecret = "whsec_test_123",
  stripeBackedUrl = "https://stripe-backed.oistars.example",
  detailsSubmitted = false,
  overrideRedirectUrl = null,
} = {}) {
  const store = createInMemoryBillingStore({ defaultDailyLimitCents: 100_000 });
  const stripeCalls = [];
  let submittedState = detailsSubmitted;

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
          available: [{ amount: 250000, currency: "eur" }],
          pending: [{ amount: 15000, currency: "eur" }],
        }),
        { status: 200 },
      );
    }
    if (path === "/v1/charges" && init.method === "GET") {
      return new Response(
        JSON.stringify({
          data: [
            {
              id: "ch_test_1",
              amount: 100000,
              amount_refunded: 5000,
              currency: "eur",
              status: "succeeded",
              paid: true,
              refunded: false,
              description: "Oistars Webshop order batch",
              payment_method_details: { type: "ideal" },
              created: 1767000000,
              balance_transaction: { id: "txn_1", fee: 2450, net: 97550 },
            },
            {
              id: "ch_test_2",
              amount: 50000,
              amount_refunded: 0,
              currency: "eur",
              status: "succeeded",
              paid: true,
              refunded: false,
              description: "Subscription renewal",
              payment_method_details: { type: "card" },
              created: 1767086400,
              balance_transaction: { id: "txn_2", fee: 1700, net: 48300 },
            },
          ],
        }),
        { status: 200 },
      );
    }
    if (path === "/v1/payouts" && init.method === "GET") {
      return new Response(
        JSON.stringify({
          data: [
            {
              id: "po_hist_1",
              amount: 80000,
              currency: "eur",
              status: "paid",
              arrival_date: 1767172800,
              created: 1767086400,
              description: "Weekly treasury sweep",
            },
          ],
        }),
        { status: 200 },
      );
    }
    if (path === "/v1/balance_transactions" && init.method === "GET") {
      return new Response(
        JSON.stringify({
          data: [
            { id: "txn_1", type: "charge", amount: 100000, fee: 2450, net: 97550, currency: "eur", status: "available", created: 1767000000 },
            { id: "txn_2", type: "charge", amount: 50000, fee: 1700, net: 48300, currency: "eur", status: "pending", created: 1767086400 },
          ],
        }),
        { status: 200 },
      );
    }
    if (path === "/v1/accounts" && init.method === "POST") {
      const bodyParams = new URLSearchParams(String(init.body || ""));
      return new Response(
        JSON.stringify({
          id: "acct_express_901",
          email: bodyParams.get("email") || null,
          business_type: bodyParams.get("business_type") || null,
          company: bodyParams.get("company[name]") ? { name: bodyParams.get("company[name]") } : undefined,
          details_submitted: submittedState,
          payouts_enabled: submittedState,
        }),
        { status: 200 },
      );
    }
    if (path.match(/^\/v1\/accounts\/[^/]+$/) && init.method === "GET") {
      const accountId = path.split("/")[3];
      return new Response(
        JSON.stringify({
          id: accountId,
          type: accountId.startsWith("acct_std_") ? "standard" : "express",
          email: "joeyaleskantelt1@gmail.com",
          business_type: "company",
          company: { name: "Oistars Webshopbrands Inc." },
          details_submitted: submittedState,
          payouts_enabled: submittedState,
        }),
        { status: 200 },
      );
    }
    if (path.match(/^\/v1\/accounts\/[^/]+$/) && init.method === "DELETE") {
      const accountId = path.split("/")[3];
      return new Response(
        JSON.stringify({
          id: accountId,
          object: "account",
          deleted: true,
        }),
        { status: 200 },
      );
    }
    if (path === "/v1/account_links" && init.method === "POST") {
      return new Response(
        JSON.stringify({
          object: "account_link",
          url: overrideRedirectUrl || "https://connect.stripe.com/setup/e/acct_express_901/onboard_xyz",
          expires_at: 1790003600,
        }),
        { status: 200 },
      );
    }
    if (path.match(/^\/v1\/accounts\/[^/]+\/login_links$/) && init.method === "POST") {
      return new Response(
        JSON.stringify({
          object: "login_link",
          url: overrideRedirectUrl || "https://connect.stripe.com/express/acct_express_901/login_abc",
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
    stripeBackedUrl,
    maxSinglePayoutCents: 60_000,
  });

  return {
    app,
    store,
    stripeCalls,
    setSubmittedState(next) {
      submittedState = Boolean(next);
    },
  };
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

test("mints authenticated Stripe Connect onboarding and Express login redirect URLs via STRIPE_BACKED_URL", async () => {
  const { app, store, stripeCalls, setSubmittedState } = buildTestHarness({
    stripeBackedUrl: "https://stripe-backed.oistars.example",
    detailsSubmitted: false,
  });

  // Unauthenticated caller must be rejected
  const unauthRes = await invokeApp(app, {
    method: "POST",
    url: "/api/v1/stripe/connect/redirect",
    headers: { "Idempotency-Key": "idem_redirect_0" },
    body: JSON.stringify({ accountEmail: "joeyaleskantelt1@gmail.com" }),
  });
  assert.equal(unauthRes.statusCode, 401);

  // Invalid email format rejected
  const badEmailRes = await invokeApp(app, {
    method: "POST",
    url: "/api/v1/stripe/connect/redirect",
    headers: { Authorization: "Bearer token_alice", "Idempotency-Key": "idem_redirect_bad_email" },
    body: JSON.stringify({ accountEmail: "not-an-email" }),
  });
  assert.equal(badEmailRes.statusCode, 400);

  // Valid onboarding redirect provisions user-bound Express account and uses server STRIPE_BACKED_URL for return_url
  const onboardRes = await invokeApp(app, {
    method: "POST",
    url: "/api/v1/stripe/connect/redirect",
    headers: { Authorization: "Bearer token_alice", "Idempotency-Key": "idem_redirect_1" },
    body: JSON.stringify({ accountEmail: "joeyaleskantelt1@gmail.com" }),
  });
  assert.equal(onboardRes.statusCode, 200);
  assert.equal(onboardRes.json.stripeAccountId, "acct_express_901");
  assert.equal(onboardRes.json.accountEmail, "joeyaleskantelt1@gmail.com");
  assert.equal(onboardRes.json.linkType, "account_onboarding");
  assert.equal(
    onboardRes.json.redirectUrl,
    "https://connect.stripe.com/setup/e/acct_express_901/onboard_xyz",
  );
  assert.equal(await store.getConnectedAccountId("alice_1"), "acct_express_901");

  const accountLinkCall = stripeCalls.find((c) => c.targetUrl.endsWith("/v1/account_links"));
  assert.ok(accountLinkCall);
  const linkBody = new URLSearchParams(String(accountLinkCall.body || ""));
  assert.equal(linkBody.get("return_url"), "https://stripe-backed.oistars.example/stripe/return");
  assert.equal(linkBody.get("refresh_url"), "https://stripe-backed.oistars.example/stripe/refresh");

  // Once onboarded (detailsSubmitted = true), subsequent requests mint an Express login link
  setSubmittedState(true);
  const loginRes = await invokeApp(app, {
    method: "POST",
    url: "/api/v1/stripe/connect/redirect",
    headers: { Authorization: "Bearer token_alice", "Idempotency-Key": "idem_redirect_2" },
    body: JSON.stringify({ accountEmail: "joeyaleskantelt1@gmail.com" }),
  });
  assert.equal(loginRes.statusCode, 200);
  assert.equal(loginRes.json.linkType, "express_login");
  assert.equal(
    loginRes.json.redirectUrl,
    "https://connect.stripe.com/express/acct_express_901/login_abc",
  );
  assert.ok(store.getAuditLogsForUser("alice_1").some((a) => a.action === "STRIPE_CONNECT_REDIRECT_ISSUED"));
});

test("blocks untrusted non-Stripe redirect URLs returned by upstream gateway", async () => {
  const { app } = buildTestHarness({
    stripeBackedUrl: "https://stripe-backed.oistars.example",
    overrideRedirectUrl: "https://evil-phishing.example.com/login",
  });
  const res = await invokeApp(app, {
    method: "POST",
    url: "/api/v1/stripe/connect/redirect",
    headers: { Authorization: "Bearer token_alice", "Idempotency-Key": "idem_redirect_evil" },
    body: JSON.stringify({ accountEmail: "joeyaleskantelt1@gmail.com" }),
  });
  assert.equal(res.statusCode, 502);
  assert.ok(res.json.error.includes("untrusted"));
});

test("routes payouts to linked acct_* destination via Stripe-Account header without invalid destination param", async () => {
  const { app, stripeCalls } = buildTestHarness();

  const linkAcct = await invokeApp(app, {
    method: "POST",
    url: "/api/v1/payout-destinations/stripe",
    headers: { Authorization: "Bearer token_alice", "Idempotency-Key": "idem_link_acct_1" },
    body: JSON.stringify({
      stripeExternalAccountId: "acct_express_partner9",
      label: "Stripe Partner Express",
      last4: "4411",
      currency: "USD",
    }),
  });
  assert.equal(linkAcct.statusCode, 201);

  const payoutRes = await invokeApp(app, {
    method: "POST",
    url: "/api/v1/payouts",
    headers: { Authorization: "Bearer token_alice", "Idempotency-Key": "idem_payout_acct_1" },
    body: JSON.stringify({
      amountCents: 12_500,
      currency: "USD",
      destinationId: linkAcct.json.destinationId,
      description: "Express account payout",
    }),
  });
  assert.equal(payoutRes.statusCode, 201);

  const payoutCall = stripeCalls.find((c) => c.targetUrl.endsWith("/v1/payouts"));
  assert.ok(payoutCall);
  assert.equal(payoutCall.headers["Stripe-Account"], "acct_express_partner9");
  const sentParams = new URLSearchParams(String(payoutCall.body || ""));
  assert.equal(sentParams.get("destination"), null);
});

test("redirects onboarded standard Connect accounts to dashboard.stripe.com without calling express login_links", async () => {
  const { app, store, stripeCalls } = buildTestHarness({ detailsSubmitted: true });
  await store.setConnectedAccountId("alice_1", "acct_std_991");

  const res = await invokeApp(app, {
    method: "POST",
    url: "/api/v1/stripe/connect/redirect",
    headers: { Authorization: "Bearer token_alice", "Idempotency-Key": "idem_std_dash_1" },
    body: JSON.stringify({ accountEmail: "joeyaleskantelt1@gmail.com" }),
  });
  assert.equal(res.statusCode, 200);
  assert.equal(res.json.linkType, "standard_dashboard");
  assert.equal(res.json.redirectUrl, "https://dashboard.stripe.com/");
  assert.equal(stripeCalls.some((c) => c.targetUrl.includes("/login_links")), false);
});

test("replaces old Stripe account with company account Oistars Webshopbrands Inc. and supports disconnect", async () => {
  const { app, store, stripeCalls } = buildTestHarness({ detailsSubmitted: false });

  // Seed an old connected account and both a Stripe destination and a non-Stripe SEPA destination
  await store.setConnectedAccountId("alice_1", "acct_old_legacy_001");
  await store.registerDestination("alice_1", "stripe_ba_old_1", {
    label: "Old Stripe Bank",
    railType: "STRIPE",
    stripeExternalAccountId: "ba_old_1",
    accountLast4: "0001",
    currency: "EUR",
  });
  await store.registerDestination("alice_1", "sepa_ing_keep", {
    label: "ING Bank SEPA",
    railType: "SEPA",
    accountLast4: "2146",
    currency: "EUR",
  });

  // Replace old account with new company account
  const replaceRes = await invokeApp(app, {
    method: "POST",
    url: "/api/v1/stripe/connect/redirect",
    headers: { Authorization: "Bearer token_alice", "Idempotency-Key": "idem_company_replace_1" },
    body: JSON.stringify({
      accountEmail: "joeyaleskantelt1@gmail.com",
      businessType: "company",
      companyName: "Oistars Webshopbrands Inc.",
      country: "NL",
      defaultCurrency: "EUR",
      replaceExistingAccount: true,
      removeOldDestinations: true,
      deleteRemote: true,
    }),
  });
  assert.equal(replaceRes.statusCode, 200);
  assert.equal(replaceRes.json.stripeAccountId, "acct_express_901");
  assert.equal(replaceRes.json.accountEmail, "joeyaleskantelt1@gmail.com");
  assert.equal(replaceRes.json.businessType, "company");
  assert.equal(replaceRes.json.companyName, "Oistars Webshopbrands Inc.");
  assert.equal(replaceRes.json.country, "NL");
  assert.equal(replaceRes.json.replacedAccountId, "acct_old_legacy_001");
  assert.equal(replaceRes.json.removedDestinationsCount, 1);

  const deleteOldCall = stripeCalls.find(
    (c) => c.targetUrl.endsWith("/v1/accounts/acct_old_legacy_001") && c.method === "DELETE",
  );
  assert.ok(deleteOldCall);

  const acctCall = stripeCalls.find((c) => c.targetUrl.endsWith("/v1/accounts") && c.method === "POST");
  assert.ok(acctCall);
  const sent = new URLSearchParams(String(acctCall.body || ""));
  assert.equal(sent.get("email"), "joeyaleskantelt1@gmail.com");
  assert.equal(sent.get("business_type"), "company");
  assert.equal(sent.get("company[name]"), "Oistars Webshopbrands Inc.");
  assert.equal(sent.get("country"), "NL");
  assert.equal(sent.get("default_currency"), "eur");

  // Old Stripe destination removed while SEPA destination preserved
  const remainingDests = await store.listDestinations("alice_1");
  assert.equal(remainingDests.length, 1);
  assert.equal(remainingDests[0].id, "sepa_ing_keep");
  assert.ok(store.getAuditLogsForUser("alice_1").some((a) => a.action === "STRIPE_CONNECT_ACCOUNT_REPLACED"));

  // Disconnect endpoint removes the connected account & any Stripe destinations cleanly
  await store.registerDestination("alice_1", "stripe_ba_new_1", {
    label: "New Stripe Bank",
    railType: "STRIPE",
    stripeExternalAccountId: "ba_new_1",
    accountLast4: "8844",
    currency: "EUR",
  });
  const disconnectRes = await invokeApp(app, {
    method: "POST",
    url: "/api/v1/stripe/connect/disconnect",
    headers: { Authorization: "Bearer token_alice", "Idempotency-Key": "idem_disconnect_1" },
    body: JSON.stringify({ removeDestinations: true, deleteRemote: false }),
  });
  assert.equal(disconnectRes.statusCode, 200);
  assert.equal(disconnectRes.json.disconnected, true);
  assert.equal(disconnectRes.json.removedAccountId, "acct_express_901");
  assert.equal(disconnectRes.json.removedDestinationsCount, 1);
  assert.equal(disconnectRes.json.remoteDeleted, false);
  assert.equal(await store.getConnectedAccountId("alice_1"), null);
  assert.ok(store.getAuditLogsForUser("alice_1").some((a) => a.action === "STRIPE_CONNECT_ACCOUNT_REMOVED"));

  // Raw IBAN must still be blocked by AEGIS DLP before reaching Stripe
  const syntheticIban = ["NL43", "INGB0006", "370000"].join("");
  const ibanBlocked = await invokeApp(app, {
    method: "POST",
    url: "/api/v1/stripe/connect/redirect",
    headers: { Authorization: "Bearer token_alice", "Idempotency-Key": "idem_nl_iban_blk" },
    body: JSON.stringify({
      accountEmail: "joeyaleskantelt1@gmail.com",
      companyName: syntheticIban,
    }),
  });
  assert.equal(ibanBlocked.statusCode, 400);
  assert.ok(ibanBlocked.json.error.includes("AEGIS"));
});

test("GET /api/v1/stripe/analytics returns live balance, charges, fee totals, and net revenue", async () => {
  const { app, store } = buildTestHarness();
  await store.setConnectedAccountId("alice_1", "acct_company_live_1");

  const unauth = await invokeApp(app, {
    method: "GET",
    url: "/api/v1/stripe/analytics",
  });
  assert.equal(unauth.statusCode, 401);

  const res = await invokeApp(app, {
    method: "GET",
    url: "/api/v1/stripe/analytics?limit=20",
    headers: { Authorization: "Bearer token_alice" },
  });
  assert.equal(res.statusCode, 200);
  assert.equal(res.json.connectedAccountConfigured, true);
  assert.equal(res.json.currency, "EUR");
  assert.equal(res.json.grossRevenueCents, 150000);
  assert.equal(res.json.totalFeesCents, 4150);
  assert.equal(res.json.totalRefundedCents, 5000);
  assert.equal(res.json.netRevenueCents, 140850);
  assert.equal(res.json.totalPayoutsCents, 80000);
  assert.equal(res.json.chargeCount, 2);
  assert.equal(res.json.succeededChargeCount, 2);
  assert.equal(res.json.effectiveFeePercent, 2.77);
  assert.equal(res.json.charges.length, 2);
  assert.equal(res.json.payouts.length, 1);
  assert.ok(store.getAuditLogsForUser("alice_1").some((a) => a.action === "STRIPE_ANALYTICS_READ"));
});

test("webhook receiver endpoints sync live charge and payout events with deduplication and tenant isolation", async () => {
  const webhookSecret = "whsec_live_sync_test";
  const { app, store } = buildTestHarness({ webhookSecret });
  await store.setConnectedAccountId("alice_1", "acct_alice_wh_1");
  await store.setConnectedAccountId("bob_2", "acct_bob_wh_2");

  const signPayload = (bodyStr) => {
    const ts = Math.floor(Date.now() / 1000);
    const sig = crypto
      .createHmac("sha256", webhookSecret)
      .update(`${ts}.${bodyStr}`, "utf8")
      .digest("hex");
    return `t=${ts},v1=${sig}`;
  };

  // 1. Charge succeeded on combined endpoint
  const chargeEvent = JSON.stringify({
    id: "evt_charge_sync_1",
    type: "charge.succeeded",
    account: "acct_alice_wh_1",
    created: 1_760_000_100,
    data: {
      object: {
        id: "ch_wh_101",
        amount: 25000,
        amount_refunded: 0,
        currency: "eur",
        status: "succeeded",
        description: "Oistars Webshop Order #101",
        payment_method_details: { type: "ideal" },
        balance_transaction: { fee: 650 },
      },
    },
  });
  const chargeRes = await invokeApp(app, {
    method: "POST",
    url: "/api/v1/webhooks/stripe",
    headers: { "Stripe-Signature": signPayload(chargeEvent) },
    body: chargeEvent,
  });
  assert.equal(chargeRes.statusCode, 200);
  assert.equal(chargeRes.json.received, true);
  assert.equal(chargeRes.json.duplicate, false);
  assert.equal(chargeRes.json.syncedResourceType, "charge");

  // 2. Duplicate replay returns duplicate: true and does not double-store
  const replayRes = await invokeApp(app, {
    method: "POST",
    url: "/api/v1/webhooks/stripe/charges",
    headers: { "Stripe-Signature": signPayload(chargeEvent) },
    body: chargeEvent,
  });
  assert.equal(replayRes.statusCode, 200);
  assert.equal(replayRes.json.duplicate, true);

  // 3. Dedicated payouts endpoint rejects charge.* events with 400
  const wrongTypeRes = await invokeApp(app, {
    method: "POST",
    url: "/api/v1/webhooks/stripe/payouts",
    headers: { "Stripe-Signature": signPayload(chargeEvent) },
    body: chargeEvent,
  });
  assert.equal(wrongTypeRes.statusCode, 400);

  // 4. Dedicated payouts endpoint accepts payout.paid
  const payoutEvent = JSON.stringify({
    id: "evt_payout_sync_1",
    type: "payout.paid",
    account: "acct_alice_wh_1",
    created: 1_760_000_200,
    data: {
      object: {
        id: "po_wh_202",
        amount: 18000,
        currency: "eur",
        status: "paid",
        description: "ING NL Settlement",
      },
    },
  });
  const payoutRes = await invokeApp(app, {
    method: "POST",
    url: "/api/v1/webhooks/stripe/payouts",
    headers: { "Stripe-Signature": signPayload(payoutEvent) },
    body: payoutEvent,
  });
  assert.equal(payoutRes.statusCode, 200);
  assert.equal(payoutRes.json.duplicate, false);
  assert.equal(payoutRes.json.syncedResourceType, "payout");

  // 5. Unauthenticated GET /api/v1/stripe/webhook-events is rejected with 401
  const unauthFeed = await invokeApp(app, {
    method: "GET",
    url: "/api/v1/stripe/webhook-events",
  });
  assert.equal(unauthFeed.statusCode, 401);

  // 6. Alice sees both events (and type filter works)
  const aliceFeed = await invokeApp(app, {
    method: "GET",
    url: "/api/v1/stripe/webhook-events?limit=20",
    headers: { Authorization: "Bearer token_alice" },
  });
  assert.equal(aliceFeed.statusCode, 200);
  assert.equal(aliceFeed.json.webhookConfigured, true);
  assert.equal(aliceFeed.json.count, 2);
  assert.equal(aliceFeed.json.endpoints.charges, "/api/v1/webhooks/stripe/charges");
  assert.equal(aliceFeed.json.endpoints.payouts, "/api/v1/webhooks/stripe/payouts");

  const aliceChargesOnly = await invokeApp(app, {
    method: "GET",
    url: "/api/v1/stripe/webhook-events?type=charge",
    headers: { Authorization: "Bearer token_alice" },
  });
  assert.equal(aliceChargesOnly.statusCode, 200);
  assert.equal(aliceChargesOnly.json.count, 1);
  assert.equal(aliceChargesOnly.json.events[0].id, "evt_charge_sync_1");
  assert.equal(aliceChargesOnly.json.events[0].netCents, 24350);

  // 7. Tenant isolation: Bob cannot see Alice's connected-account webhook events
  const bobFeed = await invokeApp(app, {
    method: "GET",
    url: "/api/v1/stripe/webhook-events",
    headers: { Authorization: "Bearer token_bob" },
  });
  assert.equal(bobFeed.statusCode, 200);
  assert.equal(bobFeed.json.count, 0);

  // 8. Dedicated charges endpoint rejects invalid signature
  const badSig = await invokeApp(app, {
    method: "POST",
    url: "/api/v1/webhooks/stripe/charges",
    headers: { "Stripe-Signature": "t=123,v1=deadbeef" },
    body: chargeEvent,
  });
  assert.equal(badSig.statusCode, 400);
});
