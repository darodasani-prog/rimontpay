# System Architecture — RimontPay Fintech Wallet

This document describes the high-fidelity, clean architecture and system design patterns engineered into RimontPay.

---

## 🏗️ 1. Architectural Style: Clean MVVM (Model-View-ViewModel)

RimontPay strictly adheres to the standard **Clean Architecture** combined with **MVVM** design principles. This guarantees a complete separation of concerns, compile-time type-safety, and streamlined local testability on JVM sandboxes.

```
+-------------------------------------------------------------+
|                          UI Layer                           |
|  [Jetpack Compose Screens, Theme, Animations, TestTags]     |
+------------------------------+------------------------------+
                               |
                               v (State Flow / Event Trigger)
+-------------------------------------------------------------+
|                        ViewModel Layer                      |
|       [RimontViewModel, AuthState, Session management]       |
+------------------------------+------------------------------+
                               |
                               v (Repository Pattern)
+-------------------------------------------------------------+
|                        Domain / Data Layer                  |
|     [RimontRepository, AuthService, AppDatabase, DAOs]      |
+-------------------------------------------------------------+
```

### Layer Isolation
1. **The UI View Layer (`com.example.ui`)**:
   - Built entirely in **Jetpack Compose** using Material Design 3 (M3) specifications.
   - Utilizes custom animations, dynamic light/dark palettes, and `testTag` semantics to enable seamless automated UI tests.
   - Strictly keeps screens stateless; they observe StateFlows exposed by the ViewModels.

2. **The ViewModel Layer (`com.example.ui.RimontViewModel`)**:
   - Manages state using standard `MutableStateFlow` structures.
   - Coordinates multi-step auth transitions, wallet balances, bill payment executions, and profile setups.
   - Uses `viewModelScope` to safely run database queries, cryptographic keys, and SMS operations on background dispatcher pools.

3. **The Repository/Data Layer (`com.example.data`)**:
   - **Repository Pattern (`RimontRepository`)**: Functions as the single source of truth for all business operations. It coordinates between the Room database, on-device keystores, and external network services.
   - **Room Database (`AppDatabase`)**: Local SQLite engine storing structured profiles, transaction ledgers, and billing configurations. It uses compile-time checked DAOs andPrepared Statements to prevent SQL Injection.
   - **Authentication and SMS Services (`com.example.security`)**: Contains cryptographic JWT utilities, secure Keystore wraps, and OKHttp Twilio SMS REST client drivers.

---

## 📂 2. Directory Layout and File Manifest

```
/app/src/main/java/com/example/
│
├── data/                       # Core persistent storage models and repository
│   ├── repository/             
│   │   └── RimontRepository.kt # Central business data coordinator
│   ├── AppDatabase.kt          # Version 2 Room database configuration with pre-seeded data
│   ├── Daos.kt                 # Secure parameter-bound SQLite queries
│   └── Entities.kt             # Room SQL tables (UserProfile, Wallet, Transactions, etc.)
│
├── security/                   # Advanced cryptographic and auth layers
│   ├── AuthService.kt          # Authentication contracts
│   ├── PhoneOtpAuthService.kt  # custom JWT-issuer Phone-OTP login service
│   ├── JwtHelper.kt            # HS256 JWT encoder, signature checker, and expire validator
│   ├── KeyStoreHelper.kt       # AES/GCM wrapping with AndroidKeyStore
│   ├── SmsService.kt           # Twilio SMS REST OkHttp driver and debug Sandbox mode
│   └── BiometricHelper.kt      # Android BiometricPrompt prompt wrapper
│
├── ui/                         # Modern Jetpack Compose design system
│   ├── screens/                
│   │   ├── AuthScreens.kt      # Multi-step animated onboarding & OTP screens
│   │   ├── HomeScreen.kt       # Dashboard cards, balances, and quick actions
│   │   ├── ProfileScreen.kt    # Bio preferences, biometrics toggle, and KYC
│   │   ├── TransferScreen.kt   # Secured P2P transfer interface
│   │   └── BillPaymentScreens.kt # VTU airtime, data subscription, and electric bills
│   ├── theme/                  # Material 3 neon-emerald & midnight slate palette
│   └── RimontViewModel.kt      # Central reactive state engine
│
└── MainActivity.kt             # Application entry point, Edge-to-Edge set up, and session boot
```

---

## 🛡️ 3. Critical Design Patterns and Engineering Trade-offs

### 1. Robust Sandbox Degradation Pattern
- **Problem**: Modern APIs (like Twilio or Firebase) require active developer keys and a continuous network connection, which can slow down local automated tests and offline developer preview.
- **Solution**: We implemented the **Sandbox Degradation Pattern** in our `TwilioSmsService` and `PhoneOtpAuthService`. If environment variables are missing, the system gracefully processes OTP requests locally. It outputs the code in the system console, allowing offline testing while keeping production blocks fully compile-ready and secure.

### 2. Dual Cryptographic Security Wrapping
- **Problem**: Storing access and refresh tokens in plaintext inside SQLite risks token extraction.
- **Solution**: Tokens are encrypted using **AES-256-GCM** inside `KeyStoreHelper` before being written to the database. The AES keys are securely stored in the system’s physical hardware enclaves (`AndroidKeyStore`), ensuring complete device session security.
