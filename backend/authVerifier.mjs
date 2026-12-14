import crypto from "node:crypto";

const GOOGLE_CERTS_URL =
  "https://www.googleapis.com/robot/v1/metadata/x509/securetoken@system.gserviceaccount.com";

function base64UrlDecode(segment) {
  const padded = segment.replace(/-/g, "+").replace(/_/g, "/") +
    "=".repeat((4 - (segment.length % 4)) % 4);
  return Buffer.from(padded, "base64");
}

function parseJsonSegment(segment, label) {
  try {
    return JSON.parse(base64UrlDecode(segment).toString("utf8"));
  } catch {
    throw new AuthError(`Invalid JWT ${label} encoding.`);
  }
}

export class AuthError extends Error {
  constructor(message, statusCode = 401) {
    super(message);
    this.name = "AuthError";
    this.statusCode = statusCode;
  }
}

/**
 * Verifies Firebase Auth ID tokens cryptographically using Google's RS256 public X.509 certificates.
 * Supports dependency-injected key providers for deterministic unit testing.
 */
export function createFirebaseTokenVerifier({
  projectId,
  fetchImpl = globalThis.fetch,
  nowSeconds = () => Math.floor(Date.now() / 1000),
} = {}) {
  if (!projectId) {
    throw new Error("FIREBASE_PROJECT_ID is required for Firebase ID token verification.");
  }

  let cachedCerts = null;
  let cacheExpiresAtMs = 0;

  async function getPublicCerts() {
    const nowMs = nowSeconds() * 1000;
    if (cachedCerts && nowMs < cacheExpiresAtMs) {
      return cachedCerts;
    }
    const response = await fetchImpl(GOOGLE_CERTS_URL, { method: "GET" });
    if (!response.ok) {
      throw new AuthError("Unable to fetch Firebase public signing certificates.", 503);
    }
    const cacheControl = response.headers.get("cache-control") || "";
    const maxAgeMatch = cacheControl.match(/max-age=(\d+)/i);
    const maxAgeSeconds = maxAgeMatch ? Number.parseInt(maxAgeMatch[1], 10) : 3600;
    cachedCerts = await response.json();
    cacheExpiresAtMs = nowMs + Math.max(60, maxAgeSeconds) * 1000;
    return cachedCerts;
  }

  return async function verifyIdToken(authorizationHeader) {
    if (typeof authorizationHeader !== "string" || !authorizationHeader.startsWith("Bearer ")) {
      throw new AuthError("Missing or malformed Bearer Firebase ID token.");
    }
    const idToken = authorizationHeader.slice("Bearer ".length).trim();
    if (!idToken) {
      throw new AuthError("Empty Firebase ID token.");
    }

    const parts = idToken.split(".");
    if (parts.length !== 3) {
      throw new AuthError("Invalid JWT structure.");
    }

    const [encodedHeader, encodedPayload, encodedSignature] = parts;
    const header = parseJsonSegment(encodedHeader, "header");
    const payload = parseJsonSegment(encodedPayload, "payload");

    if (header.alg !== "RS256" || typeof header.kid !== "string" || !header.kid) {
      throw new AuthError("Unsupported Firebase token algorithm or missing key ID.");
    }

    const certs = await getPublicCerts();
    const pemCert = certs[header.kid];
    if (!pemCert) {
      throw new AuthError("Unknown Firebase signing key ID.");
    }

    const verifier = crypto.createVerify("RSA-SHA256");
    verifier.update(`${encodedHeader}.${encodedPayload}`);
    verifier.end();
    const signatureValid = verifier.verify(pemCert, base64UrlDecode(encodedSignature));
    if (!signatureValid) {
      throw new AuthError("Invalid Firebase ID token signature.");
    }

    const now = nowSeconds();
    const expectedIssuer = `https://securetoken.google.com/${projectId}`;
    if (payload.iss !== expectedIssuer) {
      throw new AuthError("Invalid Firebase token issuer.");
    }
    if (payload.aud !== projectId) {
      throw new AuthError("Invalid Firebase token audience.");
    }
    if (typeof payload.exp !== "number" || payload.exp <= now) {
      throw new AuthError("Firebase ID token has expired.");
    }
    if (typeof payload.iat !== "number" || payload.iat > now + 300) {
      throw new AuthError("Firebase ID token issued-at claim is invalid.");
    }
    if (typeof payload.auth_time !== "number" || payload.auth_time > now + 300) {
      throw new AuthError("Firebase ID token auth_time claim is invalid.");
    }
    if (typeof payload.sub !== "string" || !payload.sub || payload.sub.length > 128) {
      throw new AuthError("Firebase ID token subject (uid) is missing or invalid.");
    }

    return {
      uid: payload.sub,
      email: typeof payload.email === "string" ? payload.email : null,
      emailVerified: Boolean(payload.email_verified),
    };
  };
}
