# Architectural Decisions Record (ADR) — RimontPay Fintech Auth Engine

This document details critical architectural, security, and integration decisions made for RimontPay, particularly regarding Phase 1 (Authentication).

---

## 🏛️ ADR 01: Core Phone Authentication & OTP Delivery Mechanism

### Status
**DECIDED**

### Context
A robust, secure, and developer-friendly phone number authentication system is required for the RimontPay consumer fintech app. We evaluated two major options:
1. **Custom Phone OTP Service** (using Twilio API for SMS delivery + Local Cryptographically Signed JWT Sessions + Secured Android Keystore for token storage).
2. **Firebase Phone Authentication** (built-in Firebase SDK handling OTP, Recaptcha, and play-integrity/SMS verification).

### Comparison & Trade-Offs

| Evaluation Metric | Custom Twilio + JWT Architecture | Firebase Phone Authentication |
| :--- | :--- | :--- |
| **Enterprise Routing Control** | **Excellent**: Complete control over SMS gateway routes, carrier fallback, international senders, and WhatsApp multi-channel messaging. | **Limited**: Locked to Firebase’s internal routing and carrier allocations. |
| **Data Residency & Compliance** | **Excellent**: Sensitive user sessions, JWT secrets, and tokens remain fully inside sovereign corporate boundaries / local servers. | **Moderate**: Firebase retains session metadata in Google servers outside local bounds. |
| **Branding & SMS Templates** | **Unlimited**: Customized transaction-grade SMS verbiage, sender ID/masking, and local language formatting. | **Highly Restricted**: Firebase forces template guidelines with limited translation scopes. |
| **Development & Sandbox Mode** | **Pristine**: Offline-capable local developer sandbox (fully operational without internet or external APIs). | **Difficult**: Requires internet connectivity, device verification overrides, or online emulators. |
| **Abuse & Bot Protection** | Requires manual rate-limiting, IP restrictions, and window expirations. | Built-in SafetyNet, Play Integrity, and automatic reCAPTCHA. |
| **Offline Performance** | Fast startup, client-side cryptographic verification fallback. | Requires initial SDK network synchronization and online Google Services. |

### Decision
We decided to adopt the **Custom Phone OTP Architecture with Twilio Integration and Secure Local JWT Signing**. 

### Rationale
1. **Fintech Compliance and Sovereign Audit Trails**: To build a production-grade digital bank operating in sovereign markets, we must guarantee complete custody of the JWT session life-cycle and message templates. Twilio allows us to route SMS traffic via dedicated premium local lines (critical for high OTP deliverability in West Africa and international corridors).
2. **Unified Session Model**: Local JWT token issuance allows RimontPay's core API gateways to verify tokens using a simple standard HS256/RS256 algorithm without depending on external Google API handshakes on every ledger transaction.
3. **Pristine Local Developer Sandbox**: We have engineered a smart, automatic Sandbox mode. If Twilio environment variables are unconfigured or in default placeholder states, the app seamlessly degrades to a secure Sandbox mode. It outputs the OTP inside the debug logger, allowing rapid development, screenshot rendering, and automated integration testing on local JVMs without using active SMS credits.

---

## 🏛️ ADR 02: Secure Local Token Storage and Key Wrapping

### Status
**DECIDED**

### Context
Access and refresh tokens must be securely stored on-device to survive app terminations, phone restarts, and to prevent tampering or extraction.

### Decision
We use a hybrid approach combining **Room SQLite Database** for structured storage of the `SecureAuth` model and **Android Keystore System** to dynamically encrypt the access and refresh tokens.

### Rationale
- Storing encrypted tokens in Room prevents direct memory leak scraping and file access extraction on rooted devices.
- By utilizing the `AndroidKeyStore` provider to manage an AES/GCM secret key, the decryption keys are kept inside hardware-backed secure enclaves (TEE/SE) on modern devices, making cold-storage token harvesting impossible.
- Fallback exceptions are captured gracefully to support JVM-based Robolectric test runners, ensuring that tests run deterministically on developer systems.

---

## 🏛️ ADR 03: Local JWT Lifetime Policies

### Status
**DECIDED**

### Context
Access tokens must be short-lived to minimize damage from compromised tokens, while refresh tokens must be long-lived but tightly rotated to maintain persistent session state seamlessly.

### Decision
- **Access Token (JWT)**: Valid for **1 Hour (3,600,000 ms)**. Signed with HMAC-SHA256.
- **Refresh Token (JWT)**: Valid for **30 Days**.
- **Rotation**: On session refresh, a completely new Access Token and an updated rotated Refresh Token are generated, invalidating the previous refresh token to prevent replay attacks.
