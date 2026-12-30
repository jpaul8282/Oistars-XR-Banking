import crypto from "node:crypto";

const SAFE_ID_REGEX = /^[a-zA-Z0-9_-]{1,128}$/;

function assertSafeId(value, label) {
  const s = typeof value === "string" ? value.trim() : "";
  if (!SAFE_ID_REGEX.test(s)) {
    throw new Error(`Invalid ${label}: must be 1-128 safe characters.`);
  }
  return s;
}

function hashDocKey(raw) {
  return crypto.createHash("sha256").update(String(raw)).digest("hex").slice(0, 48);
}

function utcDayKey(ts = Date.now()) {
  return new Date(ts).toISOString().slice(0, 10);
}

export function toFirestoreValue(value) {
  if (value === null || value === undefined) return { nullValue: null };
  if (typeof value === "boolean") return { booleanValue: value };
  if (typeof value === "number") {
    if (Number.isInteger(value)) return { integerValue: String(value) };
    return { doubleValue: value };
  }
  if (typeof value === "string") return { stringValue: value };
  if (Array.isArray(value)) {
    return { arrayValue: { values: value.map(toFirestoreValue) } };
  }
  if (typeof value === "object") {
    const fields = {};
    for (const [k, v] of Object.entries(value)) {
      if (v !== undefined) fields[k] = toFirestoreValue(v);
    }
    return { mapValue: { fields } };
  }
  return { stringValue: String(value) };
}

export function fromFirestoreValue(value) {
  if (!value || typeof value !== "object") return null;
  if ("nullValue" in value) return null;
  if ("booleanValue" in value) return Boolean(value.booleanValue);
  if ("integerValue" in value) return Number.parseInt(value.integerValue, 10);
  if ("doubleValue" in value) return Number(value.doubleValue);
  if ("stringValue" in value) return String(value.stringValue);
  if ("timestampValue" in value) return String(value.timestampValue);
  if ("arrayValue" in value) {
    return (value.arrayValue?.values || []).map(fromFirestoreValue);
  }
  if ("mapValue" in value) {
    const out = {};
    for (const [k, v] of Object.entries(value.mapValue?.fields || {})) {
      out[k] = fromFirestoreValue(v);
    }
    return out;
  }
  return null;
}

export function toFirestoreFields(obj) {
  const fields = {};
  for (const [k, v] of Object.entries(obj || {})) {
    if (v !== undefined) fields[k] = toFirestoreValue(v);
  }
  return { fields };
}

export function fromFirestoreDocument(doc) {
  if (!doc || !doc.fields) return null;
  const out = {};
  for (const [k, v] of Object.entries(doc.fields)) {
    out[k] = fromFirestoreValue(v);
  }
  return out;
}

async function defaultMetadataTokenProvider() {
  if (process.env.GOOGLE_CLOUD_ACCESS_TOKEN) {
    return process.env.GOOGLE_CLOUD_ACCESS_TOKEN.trim();
  }
  const resp = await globalThis.fetch(
    "http://metadata.google.internal/computeMetadata/v1/instance/service-accounts/default/token",
    { headers: { "Metadata-Flavor": "Google" } },
  );
  if (!resp.ok) {
    throw new Error(`Unable to obtain GCP access token for Firestore REST adapter (${resp.status}).`);
  }
  const json = await resp.json();
  if (!json?.access_token) {
    throw new Error("Metadata server returned empty access_token.");
  }
  return json.access_token;
}

/**
 * Persistent Firestore REST API v1 adapter implementing the same billing, audit,
 * idempotency, and ING OAuth2 token store interface as `createInMemoryBillingStore`.
 *
 * Server-only records live under `users/{uid}/private_billing/...`,
 * `private_payout_index/...`, and `private_ing_oauth_states/...`, which are denied
 * to client SDKs in `firestore.rules`.
 */
export function createFirestoreBillingStore({
  projectId,
  databaseId = "(default)",
  defaultDailyLimitCents = 5_000_000,
  fetchImpl = globalThis.fetch,
  accessTokenProvider = defaultMetadataTokenProvider,
} = {}) {
  if (!projectId) {
    throw new Error("projectId is required for Firestore billing store.");
  }
  const baseUrl = `https://firestore.googleapis.com/v1/projects/${encodeURIComponent(projectId)}/databases/${encodeURIComponent(databaseId)}/documents`;

  let cachedToken = null;
  let cachedTokenExpiresMs = 0;

  async function authHeader() {
    if (cachedToken && Date.now() < cachedTokenExpiresMs) {
      return `Bearer ${cachedToken}`;
    }
    const token = await accessTokenProvider();
    cachedToken = token;
    cachedTokenExpiresMs = Date.now() + 4 * 60_000;
    return `Bearer ${token}`;
  }

  async function fsRequest(method, relativePath, body = null) {
    const tokenHeader = await authHeader();
    const url = `${baseUrl}${relativePath}`;
    const res = await fetchImpl(url, {
      method,
      headers: {
        Authorization: tokenHeader,
        "Content-Type": "application/json",
        Accept: "application/json",
      },
      body: body !== null ? JSON.stringify(body) : undefined,
    });
    if (res.status === 404 && method === "GET") return null;
    if (res.status === 404 && method === "DELETE") return null;
    const raw = await res.text();
    let json = null;
    if (raw) {
      try {
        json = JSON.parse(raw);
      } catch {
        json = null;
      }
    }
    if (!res.ok) {
      const msg = json?.error?.message || `Firestore REST ${method} failed (${res.status}).`;
      throw new Error(msg);
    }
    return json;
  }

  async function getDoc(docPath) {
    const doc = await fsRequest("GET", `/${docPath}`);
    return fromFirestoreDocument(doc);
  }

  async function setDoc(docPath, data) {
    const doc = await fsRequest("PATCH", `/${docPath}`, toFirestoreFields(data));
    return fromFirestoreDocument(doc) || data;
  }

  async function deleteDoc(docPath) {
    await fsRequest("DELETE", `/${docPath}`);
  }

  async function listPrivateBillingByType(uid, recordType) {
    const safeUid = assertSafeId(uid, "uid");
    const response = await fsRequest("POST", `/users/${safeUid}:runQuery`, {
      structuredQuery: {
        from: [{ collectionId: "private_billing" }],
        where: {
          fieldFilter: {
            field: { fieldPath: "recordType" },
            op: "EQUAL",
            value: { stringValue: recordType },
          },
        },
      },
    });
    if (!Array.isArray(response)) return [];
    const results = [];
    for (const entry of response) {
      const doc = fromFirestoreDocument(entry?.document);
      if (doc) results.push(doc);
    }
    return results;
  }

  return {
    adapterName: "firestore",

    async getUserDailyLimitCents(uid) {
      const safeUid = assertSafeId(uid, "uid");
      const profile = await getDoc(`users/${safeUid}/private_billing/profile`);
      return typeof profile?.dailyPayoutLimitCents === "number"
        ? profile.dailyPayoutLimitCents
        : defaultDailyLimitCents;
    },

    async setUserDailyLimitCents(uid, limitCents) {
      const safeUid = assertSafeId(uid, "uid");
      const existing = (await getDoc(`users/${safeUid}/private_billing/profile`)) || {};
      await setDoc(`users/${safeUid}/private_billing/profile`, {
        ...existing,
        recordType: "profile",
        uid: safeUid,
        dailyPayoutLimitCents: limitCents,
        updatedAtMs: Date.now(),
      });
    },

    async getConnectedAccountId(uid) {
      const safeUid = assertSafeId(uid, "uid");
      const profile = await getDoc(`users/${safeUid}/private_billing/profile`);
      return profile?.connectedAccountId || null;
    },

    async setConnectedAccountId(uid, accountId) {
      const safeUid = assertSafeId(uid, "uid");
      const existing = (await getDoc(`users/${safeUid}/private_billing/profile`)) || {};
      const previousAccountId = existing?.connectedAccountId;
      if (previousAccountId && previousAccountId !== accountId && SAFE_ID_REGEX.test(previousAccountId)) {
        await deleteDoc(`private_stripe_account_index/${previousAccountId}`);
      }
      await setDoc(`users/${safeUid}/private_billing/profile`, {
        ...existing,
        recordType: "profile",
        uid: safeUid,
        connectedAccountId: accountId,
        updatedAtMs: Date.now(),
      });
      if (accountId && SAFE_ID_REGEX.test(accountId)) {
        await setDoc(`private_stripe_account_index/${accountId}`, {
          uid: safeUid,
          connectedAccountId: accountId,
          updatedAtMs: Date.now(),
        });
      }
    },

    async deleteConnectedAccountId(uid) {
      const safeUid = assertSafeId(uid, "uid");
      const existing = (await getDoc(`users/${safeUid}/private_billing/profile`)) || {};
      const previousAccountId = existing?.connectedAccountId;
      if (previousAccountId && SAFE_ID_REGEX.test(previousAccountId)) {
        await deleteDoc(`private_stripe_account_index/${previousAccountId}`);
      }
      await setDoc(`users/${safeUid}/private_billing/profile`, {
        ...existing,
        recordType: "profile",
        uid: safeUid,
        connectedAccountId: null,
        updatedAtMs: Date.now(),
      });
    },

    async getUserIdByConnectedAccountId(accountId) {
      if (!accountId || typeof accountId !== "string" || !SAFE_ID_REGEX.test(accountId.trim())) {
        return null;
      }
      const doc = await getDoc(`private_stripe_account_index/${accountId.trim()}`);
      return doc?.uid || null;
    },

    async verifyDestinationOwnership(uid, destinationId) {
      const safeUid = assertSafeId(uid, "uid");
      const safeDestId = assertSafeId(destinationId, "destinationId");
      return getDoc(`users/${safeUid}/private_billing/dest_${safeDestId}`);
    },

    async registerDestination(uid, destinationId, metadata = {}) {
      const safeUid = assertSafeId(uid, "uid");
      const safeDestId = assertSafeId(destinationId, "destinationId");
      const record = {
        id: safeDestId,
        uid: safeUid,
        recordType: "destination",
        stripeExternalAccountId: metadata.stripeExternalAccountId || null,
        ...metadata,
        updatedAtMs: Date.now(),
      };
      await setDoc(`users/${safeUid}/private_billing/dest_${safeDestId}`, record);
      return record;
    },

    async deleteDestination(uid, destinationId) {
      const safeUid = assertSafeId(uid, "uid");
      const safeDestId = assertSafeId(destinationId, "destinationId");
      await deleteDoc(`users/${safeUid}/private_billing/dest_${safeDestId}`);
    },

    async listDestinations(uid) {
      return listPrivateBillingByType(uid, "destination");
    },

    async getDailySpentCents(uid, nowMs = Date.now()) {
      const today = utcDayKey(nowMs);
      const payouts = await listPrivateBillingByType(uid, "payout");
      let total = 0;
      for (const payout of payouts) {
        if (
          payout.dayKey === today &&
          payout.status !== "canceled" &&
          payout.status !== "failed"
        ) {
          total += Number(payout.amountCents || 0);
        }
      }
      return total;
    },

    async getIdempotentResponse(uid, operation, idempotencyKey) {
      const safeUid = assertSafeId(uid, "uid");
      const key = hashDocKey(`${operation}:${idempotencyKey}`);
      const doc = await getDoc(`users/${safeUid}/private_billing/idem_${key}`);
      if (!doc || !doc.payloadJson) return null;
      try {
        return JSON.parse(doc.payloadJson);
      } catch {
        return null;
      }
    },

    async saveIdempotentResponse(uid, operation, idempotencyKey, payload) {
      const safeUid = assertSafeId(uid, "uid");
      const key = hashDocKey(`${operation}:${idempotencyKey}`);
      await setDoc(`users/${safeUid}/private_billing/idem_${key}`, {
        recordType: "idempotency",
        operation,
        payloadJson: JSON.stringify(payload),
        createdAtMs: Date.now(),
      });
    },

    async savePayout(record) {
      const safeUid = assertSafeId(record.uid, "uid");
      const safePayoutId = assertSafeId(record.id, "payoutId");
      const stored = {
        ...record,
        id: safePayoutId,
        uid: safeUid,
        recordType: "payout",
        dayKey: record.dayKey || utcDayKey(record.createdAtMs || Date.now()),
        updatedAtMs: Date.now(),
      };
      await setDoc(`users/${safeUid}/private_billing/payout_${safePayoutId}`, stored);
      await setDoc(`private_payout_index/${safePayoutId}`, {
        uid: safeUid,
        payoutId: safePayoutId,
        updatedAtMs: Date.now(),
      });
      return stored;
    },

    async getPayout(payoutId) {
      const safePayoutId = assertSafeId(payoutId, "payoutId");
      const idx = await getDoc(`private_payout_index/${safePayoutId}`);
      if (!idx?.uid) return null;
      return getDoc(`users/${assertSafeId(idx.uid, "uid")}/private_billing/payout_${safePayoutId}`);
    },

    async updatePayoutStatus(payoutId, status, extra = {}) {
      const existing = await this.getPayout(payoutId);
      if (!existing) return null;
      const updated = {
        ...existing,
        ...extra,
        status,
        updatedAtMs: Date.now(),
      };
      await setDoc(
        `users/${assertSafeId(existing.uid, "uid")}/private_billing/payout_${assertSafeId(payoutId, "payoutId")}`,
        updated,
      );
      return updated;
    },

    async appendAuditLog({ uid, action, resourceType, resourceId, status, metadata = {} }) {
      const safeUid = assertSafeId(uid, "uid");
      const id = `aud_${crypto.randomUUID()}`;
      const entry = {
        id,
        uid: safeUid,
        action,
        resourceType,
        resourceId,
        status,
        metadataJson: JSON.stringify(metadata),
        createdAtIso: new Date().toISOString(),
      };
      await setDoc(`users/${safeUid}/audit_logs/${id}`, entry);
      return { ...entry, metadata };
    },

    async getAuditLogsForUser(uid) {
      const safeUid = assertSafeId(uid, "uid");
      const res = await fsRequest("GET", `/users/${safeUid}/audit_logs`);
      const docs = Array.isArray(res?.documents) ? res.documents : [];
      return docs.map((d) => {
        const parsed = fromFirestoreDocument(d);
        let metadata = {};
        if (parsed?.metadataJson) {
          try {
            metadata = JSON.parse(parsed.metadataJson);
          } catch {
            metadata = {};
          }
        }
        return { ...parsed, metadata };
      });
    },

    async saveOAuthState(uid, state, metadata = {}) {
      const safeUid = assertSafeId(uid, "uid");
      const stateHash = hashDocKey(state);
      const record = {
        uid: safeUid,
        stateHash,
        redirectUri: metadata.redirectUri || "",
        scope: metadata.scope || "",
        expiresAtMs: metadata.expiresAtMs || Date.now() + 10 * 60_000,
        createdAtMs: Date.now(),
      };
      await setDoc(`private_ing_oauth_states/${stateHash}`, record);
      return record;
    },

    async consumeOAuthState(uid, state) {
      if (!state || typeof state !== "string") return null;
      const safeUid = assertSafeId(uid, "uid");
      const stateHash = hashDocKey(state);
      const existing = await getDoc(`private_ing_oauth_states/${stateHash}`);
      if (!existing) return null;
      if (existing.uid !== safeUid) return null;
      await deleteDoc(`private_ing_oauth_states/${stateHash}`);
      if (Number(existing.expiresAtMs || 0) < Date.now()) {
        return null;
      }
      return existing;
    },

    async getIngTokenSet(uid) {
      const safeUid = assertSafeId(uid, "uid");
      return getDoc(`users/${safeUid}/private_billing/ing_tokens`);
    },

    async saveIngTokenSet(uid, tokenSet) {
      const safeUid = assertSafeId(uid, "uid");
      const record = {
        recordType: "ing_tokens",
        uid: safeUid,
        accessToken: tokenSet.accessToken,
        refreshToken: tokenSet.refreshToken || null,
        tokenType: tokenSet.tokenType || "Bearer",
        scope: tokenSet.scope || "",
        expiresAtMs: Number(tokenSet.expiresAtMs || 0),
        updatedAtMs: Date.now(),
      };
      await setDoc(`users/${safeUid}/private_billing/ing_tokens`, record);
      return record;
    },

    async deleteIngTokenSet(uid) {
      const safeUid = assertSafeId(uid, "uid");
      await deleteDoc(`users/${safeUid}/private_billing/ing_tokens`);
    },

    async getWebhookEvent(eventId) {
      if (!eventId || typeof eventId !== "string") return null;
      const key = hashDocKey(eventId.trim());
      return getDoc(`private_webhook_events/${key}`);
    },

    async saveWebhookEvent(record) {
      if (!record?.id) {
        throw new Error("Webhook event id is required.");
      }
      const key = hashDocKey(record.id);
      const existing = await getDoc(`private_webhook_events/${key}`);
      if (existing) {
        return { event: existing, duplicate: true };
      }
      const stored = {
        ...record,
        recordType: "webhook_event",
        receivedAtMs: record.receivedAtMs || Date.now(),
        receivedAtIso: record.receivedAtIso || new Date().toISOString(),
      };
      await setDoc(`private_webhook_events/${key}`, stored);
      if (record.uid && SAFE_ID_REGEX.test(record.uid)) {
        await setDoc(`users/${record.uid}/private_billing/wh_${key}`, stored);
      }
      return { event: stored, duplicate: false };
    },

    async listWebhookEvents(uid, { limit = 30, resourceType = null, connectedAccountId = null } = {}) {
      const safeLimit = Math.min(Math.max(1, Number(limit) || 30), 100);
      const docs = await listPrivateBillingByType(uid, "webhook_event");
      const filtered = docs.filter((ev) => {
        if (resourceType && ev.resourceType !== resourceType) return false;
        if (connectedAccountId && ev.connectedAccountId && ev.connectedAccountId !== connectedAccountId && ev.uid !== uid) {
          return false;
        }
        return true;
      });
      filtered.sort((a, b) => Number(b.receivedAtMs || 0) - Number(a.receivedAtMs || 0));
      return filtered.slice(0, safeLimit);
    },
  };
}
