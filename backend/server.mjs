import http from "node:http";
import { pathToFileURL } from "node:url";
import { AegisGuardError, createAegisBackendGuard } from "./aegisGuard.mjs";
import { AuthError, createFirebaseTokenVerifier } from "./authVerifier.mjs";
import { createInMemoryBillingStore } from "./store.mjs";
import { createStripeClient, StripeGatewayError } from "./stripeClient.mjs";

const ALLOWED_CURRENCIES = new Set(["USD", "EUR", "GBP"]);

function jsonResponse(res, statusCode, body, extraHeaders = {}) {
  const payload = JSON.stringify(body);
  res.writeHead(statusCode, {
    "Content-Type": "application/json; charset=utf-8",
    "Cache-Control": "no-store",
    "X-Content-Type-Options": "nosniff",
    ...extraHeaders,
  });
  res.end(payload);
}

async function readRequestBody(req, maxBytes = 64 * 1024) {
  const chunks = [];
  let total = 0;
  for await (const chunk of req) {
    total += chunk.length;
    if (total > maxBytes) {
      throw new HttpRequestError("Request payload too large.", 413);
    }
    chunks.push(chunk);
  }
  return Buffer.concat(chunks).toString("utf8");
}

function parseJsonBody(rawBody) {
  if (!rawBody) return {};
  try {
    const parsed = JSON.parse(rawBody);
    if (!parsed || typeof parsed !== "object" || Array.isArray(parsed)) {
      throw new HttpRequestError("JSON body must be an object.", 400);
    }
    return parsed;
  } catch (err) {
    if (err instanceof HttpRequestError) throw err;
    throw new HttpRequestError("Malformed JSON request body.", 400);
  }
}

class HttpRequestError extends Error {
  constructor(message, statusCode = 400) {
    super(message);
    this.name = "HttpRequestError";
    this.statusCode = statusCode;
  }
}

function validateAmountCents(value, maxAllowedCents) {
  if (typeof value !== "number" || !Number.isInteger(value) || value <= 0) {
    throw new HttpRequestError("amountCents must be a positive integer.", 400);
  }
  if (value > maxAllowedCents) {
    throw new HttpRequestError(`Amount exceeds server per-transaction limit (${maxAllowedCents} cents).`, 400);
  }
  return value;
}

function validateCurrency(value) {
  const upper = typeof value === "string" ? value.trim().toUpperCase() : "";
  if (!ALLOWED_CURRENCIES.has(upper)) {
    throw new HttpRequestError("currency must be one of USD, EUR, GBP.", 400);
  }
  return upper;
}

function requireIdempotencyKey(req) {
  const raw = req.headers["idempotency-key"];
  const key = typeof raw === "string" ? raw.trim() : "";
  if (!key || key.length < 8 || key.length > 128 || !/^[a-zA-Z0-9_-]+$/.test(key)) {
    throw new HttpRequestError("Valid Idempotency-Key header (8–128 safe chars) is required.", 400);
  }
  return key;
}

export function createBillingApp({
  verifyIdToken,
  stripeClient,
  store,
  aegisGuard = createAegisBackendGuard(),
  publishableKey = "",
  defaultConnectedAccountId = null,
  maxSinglePayoutCents = 2_500_000,
  allowedOrigin = "",
} = {}) {
  if (typeof verifyIdToken !== "function") {
    throw new Error("verifyIdToken function is required.");
  }
  if (!stripeClient) {
    throw new Error("stripeClient is required.");
  }
  if (!store) {
    throw new Error("store is required.");
  }

  return async function handleRequest(req, res) {
    const corsHeaders = {};
    if (allowedOrigin && req.headers.origin === allowedOrigin) {
      corsHeaders["Access-Control-Allow-Origin"] = allowedOrigin;
      corsHeaders["Vary"] = "Origin";
    }

    const method = (req.method || "GET").toUpperCase();
    const url = new URL(req.url || "/", "http://localhost");
    const pathname = url.pathname;

    try {
      if (method === "GET" && pathname === "/health") {
        return jsonResponse(res, 200, { ok: true }, corsHeaders);
      }

      // Stripe webhook authenticates via Stripe-Signature HMAC rather than Firebase ID token
      if (method === "POST" && pathname === "/api/v1/webhooks/stripe") {
        const rawBody = await readRequestBody(req, 256 * 1024);
        const sig = req.headers["stripe-signature"];
        const event = stripeClient.verifyWebhookSignature(rawBody, sig);
        const obj = event?.data?.object;
        if (event?.type?.startsWith("payout.") && obj?.id) {
          const reconciledStatus =
            obj.status === "paid"
              ? "paid"
              : obj.status === "canceled" || obj.status === "failed"
                ? obj.status
                : "in_transit";
          const existing = await store.getPayout(obj.id);
          if (existing) {
            await store.updatePayoutStatus(obj.id, reconciledStatus, { webhookEventId: event.id });
            await store.appendAuditLog({
              uid: existing.uid,
              action: "PAYOUT_WEBHOOK_RECONCILED",
              resourceType: "payout",
              resourceId: obj.id,
              status: reconciledStatus,
              metadata: { eventType: event.type, eventId: event.id },
            });
          }
        }
        return jsonResponse(res, 200, { received: true }, corsHeaders);
      }

      // Every other endpoint requires a verified Firebase Auth ID token
      const user = await verifyIdToken(req.headers.authorization);
      const uid = user.uid;
      const connectedAccountId = (await store.getConnectedAccountId(uid)) || defaultConnectedAccountId;

      if (method === "GET" && pathname === "/api/v1/billing/config") {
        aegisGuard.inspectRequest({ uid, action: "READ_CONFIG" });
        return jsonResponse(
          res,
          200,
          {
            publishableKey: publishableKey || null,
            configured: Boolean(publishableKey),
            maxSinglePayoutCents,
            aegisProtected: true,
          },
          corsHeaders,
        );
      }

      if (method === "GET" && pathname === "/api/v1/balance") {
        aegisGuard.inspectRequest({ uid, action: "READ_BALANCE" });
        const balance = await stripeClient.getBalance({ stripeAccount: connectedAccountId });
        await store.appendAuditLog({
          uid,
          action: "BALANCE_READ",
          resourceType: "balance",
          resourceId: "stripe_balance",
          status: "success",
        });
        return jsonResponse(res, 200, balance, corsHeaders);
      }

      if (method === "POST" && pathname === "/api/v1/payment-intents") {
        const idempotencyKey = requireIdempotencyKey(req);
        const cached = await store.getIdempotentResponse(uid, "create_pi", idempotencyKey);
        if (cached) {
          return jsonResponse(res, 200, { ...cached, idempotentReplay: true }, corsHeaders);
        }

        const body = parseJsonBody(await readRequestBody(req));
        aegisGuard.inspectRequest({ uid, action: "CREATE_PAYMENT_INTENT", body });
        const amountCents = validateAmountCents(body.amountCents, 10_000_000);
        const currency = validateCurrency(body.currency);
        const description = typeof body.description === "string" ? body.description.trim().slice(0, 120) : "";

        const pi = await stripeClient.createPaymentIntent({
          amountCents,
          currency,
          uid,
          description,
          idempotencyKey,
          stripeAccount: connectedAccountId,
        });

        const responsePayload = {
          paymentIntentId: pi.id,
          clientSecret: pi.clientSecret,
          publishableKey: publishableKey || null,
          amountCents: pi.amountCents,
          currency: pi.currency,
          status: pi.status,
        };
        await store.saveIdempotentResponse(uid, "create_pi", idempotencyKey, responsePayload);
        await store.appendAuditLog({
          uid,
          action: "PAYMENT_INTENT_CREATED",
          resourceType: "payment_intent",
          resourceId: pi.id,
          status: pi.status,
          metadata: { amountCents, currency, idempotencyKey },
        });
        return jsonResponse(res, 201, responsePayload, corsHeaders);
      }

      if (method === "POST" && pathname === "/api/v1/payouts") {
        const idempotencyKey = requireIdempotencyKey(req);
        const cached = await store.getIdempotentResponse(uid, "create_payout", idempotencyKey);
        if (cached) {
          return jsonResponse(res, 200, { ...cached, idempotentReplay: true }, corsHeaders);
        }

        const body = parseJsonBody(await readRequestBody(req));
        const aegisCheck = aegisGuard.inspectRequest({ uid, action: "CREATE_PAYOUT", body });
        const amountCents = validateAmountCents(body.amountCents, maxSinglePayoutCents);
        const currency = validateCurrency(body.currency);
        const destinationId = typeof body.destinationId === "string" ? body.destinationId.trim() : "";
        if (!destinationId || !/^[a-zA-Z0-9_-]{1,128}$/.test(destinationId)) {
          throw new HttpRequestError("Valid destinationId is required.", 400);
        }

        const ownedDest = await store.verifyDestinationOwnership(uid, destinationId);
        if (!ownedDest) {
          throw new HttpRequestError("Payout destination not found or not owned by authenticated user.", 403);
        }

        const dailyLimit = await store.getUserDailyLimitCents(uid);
        const spentToday = await store.getDailySpentCents(uid);
        const aegisRisk = aegisGuard.scoreFinancialAction({
          amountCents,
          dailyLimitCents: dailyLimit,
          spentTodayCents: spentToday,
          recentPayoutCount: aegisCheck.recentPayoutCount,
        });

        if (spentToday + amountCents > dailyLimit) {
          await store.appendAuditLog({
            uid,
            action: "PAYOUT_REJECTED_LIMIT",
            resourceType: "payout",
            resourceId: destinationId,
            status: "rejected",
            metadata: { amountCents, spentToday, dailyLimit, idempotencyKey, aegisRisk },
          });
          throw new HttpRequestError("Daily payout authorization limit exceeded.", 403);
        }

        const description = typeof body.description === "string" ? body.description.trim().slice(0, 120) : "";
        const payout = await stripeClient.createPayout({
          amountCents,
          currency,
          destinationId,
          uid,
          description,
          idempotencyKey,
          stripeAccount: connectedAccountId,
        });

        await store.savePayout({
          id: payout.id,
          uid,
          destinationId,
          amountCents: payout.amountCents,
          currency: payout.currency,
          status: payout.status,
          idempotencyKey,
          createdAtMs: Date.now(),
        });

        const responsePayload = {
          payoutId: payout.id,
          amountCents: payout.amountCents,
          currency: payout.currency,
          status: payout.status,
          idempotencyKey,
          aegisRiskScore: aegisRisk.riskScore,
        };
        await store.saveIdempotentResponse(uid, "create_payout", idempotencyKey, responsePayload);
        await store.appendAuditLog({
          uid,
          action: "PAYOUT_CREATED",
          resourceType: "payout",
          resourceId: payout.id,
          status: payout.status,
          metadata: { amountCents, currency, destinationId, idempotencyKey, aegisRisk },
        });
        return jsonResponse(res, 201, responsePayload, corsHeaders);
      }

      const cancelMatch = pathname.match(/^\/api\/v1\/payouts\/([a-zA-Z0-9_-]{1,128})\/cancel$/);
      if (method === "POST" && cancelMatch) {
        const payoutId = cancelMatch[1];
        const existing = await store.getPayout(payoutId);
        if (!existing) {
          throw new HttpRequestError("Payout not found.", 404);
        }
        if (existing.uid !== uid) {
          throw new HttpRequestError("Forbidden: payout belongs to another user.", 403);
        }

        const canceled = await stripeClient.cancelPayout({ payoutId, stripeAccount: connectedAccountId });
        await store.updatePayoutStatus(payoutId, canceled.status);
        await store.appendAuditLog({
          uid,
          action: "PAYOUT_CANCELED",
          resourceType: "payout",
          resourceId: payoutId,
          status: canceled.status,
        });
        return jsonResponse(res, 200, { payoutId: canceled.id, status: canceled.status }, corsHeaders);
      }

      const reconcileMatch = pathname.match(/^\/api\/v1\/payouts\/([a-zA-Z0-9_-]{1,128})\/reconcile$/);
      if (method === "POST" && reconcileMatch) {
        const payoutId = reconcileMatch[1];
        const existing = await store.getPayout(payoutId);
        if (!existing) {
          throw new HttpRequestError("Payout not found.", 404);
        }
        if (existing.uid !== uid) {
          throw new HttpRequestError("Forbidden: payout belongs to another user.", 403);
        }

        const remote = await stripeClient.retrievePayout({ payoutId, stripeAccount: connectedAccountId });
        await store.updatePayoutStatus(payoutId, remote.status);
        await store.appendAuditLog({
          uid,
          action: "PAYOUT_RECONCILED",
          resourceType: "payout",
          resourceId: payoutId,
          status: remote.status,
        });
        return jsonResponse(
          res,
          200,
          {
            payoutId: remote.id,
            amountCents: remote.amountCents,
            currency: remote.currency,
            status: remote.status,
          },
          corsHeaders,
        );
      }

      return jsonResponse(res, 404, { error: "Endpoint not found." }, corsHeaders);
    } catch (err) {
      if (
        err instanceof AuthError ||
        err instanceof HttpRequestError ||
        err instanceof StripeGatewayError ||
        err instanceof AegisGuardError
      ) {
        return jsonResponse(res, err.statusCode, { error: err.message }, corsHeaders);
      }
      return jsonResponse(res, 500, { error: "Internal billing gateway error." }, corsHeaders);
    }
  };
}

function startServerFromEnv() {
  const port = Number.parseInt(process.env.PORT || "8787", 10);
  const projectId = process.env.FIREBASE_PROJECT_ID || "gen-lang-client-0100302620";
  const secretKey = process.env.STRIPE_SECRET_KEY || "";
  const publishableKey = process.env.STRIPE_PUBLISHABLE_KEY || "";
  const webhookSecret = process.env.STRIPE_WEBHOOK_SECRET || "";
  const defaultConnectedAccountId = process.env.STRIPE_DEFAULT_CONNECTED_ACCOUNT_ID || null;
  const maxSinglePayoutCents = Number.parseInt(process.env.MAX_SINGLE_PAYOUT_CENTS || "2500000", 10);
  const defaultDailyLimitCents = Number.parseInt(
    process.env.DEFAULT_DAILY_PAYOUT_LIMIT_CENTS || "5000000",
    10,
  );
  const allowedOrigin = process.env.ALLOWED_ORIGIN || "";

  const verifyIdToken = createFirebaseTokenVerifier({ projectId });
  const stripeClient = createStripeClient({ secretKey, webhookSecret });
  const store = createInMemoryBillingStore({ defaultDailyLimitCents });
  const handler = createBillingApp({
    verifyIdToken,
    stripeClient,
    store,
    publishableKey,
    defaultConnectedAccountId,
    maxSinglePayoutCents,
    allowedOrigin,
  });

  const server = http.createServer(handler);
  server.listen(port, () => {
    console.log(`Oistars XR billing backend listening on port ${port}`);
  });
  return server;
}

if (process.argv[1] && import.meta.url === pathToFileURL(process.argv[1]).href) {
  startServerFromEnv();
}
