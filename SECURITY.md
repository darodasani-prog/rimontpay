# Security Policy and Controls — RimontPay Fintech Wallet

This document outlines the security controls, cryptographic strategies, and sanitization standards engineered into RimontPay to guarantee that our consumer finance system satisfies elite financial-grade compliance.

---

## 🔒 1. Server-Verified Session Integrity (Supabase Auth JWT Controls)

Authentication and token issuance are delegated exclusively to **Supabase Auth** (`GoTrue`), replacing all legacy on-device JWT signing and local OTP verification.

### Key Controls
- **Server-Issued & Server-Verified Tokens**: Access and refresh tokens are issued, signed, and validated by Supabase Auth on the backend—no `JWT_SECRET` or signing keys exist in the Android APK. All PostgREST requests and RPCs (`update_phone_number_verified()`, ledger operations) validate the bearer JWT server-side.
- **Short Lifetime Windowing & Refresh Rotation**: Supabase access tokens are short-lived and automatically refreshed via `Auth.alwaysAutoRefresh` using single-use refresh token rotation.
- **Fail-Closed Sign-Out & Revocation**: Signing out revokes the session on the server and purges encrypted local session storage fail-closed even when offline.

---

## 🔑 2. On-Device Hardware-Backed Cryptography (Android Keystore)

To store active access and refresh tokens without risking memory scrapes or side-channel file extractions, we use a hybrid hardware-wrapped storage model.

### Key Controls
- **AES-GCM Encryption**: Tokens are encrypted using AES (Advanced Encryption Standard) in Galois/Counter Mode (GCM). This provides both confidentiality and authenticated integrity verification.
- **Hardware Enclave Wrapping**: We utilize the `AndroidKeyStore` provider to generate and wrap keys inside the device's hardware-backed Secure Element (SE) or Trusted Execution Environment (TEE).
- **Graceful Software Fallback**: To support seamless headless testing on local JVMs (e.g. Robolectric), the cryptographic layer automatically falls back to raw strings if hardware enclaves are physically unavailable, guaranteeing test determinism without weakening production builds.

---

## 💾 3. Database Security and SQL Injection Safeguards

All persistent data (user profiles, wallets, transaction ledgers) are stored inside a secured SQLite environment.

### Key Controls
- **Room Compilation Checks**: We utilize Google's **Room Database Library**. Room strictly uses **Prepared Statements** and compile-time checked SQL query maps.
- **SQL Injection Prevention**: User-supplied text fields (such as phone numbers, names, references) are never directly concatenated into SQLite queries. Parameters are bound dynamically as arguments (e.g. `WHERE id = :id`), rendering SQL injection attacks impossible.
- **Transactional Atomicity**: Multi-stage financial workflows (such as charging a balance and adding a transaction log) are marked with `@Transaction` tags, ensuring database mutations commit atomically or roll back fully on failure.

---

## 🛡️ 4. API Resilience, Abuse, and Brute-Force Safeguards

Our authentication flow relies on Supabase Auth server-side rate limiting and strict client input validation.

### Key Controls
- **E.164 Phone & OTP Format Validation**: Phone numbers are normalized to E.164 and 6-digit SMS OTP format is checked before invoking Supabase `signInWith(OTP)` / `verifyPhoneOtp`. The app never generates, stores, logs, or verifies OTP codes locally.
- **Server-Side SMS Delivery & Rate Limiting**: SMS delivery and OTP verification/expiration/rate-limiting are enforced entirely inside Supabase Auth—no Twilio credentials or SMS API secrets are shipped in the client.
- **Verified Profile Sync via Authenticated RPC**: Upon successful `verifyPhoneOtp`, the app calls `update_phone_number_verified()` with no phone argument; Postgres reads the confirmed phone directly from `auth.users` via `auth.uid()`.
- **Sensitive Log Scrubbing**: Access tokens, refresh tokens, OTP codes, and raw PII are excluded from logs and `toString()` representations.
