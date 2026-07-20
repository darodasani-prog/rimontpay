# RimontPay AI Development Guidelines & Roadmap

This document serves as the persistent system prompt instructions for any AI developer agents working on the RimontPay project. These instructions must be respected across all development sessions.

## ⚠️ Core Development Principle
> **"Never generate placeholder code, fake APIs, simulated success responses, or mock implementations for production features. If a feature depends on an external service (such as a payment gateway or VTU provider), integrate it according to the provider's official documentation. Every feature must be implemented, tested, and verified before proceeding to the next one. Do not begin a new module until the current module passes all defined acceptance tests."**

---

## 🗺️ Project Roadmap & Phases

### Phase 0: Foundation
Before implementing any high-level business features, the foundational infrastructure must be established and verified:
- Create and verify the Android/Compose front-end architecture.
- Set up local persistence (Room Database) and structured models.
- Set up stable theme elements and branding systems.
- Confirm local JVM unit testing (Robolectric) and screenshot verification (Roborazzi) build and run successfully.

### Phase 1: Authentication
- User registers with a phone number.
- OTP verification flow.
- Login, logout, secure sessions, and JWT/token-based flows.
- Password/PIN resets.

### Phase 2: User Profile
- Edit profile details.
- Upload and handle profile photos.
- User-specific settings.
- Notification preferences.

### Phase 3: Wallet
- Wallet creation on registration.
- Balance retrieval.
- Transaction ledger and history.

### Phase 4: Fund Wallet
- Integrate one payment provider using official sandbox environments.
- Verify:
  - Payment succeeds.
  - Failed payments are handled properly.
  - Webhooks update balances correctly.
  - Dynamic transaction receipts are generated.

### Phase 5: Airtime (VTU)
- Connect to an official VTU sandbox provider.
- Test and verify purchases for:
  - MTN
  - Airtel
  - Glo
  - 9mobile
- Validate all transactions before moving on.

### Phase 6: Data Bundles
- Connect VTU provider for data bundles.
- Test every network plan.
- Gracefully handle API failures.
- Verify successful purchases and generate digital receipts.

### Phase 7: Electricity
- Meter verification using sandbox APIs.
- Token purchase processing.
- Dynamic token receipt generation.

### Phase 8: Cable TV
- Customer decoder/smartcard verification lookup.
- Package selection.
- Subscription payment processing.

### Phase 9: Notifications
- Push notification flows.
- Transactional email alerts.
- Critical SMS notifications.

### Phase 10: Admin Dashboard
- User management and verification.
- Real-time transaction monitoring.
- Customer support ticket handling.
- Financial analytics.

### Phase 11: Security
- Penetration and security sweeps.
- API validation & sanitization checks.
- API rate limiting.
- Role-based access testing.

### Phase 12: Production & Launch
- Deploy final backend/databases.
- Publish production mobile apps.
- Implement telemetry and live performance logging.
