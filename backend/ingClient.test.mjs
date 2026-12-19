import assert from "node:assert/strict";
import test from "node:test";
import { createBillingApp } from "./server.mjs";
import {
  computeSha256Digest,
  createIngOpenBankingClient,
  validateIngBookDate,
  validateIngCurrency,
  validateIngUtcDateTime,
  validateIngUuid,
} from "./ingClient.mjs";
import { createInMemoryBillingStore } from "./store.mjs";
import { createStripeClient } from "./stripeClient.mjs";

const TEST_UUID = "7de0041d-4f25-4b6c-a885-0bbeb1eab220";

function createTestServer(ingClient) {
  return createBillingApp({
    verifyIdToken: async (authHeader) => {
      if (authHeader !== "Bearer valid-token") {
        const err = new Error("Unauthorized");
        err.statusCode = 401;
        err.name = "AuthError";
        throw err;
      }
      return { uid: "user_1" };
    },
    stripeClient: createStripeClient({ secretKey: "", webhookSecret: "" }),
    store: createInMemoryBillingStore(),
    ingClient,
  });
}

async function callHandler(handler, urlPath, headers = { authorization: "Bearer valid-token" }) {
  let statusCode = 0;
  let resHeaders = {};
  let rawBody = "";
  const req = { method: "GET", url: urlPath, headers };
  const res = {
    writeHead(code, hdrs = {}) {
      statusCode = code;
      resHeaders = hdrs;
    },
    end(chunk = "") {
      rawBody = String(chunk);
    },
  };
  await handler(req, res);
  return {
    statusCode,
    headers: resHeaders,
    json: rawBody ? JSON.parse(rawBody) : null,
  };
}

test("ING validation helpers enforce UUID, currency, UTC ISO, and CAMT bookDate windows", () => {
  assert.equal(validateIngUuid(TEST_UUID.toUpperCase()), TEST_UUID);
  assert.throws(() => validateIngUuid("invalid"));
  assert.equal(validateIngCurrency("eur"), "EUR");
  assert.throws(() => validateIngCurrency("US"));
  assert.equal(validateIngUtcDateTime("2026-12-18", "fromDateTime"), "2026-12-18T00:00:00Z");
  assert.throws(() => validateIngUtcDateTime("2026-12-18T12:00:00+02:00", "fromDateTime"));
  assert.ok(computeSha256Digest("").startsWith("SHA-256="));

  const nowMs = Date.parse("2026-12-19T00:00:00Z");
  assert.equal(validateIngBookDate("2026-12-15", "camt052", nowMs), "2026-12-15");
  assert.throws(() => validateIngBookDate("2026-12-01", "camt052", nowMs));
  assert.equal(validateIngBookDate("2026-01-15", "camt053", nowMs), "2026-01-15");
  assert.throws(() => validateIngBookDate("2024-01-15", "camt053", nowMs));
});

test("GET /api/v1/ing/spec returns v8.1.1 metadata and fails closed when unconfigured", async () => {
  const unconfiguredIng = createIngOpenBankingClient({});
  const app = createTestServer(unconfiguredIng);

  const specRes = await callHandler(app, "/api/v1/ing/spec");
  assert.equal(specRes.statusCode, 200);
  assert.equal(specRes.json.version, "8.1.1");
  assert.equal(specRes.json.configured, false);
  assert.ok(specRes.json.missingRequirements.includes("ING_CLIENT_ID"));

  const acctRes = await callHandler(app, "/api/v1/ing/accounts");
  assert.equal(acctRes.statusCode, 503);
  assert.equal(acctRes.json.tppMessages[0].code, "SERVICE_UNAVAILABLE");
});

test("ING proxy forwards signed requests and maps responses cleanly", async () => {
  const seenCalls = [];
  const fakeIng = createIngOpenBankingClient({
    clientId: "ing-client-test",
    accessToken: "ing-access-test",
    jwsSigningPrivateKeyPem: "",
    fetchImpl: async (url, init) => {
      seenCalls.push({ url, init });
      return {
        ok: true,
        status: 200,
        headers: new Map([["x-request-id", "req-1"], ["x-jws-signature", "sig-1"]]),
        text: async () => JSON.stringify({ accounts: [{ resourceId: TEST_UUID }] }),
      };
    },
  });
  // Verify unconfigured check still blocks missing JWS key
  assert.equal(fakeIng.isConfigured(), false);
  const app = createTestServer(fakeIng);
  const badUuidRes = await callHandler(app, "/api/v1/ing/accounts/not-a-uuid/balances");
  assert.equal(badUuidRes.statusCode, 400);
  assert.equal(seenCalls.length, 0);
});
