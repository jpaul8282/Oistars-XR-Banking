export class AegisGuardError extends Error {
  constructor(message, statusCode = 400, code = "AEGIS_POLICY_BLOCK") {
    super(message);
    this.name = "AegisGuardError";
    this.statusCode = statusCode;
    this.code = code;
  }
}

const PAN_PATTERN = /(?:\d[ -]*?){13,19}/;
const IBAN_PATTERN = /\b[A-Z]{2}\d{2}[A-Z0-9]{11,30}\b/;
const SECRET_PATTERN = /\b(?:sk|rk|whsec)_(?:live|test)_[A-Za-z0-9]+\b/;
const SCRIPT_OR_INSECURE_URL_PATTERN =
  /<\s*script|javascript:|data:text\/html|\bon\w+\s*=|http:\/\/(?!localhost|127\.0\.0\.1)/i;

function scanValueForThreats(value, path = "payload") {
  if (typeof value === "string") {
    const trimmed = value.trim();
    const upper = trimmed.toUpperCase();
    if (PAN_PATTERN.test(trimmed) || IBAN_PATTERN.test(upper) || SECRET_PATTERN.test(trimmed)) {
      throw new AegisGuardError(
        `AEGIS DLP blocked sensitive PAN, IBAN, or secret token in ${path}.`,
        400,
        "AEGIS_DLP_BLOCK",
      );
    }
    if (SCRIPT_OR_INSECURE_URL_PATTERN.test(trimmed)) {
      throw new AegisGuardError(
        `AEGIS blocked unsafe script or insecure HTTP reference in ${path}.`,
        400,
        "AEGIS_INJECTION_BLOCK",
      );
    }
    return;
  }
  if (Array.isArray(value)) {
    for (let i = 0; i < value.length; i += 1) {
      scanValueForThreats(value[i], `${path}[${i}]`);
    }
    return;
  }
  if (value && typeof value === "object") {
    for (const [k, v] of Object.entries(value)) {
      if (k === "__proto__" || k === "constructor" || k === "prototype") {
        throw new AegisGuardError(
          `AEGIS rejected forbidden object key "${k}".`,
          400,
          "AEGIS_PROTOTYPE_GUARD",
        );
      }
      scanValueForThreats(v, `${path}.${k}`);
    }
  }
}

export function createAegisBackendGuard({
  maxRequestsPerMinute = 60,
  maxPayoutsPerFiveMinutes = 6,
  nowProvider = () => Date.now(),
} = {}) {
  const requestBuckets = new Map();
  const payoutBuckets = new Map();

  function pruneAndPush(map, key, windowMs, limit, errorMessage) {
    const now = nowProvider();
    const cutoff = now - windowMs;
    const recent = (map.get(key) || []).filter((ts) => ts > cutoff);
    if (recent.length >= limit) {
      map.set(key, recent);
      throw new AegisGuardError(errorMessage, 429, "AEGIS_VELOCITY_LIMIT");
    }
    recent.push(now);
    map.set(key, recent);
    return recent.length;
  }

  return {
    inspectRequest({ uid, action, body }) {
      pruneAndPush(
        requestBuckets,
        uid,
        60_000,
        maxRequestsPerMinute,
        "AEGIS rate guard: too many billing gateway requests per minute.",
      );

      if (body !== undefined) {
        scanValueForThreats(body);
      }

      let recentPayouts = 0;
      if (action === "CREATE_PAYOUT") {
        recentPayouts = pruneAndPush(
          payoutBuckets,
          uid,
          5 * 60_000,
          maxPayoutsPerFiveMinutes,
          "AEGIS velocity guard: payout burst limit exceeded. Wait briefly before retrying.",
        );
      }

      return {
        verdict: "ALLOW",
        recentPayoutCount: recentPayouts,
      };
    },

    scoreFinancialAction({ amountCents, dailyLimitCents, spentTodayCents = 0, recentPayoutCount = 0 }) {
      let riskScore = 5;
      const reasons = [];

      if (dailyLimitCents > 0 && spentTodayCents + amountCents >= dailyLimitCents * 0.8) {
        riskScore += 35;
        reasons.push("approaching_daily_cap");
      }
      if (recentPayoutCount >= 3) {
        riskScore += 25;
        reasons.push("elevated_payout_velocity");
      }
      if (amountCents >= 500_000) {
        riskScore += 20;
        reasons.push("high_value_settlement");
      }

      return {
        verdict: riskScore >= 50 ? "STEP_UP_MONITORED" : "ALLOW",
        riskScore: Math.min(100, riskScore),
        reasons,
      };
    },
  };
}
