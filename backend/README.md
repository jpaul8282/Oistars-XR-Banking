# Oistars XR Authenticated Billing Backend

This lightweight Node.js service holds all Stripe secret credentials (`STRIPE_SECRET_KEY`, `STRIPE_WEBHOOK_SECRET`, and connected-account IDs) strictly on the server and exposes authenticated endpoints for the Oistars XR Android app:

- `GET /api/v1/billing/config` — Returns only the Stripe publishable key and server payout cap.
- `GET /api/v1/balance` — Reads available/pending balances for the authenticated user.
- `POST /api/v1/payment-intents` — Creates a Stripe `PaymentIntent` and returns only its short-lived `clientSecret` and `publishableKey`.
- `POST /api/v1/payouts` — Enforces single-payout and daily payout limits, requires `Idempotency-Key`, verifies destination ownership, records an audit log, and creates the Stripe payout.
- `POST /api/v1/payouts/:payoutId/cancel` — Verifies ownership and cancels a pending payout.
- `POST /api/v1/payouts/:payoutId/reconcile` — Reconciles Stripe payout status server-side.
- `POST /api/v1/stripe/connect/redirect` — Provisions/opens a Stripe Connect account (supports `company` + `companyName` and `replaceExistingAccount` to replace an old connected account).
- `POST /api/v1/stripe/connect/disconnect` — Disconnects/removes the user's old Stripe Connect account and clears old Stripe payout destinations.
- `GET /api/v1/stripe/analytics` — Reads live Stripe balance, charges, refunds, processing fees, and net revenue.
- `GET /api/v1/stripe/webhook-events` — Returns the authenticated user's synced live charge and payout webhook events for the XR cockpit (`?limit=30&type=charge|payout`).
- `POST /api/v1/webhooks/stripe` — Verifies `Stripe-Signature` HMAC-SHA256 headers, deduplicates by `event.id`, reconciles payout statuses, and persists normalized live charge/payout events.
- `POST /api/v1/webhooks/stripe/charges` — Dedicated receiver accepting only HMAC-verified `charge.*` events.
- `POST /api/v1/webhooks/stripe/payouts` — Dedicated receiver accepting only HMAC-verified `payout.*` events.

## Running Locally & Testing

```bash
cd backend
npm test
```

## Connecting Android Client

Set only public configuration in AI Studio Secrets (or `.env` locally — never commit `.env` or secret keys):

- `OISTARS_BACKEND_URL=https://your-backend-host`
- `STRIPE_PUBLISHABLE_KEY=pk_live_...`
- `BACKEND_CERT_PIN_SHA256=sha256/primaryPin=,sha256/backupPin=`
