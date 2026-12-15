# Oistars XR — Spatial Banking & OpenXR Treasury

[![SF-XR OpenXR](https://img.shields.io/badge/SF--XR-OpenXR%203D%20Cockpit-00E5FF?style=for-the-badge&logo=android&logoColor=white)](#sf-badges--documentation)
[![SF-BIO Biometric](https://img.shields.io/badge/SF--BIO-BiometricPrompt%20Strong-10B981?style=for-the-badge&logo=materialdesignicons&logoColor=white)](#sf-badges--documentation)
[![SF-AES Encrypted Cache](https://img.shields.io/badge/SF--AES-Keystore%20AES--256--GCM-F59E0B?style=for-the-badge&logo=letsencrypt&logoColor=white)](#sf-badges--documentation)
[![SF-TLS Pinned Gateway](https://img.shields.io/badge/SF--TLS-Cert%20Pinned%20HTTPS-8B5CF6?style=for-the-badge&logo=cloudflare&logoColor=white)](#sf-badges--documentation)
[![SF-AEGIS Shield](https://img.shields.io/badge/SF--AEGIS-Security%20Shield-F43F5E?style=for-the-badge&logo=shield&logoColor=white)](#aegis-security-layer)
[![SF-R8 Shrunk Release](https://img.shields.io/badge/SF--R8-Minify%20%26%20Shrink-38BDF8?style=for-the-badge&logo=gradle&logoColor=white)](#proguard-rules--documentation)

**Oistars XR** (`com.aistudio.oistarsxr.qxvkmt`) is a Jetpack Compose, Material Design 3, and Android XR / OpenXR spatial treasury and payout management application. It brings modular banking blocks, orbital payout destinations, real-time transaction telemetry beams, `BiometricPrompt` hardware security, encrypted offline caching, and an authenticated Stripe billing gateway into an adaptive 2D + 3D spatial workspace.

---

## Table of Contents

1. [Google Play Store Content & Images](#google-play-store-content--images)
2. [Users Manual](#users-manual)
3. [SF Badges & Documentation](#sf-badges--documentation)
4. [AEGIS Security Layer](#aegis-security-layer)
5. [Symbols & Iconography Guide](#symbols--iconography-guide)
6. [ProGuard / R8 Rules & Documentation](#proguard--r8-rules--documentation)
7. [Account Settings & Profile Avatar Upload](#account-settings--profile-avatar-upload)
8. [Client Library & API Reference](#client-library--api-reference)
9. [Build, Test & Security Verification](#build-test--security-verification)

---

## Google Play Store Content & Images

### Store Listing Metadata

| Field | Value | Policy Constraint |
| --- | --- | --- |
| **App Title** | `Oistars XR` | `10 / 30` chars, no emojis/buzzwords |
| **Application ID** | `com.aistudio.oistarsxr.qxvkmt` | Immutable release package ID |
| **Short Description** | `3D OpenXR spatial banking blocks, payout rails, ledger & biometric security.` | `76 / 80` chars |
| **Category** | Finance / Productivity | Compliant non-lending treasury UI |
| **SDK Targets** | `minSdk 24` · `targetSdk 36` · `compileSdk 36.1` | Edge-to-edge + Predictive Back |
| **Cloud Backup** | `android:allowBackup="false"` | Sensitive data excluded from backup |

### Full Store Description Copy

> Manage multi-currency treasury blocks, linked payout destinations, and live cashflow telemetry inside a tactile 3D OpenXR cockpit built with Jetpack Compose.
>
> - **Interactive 3D Spatial Vault**: Orbit modular banking blocks (`Treasury`, `Operating`, `Payout Reserve`, `Yield`, `Escrow`), inspect orbital payout rails, and watch live quadratic transaction flow pulses between accounts.
> - **Full Space OpenXR Multitasking**: On Android XR devices, expand seamlessly into a 3-panel Full Space workspace showing Spatial Payout Rails, the 3D Treasury Vault, and Live Ledger side-by-side with floating Orbiters.
> - **Biometric Vault Protection**: Unlock sensitive financial data and confirm outgoing payouts, pending settlements, and daily limit changes using Android's hardware-backed `BiometricPrompt`.
> - **Encrypted Local Cache & Zero-Trust Cloud Sync**: Signed in via Google Credential Manager with strict owner-only Firestore security rules and Android Keystore AES-256-GCM local receipt encryption.

### Play Store Visual Assets

#### Feature Graphic (`16:9` — `docs/play_store/feature_graphic.jpg`)
![Oistars XR Play Store Feature Graphic](docs/play_store/feature_graphic.jpg)

#### Store Icon & Showcase Previews
| Play Store Icon (`1:1`) | 3D Spatial Vault (`9:16`) | Biometric Security (`9:16`) |
| :---: | :---: | :---: |
| <img src="docs/play_store/store_icon.jpg" width="220" alt="Oistars XR Store Icon" /> | <img src="docs/play_store/showcase_spatial_vault.jpg" width="220" alt="3D Spatial Vault Showcase" /> | <img src="docs/play_store/showcase_biometric_security.jpg" width="220" alt="Biometric Security Showcase" /> |

### Data Safety & Permissions Summary
- **Zero Storage Permissions**: Uses the zero-permission Android Photo Picker (`ActivityResultContracts.PickVisualMedia`) for custom profile avatars (`READ_MEDIA_IMAGES` and `READ_EXTERNAL_STORAGE` are never requested).
- **Declared Permissions**: `INTERNET`, `ACCESS_NETWORK_STATE`, and `USE_BIOMETRIC` (`android/hardware/fingerprint` optional via standard `BiometricManager`).
- **Sensitive Input Guardrails**: Client-side `SensitiveInputValidator` blocks raw 13–19 digit PANs, full IBANs, and Stripe secret keys (`sk_live_*`, `rk_live_*`, `whsec_*`) from being written into notes or payout labels.

---

## Users Manual

### 1. Signing In & Unlocking the Vault
1. Launch **Oistars XR** and tap **Sign in with Google** (powered by Jetpack `CredentialManager` with `GetSignInWithGoogleOption`).
2. When **Biometric Vault Protection** is enabled, Android `BiometricPrompt` prompts for fingerprint/face (`BIOMETRIC_STRONG`) or device PIN/pattern (`DEVICE_CREDENTIAL`) before revealing balances, payout rails, or transactions.
3. Tap **Unlock Vault with Biometrics** to retry at any time, or **Sign Out** to purge encrypted local caches for the active account.

### 2. Navigating the 3D Spatial Dashboard
- **Orbit Camera**: Drag anywhere across the `SpatialBankingCanvas` to rotate yaw and pitch in 3D space; tap the **Reset 3D Camera** crosshair button in the top-right HUD to recenter.
- **Layer Filters**: Switch between **All 3D**, **Blocks**, **Cashflow**, and **Payout Rails** chips along the bottom overlay to isolate specific 3D telemetry layers.
- **Inspect Nodes**: Tap any 3D treasury cube to inspect its balance, type, and depth (`dp`), or tap any outer orbital rail node to inspect its institution, masked last-4 digits, and settlement ETA.
- **OpenXR Full Space**: On supported XR devices, tap the top-bar XR icon to enter Full Space (`Subspace` 3-panel layout: *Spatial Payout Rails* + *3D Treasury Vault with Bottom Orbiter* + *Live Activity & Rails*).

### 3. Managing Banking Blocks
- Tap **Starter Vault** when starting from an empty vault to provision balanced `Treasury Core`, `Operating Float`, and `Payout Reserve` blocks.
- Tap **New Block** (or **Configure** in the selected block banner) to customize block name, category (`TREASURY`, `OPERATING`, `PAYOUT_RESERVE`, `YIELD`, `ESCROW`), allocated cap, accent color, and 3D `Z`-depth (`0–400 dp`), or lock a block (`BlockStatus.LOCKED`) to prevent edits/transfers.

### 4. Payout Destinations & Executing Transactions
- Open the **Payouts** tab to link external settlement endpoints (`ACH`, `WIRE`, `SEPA`, `INSTANT_CARD`, `XR_LEDGER`) with masked `accountLast4` and optional `routingHint`, or star a rail as your primary destination.
- Use **Deposit**, **Payout**, or **Transfer** buttons to record movements atomically against block balances.
- Outgoing **Payouts**, **Billing Settlements**, settling/canceling **Pending** payouts, and saving **Account Settings** trigger an explicit **Biometric Confirmation Gate** when device biometrics are enrolled.

### 5. Reconciling & Searching the Ledger
- Open the **History** tab to search by reference code (`OBX-xxxxx`), title, block name, or destination, and filter by transaction type.
- Tap any ledger card to open **Transaction Details**, update its memo note, reconcile status with the authenticated Stripe backend (**Reconcile Status**), or settle/cancel a `PENDING` payout.

---

## SF Badges & Documentation

**SF (Spatial Finance) Badges** communicate active runtime security, encryption, and OpenXR capabilities inside `ProfileSettingsScreen` (`SfStatusBadge`) and repository status headers:

| Badge Code | UI Label States | Component & Check | Security / Runtime Meaning |
| --- | --- | --- | --- |
| **`SF-XR`** | `OpenXR Full` / `XR Ready` | `LocalSpatialCapabilities.current.isSpatialUiEnabled` | Indicates whether the 3-panel OpenXR `Subspace` + `Orbiter` environment or adaptive 2D mode is active. |
| **`SF-BIO`** | `Bio Active` / `Device Lock` | `BiometricAuthManager.checkCapability(context)` + `profile.biometricGateEnabled` | Confirms hardware-backed `BIOMETRIC_STRONG` / `DEVICE_CREDENTIAL` protection on vault open and sensitive actions. |
| **`SF-AES`** | `AES-256-GCM` | `KeystoreCryptoManager` + `OistarsLocalDatabase` (Room v2) | Local payout audit receipts cached in Room are encrypted with a non-exportable 256-bit AES-GCM key in `AndroidKeyStore`. |
| **`SF-TLS`** | `Pinned TLS` / `HTTPS 1.3` | `BillingBackendClient.isCertificatePinningActive()` | Indicates TLS 1.3 enforcement (`cleartextTrafficPermitted="false"` in release) and active SHA-256 `CertificatePinner` rotation pins. |
| **`SF-AEGIS`** | `90–100/100` (`FORTRESS` / `GUARDED`) | `AegisSecurityLayer.assessDeviceIntegrity(...)` | Live AEGIS security posture score across biometric hardware lock, `allowBackup=false`, DLP shielding, Keystore AES-GCM, and TLS pinning. |
| **`SF-R8`** | `Minify & Shrink` | `app/build.gradle.kts` (`release` buildType) | Verifies R8 code shrinking, resource shrinking, and release `Log.v`/`Log.d` removal. |

---

## AEGIS Security Layer

**AEGIS** (Adaptive Executive Guard & Intelligence Security) provides deterministic, defense-in-depth runtime protection across both the Android client and the Node.js Stripe billing gateway without collecting PII or transmitting sensitive payloads:

### 1. Client-Side Shield (`app/src/main/java/com/example/security/AegisSecurityLayer.kt`)
- **Device Integrity Posture (`assessDeviceIntegrity`)**: Continuously scores (`0–100`, `AEGIS FORTRESS` / `GUARDED` / `ELEVATED`) across five controls: Biometric Hardware Gate, Cloud Backup Isolation (`allowBackup=false`), DLP & Credential Shield, Hardware Keystore AES-256-GCM, and Gateway Transport Pinning. Surfaced live as an `AEGIS xx/100` pill in the Spatial Vault hero card and a full checklist card in **Account Settings**.
- **Transaction Risk & Velocity Evaluation (`evaluateTransaction`)**:
  - **`BLOCK`**: Rejects raw PANs, full IBANs, Stripe secret keys (`sk_live_*`, `rk_live_*`, `whsec_*`), `<script>`/`javascript:`/unencrypted `http://` URLs, transfers targeting `LOCKED` banking blocks, and 24-hour outflows exceeding `dailyPayoutLimitCents` (enforced in both `OistarsApp` and `OistarsRepository.executeFinancialTransaction`).
  - **`CHALLENGE`**: Triggers mandatory `BiometricPrompt` step-up authentication with the live risk score when payouts cross `>= 75%` of the daily cap, when `>= 3` outgoing payouts occur within 5 minutes, or when settling to an unverified rail.
  - **`ALLOW`**: Permits verified low-risk deposits and intra-vault operations.
- **Tamper-Evident Audit Chain (`recordVerdict`)**: Computes a rolling SHA-256 chain hash over each sanitized verdict (`MAX_AUDIT_EVENTS = 25`) and displays truncated chain proofs in **Account Settings** without ever storing credentials or PANs.

### 2. Backend Middleware (`backend/aegisGuard.mjs` & `backend/server.mjs`)
- **Deep Payload Inspection**: Recursively rejects prototype-pollution keys (`__proto__`, `constructor`, `prototype`), raw PAN/IBAN/Stripe secret leaks (`AEGIS_DLP_VIOLATION`), and script/insecure-HTTP injections (`AEGIS_UNSAFE_PAYLOAD`) across authenticated gateway requests.
- **Per-UID Rate & Burst Throttling**: Caps authenticated API calls at `60 req/min` and payout creations at `6 payouts / 5 min` (`HTTP 429` with `AEGIS_VELOCITY_EXCEEDED`), attaching `aegisRiskScore` to `/api/v1/payment-intents` and `/api/v1/payouts` responses and audit logs.

---

## Symbols & Iconography Guide

### 1. Material Symbols Used Across Navigation & Actions

| Symbol (`Icons.*`) | Context | Meaning / Accessibility Purpose |
| --- | --- | --- |
| `Icons.Rounded.ViewInAr` | Top App Bar, XR HUD, OpenXR Settings | Switches between Home Space and Full Space XR; identifies spatial mode. |
| `Icons.Rounded.Layers` / `Icons.Outlined.Layers` | Navigation Bar / Rail & Empty Vault | Represents the 3D Spatial Vault and modular Banking Blocks. |
| `Icons.Rounded.AccountBalance` / `Outlined` | Navigation & Destination Cards | Represents linked external banking and payout destination rails. |
| `Icons.AutoMirrored.Rounded.ReceiptLong` | Navigation & Ledger Empty State | RTL-aware ledger history icon. |
| `Icons.Rounded.Person` / `Outlined` | Navigation | Account settings and identity profile tab. |
| `Icons.Rounded.Fingerprint` / `Lock` / `Shield` | Biometric Lock & SF Badges | Hardware biometric verification, vault locks, and Credential Manager trust. |
| `Icons.Rounded.VerifiedUser` | Profile Avatar Overlay | Indicates verified Google Sign-In / Credential Manager session. |
| `Icons.Rounded.AddAPhoto` / `DeleteOutline` | Avatar Upload Controls | Launches Android Photo Picker (`PickVisualMedia`) or clears custom avatar. |
| `Icons.Rounded.ArrowDownward` / `ArrowUpward` / `SwapHoriz` | Quick Actions & Ledger Cards | Deposit inflow (`+`), Payout outflow (`-`), and inter-block transfer. |
| `Icons.Rounded.CenterFocusStrong` | 3D Canvas Top-Right HUD | Resets the 3D OpenXR viewport yaw and pitch back to default framing. |
| `Icons.Rounded.Star` / `StarOutline` | Payout Destination Cards | Toggles the primary default payout rail. |

### 2. Spatial Canvas Color & Telemetry Symbols

| Token (`Color.kt` / `SpatialBankingCanvas.kt`) | Hex / Role | Visual Symbol in 3D Viewport |
| --- | --- | --- |
| `ElectricCyan` | `#00E5FF` | Treasury blocks, wireframe grid accents, and Deposit inflow pulse arcs. |
| `VaultGold` | `#F59E0B` | Primary payout rail orbital ring node and `PENDING` dashed telemetry arcs. |
| `EmeraldYield` | `#10B981` | Completed payout arcs and secondary verified destination rail nodes. |
| `VioletEscrow` | `#8B5CF6` | Escrow blocks and `BLOCK_TRANSFER` spatial bridge curves. |
| `CoralAlert` | `#F43F5E` | Alert accents, destructive confirmations, and `CANCELLED` status badges. |

### 3. Compiled Build & ProGuard Symbols
- **`android.nonTransitiveRClass=true`** (`gradle.properties`): Scopes `R.*` symbols strictly to each module for smaller DEX symbol tables.
- **R8 Mapping Output**: Release builds emit obfuscation symbol maps (`mapping.txt`, `seeds.txt`, `usage.txt`) under `app/build/outputs/mapping/release/` for Play Console crash deobfuscation.

---

## ProGuard / R8 Rules & Documentation

Release builds in `app/build.gradle.kts` enforce full shrinking and optimization alongside strict Google Services validation:

```kotlin
buildTypes {
  release {
    isCrunchPngs = false
    isMinifyEnabled = true
    isShrinkResources = true
    proguardFiles(
      getDefaultProguardFile("proguard-android-optimize.txt"),
      "proguard-rules.pro",
    )
    signingConfig = signingConfigs.getByName("release")
  }
}

googleServices { missingGoogleServicesStrategy = MissingGoogleServicesStrategy.ERROR }
```

> Note: `googleServices.missing.passthrough` in `gradle.properties` is disabled so builds fail immediately if `app/google-services.json` is absent.

### `app/proguard-rules.pro` Breakdown

| Rule | Purpose |
| --- | --- |
| `-keepattributes SourceFile,LineNumberTable` + `-renamesourcefileattribute SourceFile` | Preserves stack trace line numbers for crash triage while hiding internal source filenames. |
| `-keep @androidx.annotation.Keep class * { *; }` & `-keepclassmembers class com.example.data.model.**` | Protects Firestore `UserProfile`, `BankingBlock`, `PayoutDestination`, `BankTransaction`, and enum serialization from R8 stripping/renaming. |
| `-keep class * extends androidx.room.RoomDatabase` & `-keep @androidx.room.Entity class *` | Keeps Room generated database `_Impl` classes and `@Entity` schemas intact during release shrinking. |
| `-assumenosideeffects class android.util.Log { v(...); d(...); isLoggable(...); }` | Strips all verbose and debug log calls from release bytecode so sensitive runtime details never leak. |
| `-dontwarn okhttp3.internal.platform.**` / `org.conscrypt.**` / `org.bouncycastle.**` / `org.openjsse.**` | Suppresses benign optional TLS provider warnings in OkHttp 4. |
| `-keepclassmembers class androidx.credentials.** { *; }` | Protects Jetpack Credential Manager reflection hooks in minified builds. |

---

## Account Settings & Profile Avatar Upload

`ProfileSettingsScreen` (`app/src/main/java/com/example/ui/screens/ProfileSettingsScreen.kt`) manages account identity, XR spatial preferences, security policies, and custom avatars:

### Account Settings Controls
- **Account & Treasury Identity**: Editable `Display Name` (`<= 60` chars), `Billing Entity / Organization` (`<= 80` chars), Reporting Currency (`USD`, `EUR`, `GBP`), and **Daily Payout Authorization Limit** slider (`$100 – $100,000` stored as `dailyPayoutLimitCents`).
- **OpenXR & Spatial Workspace**: Selects default spatial mode (`FULL_SPACE`, `HOME_SPACE`, `OPENXR_HYBRID`) and toggles **Spatial Floor Grid**, **Biometric Payout Gate**, **Real-Time Settlement Alerts**, and **Auto-Approve Micro Payouts** (`< $500`).
- **Biometric & Gateway Hardening Card**: Surfaces live `BiometricAuthManager.checkCapability(context)` sensor readiness, `AndroidKeyStore` AES-256-GCM encryption status, `allowBackup=false` guarantee, TLS/Pinning mode, and **Sync Gateway Balance** when `OISTARS_BACKEND_URL` is configured.
- **Biometric Guard on Save**: Modifying limits or security toggles requires `BiometricPrompt` confirmation before persisting to `users/{uid}` in Firestore.

### Profile Avatar Upload Pipeline (`AvatarStorageManager`)
1. User taps **Upload Avatar** / **Change Avatar** (`upload_avatar_button`).
2. `ActivityResultContracts.PickVisualMedia(ImageOnly)` opens the system Android Photo Picker (**no storage permissions required**).
3. `AvatarStorageManager.saveAvatarFromUri(...)` samples bounds safely (`inJustDecodeBounds`), center-crops and scales to `256x256` px, compresses JPEG (`88%`), and writes strictly to app-private `context.filesDir/avatars/<sanitized_uid>.jpg`.
4. `AsyncImage` renders immediately with a versioned cache key; tapping **Reset** deletes the private local file and falls back to the Google Account photo or bundled XR avatar (`img_avatar_default_1796979181506.jpg`).

---

## Client Library & API Reference

### 1. Android Client Libraries (`gradle/libs.versions.toml`)

| Domain | Library / Artifact | Version | Role |
| --- | --- | --- | --- |
| **UI & Spatial XR** | `androidx.compose.material3`, `ui`, `androidx.xr.compose`, `androidx.xr.scenecore`, `androidx.xr.runtime` | Compose BoM `2024.09.00` · XR `1.0.0-rc01` / `1.1.0-alpha03` | Material 3 UI, 3D spatial `Subspace`, `SpatialPanel`, `Orbiter`, and custom 3D Canvas cockpit. |
| **Security & Auth** | `androidx.biometric:biometric`, `androidx.credentials`, `googleid` | Biometric `1.1.0` · Credentials `1.5.0` · GoogleId `1.1.1` | `BiometricPrompt` hardware gating and Google Sign-In via Credential Manager. |
| **Cloud Backend** | `com.google.firebase:firebase-bom` (`firebase-auth`, `firebase-firestore`) | BoM `35.1.0` | Firebase Authentication and user-scoped Firestore real-time snapshots. |
| **Local Encrypted Cache** | `androidx.room:room-runtime`, `room-ktx`, `room-compiler` (KSP) | `2.7.0` | Non-destructive v1→v2 SQLite cache encrypted via `KeystoreCryptoManager`. |
| **Networking & Media** | `com.squareup.okhttp3:okhttp`, `logging-interceptor`, `io.coil-kt:coil-compose` | OkHttp `4.10.0` · Coil `2.7.0` | TLS + certificate-pinned billing client, debug-only redacted logging, and avatar image loading. |

### 2. Internal Billing Client Library (`BillingBackendClient`)

Located at `app/src/main/java/com/example/data/network/BillingBackendClient.kt`:

```kotlin
val client = BillingBackendClient(
  baseUrl = BuildConfig.OISTARS_BACKEND_URL,
  certPinsCsv = BuildConfig.BACKEND_CERT_PIN_SHA256,
  isDebugBuild = BuildConfig.DEBUG,
)
```

| Method | Endpoint | Auth & Security Behavior |
| --- | --- | --- |
| `fetchBillingConfig()` | `GET /api/v1/billing/config` | Attaches Firebase ID token (`Authorization: Bearer <idToken>`). Returns Stripe publishable key & max single-payout limit. |
| `fetchBalance()` | `GET /api/v1/balance` | Fetches server-verified `available` & `pending` balance buckets; caches snapshot locally in Room v2. |
| `createPaymentIntent(...)` | `POST /api/v1/payment-intents` | Sends `Idempotency-Key` header; returns short-lived `clientSecret` & `paymentIntentId` (zero secret keys on device). |
| `createPayout(...)` | `POST /api/v1/payouts` | Enforces `Idempotency-Key`, server-side user ownership, daily limits, and audit log creation. |
| `cancelPayout(payoutId)` | `POST /api/v1/payouts/:id/cancel` | Cancels pending server payout under ownership check. |
| `reconcilePayout(payoutId)` | `POST /api/v1/payouts/:id/reconcile` | Reconciles Stripe payout status back to Firestore & Room cache. |

#### Runtime Secrets Configuration (`.env` / Secrets Panel)
Declare only **client-safe** properties in AI Studio Secrets (never put `sk_live_*`, `rk_live_*`, or `whsec_*` on the client):
```properties
OISTARS_BACKEND_URL=https://billing.your-domain.example
STRIPE_PUBLISHABLE_KEY=pk_live_...
BACKEND_CERT_PIN_SHA256=sha256/PrimaryPinBase64=,sha256/BackupRotationPinBase64=
```

### 3. Authenticated Stripe Backend (`/backend/`)
- Run `npm test` inside `/backend` (`node --test server.test.mjs`) to verify RS256 Firebase ID token verification, ownership enforcement, daily payout caps, idempotency deduplication, audit logging, reconciliation, and Stripe HMAC-SHA256 webhook validation.

---

## Build, Test & Security Verification

```bash
# Run Android unit & Robolectric security/migration tests
./gradlew :app:testDebugUnitTest

# Verify release R8 shrinking & ProGuard rules
./gradlew :app:minifyReleaseWithR8

# Run authenticated backend unit tests
node --test backend/server.test.mjs

# Run Firestore Security Rules tests against local emulator
firebase emulators:exec --only firestore 'FIRESTORE_EMULATOR_HOST="127.0.0.1:8085" node --test firestore.test.js'
```
