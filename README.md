# RimontPay — Production-Ready Consumer Fintech Wallet

RimontPay is a highly polished, production-grade Android consumer financial wallet application. Engineered using modern Kotlin, Jetpack Compose, Material 3, and Room SQLite, the application integrates high-fidelity security, offline sandboxing, and real-world carrier SMS OTP gateways.

---

## 🚀 Key Features (Phase 0 & Phase 1)

1. **Production-Grade Secure Authentication**:
   - **Multi-Step Onboarding**: Sleek sliding-animated UI managing phone registration, OTP validation, user profile setup (Name, Email, 4-Digit Security PIN), and optional biometric enrollment.
   - **Local Cryptographically Signed JWTs**: Fully stateful session token issuance signed with custom, server-verifiable `HMAC-SHA256` keys. Expiration verification (1 hour access / 30 days refresh) is strictly enforced.
   - **Hardware-Backed AES/GCM Storage**: Tokens are wrapped using standard AES-GCM algorithms before being saved to SQLite. Keys are kept securely inside the hardware-backed `AndroidKeyStore`.
2. **Flexible SMS Delivery Framework**:
   - Out-of-the-box support for **Twilio SMS Gateway** for real phone OTP dispatch.
   - Robust, offline-capable **Sandbox degradation fallback** which seamlessly allows developers to build, test, and render screen layouts without calling external networks or burning carrier credits.
3. **Reactive MVVM Clean Architecture**:
   - Unidirectional state flow with `StateFlow` and Jetpack ViewModels.
   - Compile-time checked **Room SQLite Database** for fast, reliable, SQL-injection-safe local persistence.
   - Fully pre-seeded local catalog database featuring mock plans for Airtime, Data, and Cable TV packages to offer a high-fidelity visual experience immediately.

---

## 🛠️ Configuration & Secrets Management

API keys and secrets are loaded securely from environmental files. To get started, configure your local environment using the `.env` template:

1. **Verify or create the `.env` file** at the project root:
   ```env
   # Twilio REST Credentials for Real OTP SMS Delivery
   TWILIO_ACCOUNT_SID=your_twilio_account_sid_here
   TWILIO_AUTH_TOKEN=your_twilio_auth_token_here
   TWILIO_SENDER_NUMBER=+your_twilio_sender_number_here

   # Cryptographic local signature key for signing standard JWTs
   JWT_SECRET=your_32_character_hex_secret_key_here
   ```

2. **Secrets Gradle Integration**:
   The project is pre-configured with the Google Secrets Gradle Plugin. These variables are compiled directly into the application's secure `BuildConfig` object and can be accessed dynamically via `BuildConfig.JWT_SECRET` etc., protecting them from exposure.

---

## 🧪 Running Automated JVM Sandbox Tests

We use **Robolectric** to run high-speed, local headless tests on developer systems without requiring an emulator.

To execute all unit, integration, and security checks, run:
```bash
gradle :app:testDebugUnitTest
```

---

## 📁 Key Documentation References

- **[PROJECT_STATUS.md](./PROJECT_STATUS.md)**: Current roadmap progress, milestone trackers, and Phase 1 review status.
- **[ARCHITECTURE.md](./ARCHITECTURE.md)**: Detailed Clean Architecture MVVM structure, directory manifest, and core system flows.
- **[SECURITY.md](./SECURITY.md)**: Cryptographic controls, JWT session window lifecycles, and SQL-injection defense safeguards.
- **[DECISIONS.md](./DECISIONS.md)**: Architectural Decision Records (ADRs) comparing Twilio/Custom JWT against Firebase Phone Authentication.
- **[CHANGELOG.md](./CHANGELOG.md)**: Complete development history, version markers, and milestone additions.
