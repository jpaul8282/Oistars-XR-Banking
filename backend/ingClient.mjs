import crypto from "node:crypto";

export const ING_SPEC_META = {
  title: "Real-time Account Reporting API",
  version: "8.1.1",
  baseUrl: "https://api.ing.com",
  oauthAuthorizeUrl: "https://api.ing.com/oauth2/authorize",
  oauthTokenUrl: "https://api.ing.com/oauth2/token",
  scopes: ["payment-accounts:balances:view", "payment-accounts:transactions:view"],
};

const UUID_REGEX = /^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$/;
const CURRENCY_REGEX = /^[A-Z]{3}$/;
const DATE_ONLY_REGEX = /^\d{4}-\d{2}-\d{2}$/;
const UTC_ISO_REGEX = /^\d{4}-\d{2}-\d{2}(T\d{2}:\d{2}:\d{2}(\.\d{1,3})?Z)?$/;
const SAFE_TOKEN_EXPIRY_BUFFER_MS = 60_000;

export class IngGatewayError extends Error {
  constructor(message, statusCode = 502, tppMessages = null, headers = {}) {
    super(message);
    this.name = "IngGatewayError";
    this.statusCode = statusCode;
    this.tppMessages = tppMessages;
    this.headers = headers;
  }
}

export function validateIngUuid(raw, label = "accountId") {
  const value = typeof raw === "string" ? raw.trim() : "";
  if (!UUID_REGEX.test(value)) {
    throw new IngGatewayError(`Invalid ${label}: expected UUID format.`, 400);
  }
  return value.toLowerCase();
}

export function validateIngCurrency(raw) {
  if (raw === undefined || raw === null || raw === "") return null;
  const upper = typeof raw === "string" ? raw.trim().toUpperCase() : "";
  if (!CURRENCY_REGEX.test(upper)) {
    throw new IngGatewayError("currency must be a 3-letter ISO 4217 code.", 400);
  }
  return upper;
}

export function validateIngUtcDateTime(raw, name) {
  if (raw === undefined || raw === null || raw === "") return null;
  const value = typeof raw === "string" ? raw.trim() : "";
  if (!UTC_ISO_REGEX.test(value)) {
    throw new IngGatewayError(`${name} must use UTC ISO 8601 format ending in Z.`, 400);
  }
  return value.length === 10 ? `${value}T00:00:00Z` : value;
}

export function validateIngBookDate(raw, format, nowMs = Date.now()) {
  const value = typeof raw === "string" ? raw.trim() : "";
  if (!DATE_ONLY_REGEX.test(value)) {
    throw new IngGatewayError("bookDate must use YYYY-MM-DD format.", 400);
  }
  const parsed = new Date(`${value}T00:00:00Z`);
  if (Number.isNaN(parsed.getTime()) || parsed.toISOString().slice(0, 10) !== value) {
    throw new IngGatewayError("bookDate is not a valid calendar date.", 400);
  }
  const todayUtc = new Date(nowMs);
  todayUtc.setUTCHours(0, 0, 0, 0);
  const maxAllowed = new Date(todayUtc.getTime() + 86_400_000);
  const minAllowed = new Date(todayUtc.getTime());
  if (format === "camt052") {
    minAllowed.setUTCDate(minAllowed.getUTCDate() - 7);
  } else {
    minAllowed.setUTCMonth(minAllowed.getUTCMonth() - 18);
  }
  if (parsed.getTime() > maxAllowed.getTime()) {
    throw new IngGatewayError("bookDate cannot be more than 1 day in the future.", 400);
  }
  if (parsed.getTime() < minAllowed.getTime()) {
    const limit = format === "camt052" ? "7 days" : "18 months";
    throw new IngGatewayError(`${format.toUpperCase()} bookDate cannot be older than ${limit}.`, 400);
  }
  return value;
}

export function validateOAuthRedirectUri(raw) {
  const value = typeof raw === "string" ? raw.trim() : "";
  if (!value) {
    throw new IngGatewayError("redirectUri is required for ING OAuth2 flow.", 400);
  }
  let parsed;
  try {
    parsed = new URL(value);
  } catch {
    throw new IngGatewayError("redirectUri must be a valid URL.", 400);
  }
  const protocol = parsed.protocol.toLowerCase();
  const isLocalDev =
    protocol === "http:" &&
    (parsed.hostname === "localhost" || parsed.hostname === "127.0.0.1");
  const isAppScheme = protocol === "oistarsxr:";
  if (protocol !== "https:" && !isLocalDev && !isAppScheme) {
    throw new IngGatewayError("redirectUri must use https://, oistarsxr://, or localhost.", 400);
  }
  if (parsed.username || parsed.password) {
    throw new IngGatewayError("redirectUri must not include embedded credentials.", 400);
  }
  return parsed.toString();
}

export function computeSha256Digest(body = "") {
  const hash = crypto.createHash("sha256").update(body, "utf8").digest("base64");
  return `SHA-256=${hash}`;
}

export function createDetachedJwsSignature({ privateKeyPem, keyId, payload = "" }) {
  if (!privateKeyPem) return "";
  const headerB64 = Buffer.from(
    JSON.stringify({ alg: "RS256", b64: false, crit: ["b64"], kid: keyId || undefined }),
  ).toString("base64url");
  const signingInput = `${headerB64}.${payload}`;
  const signer = crypto.createSign("RSA-SHA256");
  signer.update(signingInput);
  signer.end();
  const sigB64 = signer.sign(privateKeyPem).toString("base64url");
  return `${headerB64}..${sigB64}`;
}

export function amountToCents(rawAmount) {
  if (rawAmount === null || rawAmount === undefined) return 0;
  const parsed = typeof rawAmount === "number" ? rawAmount : Number.parseFloat(String(rawAmount).trim());
  if (!Number.isFinite(parsed)) return 0;
  return Math.round(parsed * 100);
}

function normalizeRef(raw) {
  if (!raw || typeof raw !== "string") return "";
  return raw.trim().toUpperCase().replace(/^ING-/, "").replace(/[^A-Z0-9]/g, "");
}

const FORWARDED_RESPONSE_HEADERS = [
  "x-request-id",
  "x-ing-response-id",
  "x-jws-signature",
  "x-ing-ais-transaction-validity-period",
  "x-ing-ais-adjusted-datefrom",
  "x-next-page",
  "x-next-bookdate",
  "x-fromdatetime",
  "x-todatetime",
];

function extractForwardedHeaders(headers) {
  const out = {};
  if (!headers || typeof headers.get !== "function") return out;
  for (const name of FORWARDED_RESPONSE_HEADERS) {
    const val = headers.get(name);
    if (val) out[name] = val;
  }
  return out;
}

export function createIngOpenBankingClient({
  baseUrl = ING_SPEC_META.baseUrl,
  oauthAuthorizeUrl = ING_SPEC_META.oauthAuthorizeUrl,
  oauthTokenUrl = ING_SPEC_META.oauthTokenUrl,
  oauthRedirectUri = "",
  clientId = "",
  clientSecret = "",
  accessToken = "",
  jwsSigningPrivateKeyPem = "",
  fetchImpl = globalThis.fetch,
  nowFn = () => Date.now(),
} = {}) {
  const normalizedBaseUrl = String(baseUrl || ING_SPEC_META.baseUrl).trim().replace(/\/+$/, "");
  const normalizedAuthorizeUrl = String(oauthAuthorizeUrl || ING_SPEC_META.oauthAuthorizeUrl).trim();
  const normalizedTokenUrl = String(oauthTokenUrl || ING_SPEC_META.oauthTokenUrl).trim();
  const defaultRedirectUri = String(oauthRedirectUri || "").trim();

  function getMissingRequirements({ hasUserToken = false } = {}) {
    const missing = [];
    if (!clientId) missing.push("ING_CLIENT_ID");
    if (!accessToken && !hasUserToken) missing.push("ING_ACCESS_TOKEN");
    if (!jwsSigningPrivateKeyPem) missing.push("ING_JWS_SIGNING_PRIVATE_KEY_PEM");
    return missing;
  }

  function getMissingOAuthRequirements() {
    const missing = [];
    if (!clientId) missing.push("ING_CLIENT_ID");
    if (!clientSecret) missing.push("ING_CLIENT_SECRET");
    if (!jwsSigningPrivateKeyPem) missing.push("ING_JWS_SIGNING_PRIVATE_KEY_PEM");
    return missing;
  }

  function isConfigured() {
    return getMissingRequirements().length === 0;
  }

  function getSpecStatus() {
    const missingRequirements = getMissingRequirements();
    const missingOAuthRequirements = getMissingOAuthRequirements();
    return {
      ...ING_SPEC_META,
      baseUrl: normalizedBaseUrl,
      oauthAuthorizeUrl: normalizedAuthorizeUrl,
      oauthTokenUrl: normalizedTokenUrl,
      configured: missingRequirements.length === 0,
      oauthConfigured: missingOAuthRequirements.length === 0,
      missingRequirements,
      missingOAuthRequirements,
    };
  }

  function sanitizeOAuthStatus(tokenSet) {
    const missingOAuthRequirements = getMissingOAuthRequirements();
    const now = nowFn();
    const expiresAtMs = Number(tokenSet?.expiresAtMs || 0);
    const hasToken = Boolean(tokenSet?.accessToken);
    const expiresInSeconds = hasToken && expiresAtMs > now ? Math.floor((expiresAtMs - now) / 1000) : 0;
    const scopeStr = String(tokenSet?.scope || "").trim();
    return {
      connected: hasToken && (expiresAtMs === 0 || expiresAtMs > now || Boolean(tokenSet?.refreshToken)),
      hasRefreshToken: Boolean(tokenSet?.refreshToken),
      expiresAtMs: hasToken ? expiresAtMs : null,
      expiresInSeconds: hasToken ? expiresInSeconds : null,
      scopes: scopeStr ? scopeStr.split(/\s+/).filter(Boolean) : ING_SPEC_META.scopes,
      oauthConfigured: missingOAuthRequirements.length === 0,
      missingOAuthRequirements,
      staticTokenConfigured: Boolean(accessToken),
      updatedAtMs: tokenSet?.updatedAtMs || null,
    };
  }

  async function getOAuthStatus({ uid, store } = {}) {
    const tokenSet = uid && store && typeof store.getIngTokenSet === "function"
      ? await store.getIngTokenSet(uid)
      : null;
    return sanitizeOAuthStatus(tokenSet);
  }

  function buildAuthorizationUrl({ state, redirectUri, scope } = {}) {
    const missing = getMissingOAuthRequirements();
    if (!clientId) {
      throw new IngGatewayError(
        `ING OAuth2 is not configured. Missing: ${missing.join(", ")}.`,
        503,
      );
    }
    const safeState = typeof state === "string" ? state.trim() : "";
    if (!safeState || safeState.length < 16) {
      throw new IngGatewayError("Valid CSRF state parameter is required.", 400);
    }
    const validRedirect = validateOAuthRedirectUri(redirectUri || defaultRedirectUri);
    const requestedScope =
      typeof scope === "string" && scope.trim()
        ? scope.trim()
        : ING_SPEC_META.scopes.join(" ");

    const url = new URL(normalizedAuthorizeUrl);
    url.searchParams.set("response_type", "code");
    url.searchParams.set("client_id", clientId);
    url.searchParams.set("redirect_uri", validRedirect);
    url.searchParams.set("scope", requestedScope);
    url.searchParams.set("state", safeState);

    return {
      authorizationUrl: url.toString(),
      state: safeState,
      redirectUri: validRedirect,
      scopes: requestedScope.split(/\s+/).filter(Boolean),
    };
  }

  async function postOAuthTokenForm(formParams) {
    const missing = getMissingOAuthRequirements();
    if (missing.length > 0) {
      throw new IngGatewayError(
        `ING OAuth2 backend is not configured. Missing: ${missing.join(", ")}.`,
        503,
      );
    }
    const bodyString = new URLSearchParams(formParams).toString();
    const requestId = crypto.randomUUID();
    const digest = computeSha256Digest(bodyString);
    const date = new Date(nowFn()).toUTCString();
    const jwsSignature = createDetachedJwsSignature({
      privateKeyPem: jwsSigningPrivateKeyPem,
      keyId: clientId,
      payload: bodyString,
    });

    const response = await fetchImpl(normalizedTokenUrl, {
      method: "POST",
      headers: {
        "Content-Type": "application/x-www-form-urlencoded",
        Accept: "application/json",
        "X-Request-ID": requestId,
        Digest: digest,
        Date: date,
        "X-JWS-Signature": jwsSignature,
      },
      body: bodyString,
    });

    const rawText = await response.text();
    let json = null;
    if (rawText) {
      try {
        json = JSON.parse(rawText);
      } catch {
        json = null;
      }
    }

    if (!response.ok || !json?.access_token) {
      const msg =
        json?.error_description ||
        json?.tppMessages?.[0]?.text ||
        json?.error ||
        `ING OAuth2 token exchange failed (${response.status}).`;
      throw new IngGatewayError(msg, response.ok ? 502 : response.status, json);
    }

    const expiresInSec = Number(json.expires_in || 900);
    return {
      accessToken: String(json.access_token),
      refreshToken: json.refresh_token ? String(json.refresh_token) : null,
      tokenType: String(json.token_type || "Bearer"),
      scope: String(json.scope || ING_SPEC_META.scopes.join(" ")),
      expiresAtMs: nowFn() + Math.max(60, expiresInSec) * 1000,
    };
  }

  async function exchangeAuthorizationCode({ code, redirectUri } = {}) {
    const cleanCode = typeof code === "string" ? code.trim() : "";
    if (!cleanCode || cleanCode.length < 4 || cleanCode.length > 1024) {
      throw new IngGatewayError("Valid authorization code is required.", 400);
    }
    const validRedirect = validateOAuthRedirectUri(redirectUri || defaultRedirectUri);
    return postOAuthTokenForm({
      grant_type: "authorization_code",
      code: cleanCode,
      redirect_uri: validRedirect,
      client_id: clientId,
      client_secret: clientSecret,
    });
  }

  async function refreshAccessToken({ refreshToken } = {}) {
    const cleanRefresh = typeof refreshToken === "string" ? refreshToken.trim() : "";
    if (!cleanRefresh) {
      throw new IngGatewayError("No refresh token available. Reconnect ING account.", 401);
    }
    const refreshed = await postOAuthTokenForm({
      grant_type: "refresh_token",
      refresh_token: cleanRefresh,
      client_id: clientId,
      client_secret: clientSecret,
    });
    return {
      ...refreshed,
      refreshToken: refreshed.refreshToken || cleanRefresh,
    };
  }

  async function resolveUserTokenSet(uid, store, { forceRefresh = false } = {}) {
    const hasStore = Boolean(uid && store && typeof store.getIngTokenSet === "function");
    if (!hasStore) {
      return { token: accessToken || "", fromUserStore: false, tokenSet: null };
    }
    const tokenSet = await store.getIngTokenSet(uid);
    if (!tokenSet?.accessToken) {
      return { token: accessToken || "", fromUserStore: false, tokenSet: null };
    }
    const needsRefresh =
      forceRefresh ||
      (Number(tokenSet.expiresAtMs || 0) > 0 &&
        Number(tokenSet.expiresAtMs) - SAFE_TOKEN_EXPIRY_BUFFER_MS <= nowFn());
    if (needsRefresh && tokenSet.refreshToken) {
      const refreshed = await refreshAccessToken({ refreshToken: tokenSet.refreshToken });
      await store.saveIngTokenSet(uid, refreshed);
      return { token: refreshed.accessToken, fromUserStore: true, tokenSet: refreshed };
    }
    return { token: tokenSet.accessToken, fromUserStore: true, tokenSet };
  }

  async function requestIngGet(path, searchParams = {}, context = {}, _didRetryRefresh = false) {
    const { uid, store } = context || {};
    const resolved = await resolveUserTokenSet(uid, store);
    const missing = getMissingRequirements({ hasUserToken: Boolean(resolved.token) });
    if (missing.length > 0) {
      throw new IngGatewayError(
        `ING Open Banking backend is not configured. Missing: ${missing.join(", ")}.`,
        503,
        {
          tppMessages: [
            {
              code: "SERVICE_UNAVAILABLE",
              category: "ERROR",
              text: `Server missing ING credentials: ${missing.join(", ")}`,
            },
          ],
        },
      );
    }

    const url = new URL(`${normalizedBaseUrl}${path}`);
    for (const [k, v] of Object.entries(searchParams)) {
      if (v !== undefined && v !== null && v !== "") {
        url.searchParams.set(k, String(v));
      }
    }

    const requestId = crypto.randomUUID();
    const digest = computeSha256Digest("");
    const date = new Date(nowFn()).toUTCString();
    const jwsSignature = createDetachedJwsSignature({
      privateKeyPem: jwsSigningPrivateKeyPem,
      keyId: clientId,
      payload: "",
    });

    const response = await fetchImpl(url.toString(), {
      method: "GET",
      headers: {
        Authorization: `Bearer ${resolved.token}`,
        Accept: "application/json",
        "Content-Type": "application/json",
        "X-Request-ID": requestId,
        Digest: digest,
        Date: date,
        "X-JWS-Signature": jwsSignature,
      },
    });

    if (
      response.status === 401 &&
      !_didRetryRefresh &&
      resolved.fromUserStore &&
      resolved.tokenSet?.refreshToken
    ) {
      await resolveUserTokenSet(uid, store, { forceRefresh: true });
      return requestIngGet(path, searchParams, context, true);
    }

    const forwardHeaders = extractForwardedHeaders(response.headers);
    if (response.status === 204) {
      return { status: 204, body: null, headers: forwardHeaders };
    }

    const rawText = await response.text();
    let json = null;
    if (rawText) {
      try {
        json = JSON.parse(rawText);
      } catch {
        json = null;
      }
    }

    if (!response.ok) {
      const msg =
        json?.tppMessages?.[0]?.text ||
        json?.tppMessages?.[0]?.code ||
        `ING API request failed (${response.status}).`;
      throw new IngGatewayError(msg, response.status, json, forwardHeaders);
    }

    return { status: response.status, body: json ?? {}, headers: forwardHeaders };
  }

  async function reconcileAccount({
    uid,
    store,
    accountId,
    currency,
    fromDateTime,
    toDateTime,
    ledgerEntries = [],
  } = {}) {
    const validId = validateIngUuid(accountId);
    const validCurrency = validateIngCurrency(currency);
    const ctx = { uid, store };

    const [balRes, txRes] = await Promise.all([
      requestIngGet(`/v2/openbanking/accounts/${validId}/balances`, {
        currency: validCurrency || undefined,
      }, ctx),
      requestIngGet(`/v3/openbanking/accounts/${validId}/transactions/standard`, {
        fromDateTime: validateIngUtcDateTime(fromDateTime, "fromDateTime") || undefined,
        toDateTime: validateIngUtcDateTime(toDateTime, "toDateTime") || undefined,
        currency: validCurrency || undefined,
        limit: 250,
      }, ctx),
    ]);

    const balances = Array.isArray(balRes.body?.balances) ? balRes.body.balances : [];
    const preferredBalance =
      balances.find((b) => b.balanceType === "closingBooked") ||
      balances.find((b) => b.balanceType === "interimBooked") ||
      balances.find((b) => b.balanceType === "interimAvailable") ||
      balances[0] ||
      null;
    const bookedBalanceCents = preferredBalance ? amountToCents(preferredBalance.balanceAmount?.amount) : null;
    const resolvedCurrency =
      validCurrency ||
      preferredBalance?.balanceAmount?.currency ||
      balRes.body?.account?.currency ||
      "EUR";

    const txRoot = txRes.body?.transactions || {};
    const ingTxs = [
      ...(Array.isArray(txRoot.booked) ? txRoot.booked : []),
      ...(Array.isArray(txRoot.pending) ? txRoot.pending : []),
    ];

    const availableLedger = ledgerEntries.map((entry, idx) => ({
      idx,
      matched: false,
      ref: normalizeRef(entry.referenceCode),
      remoteId: normalizeRef(entry.remotePayoutId),
      amountCents: Math.abs(Math.trunc(Number(entry.amountCents || 0))),
      signedCents:
        entry.txType === "DEPOSIT"
          ? Math.abs(Math.trunc(Number(entry.amountCents || 0)))
          : -Math.abs(Math.trunc(Number(entry.amountCents || 0))),
      currency: String(entry.currency || resolvedCurrency).toUpperCase(),
    }));

    let matchedCount = 0;
    let unmatchedIngCount = 0;
    let ingNetCents = 0;

    for (const tx of ingTxs) {
      const txSignedCents = amountToCents(tx.transactionAmount?.amount);
      const txAbsCents = Math.abs(txSignedCents);
      const txCurrency = String(tx.transactionAmount?.currency || resolvedCurrency).toUpperCase();
      ingNetCents += txSignedCents;

      const txRef = normalizeRef(tx.endToEndId);
      const txIdNorm = normalizeRef(tx.transactionId);

      // 1) Exact reference / ID match first
      let match = availableLedger.find(
        (l) =>
          !l.matched &&
          ((txIdNorm && (l.ref === txIdNorm || l.remoteId === txIdNorm)) ||
            (txRef && txRef !== "NOTPROVIDED" && (l.ref === txRef || l.remoteId === txRef))),
      );

      // 2) Fallback: exact currency + amount match
      if (!match) {
        match = availableLedger.find(
          (l) => !l.matched && l.currency === txCurrency && l.amountCents === txAbsCents,
        );
      }

      if (match) {
        match.matched = true;
        matchedCount += 1;
      } else {
        unmatchedIngCount += 1;
      }
    }

    const unmatchedLedgerCount = availableLedger.filter((l) => !l.matched).length;
    const ledgerNetCents = availableLedger.reduce((sum, l) => sum + l.signedCents, 0);
    const discrepancyCents = ingNetCents - ledgerNetCents;

    return {
      accountId: validId,
      currency: resolvedCurrency,
      bookedBalanceCents,
      balanceType: preferredBalance?.balanceType || null,
      matchedCount,
      unmatchedIngCount,
      unmatchedLedgerCount,
      totalIngTransactions: ingTxs.length,
      totalLedgerEntries: availableLedger.length,
      ingNetCents,
      ledgerNetCents,
      discrepancyCents,
      lastSyncedAtIso: new Date(nowFn()).toISOString(),
    };
  }

  return {
    isConfigured,
    getSpecStatus,
    getOAuthStatus,
    sanitizeOAuthStatus,
    buildAuthorizationUrl,
    exchangeAuthorizationCode,
    refreshAccessToken,
    reconcileAccount,
    listAccounts: (ctx) => requestIngGet("/v2/openbanking/accounts", {}, ctx),
    getAccountBalances: (accountId, { balanceTypes, currency } = {}, ctx) =>
      requestIngGet(
        `/v2/openbanking/accounts/${validateIngUuid(accountId)}/balances`,
        {
          balanceTypes: balanceTypes || undefined,
          currency: validateIngCurrency(currency) || undefined,
        },
        ctx,
      ),
    getTransactionsStandard: (accountId, { fromDateTime, toDateTime, currency, limit, next } = {}, ctx) =>
      requestIngGet(
        `/v3/openbanking/accounts/${validateIngUuid(accountId)}/transactions/standard`,
        {
          fromDateTime: validateIngUtcDateTime(fromDateTime, "fromDateTime") || undefined,
          toDateTime: validateIngUtcDateTime(toDateTime, "toDateTime") || undefined,
          currency: validateIngCurrency(currency) || undefined,
          limit: limit || undefined,
          next: next || undefined,
        },
        ctx,
      ),
    getTransactionsExtended: (accountId, { fromDateTime, toDateTime, currency, limit, next } = {}, ctx) =>
      requestIngGet(
        `/v3/openbanking/accounts/${validateIngUuid(accountId)}/transactions/extended`,
        {
          fromDateTime: validateIngUtcDateTime(fromDateTime, "fromDateTime") || undefined,
          toDateTime: validateIngUtcDateTime(toDateTime, "toDateTime") || undefined,
          currency: validateIngCurrency(currency) || undefined,
          limit: limit || undefined,
          next: next || undefined,
        },
        ctx,
      ),
    getCardTransactions: (accountId, { fromDateTime, toDateTime, limit, next } = {}, ctx) =>
      requestIngGet(
        `/v2/openbanking/card-accounts/${validateIngUuid(accountId)}/transactions`,
        {
          fromDateTime: validateIngUtcDateTime(fromDateTime, "fromDateTime") || undefined,
          toDateTime: validateIngUtcDateTime(toDateTime, "toDateTime") || undefined,
          limit: limit || undefined,
          next: next || undefined,
        },
        ctx,
      ),
    getStatementMessages: (accountId, format, { bookDate, fromDateTime, toDateTime, currency, limit, next } = {}, ctx) => {
      const normalizedFormat = format === "camt053" ? "camt053" : "camt052";
      const validBookDate = validateIngBookDate(bookDate, normalizedFormat, nowFn());
      return requestIngGet(
        `/v1/openbanking/accounts/${validateIngUuid(accountId)}/statement-messages/${normalizedFormat}`,
        {
          bookDate: validBookDate,
          fromDateTime:
            normalizedFormat === "camt052"
              ? validateIngUtcDateTime(fromDateTime, "fromDateTime") || undefined
              : undefined,
          toDateTime:
            normalizedFormat === "camt052"
              ? validateIngUtcDateTime(toDateTime, "toDateTime") || undefined
              : undefined,
          currency: validateIngCurrency(currency) || undefined,
          limit: limit || undefined,
          next: next || undefined,
        },
        ctx,
      );
    },
  };
}
