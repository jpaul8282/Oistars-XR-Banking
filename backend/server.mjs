import crypto from "node:crypto";
import http from "node:http";
import { pathToFileURL } from "node:url";
import { AegisGuardError, createAegisBackendGuard } from "./aegisGuard.mjs";
import { createFirebaseTokenVerifier, AuthError } from "./authVerifier.mjs";
import { createFirestoreBillingStore } from "./firestoreStore.mjs";
import { createIngOpenBankingClient, IngGatewayError } from "./ingClient.mjs";
import { createInMemoryBillingStore } from "./store.mjs";
import { createStripeClient, StripeGatewayError, validateStripeHostedUrl } from "./stripeClient.mjs";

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

function validateAccountEmail(value) {
  if (value === undefined || value === null) return null;
  if (typeof value !== "string") {
    throw new HttpRequestError("accountEmail must be a string.", 400);
  }
  const trimmed = value.trim();
  if (!trimmed) return null;
  if (trimmed.length > 120 || !/^[^\s@<>]+@[^\s@<>]+\.[^\s@<>]+$/.test(trimmed)) {
    throw new HttpRequestError("Provide a valid accountEmail address.", 400);
  }
  return trimmed;
}

function validateBusinessType(value) {
  if (value === undefined || value === null) return null;
  if (typeof value !== "string") {
    throw new HttpRequestError("businessType must be a string.", 400);
  }
  const normalized = value.trim().toLowerCase();
  if (!normalized) return null;
  if (normalized !== "individual" && normalized !== "company") {
    throw new HttpRequestError("businessType must be 'individual' or 'company'.", 400);
  }
  return normalized;
}

function validateCountryCode(value) {
  if (value === undefined || value === null) return null;
  if (typeof value !== "string") {
    throw new HttpRequestError("country must be a string.", 400);
  }
  const normalized = value.trim().toUpperCase();
  if (!normalized) return null;
  if (!/^[A-Z]{2}$/.test(normalized)) {
    throw new HttpRequestError("country must be a 2-letter ISO code (e.g., NL).", 400);
  }
  return normalized;
}

function validateAccountHolderName(value) {
  if (value === undefined || value === null) return null;
  if (typeof value !== "string") {
    throw new HttpRequestError("accountHolderName must be a string.", 400);
  }
  const trimmed = value.trim();
  if (!trimmed) return null;
  if (trimmed.length < 2 || trimmed.length > 80 || /[<>]/.test(trimmed)) {
    throw new HttpRequestError("accountHolderName must be between 2 and 80 safe characters.", 400);
  }
  return trimmed;
}

function validateCompanyName(value) {
  if (value === undefined || value === null) return null;
  if (typeof value !== "string") {
    throw new HttpRequestError("companyName must be a string.", 400);
  }
  const trimmed = value.trim();
  if (!trimmed) return null;
  if (trimmed.length < 2 || trimmed.length > 120 || /[<>]/.test(trimmed)) {
    throw new HttpRequestError("companyName must be between 2 and 120 safe characters.", 400);
  }
  return trimmed;
}

function normalizeStripeBackedBaseUrl(rawUrl) {
  if (typeof rawUrl !== "string" || !rawUrl.trim()) return "";
  try {
    const parsed = new URL(rawUrl.trim());
    if (parsed.protocol !== "https:" || parsed.username || parsed.password) {
      return "";
    }
    return parsed.origin + parsed.pathname.replace(/\/+$/, "");
  } catch {
    return "";
  }
}

const SUPPORTED_CHARGE_EVENT_TYPES = new Set([
  "charge.succeeded",
  "charge.pending",
  "charge.failed",
  "charge.refunded",
  "charge.updated",
  "charge.dispute.created",
]);

const SUPPORTED_PAYOUT_EVENT_TYPES = new Set([
  "payout.created",
  "payout.updated",
  "payout.paid",
  "payout.failed",
  "payout.canceled",
  "payout.reconciliation_completed",
]);

function normalizeStripeWebhookEvent(event, ownerUid, connectedAccountId) {
  const eventId = typeof event?.id === "string" ? event.id.trim().slice(0, 128) : "";
  const eventType = typeof event?.type === "string" ? event.type.trim().slice(0, 80) : "";
  const obj = event?.data?.object;
  if (!eventId || !eventType || !obj || typeof obj !== "object") return null;

  const isCharge = SUPPORTED_CHARGE_EVENT_TYPES.has(eventType) || eventType.startsWith("charge.");
  const isPayout = SUPPORTED_PAYOUT_EVENT_TYPES.has(eventType) || eventType.startsWith("payout.");
  if (!isCharge && !isPayout) return null;

  const amountCents = Number.isFinite(Number(obj.amount)) ? Math.round(Number(obj.amount)) : 0;
  const amountRefundedCents = Number.isFinite(Number(obj.amount_refunded))
    ? Math.round(Number(obj.amount_refunded))
    : 0;
  const feeFromBt =
    obj.balance_transaction && typeof obj.balance_transaction === "object"
      ? Number(obj.balance_transaction.fee || 0)
      : Number(obj.fee || 0);
  const feeCents = Number.isFinite(feeFromBt) ? Math.round(feeFromBt) : 0;
  const netCents = isCharge ? Math.max(0, amountCents - amountRefundedCents - feeCents) : amountCents;
  const currency = String(obj.currency || "eur").trim().toUpperCase().slice(0, 3);
  const status = isPayout
    ? obj.status === "paid"
      ? "paid"
      : obj.status === "canceled" || obj.status === "failed"
        ? obj.status
        : "in_transit"
    : String(
        obj.refunded
          ? "refunded"
          : obj.status || (eventType === "charge.succeeded" ? "succeeded" : eventType === "charge.failed" ? "failed" : "pending"),
      )
        .trim()
        .slice(0, 32);

  const descriptionRaw =
    typeof obj.description === "string" && obj.description.trim()
      ? obj.description.trim()
      : isCharge
        ? "Stripe charge"
        : "Stripe payout";

  const paymentMethodType = isCharge
    ? String(obj.payment_method_details?.type || "card").trim().slice(0, 32)
    : "bank_payout";

  const resourceId = typeof obj.id === "string" ? obj.id.trim().slice(0, 128) : eventId;
  const createdEpochSeconds = Number.isFinite(Number(obj.created || event.created))
    ? Math.floor(Number(obj.created || event.created))
    : Math.floor(Date.now() / 1000);

  return {
    id: eventId,
    uid: ownerUid || null,
    provider: "stripe",
    eventType,
    resourceType: isCharge ? "charge" : "payout",
    resourceId,
    connectedAccountId: connectedAccountId || null,
    amountCents,
    amountRefundedCents,
    feeCents,
    netCents,
    currency: ALLOWED_CURRENCIES.has(currency) ? currency : "EUR",
    status,
    description: descriptionRaw.slice(0, 100),
    paymentMethodType,
    createdEpochSeconds,
  };
}

export function createBillingApp({
  verifyIdToken,
  stripeClient,
  store,
  ingClient = createIngOpenBankingClient(),
  aegisGuard = createAegisBackendGuard(),
  publishableKey = "",
  defaultConnectedAccountId = null,
  stripeBackedUrl = "",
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
  const safeStripeBackedBase = normalizeStripeBackedBaseUrl(stripeBackedUrl);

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

      // Stripe webhooks authenticate via Stripe-Signature HMAC rather than Firebase ID token.
      // Supports both combined (/api/v1/webhooks/stripe) and dedicated charge/payout receivers.
      if (
        method === "POST" &&
        (pathname === "/api/v1/webhooks/stripe" ||
          pathname === "/api/v1/webhooks/stripe/charges" ||
          pathname === "/api/v1/webhooks/stripe/payouts")
      ) {
        const expectedCategory = pathname.endsWith("/charges")
          ? "charge"
          : pathname.endsWith("/payouts")
            ? "payout"
            : null;
        const rawBody = await readRequestBody(req, 256 * 1024);
        const sig = req.headers["stripe-signature"];
        const event = stripeClient.verifyWebhookSignature(rawBody, sig);
        const eventType = typeof event?.type === "string" ? event.type.trim() : "";

        if (expectedCategory === "charge" && !eventType.startsWith("charge.")) {
          throw new HttpRequestError("Charges webhook endpoint accepts only charge.* events.", 400);
        }
        if (expectedCategory === "payout" && !eventType.startsWith("payout.")) {
          throw new HttpRequestError("Payouts webhook endpoint accepts only payout.* events.", 400);
        }

        const eventId = typeof event?.id === "string" ? event.id.trim() : "";
        if (eventId && typeof store.getWebhookEvent === "function") {
          const already = await store.getWebhookEvent(eventId);
          if (already) {
            return jsonResponse(
              res,
              200,
              { received: true, duplicate: true, eventId, eventType },
              corsHeaders,
            );
          }
        }

        const obj = event?.data?.object;
        const eventAccountId =
          typeof event?.account === "string" && event.account.trim()
            ? event.account.trim()
            : defaultConnectedAccountId || null;

        let ownerUid = null;
        if (eventAccountId && typeof store.getUserIdByConnectedAccountId === "function") {
          ownerUid = await store.getUserIdByConnectedAccountId(eventAccountId);
        }

        let syncedResourceType = null;
        if (eventType.startsWith("payout.") && obj?.id) {
          syncedResourceType = "payout";
          const reconciledStatus =
            obj.status === "paid"
              ? "paid"
              : obj.status === "canceled" || obj.status === "failed"
                ? obj.status
                : "in_transit";
          const existing = await store.getPayout(obj.id);
          if (existing) {
            ownerUid = existing.uid || ownerUid;
            await store.updatePayoutStatus(obj.id, reconciledStatus, { webhookEventId: event.id });
            await store.appendAuditLog({
              uid: existing.uid,
              action: "PAYOUT_WEBHOOK_RECONCILED",
              resourceType: "payout",
              resourceId: obj.id,
              status: reconciledStatus,
              metadata: { eventType, eventId: event.id },
            });
          } else if (ownerUid) {
            await store.appendAuditLog({
              uid: ownerUid,
              action: "PAYOUT_WEBHOOK_SYNCED",
              resourceType: "payout",
              resourceId: obj.id,
              status: reconciledStatus,
              metadata: { eventType, eventId: event.id },
            });
          }
        } else if (eventType.startsWith("charge.") && obj?.id) {
          syncedResourceType = "charge";
          if (ownerUid) {
            await store.appendAuditLog({
              uid: ownerUid,
              action: "CHARGE_WEBHOOK_SYNCED",
              resourceType: "charge",
              resourceId: obj.id,
              status: String(obj.status || eventType),
              metadata: { eventType, eventId: event.id },
            });
          }
        }

        const normalized = normalizeStripeWebhookEvent(event, ownerUid, eventAccountId);
        let duplicate = false;
        if (normalized && typeof store.saveWebhookEvent === "function") {
          const saved = await store.saveWebhookEvent(normalized);
          duplicate = Boolean(saved?.duplicate);
        }

        return jsonResponse(
          res,
          200,
          {
            received: true,
            duplicate,
            eventId: eventId || null,
            eventType: eventType || null,
            syncedResourceType,
          },
          corsHeaders,
        );
      }

      if (method === "GET" && (pathname === "/stripe/return" || pathname === "/stripe/refresh")) {
        return jsonResponse(
          res,
          200,
          {
            ok: true,
            status: pathname === "/stripe/return" ? "onboarding_returned" : "onboarding_refresh",
          },
          corsHeaders,
        );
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
            stripeBackedConfigured: Boolean(safeStripeBackedBase),
            maxSinglePayoutCents,
            aegisProtected: true,
          },
          corsHeaders,
        );
      }

      if (method === "POST" && pathname === "/api/v1/stripe/connect/disconnect") {
        const idempotencyKey = requireIdempotencyKey(req);
        const cached = await store.getIdempotentResponse(uid, "stripe_disconnect", idempotencyKey);
        if (cached) {
          return jsonResponse(res, 200, { ...cached, idempotentReplay: true }, corsHeaders);
        }
        const body = parseJsonBody(await readRequestBody(req));
        aegisGuard.inspectRequest({ uid, action: "STRIPE_CONNECT_DISCONNECT", body });
        const removeDestinations = body.removeDestinations !== false;
        const deleteRemote = body.deleteRemote === true;

        const userBoundAccountId = await store.getConnectedAccountId(uid);
        const targetAccountId = userBoundAccountId || connectedAccountId || null;
        let remoteDeleted = false;

        if (deleteRemote && targetAccountId && targetAccountId !== defaultConnectedAccountId) {
          if (typeof stripeClient.deleteConnectAccount === "function") {
            const delRes = await stripeClient.deleteConnectAccount({ stripeAccount: targetAccountId });
            remoteDeleted = Boolean(delRes?.deleted);
          }
        }
        if (userBoundAccountId && typeof store.deleteConnectedAccountId === "function") {
          await store.deleteConnectedAccountId(uid);
        }

        let removedDestinationsCount = 0;
        if (removeDestinations && typeof store.deleteDestination === "function") {
          const allDests = await store.listDestinations(uid);
          for (const d of allDests) {
            if (d.railType === "STRIPE" || Boolean(d.stripeExternalAccountId)) {
              await store.deleteDestination(uid, d.id);
              removedDestinationsCount += 1;
            }
          }
        }

        await store.appendAuditLog({
          uid,
          action: "STRIPE_CONNECT_ACCOUNT_REMOVED",
          resourceType: "stripe_account",
          resourceId: targetAccountId || "none",
          status: "removed",
          metadata: {
            removedDestinationsCount,
            remoteDeleted,
            wasDefaultAccount: Boolean(targetAccountId && targetAccountId === defaultConnectedAccountId),
          },
        });

        const responsePayload = {
          disconnected: true,
          removedAccountId: userBoundAccountId || null,
          removedDestinationsCount,
          remoteDeleted,
        };
        await store.saveIdempotentResponse(uid, "stripe_disconnect", idempotencyKey, responsePayload);
        return jsonResponse(res, 200, responsePayload, corsHeaders);
      }

      if (method === "POST" && pathname === "/api/v1/stripe/connect/redirect") {
        const idempotencyKey = requireIdempotencyKey(req);
        const body = parseJsonBody(await readRequestBody(req));
        aegisGuard.inspectRequest({ uid, action: "STRIPE_CONNECT_REDIRECT", body });
        const requestedEmail = validateAccountEmail(body.accountEmail);
        const requestedBusinessType = validateBusinessType(body.businessType);
        const requestedCompanyName = validateCompanyName(body.companyName);
        const requestedCountry = validateCountryCode(body.country);
        const requestedHolderName = validateAccountHolderName(body.accountHolderName);
        const requestedDefaultCurrency =
          body.defaultCurrency !== undefined && body.defaultCurrency !== null && String(body.defaultCurrency).trim()
            ? validateCurrency(body.defaultCurrency)
            : null;
        const replaceExistingAccount = body.replaceExistingAccount === true;
        const removeOldDestinations = body.removeOldDestinations !== false;
        const deleteRemoteOldAccount = body.deleteRemote === true;

        let accountId = connectedAccountId;
        let replacedAccountId = null;
        let removedDestinationsCount = 0;

        if (replaceExistingAccount && accountId) {
          replacedAccountId = accountId;
          const userBoundAccountId = await store.getConnectedAccountId(uid);
          if (deleteRemoteOldAccount && userBoundAccountId && userBoundAccountId !== defaultConnectedAccountId) {
            if (typeof stripeClient.deleteConnectAccount === "function") {
              await stripeClient.deleteConnectAccount({ stripeAccount: userBoundAccountId });
            }
          }
          if (userBoundAccountId && typeof store.deleteConnectedAccountId === "function") {
            await store.deleteConnectedAccountId(uid);
          }
          if (removeOldDestinations && typeof store.deleteDestination === "function") {
            const allDests = await store.listDestinations(uid);
            for (const d of allDests) {
              if (d.railType === "STRIPE" || Boolean(d.stripeExternalAccountId)) {
                await store.deleteDestination(uid, d.id);
                removedDestinationsCount += 1;
              }
            }
          }
          accountId = null;
        }

        let accountDetails = null;
        if (!accountId) {
          const emailForAccount = requestedEmail || validateAccountEmail(user.email);
          accountDetails = await stripeClient.createConnectAccount({
            email: emailForAccount,
            uid,
            businessType: requestedBusinessType,
            companyName: requestedCompanyName,
            country: requestedCountry,
            accountHolderName: requestedHolderName,
            defaultCurrency: requestedDefaultCurrency,
            idempotencyKey: `${idempotencyKey}_acct`,
          });
          accountId = accountDetails.id;
          await store.setConnectedAccountId(uid, accountId);
          if (replacedAccountId) {
            await store.appendAuditLog({
              uid,
              action: "STRIPE_CONNECT_ACCOUNT_REPLACED",
              resourceType: "stripe_account",
              resourceId: accountId,
              status: "replaced",
              metadata: {
                replacedAccountId,
                removedDestinationsCount,
                businessType: requestedBusinessType,
                companyName: requestedCompanyName,
              },
            });
          }
        } else {
          accountDetails = await stripeClient.retrieveConnectAccount({ stripeAccount: accountId });
        }

        let link;
        if (accountDetails.detailsSubmitted) {
          if (accountDetails.type === "express") {
            link = await stripeClient.createLoginLink({
              stripeAccount: accountId,
              idempotencyKey: `${idempotencyKey}_login`,
            });
          } else {
            link = {
              url: "https://dashboard.stripe.com/",
              expiresAt: null,
              linkType: "standard_dashboard",
            };
          }
        } else {
          if (!safeStripeBackedBase) {
            throw new HttpRequestError(
              "Configure HTTPS STRIPE_BACKED_URL on the server to mint Stripe Connect onboarding return links.",
              400,
            );
          }
          link = await stripeClient.createAccountLink({
            stripeAccount: accountId,
            returnUrl: `${safeStripeBackedBase}/stripe/return`,
            refreshUrl: `${safeStripeBackedBase}/stripe/refresh`,
            idempotencyKey: `${idempotencyKey}_onboard`,
          });
        }

        const safeRedirectUrl = validateStripeHostedUrl(link.url);
        const resolvedEmail = requestedEmail || accountDetails.email || user.email || null;
        const resolvedBusinessType = requestedBusinessType || accountDetails.businessType || null;
        const resolvedCompanyName = requestedCompanyName || accountDetails.companyName || null;
        const resolvedCountry = requestedCountry || accountDetails.country || null;
        await store.appendAuditLog({
          uid,
          action: "STRIPE_CONNECT_REDIRECT_ISSUED",
          resourceType: "stripe_account",
          resourceId: accountId,
          status: link.linkType,
          metadata: {
            linkType: link.linkType,
            hasEmailHint: Boolean(resolvedEmail),
            businessType: resolvedBusinessType,
            companyName: resolvedCompanyName,
            country: resolvedCountry,
            replacedAccountId,
          },
        });
        return jsonResponse(
          res,
          200,
          {
            redirectUrl: safeRedirectUrl,
            stripeAccountId: accountId,
            accountEmail: resolvedEmail,
            businessType: resolvedBusinessType,
            companyName: resolvedCompanyName,
            country: resolvedCountry,
            accountHolderName: requestedHolderName,
            replacedAccountId,
            removedDestinationsCount,
            linkType: link.linkType,
            expiresAt: link.expiresAt ?? null,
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

      if (method === "GET" && pathname === "/api/v1/stripe/analytics") {
        aegisGuard.inspectRequest({ uid, action: "READ_STRIPE_ANALYTICS" });
        const limitParam = Number.parseInt(url.searchParams.get("limit") || "25", 10);
        const safeLimit = Number.isFinite(limitParam) ? Math.min(Math.max(1, limitParam), 50) : 25;

        const [balance, charges, payouts, balanceTxs] = await Promise.all([
          stripeClient.getBalance({ stripeAccount: connectedAccountId }),
          stripeClient.listCharges({ stripeAccount: connectedAccountId, limit: safeLimit }),
          stripeClient.listPayouts({ stripeAccount: connectedAccountId, limit: Math.min(safeLimit, 20) }),
          typeof stripeClient.listBalanceTransactions === "function"
            ? stripeClient.listBalanceTransactions({ stripeAccount: connectedAccountId, limit: 50 })
            : Promise.resolve([]),
        ]);

        let grossRevenueCents = 0;
        let totalRefundedCents = 0;
        let totalFeesCents = 0;
        let succeededChargeCount = 0;
        for (const ch of charges) {
          if (ch.status === "succeeded" || ch.paid) {
            succeededChargeCount += 1;
            grossRevenueCents += Number(ch.amountCents || 0);
            totalRefundedCents += Number(ch.amountRefundedCents || 0);
            totalFeesCents += Number(ch.feeCents || 0);
          }
        }
        if (totalFeesCents === 0 && balanceTxs.length > 0) {
          for (const bt of balanceTxs) {
            totalFeesCents += Number(bt.feeCents || 0);
          }
        }
        const netRevenueCents = Math.max(0, grossRevenueCents - totalRefundedCents - totalFeesCents);
        const totalPayoutsCents = payouts
          .filter((p) => p.status !== "canceled" && p.status !== "failed")
          .reduce((sum, p) => sum + Number(p.amountCents || 0), 0);
        const effectiveFeePercent = grossRevenueCents > 0
          ? Number(((totalFeesCents / grossRevenueCents) * 100).toFixed(2))
          : 0;
        const primaryCurrency =
          balance.available?.[0]?.currency ||
          charges[0]?.currency ||
          payouts[0]?.currency ||
          "EUR";

        await store.appendAuditLog({
          uid,
          action: "STRIPE_ANALYTICS_READ",
          resourceType: "stripe_analytics",
          resourceId: connectedAccountId || "platform",
          status: "success",
          metadata: {
            chargeCount: charges.length,
            payoutCount: payouts.length,
          },
        });

        return jsonResponse(
          res,
          200,
          {
            connectedAccountConfigured: Boolean(connectedAccountId),
            connectedAccountId: connectedAccountId || null,
            currency: primaryCurrency,
            available: balance.available || [],
            pending: balance.pending || [],
            grossRevenueCents,
            totalFeesCents,
            totalRefundedCents,
            netRevenueCents,
            totalPayoutsCents,
            chargeCount: charges.length,
            succeededChargeCount,
            effectiveFeePercent,
            charges,
            payouts,
          },
          corsHeaders,
        );
      }

      if (method === "GET" && pathname === "/api/v1/stripe/webhook-events") {
        aegisGuard.inspectRequest({ uid, action: "READ_STRIPE_WEBHOOK_EVENTS" });
        const limitParam = Number.parseInt(url.searchParams.get("limit") || "30", 10);
        const safeLimit = Number.isFinite(limitParam) ? Math.min(Math.max(1, limitParam), 50) : 30;
        const typeFilterRaw = (url.searchParams.get("type") || "").trim().toLowerCase();
        const resourceType =
          typeFilterRaw === "charge" || typeFilterRaw === "payout" ? typeFilterRaw : null;

        const events =
          typeof store.listWebhookEvents === "function"
            ? await store.listWebhookEvents(uid, {
                limit: safeLimit,
                resourceType,
                connectedAccountId,
              })
            : [];
        const webhookConfigured =
          typeof stripeClient.isWebhookConfigured === "function"
            ? stripeClient.isWebhookConfigured()
            : Boolean(process.env.STRIPE_WEBHOOK_SECRET);

        return jsonResponse(
          res,
          200,
          {
            events,
            count: events.length,
            webhookConfigured,
            lastSyncedAtIso: events[0]?.receivedAtIso || null,
            endpoints: {
              combined: "/api/v1/webhooks/stripe",
              charges: "/api/v1/webhooks/stripe/charges",
              payouts: "/api/v1/webhooks/stripe/payouts",
            },
          },
          corsHeaders,
        );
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

      if (method === "GET" && pathname === "/api/v1/payout-destinations/stripe") {
        aegisGuard.inspectRequest({ uid, action: "LIST_STRIPE_DESTINATIONS" });
        const remoteAccounts = connectedAccountId
          ? await stripeClient.listExternalAccounts({ stripeAccount: connectedAccountId })
          : [];
        for (const acc of remoteAccounts) {
          const destId = `stripe_${acc.externalAccountId}`;
          await store.registerDestination(uid, destId, {
            label: `${acc.institutionName} (${acc.currency})`,
            institutionName: acc.institutionName,
            railType: "STRIPE",
            accountLast4: acc.last4,
            routingHint: acc.routingHint,
            currency: acc.currency,
            primaryDefault: acc.defaultForCurrency,
            verificationStatus: acc.status,
            stripeExternalAccountId: acc.externalAccountId,
          });
        }
        const registered = (await store.listDestinations(uid))
          .filter((d) => d.railType === "STRIPE" || Boolean(d.stripeExternalAccountId))
          .map((d) => ({
            destinationId: d.id,
            stripeExternalAccountId: d.stripeExternalAccountId || null,
            label: d.label || "Stripe Payout Account",
            institutionName: d.institutionName || "Stripe Treasury",
            last4: d.accountLast4 || d.last4 || "0000",
            routingHint: d.routingHint || "Stripe Connect",
            currency: d.currency || "USD",
            primaryDefault: Boolean(d.primaryDefault),
            verificationStatus: d.verificationStatus || "VERIFIED",
          }));
        return jsonResponse(
          res,
          200,
          {
            destinations: registered,
            connectedAccountConfigured: Boolean(connectedAccountId),
          },
          corsHeaders,
        );
      }

      if (method === "POST" && pathname === "/api/v1/payout-destinations/stripe") {
        const idempotencyKey = requireIdempotencyKey(req);
        const cached = await store.getIdempotentResponse(uid, "link_stripe_dest", idempotencyKey);
        if (cached) {
          return jsonResponse(res, 200, { ...cached, idempotentReplay: true }, corsHeaders);
        }

        const body = parseJsonBody(await readRequestBody(req));
        aegisGuard.inspectRequest({ uid, action: "LINK_STRIPE_DESTINATION", body });

        const externalAccountToken =
          typeof body.externalAccountToken === "string" ? body.externalAccountToken.trim() : "";
        const stripeExternalAccountId =
          typeof body.stripeExternalAccountId === "string" ? body.stripeExternalAccountId.trim() : "";
        const rawDestId =
          typeof body.destinationId === "string" ? body.destinationId.trim() : "";

        let resolved;
        if (externalAccountToken) {
          if (!/^(btok|tok)_[a-zA-Z0-9_]{6,64}$/.test(externalAccountToken)) {
            throw new HttpRequestError(
              "externalAccountToken must be a tokenized Stripe bank/card token (btok_* or tok_*).",
              400,
            );
          }
          const created = await stripeClient.createExternalAccount({
            stripeAccount: connectedAccountId,
            externalAccountToken,
            defaultForCurrency: Boolean(body.primaryDefault),
          });
          const destId =
            rawDestId && /^[a-zA-Z0-9_-]{1,128}$/.test(rawDestId)
              ? rawDestId
              : `stripe_${created.externalAccountId}`;
          const label =
            typeof body.label === "string" && body.label.trim().length >= 2
              ? body.label.trim().slice(0, 60)
              : `${created.institutionName} (${created.currency})`;
          resolved = await store.registerDestination(uid, destId, {
            label,
            institutionName: created.institutionName,
            railType: "STRIPE",
            accountLast4: created.last4,
            routingHint: created.routingHint,
            currency: created.currency,
            primaryDefault: Boolean(body.primaryDefault),
            verificationStatus: created.status,
            stripeExternalAccountId: created.externalAccountId,
          });
        } else {
          if (!/^(ba|card|acct)_[a-zA-Z0-9_]{6,64}$/.test(stripeExternalAccountId)) {
            throw new HttpRequestError(
              "Provide either externalAccountToken (btok_*) or stripeExternalAccountId (ba_*, card_*, acct_*).",
              400,
            );
          }
          const label = typeof body.label === "string" ? body.label.trim().slice(0, 60) : "";
          const institutionName =
            typeof body.institutionName === "string"
              ? body.institutionName.trim().slice(0, 60)
              : "Stripe Treasury";
          const last4 =
            typeof body.last4 === "string" ? body.last4.replace(/[^a-zA-Z0-9]/g, "").slice(-4) : "";
          if (label.length < 2 || last4.length !== 4) {
            throw new HttpRequestError("label (>= 2 chars) and 4-char last4 are required.", 400);
          }
          const currency = validateCurrency(body.currency || "USD");
          const routingHint =
            typeof body.routingHint === "string" && body.routingHint.trim()
              ? body.routingHint.trim().slice(0, 32)
              : `Stripe ${stripeExternalAccountId.slice(0, 6)}`;
          const destId =
            rawDestId && /^[a-zA-Z0-9_-]{1,128}$/.test(rawDestId)
              ? rawDestId
              : `stripe_${stripeExternalAccountId}`;
          const isAcctId = stripeExternalAccountId.startsWith("acct_");
          if (isAcctId && !(await store.getConnectedAccountId(uid))) {
            await store.setConnectedAccountId(uid, stripeExternalAccountId);
          }
          resolved = await store.registerDestination(uid, destId, {
            label,
            institutionName,
            railType: "STRIPE",
            accountLast4: last4,
            routingHint,
            currency,
            primaryDefault: Boolean(body.primaryDefault),
            verificationStatus: "VERIFIED",
            stripeExternalAccountId,
            stripeConnectedAccountId: isAcctId ? stripeExternalAccountId : connectedAccountId,
          });
        }

        const responsePayload = {
          destinationId: resolved.id,
          stripeExternalAccountId: resolved.stripeExternalAccountId,
          label: resolved.label,
          institutionName: resolved.institutionName,
          last4: resolved.accountLast4,
          routingHint: resolved.routingHint,
          currency: resolved.currency,
          primaryDefault: Boolean(resolved.primaryDefault),
          verificationStatus: resolved.verificationStatus,
        };
        await store.saveIdempotentResponse(uid, "link_stripe_dest", idempotencyKey, responsePayload);
        await store.appendAuditLog({
          uid,
          action: "STRIPE_DESTINATION_LINKED",
          resourceType: "payout_destination",
          resourceId: resolved.id,
          status: "verified",
          metadata: { stripeExternalAccountId: resolved.stripeExternalAccountId, currency: resolved.currency },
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
        const destExtId = ownedDest.stripeExternalAccountId || null;
        const effectiveStripeAccount =
          ownedDest.stripeConnectedAccountId ||
          (destExtId && destExtId.startsWith("acct_") ? destExtId : null) ||
          connectedAccountId;
        const effectiveExternalDest =
          destExtId && /^(ba|card)_/.test(destExtId) ? destExtId : null;

        const payout = await stripeClient.createPayout({
          amountCents,
          currency,
          destinationId,
          stripeExternalAccountId: effectiveExternalDest,
          uid,
          description,
          idempotencyKey,
          stripeAccount: effectiveStripeAccount,
        });

        await store.savePayout({
          id: payout.id,
          uid,
          destinationId,
          stripeExternalAccountId: payout.destination || destExtId || null,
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
          stripeExternalAccountId: payout.destination || destExtId || null,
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
          metadata: {
            amountCents,
            currency,
            destinationId,
            stripeExternalAccountId: payout.destination || ownedDest.stripeExternalAccountId || null,
            idempotencyKey,
            aegisRisk,
          },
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

      // --- ING Real-time Account Reporting API v8.1.1 proxy & OAuth2 routes ---
      const ingCtx = { uid, store };

      if (method === "GET" && pathname === "/api/v1/ing/spec") {
        aegisGuard.inspectRequest({ uid, action: "ING_READ_SPEC" });
        const oauthStatus = await ingClient.getOAuthStatus(ingCtx);
        return jsonResponse(
          res,
          200,
          {
            ...ingClient.getSpecStatus(),
            storeAdapter: store.adapterName || "custom",
            oauthConnected: oauthStatus.connected,
          },
          corsHeaders,
        );
      }

      if (method === "GET" && pathname === "/api/v1/ing/oauth/status") {
        aegisGuard.inspectRequest({ uid, action: "ING_OAUTH_STATUS" });
        const status = await ingClient.getOAuthStatus(ingCtx);
        return jsonResponse(res, 200, status, corsHeaders);
      }

      if (method === "POST" && pathname === "/api/v1/ing/oauth/authorize") {
        const body = parseJsonBody(await readRequestBody(req));
        aegisGuard.inspectRequest({ uid, action: "ING_OAUTH_AUTHORIZE", body });
        const state = crypto.randomBytes(24).toString("base64url");
        const redirectUri = typeof body.redirectUri === "string" ? body.redirectUri.trim() : undefined;
        const scope = typeof body.scope === "string" ? body.scope.trim() : undefined;
        const authPayload = ingClient.buildAuthorizationUrl({ state, redirectUri, scope });
        const expiresAtMs = Date.now() + 10 * 60_000;
        if (typeof store.saveOAuthState === "function") {
          await store.saveOAuthState(uid, state, {
            redirectUri: authPayload.redirectUri,
            scope: authPayload.scopes.join(" "),
            expiresAtMs,
          });
        }
        await store.appendAuditLog({
          uid,
          action: "ING_OAUTH_AUTHORIZE_INITIATED",
          resourceType: "ing_oauth",
          resourceId: uid,
          status: "initiated",
          metadata: { redirectUri: authPayload.redirectUri, scopes: authPayload.scopes },
        });
        return jsonResponse(res, 200, { ...authPayload, expiresAtMs }, corsHeaders);
      }

      if (method === "POST" && pathname === "/api/v1/ing/oauth/exchange") {
        const body = parseJsonBody(await readRequestBody(req));
        aegisGuard.inspectRequest({ uid, action: "ING_OAUTH_EXCHANGE", body });
        const code = typeof body.code === "string" ? body.code.trim() : "";
        const state = typeof body.state === "string" ? body.state.trim() : "";
        if (!code || !state) {
          throw new HttpRequestError("Both code and state are required.", 400);
        }
        let stateRecord = null;
        if (typeof store.consumeOAuthState === "function") {
          stateRecord = await store.consumeOAuthState(uid, state);
          if (!stateRecord) {
            throw new HttpRequestError("Invalid or expired OAuth2 state token.", 403);
          }
        }
        const redirectUri =
          (typeof body.redirectUri === "string" && body.redirectUri.trim()) ||
          stateRecord?.redirectUri ||
          undefined;
        const tokenSet = await ingClient.exchangeAuthorizationCode({ code, redirectUri });
        if (typeof store.saveIngTokenSet === "function") {
          await store.saveIngTokenSet(uid, tokenSet);
        }
        await store.appendAuditLog({
          uid,
          action: "ING_OAUTH_CONNECTED",
          resourceType: "ing_oauth",
          resourceId: uid,
          status: "connected",
          metadata: { scope: tokenSet.scope, hasRefreshToken: Boolean(tokenSet.refreshToken) },
        });
        return jsonResponse(res, 200, ingClient.sanitizeOAuthStatus(tokenSet), corsHeaders);
      }

      if (method === "POST" && pathname === "/api/v1/ing/oauth/refresh") {
        aegisGuard.inspectRequest({ uid, action: "ING_OAUTH_REFRESH" });
        const existing =
          typeof store.getIngTokenSet === "function" ? await store.getIngTokenSet(uid) : null;
        if (!existing?.refreshToken) {
          throw new HttpRequestError("No ING refresh token stored for this account.", 404);
        }
        const refreshed = await ingClient.refreshAccessToken({ refreshToken: existing.refreshToken });
        if (typeof store.saveIngTokenSet === "function") {
          await store.saveIngTokenSet(uid, refreshed);
        }
        await store.appendAuditLog({
          uid,
          action: "ING_OAUTH_TOKEN_REFRESHED",
          resourceType: "ing_oauth",
          resourceId: uid,
          status: "refreshed",
        });
        return jsonResponse(res, 200, ingClient.sanitizeOAuthStatus(refreshed), corsHeaders);
      }

      if (method === "POST" && pathname === "/api/v1/ing/oauth/disconnect") {
        aegisGuard.inspectRequest({ uid, action: "ING_OAUTH_DISCONNECT" });
        if (typeof store.deleteIngTokenSet === "function") {
          await store.deleteIngTokenSet(uid);
        }
        await store.appendAuditLog({
          uid,
          action: "ING_OAUTH_DISCONNECTED",
          resourceType: "ing_oauth",
          resourceId: uid,
          status: "disconnected",
        });
        return jsonResponse(res, 200, await ingClient.getOAuthStatus(ingCtx), corsHeaders);
      }

      if (method === "POST" && pathname === "/api/v1/ing/reconcile") {
        const body = parseJsonBody(await readRequestBody(req, 128 * 1024));
        aegisGuard.inspectRequest({ uid, action: "ING_RECONCILE", body });
        const rawEntries = Array.isArray(body.ledgerEntries) ? body.ledgerEntries.slice(0, 500) : [];
        const sanitizedEntries = rawEntries
          .filter((e) => e && typeof e === "object")
          .map((e) => ({
            id: typeof e.id === "string" ? e.id.slice(0, 128) : "",
            referenceCode: typeof e.referenceCode === "string" ? e.referenceCode.slice(0, 64) : "",
            remotePayoutId: typeof e.remotePayoutId === "string" ? e.remotePayoutId.slice(0, 128) : "",
            amountCents: Number.isFinite(Number(e.amountCents)) ? Math.trunc(Number(e.amountCents)) : 0,
            txType: typeof e.txType === "string" ? e.txType.slice(0, 32) : "PAYOUT",
            currency: typeof e.currency === "string" ? e.currency.slice(0, 3).toUpperCase() : "EUR",
          }));
        const summary = await ingClient.reconcileAccount({
          ...ingCtx,
          accountId: typeof body.accountId === "string" ? body.accountId : "",
          currency: typeof body.currency === "string" ? body.currency : undefined,
          fromDateTime: typeof body.fromDateTime === "string" ? body.fromDateTime : undefined,
          toDateTime: typeof body.toDateTime === "string" ? body.toDateTime : undefined,
          ledgerEntries: sanitizedEntries,
        });
        await store.appendAuditLog({
          uid,
          action: "ING_ACCOUNT_RECONCILED",
          resourceType: "ing_account",
          resourceId: summary.accountId,
          status: summary.discrepancyCents === 0 ? "balanced" : "discrepancy",
          metadata: {
            matchedCount: summary.matchedCount,
            unmatchedIngCount: summary.unmatchedIngCount,
            discrepancyCents: summary.discrepancyCents,
          },
        });
        return jsonResponse(res, 200, summary, corsHeaders);
      }

      if (method === "GET" && pathname === "/api/v1/ing/accounts") {
        aegisGuard.inspectRequest({ uid, action: "ING_LIST_ACCOUNTS" });
        const result = await ingClient.listAccounts(ingCtx);
        return jsonResponse(res, result.status, result.body, { ...corsHeaders, ...result.headers });
      }

      const ingBalancesMatch = pathname.match(/^\/api\/v1\/ing\/accounts\/([^/]+)\/balances$/);
      if (method === "GET" && ingBalancesMatch) {
        aegisGuard.inspectRequest({ uid, action: "ING_READ_BALANCES" });
        const result = await ingClient.getAccountBalances(
          ingBalancesMatch[1],
          {
            balanceTypes: url.searchParams.get("balanceTypes") || undefined,
            currency: url.searchParams.get("currency") || undefined,
          },
          ingCtx,
        );
        return jsonResponse(res, result.status, result.body, { ...corsHeaders, ...result.headers });
      }

      const ingTxStdMatch = pathname.match(/^\/api\/v1\/ing\/accounts\/([^/]+)\/transactions\/standard$/);
      if (method === "GET" && ingTxStdMatch) {
        aegisGuard.inspectRequest({ uid, action: "ING_READ_TRANSACTIONS" });
        const result = await ingClient.getTransactionsStandard(
          ingTxStdMatch[1],
          {
            fromDateTime: url.searchParams.get("fromDateTime") || undefined,
            toDateTime: url.searchParams.get("toDateTime") || undefined,
            currency: url.searchParams.get("currency") || undefined,
            limit: url.searchParams.get("limit") || undefined,
            next: url.searchParams.get("next") || undefined,
          },
          ingCtx,
        );
        return jsonResponse(res, result.status, result.body, { ...corsHeaders, ...result.headers });
      }

      const ingTxExtMatch = pathname.match(/^\/api\/v1\/ing\/accounts\/([^/]+)\/transactions\/extended$/);
      if (method === "GET" && ingTxExtMatch) {
        aegisGuard.inspectRequest({ uid, action: "ING_READ_TRANSACTIONS" });
        const result = await ingClient.getTransactionsExtended(
          ingTxExtMatch[1],
          {
            fromDateTime: url.searchParams.get("fromDateTime") || undefined,
            toDateTime: url.searchParams.get("toDateTime") || undefined,
            currency: url.searchParams.get("currency") || undefined,
            limit: url.searchParams.get("limit") || undefined,
            next: url.searchParams.get("next") || undefined,
          },
          ingCtx,
        );
        return jsonResponse(res, result.status, result.body, { ...corsHeaders, ...result.headers });
      }

      const ingCardTxMatch = pathname.match(/^\/api\/v1\/ing\/card-accounts\/([^/]+)\/transactions$/);
      if (method === "GET" && ingCardTxMatch) {
        aegisGuard.inspectRequest({ uid, action: "ING_READ_CARD_TRANSACTIONS" });
        const result = await ingClient.getCardTransactions(
          ingCardTxMatch[1],
          {
            fromDateTime: url.searchParams.get("fromDateTime") || undefined,
            toDateTime: url.searchParams.get("toDateTime") || undefined,
            limit: url.searchParams.get("limit") || undefined,
            next: url.searchParams.get("next") || undefined,
          },
          ingCtx,
        );
        return jsonResponse(res, result.status, result.body, { ...corsHeaders, ...result.headers });
      }

      const ingCamtMatch = pathname.match(/^\/api\/v1\/ing\/accounts\/([^/]+)\/statement-messages\/(camt052|camt053)$/);
      if (method === "GET" && ingCamtMatch) {
        aegisGuard.inspectRequest({ uid, action: "ING_READ_STATEMENTS" });
        const result = await ingClient.getStatementMessages(
          ingCamtMatch[1],
          ingCamtMatch[2],
          {
            bookDate: url.searchParams.get("bookDate") || "",
            fromDateTime: url.searchParams.get("fromDateTime") || undefined,
            toDateTime: url.searchParams.get("toDateTime") || undefined,
            currency: url.searchParams.get("currency") || undefined,
            limit: url.searchParams.get("limit") || undefined,
            next: url.searchParams.get("next") || undefined,
          },
          ingCtx,
        );
        if (result.status === 204) {
          res.writeHead(204, { "Cache-Control": "no-store", ...corsHeaders, ...result.headers });
          res.end();
          return;
        }
        return jsonResponse(res, result.status, result.body, { ...corsHeaders, ...result.headers });
      }

      return jsonResponse(res, 404, { error: "Endpoint not found." }, corsHeaders);
    } catch (err) {
      if (err instanceof IngGatewayError) {
        const body = err.tppMessages ? err.tppMessages : { error: err.message };
        return jsonResponse(res, err.statusCode, body, { ...corsHeaders, ...err.headers });
      }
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
  const stripeBackedUrl = process.env.STRIPE_BACKED_URL || process.env.PUBLIC_APP_URL || "";

  const useFirestoreStore =
    String(process.env.STORE_ADAPTER || "").toLowerCase() === "firestore" ||
    String(process.env.USE_FIRESTORE_STORE || "").toLowerCase() === "true";
  const databaseId = process.env.FIRESTORE_DATABASE_ID || "(default)";

  const ingClient = createIngOpenBankingClient({
    baseUrl: process.env.ING_API_BASE_URL || undefined,
    oauthAuthorizeUrl: process.env.ING_OAUTH_AUTHORIZE_URL || undefined,
    oauthTokenUrl: process.env.ING_OAUTH_TOKEN_URL || undefined,
    oauthRedirectUri: process.env.ING_OAUTH_REDIRECT_URI || "",
    clientId: process.env.ING_CLIENT_ID || "",
    clientSecret: process.env.ING_CLIENT_SECRET || "",
    accessToken: process.env.ING_ACCESS_TOKEN || "",
    jwsSigningPrivateKeyPem: (process.env.ING_JWS_SIGNING_PRIVATE_KEY_PEM || "").replace(/\\n/g, "\n"),
  });
  const verifyIdToken = createFirebaseTokenVerifier({ projectId });
  const stripeClient = createStripeClient({ secretKey, webhookSecret });
  const store = useFirestoreStore
    ? createFirestoreBillingStore({ projectId, databaseId, defaultDailyLimitCents })
    : createInMemoryBillingStore({ defaultDailyLimitCents });
  const handler = createBillingApp({
    verifyIdToken,
    stripeClient,
    store,
    ingClient,
    publishableKey,
    defaultConnectedAccountId,
    stripeBackedUrl,
    maxSinglePayoutCents,
    allowedOrigin,
  });

  const server = http.createServer(handler);
  server.listen(port, () => {
    console.log(
      `Oistars XR billing backend listening on port ${port} (store=${store.adapterName})`,
    );
  });
  return server;
}

if (process.argv[1] && import.meta.url === pathToFileURL(process.argv[1]).href) {
  startServerFromEnv();
}
