import crypto from "node:crypto";

/**
 * In-memory / pluggable server state store for ownership verification, payout limits,
 * idempotency deduplication, audit logging, and status reconciliation.
 * In production Cloud Run / Cloud Functions, inject a Firestore Admin-backed adapter
 * implementing the same interface.
 */
export function createInMemoryBillingStore({ defaultDailyLimitCents = 5_000_000 } = {}) {
  const userProfiles = new Map();
  const destinations = new Map();
  const connectedAccounts = new Map();
  const payouts = new Map();
  const idempotencyRecords = new Map();
  const auditLogs = [];
  const oauthStates = new Map();
  const ingTokens = new Map();
  const connectedAccountOwners = new Map();
  const webhookEvents = new Map();

  function utcDayKey(ts = Date.now()) {
    return new Date(ts).toISOString().slice(0, 10);
  }

  return {
    adapterName: "memory",

    async getUserDailyLimitCents(uid) {
      return userProfiles.get(uid)?.dailyPayoutLimitCents ?? defaultDailyLimitCents;
    },

    async setUserDailyLimitCents(uid, limitCents) {
      const existing = userProfiles.get(uid) || {};
      userProfiles.set(uid, { ...existing, dailyPayoutLimitCents: limitCents });
    },

    async getConnectedAccountId(uid) {
      return connectedAccounts.get(uid) || null;
    },

    async setConnectedAccountId(uid, accountId) {
      const previous = connectedAccounts.get(uid);
      if (previous && connectedAccountOwners.get(previous) === uid) {
        connectedAccountOwners.delete(previous);
      }
      connectedAccounts.set(uid, accountId);
      if (accountId) {
        connectedAccountOwners.set(accountId, uid);
      }
    },

    async deleteConnectedAccountId(uid) {
      const previous = connectedAccounts.get(uid);
      if (previous && connectedAccountOwners.get(previous) === uid) {
        connectedAccountOwners.delete(previous);
      }
      connectedAccounts.delete(uid);
    },

    async getUserIdByConnectedAccountId(accountId) {
      if (!accountId || typeof accountId !== "string") return null;
      return connectedAccountOwners.get(accountId.trim()) || null;
    },

    async verifyDestinationOwnership(uid, destinationId) {
      const key = `${uid}:${destinationId}`;
      if (destinations.size === 0 && !destinations.has(key)) {
        // When paired with Firestore client IDs not pre-seeded in memory, require explicit registration
        // or Firestore-backed verification in production.
        return destinations.get(key) || null;
      }
      return destinations.get(key) || null;
    },

    async registerDestination(uid, destinationId, metadata = {}) {
      const record = {
        id: destinationId,
        uid,
        stripeExternalAccountId: metadata.stripeExternalAccountId || null,
        ...metadata,
        updatedAtMs: Date.now(),
      };
      destinations.set(`${uid}:${destinationId}`, record);
      return record;
    },

    async deleteDestination(uid, destinationId) {
      destinations.delete(`${uid}:${destinationId}`);
    },

    async listDestinations(uid) {
      const items = [];
      for (const entry of destinations.values()) {
        if (entry.uid === uid) {
          items.push(entry);
        }
      }
      return items;
    },

    async getDailySpentCents(uid, nowMs = Date.now()) {
      const today = utcDayKey(nowMs);
      let total = 0;
      for (const payout of payouts.values()) {
        if (
          payout.uid === uid &&
          payout.dayKey === today &&
          payout.status !== "canceled" &&
          payout.status !== "failed"
        ) {
          total += payout.amountCents;
        }
      }
      return total;
    },

    async getIdempotentResponse(uid, operation, idempotencyKey) {
      return idempotencyRecords.get(`${uid}:${operation}:${idempotencyKey}`) || null;
    },

    async saveIdempotentResponse(uid, operation, idempotencyKey, payload) {
      idempotencyRecords.set(`${uid}:${operation}:${idempotencyKey}`, payload);
    },

    async savePayout(record) {
      const stored = {
        ...record,
        dayKey: record.dayKey || utcDayKey(record.createdAtMs || Date.now()),
        updatedAtMs: Date.now(),
      };
      payouts.set(record.id, stored);
      return stored;
    },

    async getPayout(payoutId) {
      return payouts.get(payoutId) || null;
    },

    async updatePayoutStatus(payoutId, status, extra = {}) {
      const existing = payouts.get(payoutId);
      if (!existing) return null;
      const updated = {
        ...existing,
        ...extra,
        status,
        updatedAtMs: Date.now(),
      };
      payouts.set(payoutId, updated);
      return updated;
    },

    async appendAuditLog({ uid, action, resourceType, resourceId, status, metadata = {} }) {
      const entry = {
        id: `aud_${crypto.randomUUID()}`,
        uid,
        action,
        resourceType,
        resourceId,
        status,
        metadata,
        createdAtIso: new Date().toISOString(),
      };
      auditLogs.push(entry);
      return entry;
    },

    getAuditLogsForUser(uid) {
      return auditLogs.filter((entry) => entry.uid === uid);
    },

    async saveOAuthState(uid, state, metadata = {}) {
      const record = {
        uid,
        state,
        redirectUri: metadata.redirectUri || "",
        scope: metadata.scope || "",
        expiresAtMs: metadata.expiresAtMs || Date.now() + 10 * 60_000,
        createdAtMs: Date.now(),
      };
      oauthStates.set(state, record);
      return record;
    },

    async consumeOAuthState(uid, state) {
      if (!state || typeof state !== "string") return null;
      const existing = oauthStates.get(state);
      if (!existing || existing.uid !== uid) return null;
      oauthStates.delete(state);
      if (existing.expiresAtMs < Date.now()) return null;
      return existing;
    },

    async getIngTokenSet(uid) {
      return ingTokens.get(uid) || null;
    },

    async saveIngTokenSet(uid, tokenSet) {
      const record = {
        uid,
        accessToken: tokenSet.accessToken,
        refreshToken: tokenSet.refreshToken || null,
        tokenType: tokenSet.tokenType || "Bearer",
        scope: tokenSet.scope || "",
        expiresAtMs: Number(tokenSet.expiresAtMs || 0),
        updatedAtMs: Date.now(),
      };
      ingTokens.set(uid, record);
      return record;
    },

    async deleteIngTokenSet(uid) {
      ingTokens.delete(uid);
    },

    async getWebhookEvent(eventId) {
      if (!eventId || typeof eventId !== "string") return null;
      return webhookEvents.get(eventId.trim()) || null;
    },

    async saveWebhookEvent(record) {
      if (!record?.id) {
        throw new Error("Webhook event id is required.");
      }
      const existing = webhookEvents.get(record.id);
      if (existing) {
        return { event: existing, duplicate: true };
      }
      const stored = {
        ...record,
        receivedAtMs: record.receivedAtMs || Date.now(),
        receivedAtIso: record.receivedAtIso || new Date().toISOString(),
      };
      webhookEvents.set(record.id, stored);
      // Bound in-memory cache to the latest 500 events
      if (webhookEvents.size > 500) {
        const oldestKey = webhookEvents.keys().next().value;
        webhookEvents.delete(oldestKey);
      }
      return { event: stored, duplicate: false };
    },

    async listWebhookEvents(uid, { limit = 30, resourceType = null, connectedAccountId = null } = {}) {
      const safeLimit = Math.min(Math.max(1, Number(limit) || 30), 100);
      const items = [];
      for (const ev of webhookEvents.values()) {
        const ownedByUser = ev.uid === uid;
        const matchesAccount = Boolean(
          connectedAccountId && ev.connectedAccountId && ev.connectedAccountId === connectedAccountId,
        );
        if (!ownedByUser && !matchesAccount) continue;
        if (resourceType && ev.resourceType !== resourceType) continue;
        items.push(ev);
      }
      items.sort((a, b) => Number(b.receivedAtMs || 0) - Number(a.receivedAtMs || 0));
      return items.slice(0, safeLimit);
    },
  };
}
