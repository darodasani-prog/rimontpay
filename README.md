# RimontPay — Production-Ready Consumer Fintech Wallet

RimontPay is a highly polished, production-grade Android consumer financial wallet application. Engineered using modern Kotlin, Jetpack Compose, Material 3, and Room SQLite, the application integrates high-fidelity security, offline sandboxing, and real-world carrier SMS OTP gateways.

---

## 🚀 Key Features (Phase 0 & Phase 1)

1. **Production-Grade Secure Authentication**:
   - **Multi-Step Onboarding**: Sleek sliding-animated UI managing Supabase phone OTP registration/verification, user profile setup, and optional biometric enrollment.
   - **Server-Verified Supabase Sessions**: Authentication tokens (access & refresh JWTs) are issued and verified exclusively by Supabase Auth—no client-side JWT signing secrets or local OTP generation exist in the app.
   - **Hardware-Backed AES/GCM Storage**: Active Supabase session payloads are encrypted with AES-256-GCM using keys wrapped inside the hardware-backed `AndroidKeyStore`.
2. **Supabase Phone & Email OTP Delivery**:
   - Phone OTP verification is dispatched and verified server-side by Supabase Auth (`signInWith(OTP)` / `verifyPhoneOtp`), followed by invoking the `update_phone_number_verified()` RPC so `public.customer_profiles` records the server-confirmed phone number from `auth.users`.
3. **Reactive MVVM Clean Architecture**:
   - Unidirectional state flow with `StateFlow` and Jetpack ViewModels.
   - Compile-time checked **Room SQLite Database** for local caching and device-global catalogs.
   - Pre-seeded local catalog database featuring plans for Airtime, Data, and Cable TV packages.

---

## 🛠️ Configuration & Secrets Management

API keys and configuration are loaded securely from environmental files or the AI Studio Secrets panel. To get started, configure your local environment using the `.env.example` template:

1. **Verify or create the `.env` file** at the project root:
   ```env
   # Supabase Project Configuration (publishable anon key only)
   SUPABASE_URL=https://your-project-ref.supabase.co
   SUPABASE_ANON_KEY=your_supabase_publishable_anon_key_here
   ```
   *(Phone SMS delivery and JWT signing keys are managed strictly server-side in Supabase Auth—never supply Twilio secrets or `JWT_SECRET` to the Android client.)*

2. **Secrets Gradle Integration**:
   The project uses the Google Secrets Gradle Plugin and explicit build-time resolution for `BuildConfig.SUPABASE_URL` and `BuildConfig.SUPABASE_ANON_KEY`. Private server credentials and signing keys remain isolated on the backend.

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
