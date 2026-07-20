# Changelog — RimontPay Fintech Wallet

All notable changes to this project will be documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.0.0/),
and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

---

## [0.2.0] - 2026-07-16
### Added
- **Multi-Step Animated Authentication View**: Developed a smooth, sliding animated Material 3 auth view supporting telephone number request, validation, OTP entry, user bio profile creation, and optional biometric setups.
- **Stateless Secure JWT Session Management**: Configured robust on-device JWT generation with custom claims (phone, role, subject), lifetime limits (1 hour for access token, 30 days for refresh token), and tamper-resistant HMAC-SHA256 signatures.
- **Enterprise SMS Twilio Service**: Standardized Twilio SMS delivery with dynamic credential binding from the OS environment, and integrated a robust fallback sandbox mode for offline testing.
- **Secured Android Keystore Cryptography**: Implemented AesGcm encryption wrappers in `KeyStoreHelper` utilizing hardware-backed enclaves to protect local tokens stored in SQL tables.
- **High-Coverage Local Robolectric Tests**: Created `AuthenticationUnitTest` executing inside headless virtual sandboxes to fully test database operations, token lifetimes, signature validation, and crypto enclaves.

### Changed
- Re-routed the main login flow in `RimontViewModel` and `AuthScreens` to consume authentic, cryptographically-generated JWTs rather than simulated values.
- Strengthened the local SQLite schema in `AppDatabase` to version 2 to support `SecureAuth` caches.

---

## [0.1.0] - 2026-07-10
### Added
- **Phase 0 Foundation**: Initialized Jetpack Compose visual interfaces with high-density spacing and neon-emerald accents.
- **Room SQLite Integration**: Designed entities and data access object templates for user profiles, transaction logs, and pre-seeded biller/data subscription plans.
