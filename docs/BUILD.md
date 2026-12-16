# S.A.M CHAT Build & Setup Guide (Windows & Android Studio)

## 1. Prerequisites (Windows 11 / 10)
1. Install **Android Studio** (Ladybug or newer) with Android SDK 36 and JDK 17+.
2. Create a **Supabase** project and run `supabase/migrations/0001_initial_schema.sql` in the SQL Editor.
3. Deploy Edge Functions (`supabase functions deploy verify-invite-and-approve` and `send-push-notification`).
4. Ensure Supabase Realtime Broadcast is enabled on your Supabase project for WebRTC offer/answer and ICE signaling.

## 2. Environment Secrets (AI Studio Secrets Panel or Local `.env`)
Configure the following keys via the **AI Studio Secrets panel** (or local `.env` when building in Android Studio — never commit `.env` or `service_role` keys):
- `SUPABASE_URL`: Your Supabase project HTTPS URL (`https://<ref>.supabase.co`)
- `SUPABASE_ANON_KEY`: Your Supabase public anon key (protected by PostgreSQL RLS)

*Note: No TURN server credentials are required. Calling uses `stun:stun.l.google.com:19302` for best-effort direct peer-to-peer NAT traversal.*

## 3. Development Mode Phone Verification (No Paid SMS Provider Needed)
In **`debug` builds only** (`BuildConfig.DEBUG && BuildConfig.ALLOW_DEV_OTP_BYPASS == true`):
- Toggle **Dev Mode (No-SMS Test OTP)** on the Welcome screen.
- Enter any valid phone number (e.g., `+880 1712345678`); no SMS will be sent.
- Enter the documented fixed development OTP code: **`123456`**
- Enter the documented development invitation code: **`SAM-DEV-2026`**
- In **`release` builds**, `ALLOW_DEV_OTP_BYPASS` is `false` at compile time—production APKs require real Supabase Auth SMS OTP and Edge Function verification.

## 4. Building the Android APK on Windows
Open the project root in Android Studio or run from PowerShell:
```powershell
.\gradlew.bat assembleDebug
```
Output APK path: `app\build\outputs\apk\debug\app-debug.apk`.
