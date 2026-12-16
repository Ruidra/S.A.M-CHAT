# S.A.M CHAT Architecture & Security Overview

## 1. Platform & Client Architecture
- **Android Native Client (`app/`)**: Built in Kotlin and Jetpack Compose (Material 3) with MVVM (`ViewModel` + `StateFlow`), Jetpack Navigation Compose, DataStore Preferences, OkHttp/Retrofit/Moshi, and Coil.
- **Crypto Layer (`com.example.crypto`)**:
  - **Android Keystore (`AndroidKeyStore`)**: Protects local key-wrapping AES-256-GCM master keys (`SamMasterKeyWrap`) and hardware-backed ECDSA/ECDH device identity keys (`SamDeviceIdentityKey`).
  - **End-to-End Encryption (`E2EECryptoEngine`)**: Uses standard Java/Android `KeyPairGenerator` (EC `secp256r1` / P-256) for ECDH key agreement + HKDF-SHA256 key derivation + `AES/GCM/NoPadding` (256-bit keys, 96-bit random IVs, 128-bit authentication tags). Private keys never leave the device.
  - **App Lock (`AppLockManager`)**: Stores PBKDF2-HMAC-SHA256 salted hashes of user PINs/passwords wrapped with Android Keystore—never plaintext—and integrates Android `BiometricPrompt` (API 28+).
- **Backend (`supabase/`)**:
  - PostgreSQL schema across 17 tables with strict Row Level Security (`supabase/migrations/0001_initial_schema.sql`).
  - Edge Functions (`verify-invite-and-approve`, `send-push-notification`) enforce invite-only registration and redacted push wakeups using `SUPABASE_SERVICE_ROLE_KEY` exclusively server-side.
- **Calling Architecture**:
  - WebRTC 1-to-1 voice & video calling design backed by Supabase `calls` signaling table + configurable STUN/TURN (`BuildConfig.TURN_SERVER_URL`) with DTLS-SRTP media transport.
  - In unconfigured preview environments, the app clearly indicates infrastructure status and separates **Dev Test Mode** from live production OTP/Realtime/TURN flows.
