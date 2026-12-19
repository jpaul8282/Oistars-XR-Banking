import assert from "node:assert/strict";
import crypto from "node:crypto";
import { Readable } from "node:stream";
import test from "node:test";
import { createFirestoreBillingStore, fromFirestoreDocument, toFirestoreFields } from "./firestoreStore.mjs";
import { createIngOpenBankingClient } from "./ingClient.mjs";
import { createBillingApp } from "./server.mjs";
import { createInMemoryBillingStore } from "./store.mjs";

const { privateKey } = crypto.generateKeyPairSync("rsa", { modulusLength: 2048 });
const PRIVATE_KEY_PEM = privateKey.export({ type: "pkcs8", format: "pem" });
const TEST_ACCOUNT_ID = "11111111-2222-3333-4444-555555555555";

function makeJsonResponse(body, status = 200, headers = {}) {
  return {
    ok: status >= 200 && status < 300,
    status,
    headers: new Headers(headers),
    async text() {
      return body === null ? "" : JSON.stringify(body);
    },
  };
}

function invokeHandler(handler, { method = "GET", url = "/", headers = {}, body = null }) {
  return new Promise((resolve) => {
    const raw = body !== null ? JSON.stringify(body) : "";
    const req = Readable.from(raw ? [Buffer.from(raw)] : []);
    req.method = method;
    req.url = url;
    req.headers = {
      authorization: "Bearer valid-firebase-token",
      ...(raw ? { "content-type": "application/json" } : {}),
      ...headers,
    };
    const resHeaders = {};
    const chunks = [];
    const res = {
      statusCode: 200,
      writeHead(code, h = {}) {
        this.statusCode = code;
        Object.assign(resHeaders, h);
      },
      end(chunk) {
        if (chunk) chunks.push(Buffer.from(chunk));
        const text = Buffer.concat(chunks).toString("utf8");
        resolve({
          statusCode: this.statusCode,
          headers: resHeaders,
          json: text ? JSON.parse(text) : null,
        });
      },
    };
    handler(req, res);
  });
}

function createFakeFirestoreFetch() {
  const docs = new Map();
  return {
    docs,
    async fetchImpl(url, options = {}) {
      const parsed = new URL(url);
      const marker = "/documents/";
      const idx = parsed.pathname.indexOf(marker);
      const relPath = idx >= 0 ? parsed.pathname.slice(idx + marker.length) : parsed.pathname;
      const method = (options.method || "GET").toUpperCase();

      if (method === "POST" && relPath.endsWith(":runQuery")) {
        const prefix = relPath.slice(0, -":runQuery".length) + "/private_billing/";
        const q = JSON.parse(options.body || "{}");
        const targetType = q?.structuredQuery?.where?.fieldFilter?.value?.stringValue;
        const rows = [];
        for (const [k, v] of docs.entries()) {
          if (k.startsWith(prefix)) {
            const parsedDoc = fromFirestoreDocument(v);
            if (!targetType || parsedDoc?.recordType === targetType) {
              rows.push({ document: v });
            }
          }
        }
        return makeJsonResponse(rows, 200);
      }

      if (method === "PATCH") {
        const payload = JSON.parse(options.body || "{}");
        const stored = { name: relPath, fields: payload.fields || {} };
        docs.set(relPath, stored);
        return makeJsonResponse(stored, 200);
      }
      if (method === "GET") {
        if (docs.has(relPath)) return makeJsonResponse(docs.get(relPath), 200);
        // Collection listing support (e.g., audit_logs)
        const prefix = `${relPath}/`;
        const matched = [];
        for (const [k, v] of docs.entries()) {
          if (k.startsWith(prefix) && !k.slice(prefix.length).includes("/")) {
            matched.push(v);
          }
        }
        if (matched.length > 0) return makeJsonResponse({ documents: matched }, 200);
        return makeJsonResponse({ error: { message: "Not found" } }, 404);
      }
      if (method === "DELETE") {
        docs.delete(relPath);
        return makeJsonResponse({}, 200);
      }
      return makeJsonResponse({}, 405);
    },
  };
}

test("toFirestoreFields and fromFirestoreDocument round-trip nested values", () => {
  const input = {
    str: "hello",
    intVal: 4200,
    boolVal: true,
    nullVal: null,
    arr: ["a", 1],
    nested: { ok: true, count: 3 },
  };
  const encoded = toFirestoreFields(input);
  const decoded = fromFirestoreDocument(encoded);
  assert.deepEqual(decoded, input);
});

test("createFirestoreBillingStore persists destinations, payouts, limits, audit logs, and OAuth tokens", async () => {
  const fake = createFakeFirestoreFetch();
  const store = createFirestoreBillingStore({
    projectId: "test-proj",
    databaseId: "test-db",
    fetchImpl: fake.fetchImpl,
    accessTokenProvider: async () => "mock-gcp-token",
  });

  await store.setUserDailyLimitCents("user_1", 9_900_00);
  assert.equal(await store.getUserDailyLimitCents("user_1"), 9_900_00);

  await store.registerDestination("user_1", "dest_ing", {
    label: "ING Main",
    accountLast4: "2146",
    currency: "EUR",
  });
  const owned = await store.verifyDestinationOwnership("user_1", "dest_ing");
  assert.equal(owned?.accountLast4, "2146");
  assert.equal(await store.verifyDestinationOwnership("user_2", "dest_ing"), null);

  await store.savePayout({
    id: "po_123",
    uid: "user_1",
    amountCents: 125_00,
    currency: "EUR",
    status: "in_transit",
    createdAtMs: Date.now(),
  });
  assert.equal((await store.getPayout("po_123"))?.status, "in_transit");
  assert.equal(await store.getDailySpentCents("user_1"), 125_00);
  await store.updatePayoutStatus("po_123", "paid");
  assert.equal((await store.getPayout("po_123"))?.status, "paid");

  await store.saveIdempotentResponse("user_1", "create_payout", "idem_key_1234", { ok: true });
  assert.deepEqual(await store.getIdempotentResponse("user_1", "create_payout", "idem_key_1234"), {
    ok: true,
  });

  await store.appendAuditLog({
    uid: "user_1",
    action: "TEST_ACTION",
    resourceType: "payout",
    resourceId: "po_123",
    status: "paid",
    metadata: { note: "ok" },
  });
  const logs = await store.getAuditLogsForUser("user_1");
  assert.equal(logs.length, 1);
  assert.equal(logs[0].action, "TEST_ACTION");

  // Single-use CSRF state
  await store.saveOAuthState("user_1", "state_abc1234567890123", {
    redirectUri: "oistarsxr://ing/callback",
    scope: "payment-accounts:balances:view",
    expiresAtMs: Date.now() + 60_000,
  });
  assert.equal(await store.consumeOAuthState("user_2", "state_abc1234567890123"), null);
  const consumed = await store.consumeOAuthState("user_1", "state_abc1234567890123");
  assert.equal(consumed?.redirectUri, "oistarsxr://ing/callback");
  assert.equal(await store.consumeOAuthState("user_1", "state_abc1234567890123"), null);

  // Token persistence & delete
  await store.saveIngTokenSet("user_1", {
    accessToken: "secret-access",
    refreshToken: "secret-refresh",
    expiresAtMs: Date.now() + 900_000,
    scope: "payment-accounts:balances:view",
  });
  assert.equal((await store.getIngTokenSet("user_1"))?.accessToken, "secret-access");
  await store.deleteIngTokenSet("user_1");
  assert.equal(await store.getIngTokenSet("user_1"), null);
});

test("ING OAuth2 flow validates CSRF state, exchanges code, auto-refreshes on 401, and never leaks raw tokens", async () => {
  const store = createInMemoryBillingStore();
  let accountsAttempt = 0;
  let refreshCalls = 0;

  const ingClient = createIngOpenBankingClient({
    clientId: "client-id-123",
    clientSecret: "client-secret-xyz",
    oauthRedirectUri: "oistarsxr://ing/callback",
    jwsSigningPrivateKeyPem: PRIVATE_KEY_PEM,
    fetchImpl: async (url, init) => {
      if (url.endsWith("/oauth2/token")) {
        const body = String(init.body || "");
        if (body.includes("grant_type=authorization_code")) {
          return makeJsonResponse({
            access_token: "tok-initial",
            refresh_token: "ref-initial",
            expires_in: 900,
            scope: "payment-accounts:balances:view payment-accounts:transactions:view",
          });
        }
        if (body.includes("grant_type=refresh_token")) {
          refreshCalls += 1;
          return makeJsonResponse({
            access_token: "tok-refreshed",
            refresh_token: "ref-rotated",
            expires_in: 900,
            scope: "payment-accounts:balances:view payment-accounts:transactions:view",
          });
        }
      }
      if (url.endsWith("/v2/openbanking/accounts")) {
        accountsAttempt += 1;
        if (init.headers.Authorization === "Bearer tok-initial") {
          return makeJsonResponse({ tppMessages: [{ code: "INVALID_HEADER", text: "Token expired" }] }, 401);
        }
        return makeJsonResponse({
          accounts: [
            {
              resourceId: TEST_ACCOUNT_ID,
              iban: "NL43INGB0006372146",
              name: "ING Business EUR",
              currency: "EUR",
              product: "Current Account",
            },
          ],
        });
      }
      return makeJsonResponse({}, 404);
    },
  });

  const handler = createBillingApp({
    verifyIdToken: async () => ({ uid: "user_42", email: "westerveldjp@gmail.com" }),
    stripeClient: {
      verifyWebhookSignature() {
        throw new Error("unused");
      },
    },
    store,
    ingClient,
  });

  // 1) Start OAuth authorize
  const authRes = await invokeHandler(handler, {
    method: "POST",
    url: "/api/v1/ing/oauth/authorize",
    body: {},
  });
  assert.equal(authRes.statusCode, 200);
  assert.ok(authRes.json.authorizationUrl.startsWith("https://api.ing.com/oauth2/authorize?"));
  assert.ok(authRes.json.state.length >= 16);

  // 2) Reject mismatched CSRF state
  const badExchange = await invokeHandler(handler, {
    method: "POST",
    url: "/api/v1/ing/oauth/exchange",
    body: { code: "auth-code-1234", state: "wrong-state-value" },
  });
  assert.equal(badExchange.statusCode, 403);

  // 3) Valid exchange stores tokens server-side and returns sanitized status only
  const goodExchange = await invokeHandler(handler, {
    method: "POST",
    url: "/api/v1/ing/oauth/exchange",
    body: { code: "auth-code-1234", state: authRes.json.state },
  });
  assert.equal(goodExchange.statusCode, 200);
  assert.equal(goodExchange.json.connected, true);
  assert.equal(goodExchange.json.hasRefreshToken, true);
  assert.equal("accessToken" in goodExchange.json, false);
  assert.equal("refreshToken" in goodExchange.json, false);

  // 4) Fetching accounts triggers 401 -> automatic refresh -> succeeds
  const accountsRes = await invokeHandler(handler, {
    method: "GET",
    url: "/api/v1/ing/accounts",
  });
  assert.equal(accountsRes.statusCode, 200);
  assert.equal(accountsAttempt, 2);
  assert.equal(refreshCalls, 1);
  assert.equal(accountsRes.json.accounts[0].iban, "NL43INGB0006372146");

  // 5) Disconnect clears stored tokens
  const discRes = await invokeHandler(handler, {
    method: "POST",
    url: "/api/v1/ing/oauth/disconnect",
  });
  assert.equal(discRes.statusCode, 200);
  assert.equal(discRes.json.connected, false);
});

test("reconcileAccount matches by reference and amount and computes discrepancy", async () => {
  const ingClient = createIngOpenBankingClient({
    clientId: "cid",
    accessToken: "static-tok",
    jwsSigningPrivateKeyPem: PRIVATE_KEY_PEM,
    fetchImpl: async (url) => {
      if (url.includes("/balances")) {
        return makeJsonResponse({
          account: { currency: "EUR" },
          balances: [
            {
              balanceType: "closingBooked",
              balanceAmount: { currency: "EUR", amount: "12500.50" },
            },
          ],
        });
      }
      if (url.includes("/transactions/standard")) {
        return makeJsonResponse({
          account: { currency: "EUR" },
          transactions: {
            booked: [
              {
                transactionId: "TX001",
                endToEndId: "OBX-10001",
                transactionAmount: { currency: "EUR", amount: "-500.00" },
              },
              {
                transactionId: "TX002",
                endToEndId: "Not Provided",
                transactionAmount: { currency: "EUR", amount: "1200.00" },
              },
              {
                transactionId: "TX003",
                endToEndId: "UNMATCHED-REF",
                transactionAmount: { currency: "EUR", amount: "-150.25" },
              },
            ],
            pending: [],
          },
        });
      }
      return makeJsonResponse({}, 404);
    },
  });

  const summary = await ingClient.reconcileAccount({
    accountId: TEST_ACCOUNT_ID,
    currency: "EUR",
    ledgerEntries: [
      { id: "l1", referenceCode: "ING-OBX-10001", amountCents: 50000, txType: "PAYOUT", currency: "EUR" },
      { id: "l2", referenceCode: "OBX-22222", amountCents: 120000, txType: "DEPOSIT", currency: "EUR" },
    ],
  });

  assert.equal(summary.bookedBalanceCents, 1250050);
  assert.equal(summary.matchedCount, 2);
  assert.equal(summary.unmatchedIngCount, 1);
  assert.equal(summary.unmatchedLedgerCount, 0);
  assert.equal(summary.ingNetCents, 54975);
  assert.equal(summary.ledgerNetCents, 70000);
  assert.equal(summary.discrepancyCents, -15025);
});
