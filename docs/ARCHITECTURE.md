# S.A.M CHAT Architecture & Security Overview

## 1. Platform & Client Architecture
- **Android Native Client (`app/`, `applicationId = "com.samchat.android"`)**: Built exclusively in Kotlin and Jetpack Compose (Material 3) with MVVM (`ViewModel` + `StateFlow`), Jetpack Navigation Compose, DataStore Preferences, OkHttp/Retrofit/Moshi, Coil, and Stream WebRTC (`io.getstream:stream-webrtc-android`).
- **Crypto Layer (`com.example.crypto`)**:
  - **Android Keystore (`AndroidKeyStore`)**: Protects local key-wrapping AES-256-GCM master keys (`sam_chat_master_wrap_v1`).
  - **End-to-End Encryption (`SamCryptoEngine`)**: Uses `KeyPairGenerator` (EC `secp256r1` / P-256) for ECDH key agreement + HKDF-SHA256 + `AES/GCM/NoPadding` (256-bit keys, 96-bit random IVs, 128-bit tags). Private keys never leave the device.
  - **App Lock**: Stores PBKDF2-HMAC-SHA256 salted hashes of user PINs/passwords—never plaintext—and integrates Android `BiometricPrompt` (API 28+).
- **Email OTP Authentication & Authorization (`com.example.auth.EmailOtpAuthService`)**:
  - **Production Email OTP**: Requests 6-digit email OTP codes via `POST /auth/v1/otp` (`email`, `create_user`) and verifies via `POST /auth/v1/verify` (`email`, `token`, `type = "email"`). Enforces resend cooldowns (60s), OTP expiry checks, and invalid-code handling.
  - **Release Security**: `BuildConfig.DEBUG` and `BuildConfig.ALLOW_DEV_OTP_BYPASS` are both `false` in `release` builds; no hardcoded test OTPs exist in the application.
  - **Zero Client-Email Trust**: Invitation and allowlist checks (`verify-invite-and-approve`) derive the user's verified email strictly from the authenticated Supabase session JWT (`auth.getUser()`), never trusting client-supplied email fields.
- **Backend (`supabase/`)**:
  - **Migrations**: `0001_initial_schema.sql` + `0002_email_auth_migration.sql` (adds verified email profiles, `approved_emails`, `target_email` single-use invitations, privilege-escalation protection trigger, and strict `is_approved_user(auth.uid())` RLS across all private tables and storage).
  - **Edge Functions**:
    - `verify-invite-and-approve`: Verifies `approved_emails` or atomically claims single-use hashed `invitations` (enforcing optional `target_email` binding) using `SUPABASE_SERVICE_ROLE_KEY` exclusively server-side.
    - `admin-invites`: Server-verified admin-only endpoint (`role = 'admin'` & `approval_status = 'approved'`) for issuing/revoking invites, managing `approved_emails`, and updating account approvals.
    - `send-push-notification`: Enforces approved caller status and shared conversation membership before dispatching redacted FCM wakeups.
- **Calling Architecture (`com.example.calling`)**:
  - **STUN-Only Peer-to-Peer WebRTC**: Uses Google's public STUN server (`stun:stun.l.google.com:19302`) via the modular `IceServerProvider` interface (`StunOnlyIceServerProvider`) and DTLS-SRTP media transport.
  - **Signaling**: Real WebRTC SDP offer/answer and ICE candidate exchange over **Supabase Realtime** WebSocket channels (`SupabaseRealtimeSignaling`), plus call history persistence in the `calls` table.
  - **Modular Future TURN Support**: Adding TURN servers later only requires supplying a new `IceServerProvider` implementation without rewriting signaling, `WebRtcCallEngine`, or the UI.
  - **Network Limitation**: STUN-only calling attempts direct peer-to-peer connectivity and does **not** guarantee connection across symmetric NATs, strict carrier CGNAT, or restrictive enterprise firewalls. Failures and 25-second timeouts are surfaced honestly with a Retry option.
