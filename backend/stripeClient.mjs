import crypto from "node:crypto";

const STRIPE_API_BASE = "https://api.stripe.com/v1";

export class StripeGatewayError extends Error {
  constructor(message, statusCode = 502, code = "stripe_error") {
    super(message);
    this.name = "StripeGatewayError";
    this.statusCode = statusCode;
    this.code = code;
  }
}

function encodeFormBody(params) {
  const form = new URLSearchParams();
  for (const [key, value] of Object.entries(params)) {
    if (value === undefined || value === null) continue;
    if (typeof value === "object" && !Array.isArray(value)) {
      for (const [subKey, subValue] of Object.entries(value)) {
        if (subValue !== undefined && subValue !== null) {
          form.append(`${key}[${subKey}]`, String(subValue));
        }
      }
    } else {
      form.append(key, String(value));
    }
  }
  return form.toString();
}

export function validateStripeHostedUrl(rawUrl) {
  if (typeof rawUrl !== "string" || !rawUrl.trim()) {
    throw new StripeGatewayError("Missing redirect URL from Stripe.", 502, "invalid_stripe_redirect_url");
  }
  let parsed;
  try {
    parsed = new URL(rawUrl.trim());
  } catch {
    throw new StripeGatewayError("Malformed redirect URL from Stripe.", 502, "invalid_stripe_redirect_url");
  }
  const host = parsed.hostname.toLowerCase();
  const isStripeHost = host === "stripe.com" || host.endsWith(".stripe.com");
  if (parsed.protocol !== "https:" || !isStripeHost || parsed.username || parsed.password) {
    throw new StripeGatewayError(
      "Blocked untrusted non-Stripe redirect URL from upstream gateway.",
      502,
      "invalid_stripe_redirect_url",
    );
  }
  return parsed.toString();
}

export function createStripeClient({
  secretKey,
  webhookSecret = "",
  fetchImpl = globalThis.fetch,
} = {}) {
  async function requestStripe(method, path, { params = null, idempotencyKey = null, stripeAccount = null } = {}) {
    if (!secretKey || !(secretKey.startsWith("sk_") || secretKey.startsWith("rk_"))) {
      throw new StripeGatewayError("Server Stripe credentials are not configured.", 503, "stripe_unconfigured");
    }

    const headers = {
      Authorization: `Bearer ${secretKey}`,
    };
    if (idempotencyKey) {
      headers["Idempotency-Key"] = idempotencyKey;
    }
    if (stripeAccount) {
      headers["Stripe-Account"] = stripeAccount;
    }

    const init = { method, headers };
    if (params && (method === "POST" || method === "PUT")) {
      headers["Content-Type"] = "application/x-www-form-urlencoded";
      init.body = encodeFormBody(params);
    }

    const response = await fetchImpl(`${STRIPE_API_BASE}${path}`, init);
    const rawText = await response.text();
    let parsed;
    try {
      parsed = JSON.parse(rawText);
    } catch {
      parsed = { error: { message: "Unexpected non-JSON response from Stripe." } };
    }

    if (!response.ok) {
      const msg = parsed?.error?.message || `Stripe API error (${response.status})`;
      const code = parsed?.error?.code || "stripe_api_error";
      throw new StripeGatewayError(msg, response.status >= 400 && response.status < 500 ? 400 : 502, code);
    }
    return parsed;
  }

  return {
    async createPaymentIntent({ amountCents, currency, uid, description, idempotencyKey, stripeAccount }) {
      const pi = await requestStripe("POST", "/payment_intents", {
        idempotencyKey,
        stripeAccount,
        params: {
          amount: amountCents,
          currency: currency.toLowerCase(),
          description: description || "Oistars XR vault funding",
          "automatic_payment_methods[enabled]": "true",
          metadata: {
            firebase_uid: uid,
          },
        },
      });
      return {
        id: pi.id,
        clientSecret: pi.client_secret,
        amountCents: pi.amount,
        currency: String(pi.currency || currency).toUpperCase(),
        status: pi.status,
      };
    },

    async getBalance({ stripeAccount } = {}) {
      const bal = await requestStripe("GET", "/balance", { stripeAccount });
      return {
        available: Array.isArray(bal.available)
          ? bal.available.map((entry) => ({
              amountCents: entry.amount,
              currency: String(entry.currency || "usd").toUpperCase(),
            }))
          : [],
        pending: Array.isArray(bal.pending)
          ? bal.pending.map((entry) => ({
              amountCents: entry.amount,
              currency: String(entry.currency || "usd").toUpperCase(),
            }))
          : [],
      };
    },

    async createPayout({
      amountCents,
      currency,
      destinationId,
      stripeExternalAccountId = null,
      uid,
      description,
      idempotencyKey,
      stripeAccount,
    }) {
      const params = {
        amount: amountCents,
        currency: currency.toLowerCase(),
        description: description || "Oistars XR treasury payout",
        metadata: {
          firebase_uid: uid,
          destination_id: destinationId,
        },
      };
      if (stripeExternalAccountId && /^(ba|card)_/.test(stripeExternalAccountId)) {
        params.destination = stripeExternalAccountId;
      }
      const payout = await requestStripe("POST", "/payouts", {
        idempotencyKey,
        stripeAccount,
        params,
      });
      return {
        id: payout.id,
        amountCents: payout.amount,
        currency: String(payout.currency || currency).toUpperCase(),
        status: payout.status,
        destination: payout.destination || params.destination || null,
        arrivalDate: payout.arrival_date ?? null,
      };
    },

    async listCharges({ stripeAccount, limit = 25 } = {}) {
      const safeLimit = Math.min(Math.max(1, Number(limit) || 25), 50);
      const res = await requestStripe(
        "GET",
        `/charges?limit=${safeLimit}&expand[]=data.balance_transaction`,
        { stripeAccount },
      );
      const items = Array.isArray(res.data) ? res.data : [];
      return items.map((ch) => {
        const bt = ch.balance_transaction && typeof ch.balance_transaction === "object"
          ? ch.balance_transaction
          : null;
        return {
          id: ch.id,
          amountCents: Number(ch.amount || 0),
          amountRefundedCents: Number(ch.amount_refunded || 0),
          feeCents: bt ? Number(bt.fee || 0) : 0,
          netCents: bt ? Number(bt.net || 0) : Math.max(0, Number(ch.amount || 0) - Number(ch.amount_refunded || 0)),
          currency: String(ch.currency || "eur").toUpperCase(),
          status: String(ch.status || "pending"),
          paid: Boolean(ch.paid),
          refunded: Boolean(ch.refunded),
          description: typeof ch.description === "string" && ch.description.trim()
            ? ch.description.trim().slice(0, 80)
            : "Stripe charge",
          paymentMethodType: String(ch.payment_method_details?.type || "card"),
          createdEpochSeconds: Number(ch.created || 0),
        };
      });
    },

    async listPayouts({ stripeAccount, limit = 20 } = {}) {
      const safeLimit = Math.min(Math.max(1, Number(limit) || 20), 50);
      const res = await requestStripe("GET", `/payouts?limit=${safeLimit}`, { stripeAccount });
      const items = Array.isArray(res.data) ? res.data : [];
      return items.map((p) => ({
        id: p.id,
        amountCents: Number(p.amount || 0),
        currency: String(p.currency || "eur").toUpperCase(),
        status: String(p.status || "pending"),
        arrivalDateEpochSeconds: Number(p.arrival_date || 0),
        createdEpochSeconds: Number(p.created || 0),
        description: typeof p.description === "string" && p.description.trim()
          ? p.description.trim().slice(0, 80)
          : "Stripe payout",
      }));
    },

    async listBalanceTransactions({ stripeAccount, limit = 40 } = {}) {
      const safeLimit = Math.min(Math.max(1, Number(limit) || 40), 100);
      const res = await requestStripe("GET", `/balance_transactions?limit=${safeLimit}`, { stripeAccount });
      const items = Array.isArray(res.data) ? res.data : [];
      return items.map((bt) => ({
        id: bt.id,
        type: String(bt.type || "charge"),
        amountCents: Number(bt.amount || 0),
        feeCents: Number(bt.fee || 0),
        netCents: Number(bt.net || 0),
        currency: String(bt.currency || "eur").toUpperCase(),
        status: String(bt.status || "available"),
        createdEpochSeconds: Number(bt.created || 0),
      }));
    },

    async listExternalAccounts({ stripeAccount, limit = 20 } = {}) {
      if (!stripeAccount) {
        return [];
      }
      const res = await requestStripe(
        "GET",
        `/accounts/${encodeURIComponent(stripeAccount)}/external_accounts?limit=${Math.min(Math.max(1, limit), 50)}`,
      );
      const items = Array.isArray(res.data) ? res.data : [];
      return items.map((acc) => ({
        externalAccountId: acc.id,
        objectType: acc.object || "bank_account",
        institutionName: acc.bank_name || acc.brand || "Stripe Connected Bank",
        last4: String(acc.last4 || "0000").slice(-4),
        routingHint: acc.routing_number ? `•••• ${String(acc.routing_number).slice(-4)}` : acc.country || "STRIPE",
        currency: String(acc.currency || "usd").toUpperCase(),
        defaultForCurrency: Boolean(acc.default_for_currency),
        status: acc.status === "errored" || acc.status === "verification_failed" ? "PENDING" : "VERIFIED",
      }));
    },

    async createExternalAccount({ stripeAccount, externalAccountToken, defaultForCurrency = false }) {
      if (!stripeAccount) {
        throw new StripeGatewayError(
          "Connect a Stripe account or configure STRIPE_DEFAULT_CONNECTED_ACCOUNT_ID to attach tokenized bank accounts (btok_*).",
          400,
          "connected_account_required",
        );
      }
      const acc = await requestStripe(
        "POST",
        `/accounts/${encodeURIComponent(stripeAccount)}/external_accounts`,
        {
          params: {
            external_account: externalAccountToken,
            default_for_currency: defaultForCurrency ? "true" : "false",
          },
        },
      );
      return {
        externalAccountId: acc.id,
        objectType: acc.object || "bank_account",
        institutionName: acc.bank_name || acc.brand || "Stripe Connected Bank",
        last4: String(acc.last4 || "0000").slice(-4),
        routingHint: acc.routing_number ? `•••• ${String(acc.routing_number).slice(-4)}` : acc.country || "STRIPE",
        currency: String(acc.currency || "usd").toUpperCase(),
        defaultForCurrency: Boolean(acc.default_for_currency),
        status: "VERIFIED",
      };
    },

    async createConnectAccount({
      email = null,
      uid,
      businessType = null,
      companyName = null,
      country = null,
      accountHolderName = null,
      defaultCurrency = null,
      idempotencyKey = null,
    } = {}) {
      const params = {
        type: "express",
        "capabilities[transfers][requested]": "true",
        metadata: {
          firebase_uid: uid,
        },
      };
      if (email) {
        params.email = email;
      }
      if (businessType === "individual" || businessType === "company") {
        params.business_type = businessType;
      }
      if (country) {
        params.country = country.toUpperCase();
      }
      if (defaultCurrency) {
        params.default_currency = defaultCurrency.toLowerCase();
      }
      if (businessType === "company" && companyName) {
        params.company = {
          name: companyName.trim(),
        };
      } else if (businessType === "individual" && accountHolderName) {
        const parts = accountHolderName.trim().split(/\s+/).filter(Boolean);
        if (parts.length >= 2) {
          const lastName = parts[parts.length - 1];
          const firstName = parts.slice(0, -1).join(" ");
          params.individual = {
            first_name: firstName,
            last_name: lastName,
            ...(email ? { email } : {}),
          };
        } else if (parts.length === 1) {
          params.individual = {
            first_name: parts[0],
            ...(email ? { email } : {}),
          };
        }
      }
      const acc = await requestStripe("POST", "/accounts", {
        idempotencyKey,
        params,
      });
      return {
        id: acc.id,
        type: acc.type || "express",
        email: acc.email || email || null,
        businessType: acc.business_type || businessType || null,
        companyName: acc.company?.name || companyName || null,
        country: acc.country || (country ? country.toUpperCase() : null),
        detailsSubmitted: Boolean(acc.details_submitted),
        payoutsEnabled: Boolean(acc.payouts_enabled),
      };
    },

    async retrieveConnectAccount({ stripeAccount }) {
      const acc = await requestStripe("GET", `/accounts/${encodeURIComponent(stripeAccount)}`);
      return {
        id: acc.id,
        type: acc.type || "express",
        email: acc.email || null,
        businessType: acc.business_type || null,
        companyName: acc.company?.name || null,
        country: acc.country || null,
        detailsSubmitted: Boolean(acc.details_submitted),
        payoutsEnabled: Boolean(acc.payouts_enabled),
      };
    },

    async deleteConnectAccount({ stripeAccount }) {
      const res = await requestStripe("DELETE", `/accounts/${encodeURIComponent(stripeAccount)}`);
      return {
        id: res.id || stripeAccount,
        deleted: Boolean(res.deleted),
      };
    },

    async createAccountLink({ stripeAccount, returnUrl, refreshUrl, idempotencyKey = null }) {
      const link = await requestStripe("POST", "/account_links", {
        idempotencyKey,
        params: {
          account: stripeAccount,
          return_url: returnUrl,
          refresh_url: refreshUrl,
          type: "account_onboarding",
        },
      });
      return {
        url: validateStripeHostedUrl(link.url),
        expiresAt: link.expires_at ?? null,
        linkType: "account_onboarding",
      };
    },

    async createLoginLink({ stripeAccount, idempotencyKey = null }) {
      const link = await requestStripe(
        "POST",
        `/accounts/${encodeURIComponent(stripeAccount)}/login_links`,
        {
          idempotencyKey,
          params: {},
        },
      );
      return {
        url: validateStripeHostedUrl(link.url),
        expiresAt: null,
        linkType: "express_login",
      };
    },

    async cancelPayout({ payoutId, stripeAccount }) {
      const payout = await requestStripe("POST", `/payouts/${encodeURIComponent(payoutId)}/cancel`, {
        stripeAccount,
      });
      return {
        id: payout.id,
        status: payout.status,
      };
    },

    async retrievePayout({ payoutId, stripeAccount }) {
      const payout = await requestStripe("GET", `/payouts/${encodeURIComponent(payoutId)}`, {
        stripeAccount,
      });
      return {
        id: payout.id,
        amountCents: payout.amount,
        currency: String(payout.currency || "usd").toUpperCase(),
        status: payout.status,
      };
    },

    verifyWebhookSignature(rawBody, signatureHeader, toleranceSeconds = 300) {
      if (!webhookSecret) {
        throw new StripeGatewayError("Webhook signing secret is not configured.", 503, "webhook_unconfigured");
      }
      if (typeof signatureHeader !== "string" || !signatureHeader) {
        throw new StripeGatewayError("Missing Stripe-Signature header.", 400, "invalid_signature");
      }

      const items = Object.fromEntries(
        signatureHeader.split(",").map((part) => {
          const idx = part.indexOf("=");
          return idx > 0 ? [part.slice(0, idx).trim(), part.slice(idx + 1).trim()] : ["", ""];
        }),
      );
      const timestamp = Number.parseInt(items.t, 10);
      const sigV1 = items.v1;
      if (!Number.isFinite(timestamp) || !sigV1) {
        throw new StripeGatewayError("Malformed Stripe-Signature header.", 400, "invalid_signature");
      }

      const ageSeconds = Math.abs(Math.floor(Date.now() / 1000) - timestamp);
      if (ageSeconds > toleranceSeconds) {
        throw new StripeGatewayError("Stripe webhook timestamp outside tolerance window.", 400, "stale_signature");
      }

      const signedPayload = `${timestamp}.${rawBody}`;
      const expectedHex = crypto
        .createHmac("sha256", webhookSecret)
        .update(signedPayload, "utf8")
        .digest("hex");

      const expectedBuf = Buffer.from(expectedHex, "hex");
      const receivedBuf = Buffer.from(sigV1, "hex");
      if (expectedBuf.length !== receivedBuf.length || !crypto.timingSafeEqual(expectedBuf, receivedBuf)) {
        throw new StripeGatewayError("Invalid Stripe webhook signature.", 400, "invalid_signature");
      }

      try {
        const parsed = JSON.parse(rawBody);
        if (!parsed || typeof parsed !== "object" || Array.isArray(parsed)) {
          throw new StripeGatewayError("Webhook payload must be a JSON object.", 400, "invalid_payload");
        }
        return parsed;
      } catch (err) {
        if (err instanceof StripeGatewayError) throw err;
        throw new StripeGatewayError("Malformed Stripe webhook JSON payload.", 400, "invalid_payload");
      }
    },

    isWebhookConfigured() {
      return Boolean(webhookSecret);
    },
  };
}
