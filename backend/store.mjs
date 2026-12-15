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

  function utcDayKey(ts = Date.now()) {
    return new Date(ts).toISOString().slice(0, 10);
  }

  return {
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
      connectedAccounts.set(uid, accountId);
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
  };
}
