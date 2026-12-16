# S.A.M CHAT Architecture & Security Overview

## 1. Platform & Client Architecture
- **Android Native Client (`app/`)**: Built in Kotlin and Jetpack Compose (Material 3) with MVVM (`ViewModel` + `StateFlow`), Jetpack Navigation Compose, DataStore Preferences, OkHttp/Retrofit/Moshi, Coil, and Stream WebRTC (`io.getstream:stream-webrtc-android`).
- **Crypto Layer (`com.example.crypto`)**:
  - **Android Keystore (`AndroidKeyStore`)**: Protects local key-wrapping AES-256-GCM master keys (`sam_chat_master_wrap_v1`).
  - **End-to-End Encryption (`SamCryptoEngine`)**: Uses `KeyPairGenerator` (EC `secp256r1` / P-256) for ECDH key agreement + HKDF-SHA256 + `AES/GCM/NoPadding` (256-bit keys, 96-bit random IVs, 128-bit tags). Private keys never leave the device.
  - **App Lock**: Stores PBKDF2-HMAC-SHA256 salted hashes of user PINs/passwords—never plaintext—and integrates Android `BiometricPrompt` (API 28+).
- **Backend (`supabase/`)**:
  - PostgreSQL schema across 17 tables with strict Row Level Security (`supabase/migrations/0001_initial_schema.sql`).
  - Edge Functions (`verify-invite-and-approve`, `send-push-notification`) enforce invite-only registration and redacted push wakeups using `SUPABASE_SERVICE_ROLE_KEY` exclusively server-side.
- **Calling Architecture (`com.example.calling`)**:
  - **STUN-Only Peer-to-Peer WebRTC**: Uses Google's public STUN server (`stun:stun.l.google.com:19302`) via the modular `IceServerProvider` interface (`StunOnlyIceServerProvider`) and DTLS-SRTP media transport.
  - **Signaling**: Real WebRTC SDP offer/answer and ICE candidate exchange over **Supabase Realtime** WebSocket channels (`SupabaseRealtimeSignaling`), plus call history persistence in the `calls` table.
  - **Modular Future TURN Support**: Adding TURN servers later only requires supplying a new `IceServerProvider` implementation without rewriting signaling, `WebRtcCallEngine`, or the UI.
  - **Network Limitation**: STUN-only calling attempts direct peer-to-peer connectivity and does **not** guarantee connection across symmetric NATs, strict carrier CGNAT, or restrictive enterprise firewalls. Failures and 25-second timeouts are surfaced honestly with a Retry option.
- **Phone Verification & Development Mode (`com.example.auth.PhoneOtpAuthService`)**:
  - **Production Builds (`release`)**: `BuildConfig.DEBUG` and `BuildConfig.ALLOW_DEV_OTP_BYPASS` are both `false`. Real Supabase Phone OTP (`/auth/v1/otp` and `/auth/v1/verify`) and Edge Function invitation verification are strictly enforced; local test OTP bypass is compiled out and rejected.
  - **Development Builds (`debug`)**: A Welcome screen **Dev Mode (No-SMS Test OTP)** switch allows testing the full registration flow locally without a paid SMS provider, using the documented fixed code `123456` (and dev invite code `SAM-DEV-2026`). No SMS is transmitted or pretended to be sent, and unavailable production SMS displays a clear explanation.
